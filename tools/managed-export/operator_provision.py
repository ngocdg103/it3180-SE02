"""Offline operator provisioning. New principals only; never bundled with desktop or given DDL.
Backup source/target must be pre-staged TEST schemas. Existing markers/approved registry remain mandatory.
"""
import argparse,json,os,re,secrets
from pathlib import Path
import pymysql
import provision


def provision_operator(host,port,source,target,residence,prefix,ca,secrets_path=None):
    for name in [source,target,residence,prefix]:
        if not re.fullmatch('[a-z][a-z0-9_]{1,48}',name):raise ValueError('Explicit safe identifiers required')
    if len(prefix)>20 or len({source,target,residence})!=3:raise ValueError('Backup source/target must be isolated from residence/core source; short new prefix required')
    if any(not n.endswith('_test') or 'prod' in n or 'demo' in n for n in [source,target]):raise ValueError('Backup is TEST only')
    if not ca:raise ValueError('Verified MySQL CA required')
    repo=Path(__file__).resolve().parents[2];m=json.loads((repo/'database/managed-export/operator-grants.json').read_text())
    result=dict(host=host,port=port,source=source,target=target,residence=residence,identities={},grants={})
    with pymysql.connect(host=host,port=port,user=os.environ.get('ME_ADMIN_USER','root'),password=os.environ.get('ME_ADMIN_PASSWORD',''),autocommit=True,ssl={'ca':str(ca),'check_hostname':True}) as c:
        with c.cursor() as q:
            q.execute('SELECT @@mandatory_roles')
            if q.fetchone()[0]:raise ValueError('Mandatory roles refused')
            provision.desktop_manifest(q,residence,repo)
            q.execute("SELECT TRIGGER_NAME FROM information_schema.triggers WHERE trigger_schema=%s AND EVENT_MANIPULATION='INSERT' AND EVENT_OBJECT_TABLE IN ('residents','residence_changes','residence_registration_requests','audit_logs')",(residence,))
            if q.fetchall():raise ValueError('Unreviewed residence INSERT trigger refused')
            for db in [source,target]:
                for table in m['backup_tables']+['bluemoon_environment']:
                    q.execute('SELECT table_type FROM information_schema.tables WHERE table_schema=%s AND table_name=%s',(db,table))
                    if q.fetchone()!=('BASE TABLE',):raise ValueError('Pre-stage base tables and marker; views refused')
                q.execute("SELECT TRIGGER_NAME FROM information_schema.triggers WHERE trigger_schema=%s AND EVENT_MANIPULATION='INSERT'",(db,))
                if q.fetchall():raise ValueError('Unreviewed backup INSERT trigger refused')
            created=[]
            try:
                for role in ['backup','residence']:
                    user=prefix+'_'+role;password=secrets.token_urlsafe(32)
                    q.execute('SELECT COUNT(*) FROM mysql.user WHERE user=%s',(user,))
                    if q.fetchone()[0]:raise ValueError('New globally unique operator principal required')
                    q.execute("CREATE USER %s@'127.0.0.1' IDENTIFIED BY %s REQUIRE SSL ACCOUNT LOCK",(user,password))
                    created.append(user)
                    if role=='backup':
                        for db in [source,target]:
                            for table in m['backup_tables']:
                                rights='SELECT,INSERT' if db==target or table=='audit_logs' else 'SELECT'
                                q.execute('GRANT '+rights+' ON '+db+'.'+table+" TO %s@'127.0.0.1'",(user,))
                            q.execute('GRANT SELECT ON '+db+".bluemoon_environment TO %s@'127.0.0.1'",(user,))
                    else:
                        for table,rights in m['residence_tables'].items():
                            q.execute('SELECT table_type FROM information_schema.tables WHERE table_schema=%s AND table_name=%s',(residence,table))
                            if q.fetchone()!=('BASE TABLE',):raise ValueError('Residence base tables required')
                            for privilege,columns in rights.items():
                                grant=privilege if columns is True else privilege+'('+','.join(columns)+')'
                                q.execute('GRANT '+grant+' ON '+residence+'.'+table+" TO %s@'127.0.0.1'",(user,))
                        q.execute('GRANT EXECUTE ON PROCEDURE '+residence+".append_desktop_audit TO %s@'127.0.0.1'",(user,))
                    q.execute("SHOW GRANTS FOR %s@'127.0.0.1'",(user,));result['grants'][role]=[r[0] for r in q.fetchall()]
                    result['identities'][role]=dict(user=user,password=password,schema=source if role=='backup' else residence)
                if secrets_path is not None:
                    with os.fdopen(os.open(secrets_path,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600),'w') as output:
                        json.dump(result,output,indent=2);output.flush();os.fsync(output.fileno())
                # DCL cannot roll back. Publish usable identities only after ALL grants succeed.
                for user in created:q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT UNLOCK",(user,))
            except BaseException:
                # Never touch a pre-existing colliding identity; lock only this invocation's users.
                for user in created:
                    q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT LOCK",(user,))
                raise
    return result


if __name__=='__main__':
    p=argparse.ArgumentParser()
    for name in ['host','source','target','residence','prefix']:p.add_argument('--'+name,required=True)
    p.add_argument('--port',type=int,required=True);p.add_argument('--ca',type=Path,required=True);p.add_argument('--secrets',type=Path,required=True)
    a=p.parse_args();repo=Path(__file__).resolve().parents[2]
    common=Path(os.path.abspath(repo/ __import__('subprocess').check_output(['git','rev-parse','--git-common-dir'],cwd=repo,text=True).strip())).parent
    if a.secrets.resolve().is_relative_to(common) or a.secrets.exists():raise ValueError('New private secrets file outside shared workspace required')
    provision_operator(a.host,a.port,a.source,a.target,a.residence,a.prefix,a.ca,a.secrets)
    print('OPERATOR_PROVISIONED; keep secrets on protected host; desktop unchanged')
