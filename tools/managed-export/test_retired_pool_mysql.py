"""TEST-only retirement regression: checked-out transactions and server-prepared statements.

Unlike run_auth_tests.py's single autocommit connection, three physical pool slots retain
prepared access to users/core_sessions/managed store, including an uncommitted write.
Usage: python test_retired_pool_mysql.py --port PORT --ca CA --version 8.4.13 --output NEW.json
"""
import argparse
import importlib.util
import json
import os
from pathlib import Path
import re
import secrets
import time
import pymysql

SUPPORTED_VERSION_RE = re.compile(r'^8\.(0|4)\.(0|[1-9][0-9]*)$')


def parse_supported_version(value):
    if not SUPPORTED_VERSION_RE.fullmatch(value):
        raise argparse.ArgumentTypeError(
            f'Unsupported MySQL version {value!r}; expected supported 8.0.x or 8.4.x patch version'
        )
    return value


def run(port, ca, version, retirement_path):
    if not SUPPORTED_VERSION_RE.fullmatch(version):
        raise ValueError(f'Unsupported MySQL version {version!r}; expected supported 8.0.x or 8.4.x patch version')
    spec = importlib.util.spec_from_file_location('retirement_under_test', retirement_path)
    retirement = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(retirement)
    tag = secrets.token_hex(4)
    source, managed = 'pool_src_' + tag + '_test', 'pool_store_' + tag + '_test'
    username, password = 'bt_pool_' + tag, secrets.token_urlsafe(32)
    args = dict(host='127.0.0.1', port=port, ssl={'ca': str(ca), 'check_hostname': False},
                autocommit=True, connect_timeout=5, read_timeout=10, write_timeout=10)
    manifest = dict(test_only=True, host='127.0.0.1', port=port, source=source,
                    managed=managed, legacy=[dict(user=username, host='127.0.0.1')])
    pool = []
    with pymysql.connect(**args, user=os.environ.get('ME_ADMIN_USER', 'root'),
                         password=os.environ.get('ME_ADMIN_PASSWORD', '')) as admin:
        try:
            with admin.cursor() as q:
                q.execute('SELECT VERSION()')
                actual_version = q.fetchone()[0]
                assert SUPPORTED_VERSION_RE.fullmatch(actual_version), ('unsupported_server_version', actual_version)
                assert actual_version == version, (actual_version, version)
                for schema in [source, managed]:
                    q.execute('CREATE DATABASE ' + schema)
                q.execute('CREATE TABLE ' + source + '.users(id INT PRIMARY KEY, marker INT) ENGINE=InnoDB')
                q.execute('INSERT INTO ' + source + '.users VALUES(1,0)')
                q.execute('CREATE TABLE ' + source + '.core_sessions(active INT) ENGINE=InnoDB')
                q.execute('INSERT INTO ' + source + '.core_sessions VALUES(1)')
                q.execute('CREATE TABLE ' + managed + '.sessions(active INT) ENGINE=InnoDB')
                q.execute('INSERT INTO ' + managed + '.sessions VALUES(1)')
                q.execute("CREATE USER %s@'127.0.0.1' IDENTIFIED BY %s REQUIRE SSL", (username, password))
                for schema in [source, managed]:
                    q.execute('GRANT ALL ON ' + schema + ".* TO %s@'127.0.0.1'", (username,))
            # Each checked-out slot holds a different server-side prepared capability.
            for table in [source + '.users', source + '.core_sessions', managed + '.sessions']:
                connection = pymysql.connect(**args, user=username, password=password)
                pool.append(connection)
                with connection.cursor() as q:
                    q.execute('PREPARE retained FROM %s', ('SELECT * FROM ' + table,))
                    q.execute('EXECUTE retained')
                    assert q.fetchall(), 'Positive prepared-access control failed'
            with pool[0].cursor() as q:
                q.execute('START TRANSACTION')
                q.execute('UPDATE ' + source + '.users SET marker=99 WHERE id=1')
            retirement.cutover(admin, manifest)
            denied = []
            for index, connection in enumerate(pool):
                try:
                    with connection.cursor() as q:
                        q.execute('EXECUTE retained')
                    raise AssertionError('Retired checked-out slot retained prepared authority: ' + str(index))
                except pymysql.Error as error:
                    assert error.args[0] in (2006, 2013, 4031), error.args
                    denied.append(error.args[0])
            # KILL must roll back the outstanding write, not merely prevent future borrowing.
            with admin.cursor() as q:
                q.execute('SELECT marker FROM ' + source + '.users WHERE id=1')
                assert q.fetchone() == (0,), 'Retired transaction committed'
            retirement.cutover(admin, manifest)  # replay after all pool slots were killed
            try:
                with pymysql.connect(**args, user=username, password=password):
                    raise AssertionError('Pool reconnect accepted retired secret')
            except pymysql.Error as error:
                assert error.args[0] in (1045, 3118), error.args
            return dict(mysql=actual_version, status='PASS', pass_count=1, fail=0, error=0, skip=0,
                        physical_slots=len(pool), prepared_denials=denied, transaction_rolled_back=True)
        finally:
            for connection in pool:
                connection.close()
            # Only random catalogs and principal created by this invocation are removed.
            with admin.cursor() as q:
                q.execute("DROP USER IF EXISTS %s@'127.0.0.1'", (username,))
                for schema in [source, managed]:
                    q.execute('DROP DATABASE IF EXISTS ' + schema)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--port', type=int, required=True)
    parser.add_argument('--ca', type=Path, required=True)
    parser.add_argument('--version', type=parse_supported_version, required=True,
                        help='Expected supported MySQL 8.0.x or 8.4.x patch version (e.g. 8.0.46, 8.4.0, 8.4.13)')
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--retirement-module', type=Path,
                        default=Path(__file__).with_name('retire_test_credentials.py'))
    options = parser.parse_args()
    if options.output.exists():
        raise ValueError('New evidence file required')
    started = time.monotonic()
    try:
        result = run(options.port, options.ca, options.version, options.retirement_module)
    except Exception as error:
        # No exception text/connection parameters: never leak generated credentials.
        result = dict(status='FAIL' if isinstance(error, AssertionError) else 'ERROR',
                      exception_type=type(error).__name__, pass_count=0,
                      fail=int(isinstance(error, AssertionError)), error=int(not isinstance(error, AssertionError)), skip=0)
    result['seconds'] = round(time.monotonic() - started, 3)
    result['retirement_sha256'] = __import__('hashlib').sha256(options.retirement_module.read_bytes()).hexdigest()
    options.output.parent.mkdir(parents=True, exist_ok=True)
    options.output.write_text(json.dumps(result, indent=2) + '\n')
    print(json.dumps(result))
    raise SystemExit(0 if result['status'] == 'PASS' else 1)
