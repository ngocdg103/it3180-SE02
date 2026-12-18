"""Guarded TEST-only retirement rehearsal. Never accepts production hosts/catalogs or guessed principals.
Inventory exact user@host plus inherited roles first. Cutover disables every listed identity, rotates
secrets, strips grants/roles, and kills established pools. Rollback never unlocks old credentials.
"""
import argparse
import json
import re
import secrets
from pathlib import Path
import pymysql


def validate(manifest):
    if manifest.get('test_only') is not True or manifest['host'] != '127.0.0.1':
        raise ValueError('TEST loopback manifest required; production retirement is not supported')
    if not all(re.fullmatch(r'[a-z][a-z0-9_]*_test', manifest[k]) for k in ('source','managed')):
        raise ValueError('Explicit TEST catalogs required')
    if not manifest['legacy'] or len({(p['user'],p['host']) for p in manifest['legacy']}) != len(manifest['legacy']):
        raise ValueError('Exact distinct legacy principal inventory required')
    for principal in manifest['legacy']:
        if not re.fullmatch(r'bt_[a-z0-9_]{1,24}',principal['user']) or principal['host'] not in ['127.0.0.1','localhost','%']:
            raise ValueError('Only explicitly rehearsed bt_ TEST principals are accepted')


def inventory(admin, manifest):
    validate(manifest)
    result=[]
    with admin.cursor() as q:
        q.execute('SELECT @@mandatory_roles')
        if q.fetchone()[0]: raise ValueError('Mandatory roles require separate reviewed retirement plan')
        q.execute('SELECT CURRENT_USER()'); current=q.fetchone()[0]
        for username in {p['user'] for p in manifest['legacy']}:
            q.execute('SELECT host FROM mysql.user WHERE user=%s',(username,))
            if {r[0] for r in q.fetchall()} != {p['host'] for p in manifest['legacy'] if p['user']==username}:
                raise ValueError('All exact user@host variants must be included in the reviewed inventory')
        for p in manifest['legacy']:
            if current == p['user']+'@'+p['host']: raise ValueError('Cannot retire operator identity')
            q.execute('SELECT account_locked FROM mysql.user WHERE user=%s AND host=%s',(p['user'],p['host']))
            found=q.fetchone()
            if not found: raise ValueError('Inventoried principal does not exist')
            q.execute('SHOW GRANTS FOR %s@%s',(p['user'],p['host']));grants=[x[0] for x in q.fetchall()]
            q.execute('SELECT FROM_USER,FROM_HOST FROM mysql.role_edges WHERE TO_USER=%s AND TO_HOST=%s',(p['user'],p['host']))
            roles=list(q.fetchall())
            q.execute('SELECT ID FROM information_schema.processlist WHERE USER=%s',(p['user'],));pools=[x[0] for x in q.fetchall()]
            result.append(dict(user=p['user'],host=p['host'],locked=found[0],grants=grants,roles=roles,pools=pools))
    return result


class CutoverInterrupted(RuntimeError):
    pass


def cutover(admin, manifest, fail_after=None):
    before=inventory(admin,manifest)
    # Nontransactional DCL: every step fails closed; rerun inventory/cutover after partial failure.
    with admin.cursor() as q:
        # Close every alternate-host admission before rotating or stripping any one identity.
        # ACCOUNT LOCK alone does not terminate existing sessions.
        for p in before:
            q.execute('ALTER USER %s@%s ACCOUNT LOCK',(p['user'],p['host']))
        for username in {p['user'] for p in before}:
            q.execute('SELECT ID FROM information_schema.processlist WHERE USER=%s',(username,))
            for (connection_id,) in q.fetchall():
                try:q.execute('KILL CONNECTION '+str(int(connection_id)))
                except pymysql.Error as e:
                    if e.args[0]!=1094:raise
        for step,p in enumerate(before,1):
            identity=(p['user'],p['host'])
            q.execute('ALTER USER %s@%s ACCOUNT LOCK',identity)
            q.execute('ALTER USER %s@%s IDENTIFIED BY %s',(*identity,secrets.token_urlsafe(40)))
            for role,host in p['roles']:q.execute('REVOKE %s@%s FROM %s@%s',(role,host,*identity))
            q.execute('REVOKE ALL PRIVILEGES, GRANT OPTION FROM %s@%s',identity)
            q.execute('SELECT ID FROM information_schema.processlist WHERE USER=%s',(p['user'],))
            for (connection_id,) in q.fetchall():
                try:q.execute('KILL CONNECTION '+str(int(connection_id)))
                except pymysql.Error as e:
                    if e.args[0]!=1094:raise
            if fail_after==step:raise CutoverInterrupted('TEST cutover interrupted after principal '+str(step)+'; admission must remain closed')
    after=inventory(admin,manifest)
    if any(p['locked']!='Y' or p['roles'] or p['pools'] or any(not g.startswith('GRANT USAGE ON *.*') for g in p['grants']) for p in after):raise RuntimeError('Retirement postcondition failed')
    return dict(before=before,after=after)


def safe_rollback(admin, manifest):
    validate(manifest)
    # Maintenance/deny admission is safe until a compatible trusted client/backend is deployed.
    # Preserve hashes, versions, audit, ledgers; durable fences may only become more restrictive.
    retired=cutover(admin,manifest)
    with admin.cursor() as q:q.execute('UPDATE `'+manifest['source']+'`.core_sessions SET active=0 WHERE active=1')
    return dict(retirement=retired,admission='MAINTENANCE; deploy compatible trusted build before re-forward')


if __name__=='__main__':
    import os
    p=argparse.ArgumentParser();p.add_argument('phase',choices=['inventory','cutover','rollback','re-forward'])
    p.add_argument('--manifest',type=Path,required=True);p.add_argument('--ca',type=Path,required=True);p.add_argument('--evidence',type=Path,required=True)
    a=p.parse_args();m=json.loads(a.manifest.read_text());validate(m)
    if a.evidence.exists():raise ValueError('Immutable new evidence path required')
    with pymysql.connect(host=m['host'],port=m['port'],user=os.environ['ME_ADMIN_USER'],password=os.environ['ME_ADMIN_PASSWORD'],autocommit=True,ssl={'ca':str(a.ca),'check_hostname':True}) as c:
        result=inventory(c,m) if a.phase=='inventory' else safe_rollback(c,m) if a.phase=='rollback' else cutover(c,m)
    a.evidence.write_text(json.dumps(dict(phase=a.phase,result=result),indent=2)+'\n')
    print(a.phase+': TEST evidence written; no production operation')
