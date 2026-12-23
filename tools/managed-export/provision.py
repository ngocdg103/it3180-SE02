"""Administrator-side provisioning, never run from JavaFX. PyMySQL 1.1.2.
New private schema and NEW identities only; does not revoke/rewrite existing grants.
--test-fixture creates a unique synthetic source as well. Production supplies existing --source.
Secrets written only to --secrets outside repository; never printed. Inspect all existing desktop roles separately.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import pymysql

<<<<<<< HEAD
def split_sql_statements(script):
    """Delimiter-aware SQL statement splitter supporting DELIMITER $$ and ;."""
    cleaned = re.sub(r'(?m)^\s*--.*$', '', script)
    delim = ';'
    buf = []
    out = []
    for line in cleaned.splitlines():
        dm = re.match(r'^\s*DELIMITER\s+(\S+)\s*$', line, re.I)
        if dm:
            if buf:
                s = '\n'.join(buf).strip()
                if s: out.append(s)
                buf = []
            delim = dm.group(1)
            continue
        buf.append(line)
        joined = '\n'.join(buf)
        while delim in joined:
            part, joined = joined.split(delim, 1)
            if part.strip(): out.append(part.strip())
        buf = [joined] if joined.strip() else []
    if buf:
        s = '\n'.join(buf).strip()
        if s: out.append(s)
    return out


def extract_triggers(script):
    """Delimiter-aware extraction of complete trigger bodies matching information_schema.triggers.ACTION_STATEMENT."""
    normalize = lambda value: ' '.join(value.split()).lower()
    triggers = {}
    for stmt in split_sql_statements(script):
        m = re.search(r'CREATE\s+TRIGGER\s+(\w+).*?FOR\s+EACH\s+ROW\s+(.*)', stmt, re.I | re.S)
        if m:
            triggers[m.group(1)] = normalize(m.group(2))
=======

def build_fixture_attestation(source, mysql_version, desktop_user, triggers, repo):
    """Phase A: privileged fixture attestation binding schema, user, manifest & 11 verified triggers."""
    manifest_bytes = (repo / 'database/managed-export/desktop-grants.json').read_bytes()
    manifest_sha = hashlib.sha256(manifest_bytes).hexdigest()
    canonical_triggers = {k: triggers[k] for k in sorted(triggers)}
    payload = {
        'schema': source,
        'mysql_version': mysql_version,
        'desktop_user': desktop_user,
        'manifest_sha256': manifest_sha,
        'triggers': canonical_triggers,
    }
    digest = hashlib.sha256(json.dumps(payload, sort_keys=True, separators=(',', ':')).encode('utf-8')).hexdigest()
    payload['attestation_sha256'] = digest
    return payload


def verify_fixture_attestation(attestation, expected_schema, expected_user, repo):
    """Fail-closed verifier for restricted runtime tests without granting TRIGGER privilege."""
    if not isinstance(attestation, dict):
        raise ValueError('Missing fixture attestation')
    if attestation.get('schema') != expected_schema or attestation.get('desktop_user') != expected_user:
        raise ValueError('Fixture attestation identity mismatch')
    manifest_sha = hashlib.sha256((repo / 'database/managed-export/desktop-grants.json').read_bytes()).hexdigest()
    if attestation.get('manifest_sha256') != manifest_sha:
        raise ValueError('Fixture attestation manifest digest mismatch')
    expected_triggers = {}
    for filename in ['us003_resident_version.sql', 'us019_audit_log.sql', 'us022_vehicles.sql']:
        expected_triggers.update(extract_triggers((repo / 'database/migrations' / filename).read_text(encoding='utf-8')))
    actual_triggers = attestation.get('triggers')
    if not isinstance(actual_triggers, dict):
        raise ValueError('Missing trigger inventory in attestation')
    for name, body in expected_triggers.items():
        if actual_triggers.get(name) != body:
            raise ValueError('Missing or tampered required trigger in attestation: ' + name)
    unsigned = {k: v for k, v in attestation.items() if k != 'attestation_sha256'}
    expected_digest = hashlib.sha256(json.dumps(unsigned, sort_keys=True, separators=(',', ':')).encode('utf-8')).hexdigest()
    if attestation.get('attestation_sha256') != expected_digest:
        raise ValueError('Tampered fixture attestation digest')
    return True

def extract_triggers(script):
    """Delimiter-aware extraction of complete trigger bodies matching information_schema.triggers.ACTION_STATEMENT."""
    normalize=lambda value:' '.join(value.split()).lower()
    triggers={}
    delim=';'
    buf=[]
    def flush(chunk):
        text=chunk.strip()
        m=re.search(r'CREATE\s+TRIGGER\s+(\w+).*?FOR\s+EACH\s+ROW\s+(.*)',text,re.I|re.S)
        if m:
            triggers[m.group(1)]=normalize(m.group(2))
    for line in script.splitlines():
        dm=re.match(r'^\s*DELIMITER\s+(\S+)\s*$',line,re.I)
        if dm:
            if buf:
                flush('\n'.join(buf));buf=[]
            delim=dm.group(1)
            continue
        buf.append(line)
        joined='\n'.join(buf)
        while delim in joined:
            part,joined=joined.split(delim,1)
            flush(part)
        buf=[joined] if joined.strip() else []
    if buf:
        flush('\n'.join(buf))
>>>>>>> origin/feature/us022-api-service
    return triggers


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
<<<<<<< HEAD
    for filename in ['us003_resident_version.sql','us019_audit_log.sql','us023_utilities.sql']:
=======
    for filename in ['us003_resident_version.sql','us019_audit_log.sql','us022_vehicles.sql']:
>>>>>>> origin/feature/us022-api-service
        script=(repo/'database/migrations'/filename).read_text(encoding='utf-8')
        expected_triggers.update(extract_triggers(script))
    writable={table for table,rights in manifest['source_tables'].items() if any(p!='SELECT' for p in rights)}|{'audit_logs'}
    q.execute('SELECT TRIGGER_NAME,EVENT_OBJECT_TABLE,ACTION_STATEMENT FROM information_schema.triggers WHERE trigger_schema=%s',(source,))
    actual_triggers={}
    for name,table,body in q.fetchall():
        if table in writable:
            if expected_triggers.get(name)!=normalize(body):
                raise ValueError('Unreviewed writable DEFINER trigger; no desktop grant issued: '+name)
            actual_triggers[name]=normalize(body)
    for required_name in expected_triggers:
        if required_name not in actual_triggers:
            raise ValueError('Missing required protective trigger; no desktop grant issued: '+required_name)
    return manifest


def grant_desktop(q,source,user,manifest):
    for table,permissions in manifest['source_tables'].items():
        if not re.fullmatch('[a-z_]+',table) or table in ['users','core_sessions']:raise ValueError('Protected desktop table')
        for privilege,columns in permissions.items():
            if privilege not in ['SELECT','INSERT','UPDATE'] or (table=='audit_logs' and privilege!='SELECT'):raise ValueError('Forbidden desktop privilege')
            if columns is not True and (not isinstance(columns,list) or not columns or any(not re.fullmatch('[a-z][a-z0-9_]*',c) for c in columns)):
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
            for path in ['database/schema.sql','database/migrations/us001_household_apartment.sql','database/migrations/us002_residents.sql','database/migrations/us003_resident_version.sql','database/migrations/us004_residence_history.sql','database/migrations/us004_completion.sql','database/migrations/us005_fee_types.sql','database/migrations/us006_fee_rates.sql','database/migrations/us007_billing.sql','database/migrations/us008_receipts.sql','database/migrations/us010_contributions.sql','database/migrations/us013_account_version.sql','database/migrations/us019_audit_log.sql','database/migrations/us019_desktop_audit.sql','database/migrations/us013_core_sessions.sql','database/migrations/us023_utilities.sql']:
                for statement in split_sql_statements((repo/path).read_text(encoding='utf-8')):
                    q.execute(statement)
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
