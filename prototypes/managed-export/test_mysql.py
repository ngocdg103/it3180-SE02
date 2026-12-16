"""Creates a fresh, uniquely named TEST schema/accounts. Never uses application DB.
ME_TEST_ROOT_PASSWORD optional; root must be loopback-only TEST administrator.
"""
import base64
import concurrent.futures
import hashlib
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import threading
import time
import tracemalloc
import uuid
import pymysql
import gateway as g

PORT = int(os.environ.get('ME_PORT', '33421'))
suffix = secrets.token_hex(5)
schema = 'me_' + suffix + '_test'
backend, desktop = 'be_'+suffix, 'ui_'+suffix
pw, ui_pw = secrets.token_hex(24), secrets.token_hex(24)
root = pymysql.connect(host='127.0.0.1',port=PORT,user='root',
    password=os.environ.get('ME_TEST_ROOT_PASSWORD',''),autocommit=True)
os.environ.update(ME_PORT=str(PORT),ME_SCHEMA=schema,ME_USER=backend,ME_PASSWORD=pw)
results = []

def sql(query,args=None):
    with g.connection() as c:
        with c.cursor() as q:
            q.execute(query,args)
            rows = q.fetchall()
        c.commit()
    return rows

def session(actor=1,role='ADMIN'):
    token = secrets.token_urlsafe(32)
    sql('INSERT INTO sessions VALUES(%s,%s,%s,%s,1,UTC_TIMESTAMP(6)+INTERVAL 1 HOUR)',
        (hashlib.sha256(token.encode()).hexdigest(),actor,str(uuid.uuid4()),role))
    return token

def request(token,data=b'x',rows=1000):
    rid = str(uuid.uuid4())
    g.reserve(token,rid,hashlib.sha256(data).hexdigest(),len(data),rows)
    return rid

def denied(fn,reason=None):
    try:
        fn()
    except g.Denied as e:
        if reason: assert str(e)==reason, (str(e),reason)
    else:
        raise AssertionError('expected denial')

def case(name,fn):
    start=time.perf_counter()
    fn()
    results.append(dict(name=name,status='PASS',seconds=round(time.perf_counter()-start,4)))
    print(name+' PASS',flush=True)

def race(tokens,size=1):
    barrier=threading.Barrier(len(tokens))
    def work(token):
        barrier.wait()
        try:
            return request(token,b'x'*size)
        except g.Denied as e:
            return str(e)
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(tokens)) as pool:
        return list(pool.map(work,tokens))

