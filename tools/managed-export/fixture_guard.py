"""Fresh privileged TEST fixture attestation; never imported by the desktop application.

The trusted test runner owns the signing key and nonce (environment), outside the
artifact. Verification always rereads the server as operator AND as desktop. Run
on an exclusive disposable server; the operator must not migrate during a run.
"""
import base64
import hashlib
import hmac
import importlib.util
import json
import os
from pathlib import Path
import secrets
import sys
import time

import pymysql

SPEC = importlib.util.spec_from_file_location('fixture_provision', Path(__file__).with_name('provision.py'))
PROVISION = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(PROVISION)
REPO = Path(__file__).resolve().parents[2]


def canonical(value):
    return json.dumps(value, sort_keys=True, separators=(',', ':'), ensure_ascii=True).encode('ascii')


def seal(snapshot, key, nonce, now=None):
    if len(key) < 32 or not nonce or len(nonce) < 32:
        raise ValueError('Runner-owned key and fresh nonce required')
    payload = dict(snapshot, nonce=nonce, issued_at=int(time.time() if now is None else now))
    return dict(payload=payload, mac=hmac.new(key, canonical(payload), hashlib.sha256).hexdigest())


def verify(attestation, snapshot, key, nonce, now=None):
    if len(key) < 32 or not nonce or len(nonce) < 32 or not isinstance(attestation, dict):
        raise ValueError('Missing trusted fixture attestation')
    payload = attestation.get('payload')
    if not isinstance(payload, dict) or not hmac.compare_digest(
            hmac.new(key, canonical(payload), hashlib.sha256).hexdigest(), str(attestation.get('mac', ''))):
        raise ValueError('Untrusted or tampered fixture attestation')
    age = (time.time() if now is None else now) - payload.get('issued_at', 0)
    if not 0 <= age <= 300 or payload.get('nonce') != nonce:
        raise ValueError('Stale or wrong-run fixture attestation')
    expected = dict(snapshot, nonce=nonce, issued_at=payload['issued_at'])
    if payload != expected:
        raise ValueError('Fixture identity, grants, or protective bodies changed')
    return True


def snapshot(config):
    schema = config['source']
    if not schema.startswith('us022_dev2_') or not schema.endswith('_test'):
        raise ValueError('Explicit isolated US022 TEST schema required')
    ssl = {'ca': config['ca'], 'check_hostname': True}
    common = dict(host=config['host'], port=config['port'], database=schema,
                  ssl=ssl, connect_timeout=5, read_timeout=5, write_timeout=5, autocommit=True)
    with pymysql.connect(**common, user=os.environ.get('ME_ADMIN_USER', 'root'),
                         password=os.environ.get('ME_ADMIN_PASSWORD', '')) as admin:
        with admin.cursor() as q:
            # Official allowlist validates routine security/body and every required trigger.
            PROVISION.desktop_manifest(q, schema, REPO)
            q.execute('SELECT @@server_uuid, VERSION(), DATABASE()')
            server_uuid, version, actual_schema = q.fetchone()
            if version not in ('8.0.46', '8.4.0'):
                raise ValueError('Unsupported disposable engine')
            expected = {}
            for filename in ['us003_resident_version.sql', 'us019_audit_log.sql', 'us022_vehicles.sql', 'us023_utilities.sql']:
                expected.update(PROVISION.extract_triggers((REPO/'database/migrations'/filename).read_text(encoding='utf-8')))
            q.execute('SELECT TRIGGER_NAME,ACTION_STATEMENT FROM information_schema.triggers WHERE trigger_schema=%s', (schema,))
            actual = {name: ' '.join(body.split()).lower() for name, body in q.fetchall() if name in expected}
            if actual != expected:
                raise ValueError('Missing or altered required protective body')
            desktop = config['identities']['desktop']
            for sql in ['SELECT COUNT(*) FROM mysql.role_edges WHERE TO_USER=%s',
                        'SELECT COUNT(*) FROM mysql.default_roles WHERE USER=%s',
                        'SELECT COUNT(*) FROM mysql.proxies_priv WHERE User=%s']:
                q.execute(sql, (desktop['user'],))
                if q.fetchone()[0]:
                    raise ValueError('Unreviewed desktop role or proxy')
    with pymysql.connect(**common, user=desktop['user'], password=desktop['password']) as runtime:
        with runtime.cursor() as q:
            q.execute('SELECT @@server_uuid, VERSION(), DATABASE(), CURRENT_USER()')
            sid, ver, db, principal = q.fetchone()
            if (sid, ver, db, principal) != (server_uuid, version, actual_schema, desktop['user']+'@127.0.0.1'):
                raise ValueError('Restricted live identity mismatch')
            q.execute('SHOW GRANTS')
            grants = sorted(row[0] for row in q.fetchall())
            if grants != sorted(config['grants']['desktop']):
                raise ValueError('Desktop grant inventory changed')
    return dict(server_uuid=server_uuid, mysql_version=version, schema=actual_schema,
                desktop_user=principal, grants=grants, triggers=actual,
                manifest_sha256=hashlib.sha256((REPO/'database/managed-export/desktop-grants.json').read_bytes()).hexdigest())


def verify_environment(runtime_identity):
    config = json.loads(Path(os.environ['BLUEMOON_FIXTURE_CONFIG']).read_text(encoding='utf-8'))
    artifact = json.loads(Path(os.environ['BLUEMOON_FIXTURE_ATTESTATION']).read_text(encoding='utf-8'))
    key = base64.b64decode(os.environ['BLUEMOON_FIXTURE_KEY'], validate=True)
    live = snapshot(config)
    if runtime_identity != [live[k] for k in ('server_uuid', 'mysql_version', 'schema', 'desktop_user')]:
        raise ValueError('JDBC runtime connection differs from attested restricted identity')
    return verify(artifact, live, key, os.environ['BLUEMOON_FIXTURE_NONCE'])


if __name__ == '__main__':
    verify_environment(sys.argv[1:])
    print('Fresh trusted TEST fixture verified against operator and restricted live identities')
