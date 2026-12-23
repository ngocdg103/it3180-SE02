"""Administrator-side provisioning, never run from JavaFX. PyMySQL 1.1.2.
New private schema and NEW identities only; does not revoke/rewrite existing grants.
--test-fixture creates a unique synthetic source as well. Production supplies existing --source.
Secrets written only to --secrets outside repository; never printed. Inspect all existing desktop roles separately.
"""
import argparse
import json
import os
from pathlib import Path
import re
import secrets
import pymysql

def _split_sql_statements(script):
    """Delimiter-aware SQL splitter supporting DELIMITER $$ blocks."""
    delimiter = ';'
    buf = []
    statements = []
    for raw_line in script.splitlines():
        stripped = raw_line.strip()
        if stripped.startswith('--') or not stripped:
            continue
        m = re.match(r'^DELIMITER\s+(\S+)\s*$', stripped, re.IGNORECASE)
        if m:
            if buf:
                stmt = '\n'.join(buf).strip()
                if stmt:
                    statements.append(stmt)
                buf = []
            delimiter = m.group(1)
            continue
        buf.append(raw_line)
        joined = '\n'.join(buf)
        if joined.rstrip().endswith(delimiter):
            stmt = joined.rstrip()[:-len(delimiter)].strip()
            if stmt:
                statements.append(stmt)
            buf = []
    if buf:
        stmt = '\n'.join(buf).strip()
        if stmt:
            statements.append(stmt)
    return statements


def _extract_triggers(script, normalize):
    """Extract CREATE TRIGGER name -> normalized ACTION_STATEMENT using delimiter-aware splitting."""
    out = {}
    for stmt in _split_sql_statements(script):
        m = re.search(r'CREATE\s+TRIGGER\s+(\w+).*?FOR\s+EACH\s+ROW\s+(.*)', stmt, re.S | re.IGNORECASE)
        if m:
            out[m.group(1)] = normalize(m.group(2).strip().rstrip(';'))
    return out


def desktop_manifest(q,source,repo):
    manifest=json.loads((repo/'database/managed-export/desktop-grants.json').read_text())
    for table in manifest['source_tables']:
        q.execute("SELECT table_type FROM information_schema.tables WHERE table_schema=%s AND table_name=%s",(source,table))
        if q.fetchone()!=('BASE TABLE',):raise ValueError('Desktop allowlist accepts base tables only; no DEFINER views')
    # EXECUTE is granted only after verifying the exact bounded capability body/security mode.
    q.execute("SELECT ROUTINE_DEFINITION,SECURITY_TYPE,SQL_DATA_ACCESS FROM information_schema.routines WHERE routine_schema=%s AND routine_name='append_desktop_audit'",(source,))
    routine=q.fetchone()
    expected=(repo/'database/migrations/us019_desktop_audit.sql').read_text(encoding='utf-8').split('MODIFIES SQL DATA\n',1)[1].strip().rstrip(';')
    normalize=lambda value:' '.join(value.split()).lower()
    if not routine or routine[1:]!=('DEFINER','MODIFIES SQL DATA') or normalize(routine[0])!=normalize(expected):
        raise ValueError('Missing or unreviewed desktop audit capability; no EXECUTE grant issued')
    expected_triggers={}
    for filename in ['us003_resident_version.sql','us019_audit_log.sql','us024_fee_rate_announcements.sql']:
        script=(repo/'database/migrations'/filename).read_text(encoding='utf-8')
        expected_triggers.update(_extract_triggers(script,normalize))
    writable={table for table,rights in manifest['source_tables'].items() if any(p!='SELECT' for p in rights)}|{'audit_logs'}
    q.execute('SELECT TRIGGER_NAME,EVENT_OBJECT_TABLE,ACTION_STATEMENT FROM information_schema.triggers WHERE trigger_schema=%s',(source,))
    observed={}
    for name,table,body in q.fetchall():
        observed[name]=(table,normalize(body))
        if table in writable and expected_triggers.get(name)!=normalize(body):
            raise ValueError('Unreviewed writable DEFINER trigger; no desktop grant issued: '+name)
    for req_trigger in ('trg_fra_immutable_update','trg_fra_no_delete'):
        if req_trigger not in observed or observed[req_trigger][1]!=expected_triggers.get(req_trigger):
            raise ValueError('Missing or altered required US-024 protective trigger: '+req_trigger)
    return manifest


