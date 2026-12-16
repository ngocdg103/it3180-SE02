"""TEST-only backend core. Run in a separate service identity; never import into desktop.
No production routes, login adapter or CSV catalog integration is installed.
"""
import hashlib
import os
import uuid
import pymysql

MIB = 1024 * 1024

def connection():
    return pymysql.connect(host='127.0.0.1', port=int(os.environ['ME_PORT']),
        user=os.environ['ME_USER'], password=os.environ['ME_PASSWORD'],
        database=os.environ['ME_SCHEMA'], autocommit=False,
        connect_timeout=5, read_timeout=10, write_timeout=10)

class Denied(Exception):
    pass

def auth(q, token):
    q.execute('SELECT actor,login_id,role FROM sessions WHERE token_hash=%s AND active=1 AND expires>UTC_TIMESTAMP(6) FOR SHARE',
              (hashlib.sha256(token.encode()).hexdigest(),))
    row = q.fetchone()
    if not row or row[2] not in ('ADMIN', 'ACCOUNTANT'):
        raise Denied('SESSION')
    return row[:2]

def reserve(token, request, fingerprint, size, rows):
    uuid.UUID(request)
    if not 0 < rows <= 1000 or not 0 < size <= 4*MIB:
        raise Denied('LIMIT')
    with connection() as c:
        with c.cursor() as q:
            actor, login = auth(q, token)
            # One short global lock establishes ordering for all admissions/cleanup.
            q.execute('SELECT id FROM capacity WHERE id=1 FOR UPDATE')
            q.execute('SELECT actor,login_id,fingerprint,state,size,row_count FROM ledger WHERE id=%s', (request,))
            old = q.fetchone()
            if old:
                if old[:3] != (actor, login, fingerprint) or old[4:] != (size,rows):
                    raise Denied('CONFLICT')
                return old[3]
            q.execute("SELECT COUNT(*),COALESCE(SUM(size),0) FROM ledger WHERE state IN ('RESERVED','COMMITTED')")
            _, total = q.fetchone()
            q.execute("SELECT COUNT(*) FROM ledger WHERE state='RESERVED'")
            slots = q.fetchone()[0]
            q.execute("SELECT COALESCE(SUM(size),0),COALESCE(SUM(state='RESERVED'),0) FROM ledger WHERE actor=%s AND state IN ('RESERVED','COMMITTED')", (actor,))
            used, busy = q.fetchone()
            if busy or slots >= 8:
                raise Denied('BUSY')
            if used+size > 16*MIB or total+size > 256*MIB:
                raise Denied('QUOTA')
            q.execute("INSERT INTO ledger(id,actor,login_id,fingerprint,size,row_count,state) VALUES(%s,%s,%s,%s,%s,%s,'RESERVED')",
                      (request,actor,login,fingerprint,size,rows))
        c.commit()
    return 'RESERVED'

def commit(token, request, payload, fail=False):
    with connection() as c:
        with c.cursor() as q:
            actor, login = auth(q, token)
            q.execute('SELECT actor,login_id,fingerprint,size,state FROM ledger WHERE id=%s FOR UPDATE', (request,))
            row = q.fetchone()
            digest = hashlib.sha256(payload).hexdigest()
            if not row or row[:2] != (actor,login) or row[2] != digest or row[3] != len(payload):
                raise Denied('CONFLICT')
            if row[4] == 'COMMITTED':
                return
            if row[4] != 'RESERVED':
                raise Denied('STATE')
            q.execute('INSERT INTO artifacts VALUES(%s,%s,UTC_TIMESTAMP(6)+INTERVAL 24 HOUR)', (request,payload))
            q.execute("INSERT INTO audit(request_id,event,digest) VALUES(%s,'SUCCESS',%s)", (request,digest))
            if fail:
                raise Denied('INJECTED_ROLLBACK')
            q.execute("UPDATE ledger SET state='COMMITTED' WHERE id=%s", (request,))
        c.commit()

def download(token, request):
    # Buffered, bounded 4MiB prototype; no claim of production streaming.
    with connection() as c:
        with c.cursor() as q:
            actor, login = auth(q, token)
            q.execute("SELECT l.fingerprint FROM ledger l JOIN artifacts a ON a.id=l.id JOIN audit s ON s.request_id=l.id AND s.event='SUCCESS' AND s.digest=l.fingerprint WHERE l.id=%s AND l.actor=%s AND l.login_id=%s AND l.state='COMMITTED' AND a.expires>UTC_TIMESTAMP(6) FOR SHARE", (request,actor,login))
            row = q.fetchone()
            if not row:
                raise Denied('UNAVAILABLE')
            q.execute("INSERT INTO audit(request_id,event,digest) VALUES(%s,'DOWNLOAD_STARTED',%s)", (request,row[0]))
            q.execute('SELECT payload FROM artifacts WHERE id=%s', (request,))
            data = q.fetchone()[0]
            if hashlib.sha256(data).hexdigest() != row[0]:
                raise Denied('DIGEST')
        c.commit()
    return data

def cleanup():
    with connection() as c:
        with c.cursor() as q:
            q.execute('SELECT id FROM capacity WHERE id=1 FOR UPDATE')
            q.execute("SELECT a.id FROM artifacts a JOIN ledger l ON l.id=a.id WHERE a.expires<=UTC_TIMESTAMP(6) AND l.state='COMMITTED' FOR UPDATE")
            for (request,) in q.fetchall():
                q.execute('DELETE FROM artifacts WHERE id=%s', (request,))
                q.execute("UPDATE ledger SET state='EXPIRED' WHERE id=%s", (request,))
        c.commit()

if __name__ == '__main__':
    # Child-process proof: its environment holds backend credentials; caller sends
    # only token/request. This is a local TEST IPC adapter, not a network server.
    import base64
    import json
    import sys
    request = json.loads(sys.stdin.readline())
    try:
        data = download(request['token'], request['id'])
        print(json.dumps({'bytes': base64.b64encode(data).decode()}))
    except Denied as e:
        print(json.dumps({'denied': str(e)}))
