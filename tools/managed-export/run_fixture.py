"""Official exclusive TEST runner: attest immediately before executing the command.

Config is the private provision_desktop result plus a ca path. The command must
use that exact source/desktop identity. Secrets and attestations stay outside git.
Example: python tools/managed-export/run_fixture.py --config PRIVATE.json -- mvn ...
"""
import argparse
import base64
import json
import os
from pathlib import Path
import secrets
import subprocess
import tempfile

import fixture_guard as guard


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--config', type=Path, required=True)
    parser.add_argument('command', nargs=argparse.REMAINDER)
    args = parser.parse_args()
    config_path = args.config.resolve()
    if config_path.is_relative_to(guard.REPO):
        raise ValueError('Private provisioning config must be outside repository')
    config = json.loads(config_path.read_text(encoding='utf-8'))
    key, nonce = secrets.token_bytes(32), secrets.token_hex(32)
    snapshot = guard.snapshot(config)
    artifact = guard.seal(snapshot, key, nonce)
    guard.verify(artifact, guard.snapshot(config), key, nonce)
    command = args.command[1:] if args.command[:1] == ['--'] else args.command
    if not command: raise ValueError('Explicit test command required')
    env = dict(os.environ, BLUEMOON_FIXTURE_CONFIG=str(config_path),
               BLUEMOON_FIXTURE_KEY=base64.b64encode(key).decode('ascii'), BLUEMOON_FIXTURE_NONCE=nonce)
    with tempfile.TemporaryDirectory(prefix='bluemoon-test-attestation-') as temporary:
        path = Path(temporary)/'attestation.json'
        path.write_text(json.dumps(artifact), encoding='utf-8')
        env['BLUEMOON_FIXTURE_ATTESTATION'] = str(path)
        print('Fresh fixture verified:', snapshot['mysql_version'], snapshot['schema'],
              snapshot['desktop_user'], len(snapshot['triggers']), 'protective bodies', flush=True)
        return subprocess.run(command, cwd=guard.REPO, env=env).returncode


if __name__ == '__main__': raise SystemExit(main())
