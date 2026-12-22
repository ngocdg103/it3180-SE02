"""Stage a NEW desktop-only config directory; never copy server identities/secrets.

The operator switches BLUEMOON_DB_CONFIG/BM_AUTH_ENDPOINT only after backend smoke and
retirement gates. Rollback keeps legacy disabled and uses this compatible trusted build.
"""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
from urllib.parse import urlparse


def write_bundle(provisioning, endpoint, destination):
    uri = urlparse(endpoint)
    if uri.scheme != 'https' or not uri.hostname or uri.username or uri.password or uri.query or uri.fragment:
        raise ValueError('Public verified HTTPS endpoint required')
    desktop = provisioning['identities']['desktop']
    source = provisioning['source']
    if desktop['schema'] != source or not re.fullmatch('[a-z][a-z0-9_]*', source):
        raise ValueError('Scoped source desktop credential required')
    if not re.fullmatch('[a-z][a-z0-9_]*_desktop', desktop['user']):
        raise ValueError('Provisioned desktop principal required')
    host = provisioning['host']
    if not re.fullmatch('[A-Za-z0-9.-]+', host):
        raise ValueError('Explicit database hostname required')
    destination = Path(destination).resolve()
    repo = Path(__file__).resolve().parents[2]
    common = subprocess.check_output(['git', 'rev-parse', '--git-common-dir'], cwd=repo, text=True).strip()
    shared_root = (repo / common).resolve().parent
    if destination.exists() or destination.is_relative_to(repo) or destination.is_relative_to(shared_root):
        raise ValueError('New private desktop configuration directory outside Git workspace required')
    # Java Properties escapes preserve exact credential bytes without interpolation or shell execution.
    def escape(value):
        return ''.join('\\u%04x' % ord(c) if ord(c) < 33 or ord(c) > 126 or c in '\\:=#!' else c for c in value)
    destination.mkdir(parents=True, mode=0o700)
    values = {
        'db.url': f"jdbc:mysql://{host}:{int(provisioning['port'])}/{source}?sslMode=VERIFY_IDENTITY",
        'db.username': desktop['user'],
        'db.password': desktop['password'],
    }
    with os.fdopen(os.open(destination / 'db.properties', os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), 'w') as stream:
        stream.write(''.join(k + '=' + escape(v) + '\n' for k, v in values.items()))
    with os.fdopen(os.open(destination / 'desktop-environment.json', os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), 'w') as stream:
        json.dump({'BLUEMOON_DB_CONFIG': str(destination / 'db.properties'), 'BM_AUTH_ENDPOINT': endpoint}, stream, indent=2)
    return {'principal': desktop['user'], 'files': ['db.properties', 'desktop-environment.json'],
            'admission': 'STAGED; requires JVM MySQL/HTTPS CA trust and verified backend before cutover'}


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--provisioning', type=Path, required=True)
    parser.add_argument('--endpoint', required=True)
    parser.add_argument('--destination', type=Path, required=True)
    args = parser.parse_args()
    result = write_bundle(json.loads(args.provisioning.read_text()), args.endpoint, args.destination)
    print(json.dumps(result))