def grant_desktop(q,source,user,manifest):
    for table,permissions in manifest['source_tables'].items():
        if not re.fullmatch('[a-z_]+',table) or table in ['users','core_sessions']:raise ValueError('Protected desktop table')
        for privilege,columns in permissions.items():
            if privilege not in ['SELECT','INSERT','UPDATE'] or (table=='audit_logs' and privilege!='SELECT'):raise ValueError('Forbidden desktop privilege')
            if columns is not True and (not isinstance(columns,list) or not columns or any(not re.fullmatch('[a-z_]+',c) for c in columns)):
                raise ValueError('Explicit safe columns required')
            grant=privilege if columns is True else privilege+'('+','.join(columns)+')'
            q.execute(f"GRANT {grant} ON {source}.{table} TO %s@'127.0.0.1'",(user,))
    q.execute(f"GRANT EXECUTE ON PROCEDURE {source}.append_desktop_audit TO %s@'127.0.0.1'",(user,))


def provision_desktop(host,port,source,managed,prefix,test_fixture=False,ca=None):
    for name in [source,managed,prefix]:
        if not re.fullmatch('[a-z][a-z0-9_]{1,48}',name):raise ValueError('Explicit safe names required')
    if len(prefix)>20 or not ca:raise ValueError('Short unique prefix and verified CA required')
    result={'host':host,'port':port,'source':source,'managed':managed,'identities':{},'grants':{}}
    with pymysql.connect(host=host,port=port,user=os.environ.get('ME_ADMIN_USER','root'),password=os.environ.get('ME_ADMIN_PASSWORD',''),autocommit=True,ssl={'ca':str(ca),'check_hostname':True}) as root:
        with root.cursor() as q:
            q.execute('SELECT VERSION()');result['mysql']=q.fetchone()[0]
            q.execute('SELECT @@mandatory_roles')
            if q.fetchone()[0]:raise ValueError('Mandatory roles require reviewed removal')
            manifest=desktop_manifest(q,source,Path(__file__).resolve().parents[2])
            user=prefix+'_desktop';password=secrets.token_urlsafe(32)
            q.execute('SELECT COUNT(*) FROM mysql.user WHERE user=%s',(user,))
            if q.fetchone()[0]:raise ValueError('New unique principal required across all hosts')
            q.execute("CREATE USER %s@'127.0.0.1' IDENTIFIED BY %s REQUIRE SSL",(user,password))
            try:grant_desktop(q,source,user,manifest)
            except Exception:
                q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT LOCK",(user,));raise
            q.execute("SHOW GRANTS FOR %s@'127.0.0.1'",(user,));result['grants']['desktop']=[r[0] for r in q.fetchall()]
            result['identities']['desktop']={'user':user,'password':password,'schema':source}
    return result