try:
    with root.cursor() as q:
        q.execute('SELECT VERSION(),@@max_allowed_packet,@@innodb_buffer_pool_size,@@innodb_redo_log_capacity,@@net_read_timeout,@@net_write_timeout')
        settings=q.fetchone()
        assert settings[0].startswith('8.'), settings[0]
        q.execute('CREATE DATABASE '+schema)
        q.execute("CREATE USER %s@'127.0.0.1' IDENTIFIED BY %s",(backend,pw))
        q.execute("CREATE USER %s@'127.0.0.1' IDENTIFIED BY %s",(desktop,ui_pw))
        q.execute('USE '+schema)
        for statement in Path(__file__).with_name('schema.sql').read_text().split(';'):
            if statement.strip(): q.execute(statement)
        # Runtime account cannot change grants/schema or rewrite/remove audit.
        for table,rights in [('capacity','SELECT,UPDATE'),('sessions','SELECT,INSERT,UPDATE'),
                             ('ledger','SELECT,INSERT,UPDATE'),('artifacts','SELECT,INSERT,UPDATE,DELETE'),('audit','SELECT,INSERT')]:
            q.execute(f"GRANT {rights} ON {schema}.{table} TO %s@'127.0.0.1'",(backend,))
        q.execute('CREATE TABLE desktop_probe(id INT PRIMARY KEY)')
        q.execute(f"GRANT SELECT ON {schema}.desktop_probe TO %s@'127.0.0.1'",(desktop,))

    def direct():
        with pymysql.connect(host='127.0.0.1',port=PORT,user=desktop,password=ui_pw,database=schema) as c:
            with c.cursor() as q:
                for table in ('artifacts','audit','ledger','sessions'):
                    try: q.execute('SELECT * FROM '+table)
                    except pymysql.err.OperationalError as e: assert e.args[0]==1142
                    else: raise AssertionError('bypass '+table)
    case('desktop_raw_sql_payload_audit_ledger_session_denied',direct)
    token=session()
    rid=request(token)
    def rollback():
        denied(lambda:g.commit(token,rid,b'x',fail=True),'INJECTED_ROLLBACK')
        assert sql('SELECT COUNT(*) FROM artifacts')[0][0]==0
        assert sql('SELECT COUNT(*) FROM audit')[0][0]==0
        denied(lambda:g.download(token,rid))
    case('rollback_has_no_payload_or_success',rollback)
    g.commit(token,rid,b'x')
    def child():
        p=subprocess.run([sys.executable,str(Path(__file__).with_name('gateway.py'))],
            input=json.dumps(dict(token=token,id=rid))+'\n',text=True,capture_output=True,check=True)
        assert base64.b64decode(json.loads(p.stdout)['bytes'])==b'x'
    case('separate_backend_process_download',child)
    def broad_grant_bypass():
        # Counterexample to an in-process gateway when desktop can SELECT schema.*.
        with root.cursor() as q:
            q.execute(f"GRANT SELECT ON {schema}.* TO %s@'127.0.0.1'",(desktop,))
        try:
            with pymysql.connect(host='127.0.0.1',port=PORT,user=desktop,password=ui_pw,database=schema) as c:
                with c.cursor() as q:
                    q.execute('SELECT payload FROM artifacts WHERE id=%s',(rid,))
                    assert q.fetchone()[0]==b'x'
                    q.execute("SELECT COUNT(*) FROM audit WHERE event='SUCCESS'")
                    assert q.fetchone()[0]==1
        finally:
            with root.cursor() as q:
                q.execute(f"REVOKE SELECT ON {schema}.* FROM %s@'127.0.0.1'",(desktop,))
    case('broad_desktop_grant_bypasses_gateway_counterexample',broad_grant_bypass)
    def retry():
        # A restarted process sees committed truth after a deliberately lost receipt.
        assert g.reserve(token,rid,hashlib.sha256(b'x').hexdigest(),1,1000)=='COMMITTED'
        g.commit(token,rid,b'x')
        assert sql("SELECT COUNT(*) FROM audit WHERE event='SUCCESS' AND request_id=%s",(rid,))[0][0]==1
        denied(lambda:g.reserve(token,rid,'0'*64,1,1000),'CONFLICT')
    case('lost_receipt_retry_uuid_fingerprint_no_duplicate',retry)
    def auth():
        for t in ('forged',session(2),session(3,'RESIDENT')):
            denied(lambda:g.download(t,rid))
        denied(lambda:g.download(session(1),rid))
        sql('UPDATE sessions SET active=0 WHERE token_hash=%s',(hashlib.sha256(token.encode()).hexdigest(),))
        denied(lambda:g.download(token,rid),'SESSION')
    case('forged_foreign_role_logout_relogin_stale',auth)
    def bounds():
        t=session(4)
        for size,rows in [(1,1001),(4*g.MIB+1,1000)]:
            denied(lambda:g.reserve(t,str(uuid.uuid4()),'0'*64,size,rows),'LIMIT')
        data=b'\0'* (4*g.MIB)
        r=request(t,data)
        g.commit(t,r,data)
        assert g.download(t,r)==data
    case('rows_1000_1001_bytes_4194304_4194305',bounds)
    def timeout():
        with root.cursor() as q: q.execute('SET GLOBAL innodb_lock_wait_timeout=1')
        try:
            with g.connection() as lock:
                with lock.cursor() as q:
                    q.execute('SELECT id FROM capacity WHERE id=1 FOR UPDATE')
                    try: request(session(7))
                    except pymysql.err.OperationalError as e: assert e.args[0]==1205
                    else: raise AssertionError('lock timeout expected')
                lock.rollback()
        finally:
            with root.cursor() as q: q.execute('SET GLOBAL innodb_lock_wait_timeout=50')
    case('real_admission_lock_timeout_no_reservation',timeout)
    def eight_payloads():
        tokens=[session(i) for i in range(50,58)]
        data=b'\0'*(4*g.MIB)
        ids=[request(t,data) for t in tokens]
        barrier=threading.Barrier(8)
        def work(pair):
            t,r=pair
            barrier.wait()
            g.commit(t,r,data)
        tracemalloc.start()
        with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
            list(pool.map(work,zip(tokens,ids)))
        peaks['eight_commit_python_traced_bytes']=tracemalloc.get_traced_memory()[1]
        tracemalloc.stop()
        assert sql('SELECT COUNT(*) FROM artifacts WHERE id IN ('+','.join(['%s']*8)+')',ids)[0][0]==8
        # TEST cleanup makes room for exact global-capacity scenario below.
        sql('UPDATE artifacts SET expires=UTC_TIMESTAMP(6) WHERE id IN ('+','.join(['%s']*8)+')',ids)
        g.cleanup()
    peaks={}
    case('eight_concurrent_real_4MiB_commits_memory_sample',eight_payloads)
    def actor_race():
        out=race([session(5)]*12)
        assert out.count('BUSY')==11,out
    case('12_simultaneous_same_actor_exactly_1_admitted',actor_race)
    def global_race():
        # Existing RESERVED from actor race occupies one slot.
        out=race([session(i) for i in range(10,26)])
        assert out.count('BUSY')==9,out
        assert sql("SELECT COUNT(*) FROM ledger WHERE state='RESERVED'")[0][0]==8
    case('global_16_simultaneous_plus_1_existing_exactly_8_total',global_race)
    # TEST operator resolves known noncommitted reservations; not automatic TTL release.
    sql("UPDATE ledger SET state='FAILED' WHERE state='RESERVED'")
    def quota():
        data=b'x'*(4*g.MIB)
        t=session(30)
        for _ in range(4): g.commit(t,request(t,data),data)
        denied(lambda:request(t),'QUOTA')
        # Account for the 4MiB + 1 byte already committed above.
        for actor in range(31,45):
            t=session(actor)
            for _ in range(4): g.commit(t,request(t,data),data)
        t=session(45)
        for _ in range(2): g.commit(t,request(t,data),data)
        data=b'x'*(4*g.MIB-1)
        g.commit(t,request(t,data),data)
        assert sql("SELECT SUM(size) FROM ledger WHERE state='COMMITTED'")[0][0]==256*g.MIB
        denied(lambda:request(session(46)),'QUOTA')
    tracemalloc.start()
    case('user_16MiB_global_256MiB_exact_and_plus_one',quota)
    peak=tracemalloc.get_traced_memory()[1]
    tracemalloc.stop()
    def expiry():
        sql('UPDATE artifacts SET expires=UTC_TIMESTAMP(6) WHERE id=%s',(rid,))
        t=session(1)
        # Original login is revoked, expiry is separately asserted by SQL predicate.
        assert sql('SELECT COUNT(*) FROM artifacts WHERE id=%s AND expires>UTC_TIMESTAMP(6)',(rid,))[0][0]==0
        before=sql('SELECT COUNT(*) FROM audit')[0][0]
        g.cleanup();g.cleanup()
        assert sql('SELECT COUNT(*) FROM artifacts WHERE id=%s',(rid,))[0][0]==0
        assert sql('SELECT state FROM ledger WHERE id=%s',(rid,))[0][0]=='EXPIRED'
        assert sql('SELECT COUNT(*) FROM audit')[0][0]==before
    case('expiry_cleanup_idempotent_preserves_audit_ledger',expiry)
    report=dict(mysql=settings,schema=schema,tests=results,python_traced_peak_bytes=peak,concurrent_memory=peaks,
        limitations=['TEST IPC only; same developer OS account is not a deployment trust boundary',
        'No network streaming/revocation between chunks; no production auth adapter',
        'Lost receipt simulated after commit; not network-level ambiguous commit fault',
        'No 15-minute production scheduler, delete/revoke workflow or catalog/UI regression'])
    Path(__file__).with_name('results.json').write_text(json.dumps(report,indent=2)+'\n')
finally:
    # Retain isolated schema for inspection; lock TEST accounts after the run.
    with root.cursor() as q:
        for user in (backend,desktop):
            q.execute("ALTER USER %s@'127.0.0.1' ACCOUNT LOCK",(user,))
    root.close()
