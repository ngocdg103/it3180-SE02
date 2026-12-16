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

def provision(host,port,source,managed,prefix,test_fixture=False):
    for name in [source,managed,prefix]:
        if not re.fullmatch('[a-z][a-z0-9_]{1,48}',name):raise ValueError('Safe explicit names required')
    root=pymysql.connect(host=host,port=port,user=os.environ.get('ME_ADMIN_USER','root'),password=os.environ.get('ME_ADMIN_PASSWORD',''),autocommit=True)
    result={'host':host,'port':port,'source':source,'managed':managed,'identities':{},'grants':{}}
    repo=Path(__file__).resolve().parents[2]
    with root.cursor() as q:
        q.execute('SELECT VERSION()');result['mysql']=q.fetchone()[0]
        if test_fixture:
            if not source.endswith('_test') or not managed.endswith('_test'):raise ValueError('TEST suffix required')
            q.execute('CREATE DATABASE '+source+' CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci')
            q.execute('USE '+source)
            for path in ['database/schema.sql','database/migrations/us005_fee_types.sql','database/migrations/us006_fee_rates.sql']:
                for statement in re.sub(r'(?m)^\s*--.*$','',(repo/path).read_text(encoding='utf-8')).split(';'):
                    if statement.strip():q.execute(statement)
        q.execute('CREATE DATABASE '+managed+' CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci')
        q.execute('USE '+managed)
        # DDL/triggers require migration/admin privileges; runtime never receives them.
        for statement in re.sub(r'(?m)^\s*--.*$','',(repo/'database/managed-export/schema.sql').read_text()).split(';'):
            if statement.strip():q.execute(statement)
        rights={
          'runtime':{'backend_epoch':'SELECT,UPDATE','capacity':'SELECT,UPDATE','sessions':'SELECT','previews':'SELECT,INSERT,UPDATE,DELETE','requests':'SELECT,INSERT,UPDATE','chunks':'SELECT,INSERT','audit_logs':'SELECT,INSERT','download_leases':'SELECT,INSERT,UPDATE,DELETE'},
          'worker':{'backend_epoch':'SELECT','capacity':'SELECT,UPDATE','sessions':'SELECT','previews':'SELECT,DELETE','requests':'SELECT,UPDATE','chunks':'SELECT,DELETE','audit_logs':'SELECT,INSERT','download_leases':'SELECT,DELETE'},
          'auth_store':{'backend_epoch':'SELECT','sessions':'SELECT,INSERT,UPDATE'},
          'accounts':{},'source':{},'desktop':{}}
        for role,tables in rights.items():
            user=(prefix+'_'+role)[:32];password=secrets.token_urlsafe(32)
            q.execute("CREATE USER %s@'127.0.0.1' IDENTIFIED BY %s",(user,password))
            result['identities'][role]={'user':user,'password':password,'schema':source if role in ['source','desktop','accounts'] else managed}
            for table,permissions in tables.items():q.execute(f"GRANT {permissions} ON {managed}.{table} TO %s@'127.0.0.1'",(user,))
            if role in ['source','desktop']:
                for table in ['fee_types','fee_rates']:q.execute(f"GRANT SELECT ON {source}.{table} TO %s@'127.0.0.1'",(user,))
            if role=='accounts':
                q.execute(f"GRANT SELECT(id,username,password_hash,ho_ten,role,trang_thai,so_lan_sai,locked_until),UPDATE(trang_thai,so_lan_sai,locked_until) ON {source}.users TO %s@'127.0.0.1'",(user,))
            q.execute("SHOW GRANTS FOR %s@'127.0.0.1'",(user,));result['grants'][role]=[r[0] for r in q.fetchall()]
    root.close();return result

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--host',default='127.0.0.1');p.add_argument('--port',type=int,required=True);p.add_argument('--source',required=True);p.add_argument('--managed',required=True);p.add_argument('--prefix',required=True);p.add_argument('--test-fixture',action='store_true');p.add_argument('--secrets',type=Path,required=True)
    a=p.parse_args()
    repo=Path(__file__).resolve().parents[2]
    if a.secrets.resolve().is_relative_to(repo) or a.secrets.exists():raise ValueError('New secrets path outside repository required')
    r=provision(a.host,a.port,a.source,a.managed,a.prefix,a.test_fixture)
    # Refuse overwriting another environment. Caller must choose an ACL-protected admin directory.
    with os.fdopen(os.open(a.secrets,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600),'w',encoding='utf-8') as f:json.dump(r,f,indent=2)
    print(json.dumps({'mysql':r['mysql'],'managed':a.managed,'identities':list(r['identities']),'status':'PROVISIONED; inspect private secrets file'}))