def provision(host,port,source,managed,prefix,test_fixture=False,ca=None):
    for name in [source,managed,prefix]:
        if not re.fullmatch('[a-z][a-z0-9_]{1,48}',name):raise ValueError('Safe explicit names required')
    if len(prefix)>20: raise ValueError('Principal prefix must fit all distinct role suffixes')
    if not ca: raise ValueError('Verified MySQL CA required')
    root=pymysql.connect(host=host,port=port,user=os.environ.get('ME_ADMIN_USER','root'),password=os.environ.get('ME_ADMIN_PASSWORD',''),autocommit=True,ssl={'ca':str(ca),'check_hostname':True})
    result={'host':host,'port':port,'source':source,'managed':managed,'identities':{},'grants':{}}
    repo=Path(__file__).resolve().parents[2]
    with root.cursor() as q:
        q.execute('SELECT VERSION()');result['mysql']=q.fetchone()[0]
        q.execute('SELECT @@mandatory_roles')
        if q.fetchone()[0]: raise ValueError('Mandatory roles require reviewed removal before provisioning desktop principals')
        if test_fixture:
            if not source.endswith('_test') or not managed.endswith('_test'):raise ValueError('TEST suffix required')
            q.execute('CREATE DATABASE '+source+' CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci')
            q.execute('USE '+source)
            for path in ['database/schema.sql','database/migrations/us001_household_apartment.sql','database/migrations/us002_residents.sql','database/migrations/us003_resident_version.sql','database/migrations/us004_residence_history.sql','database/migrations/us004_completion.sql','database/migrations/us005_fee_types.sql','database/migrations/us006_fee_rates.sql','database/migrations/us007_billing.sql','database/migrations/us008_receipts.sql','database/migrations/us010_contributions.sql','database/migrations/us013_account_version.sql','database/migrations/us019_audit_log.sql','database/migrations/us019_desktop_audit.sql','database/migrations/us013_core_sessions.sql','database/migrations/us024_fee_rate_announcements.sql']:
                for statement in _split_sql_statements((repo/path).read_text(encoding='utf-8')):
                    if statement.strip():q.execute(statement)
        q.execute('CREATE DATABASE '+managed+' CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci')
        q.execute('USE '+managed)
        # DDL/triggers require migration/admin privileges; runtime never receives them.
        for statement in re.sub(r'(?m)^\s*--.*$','',(repo/'database/managed-export/schema.sql').read_text()).split(';'):
            if statement.strip():q.execute(statement)
        # Reviewed source preconditions: migration operator must stage schema before runtime accounts.
        q.execute("SELECT column_name FROM information_schema.columns WHERE table_schema=%s AND table_name='core_sessions'",(source,))
        if {row[0] for row in q.fetchall()} != {'token_hash','login_id','actor_user_id','username','role','epoch','active'}:
            raise ValueError('Apply and verify us013_core_sessions migration first; incompatible schema refused')
        q.execute("SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=%s AND trigger_name='trg_users_version'",(source,))
        if q.fetchone()[0]!=1:raise ValueError('US-013 version trigger required')
        manifest=desktop_manifest(q,source,repo)
        rights={
          'runtime':{'backend_epoch':'SELECT,UPDATE','capacity':'SELECT,UPDATE','sessions':'SELECT','previews':'SELECT,INSERT,UPDATE,DELETE','requests':'SELECT,INSERT,UPDATE','chunks':'SELECT,INSERT','audit_logs':'SELECT,INSERT','download_leases':'SELECT,INSERT,UPDATE,DELETE'},
          'worker':{'backend_epoch':'SELECT','capacity':'SELECT,UPDATE','sessions':'SELECT','previews':'SELECT,DELETE','requests':'SELECT,UPDATE','chunks':'SELECT,DELETE','audit_logs':'SELECT,INSERT','download_leases':'SELECT,DELETE'},
          'auth_store':{'backend_epoch':'SELECT','sessions':'SELECT,INSERT,UPDATE'},
          'accounts':{},'core':{},'source':{},'desktop':{}}
        for role,tables in rights.items():
            user=(prefix+'_'+role)[:32];password=secrets.token_urlsafe(32)
            q.execute('SELECT COUNT(*) FROM mysql.user WHERE user=%s',(user,))
            if q.fetchone()[0]:raise ValueError('New globally unique principal name required across all hosts')
            q.execute("CREATE USER %s@'127.0.0.1' IDENTIFIED BY %s REQUIRE SSL",(user,password))
            result['identities'][role]={'user':user,'password':password,'schema':source if role in ['source','desktop','accounts','core'] else managed}
            for table,permissions in tables.items():q.execute(f"GRANT {permissions} ON {managed}.{table} TO %s@'127.0.0.1'",(user,))
            if role=='source':
                for table in ['fee_types','fee_rates']:q.execute(f"GRANT SELECT ON {source}.{table} TO %s@'127.0.0.1'",(user,))
            if role=='desktop':grant_desktop(q,source,user,manifest)
            if role=='accounts':
                q.execute(f"GRANT SELECT(id,username,password_hash,ho_ten,role,trang_thai,so_lan_sai,locked_until),UPDATE(trang_thai,so_lan_sai,locked_until) ON {source}.users TO %s@'127.0.0.1'",(user,))
            if role=='core':
                q.execute(f"GRANT SELECT(id,username,password_hash,ho_ten,role,trang_thai,so_lan_sai,locked_until,version),UPDATE(ho_ten,password_hash,trang_thai,so_lan_sai,locked_until) ON {source}.users TO %s@'127.0.0.1'",(user,))
                q.execute(f"GRANT SELECT,INSERT ON {source}.core_sessions TO %s@'127.0.0.1'",(user,))
                q.execute(f"GRANT UPDATE(active) ON {source}.core_sessions TO %s@'127.0.0.1'",(user,))
                q.execute(f"GRANT INSERT ON {source}.audit_logs TO %s@'127.0.0.1'",(user,))
            q.execute("SHOW GRANTS FOR %s@'127.0.0.1'",(user,));result['grants'][role]=[r[0] for r in q.fetchall()]
    root.close();return result

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--host',default='127.0.0.1');p.add_argument('--port',type=int,required=True);p.add_argument('--source',required=True);p.add_argument('--managed',required=True);p.add_argument('--prefix',required=True);p.add_argument('--test-fixture',action='store_true');p.add_argument('--secrets',type=Path,required=True);p.add_argument('--ca',type=Path,required=True);p.add_argument('--desktop-only',action='store_true')
    a=p.parse_args()
    repo=Path(__file__).resolve().parents[2]
    if a.secrets.resolve().is_relative_to(repo) or a.secrets.exists():raise ValueError('New secrets path outside repository required')
    r=(provision_desktop if a.desktop_only else provision)(a.host,a.port,a.source,a.managed,a.prefix,a.test_fixture,a.ca)
    # Refuse overwriting another environment. Caller must choose an ACL-protected admin directory.
    with os.fdopen(os.open(a.secrets,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600),'w',encoding='utf-8') as f:json.dump(r,f,indent=2)
    print(json.dumps({'mysql':r['mysql'],'managed':a.managed,'identities':list(r['identities']),'status':'PROVISIONED; inspect private secrets file'}))
