import copy
import importlib.util
from pathlib import Path
import unittest

SPEC = importlib.util.spec_from_file_location('fixture_guard', Path(__file__).with_name('fixture_guard.py'))
GUARD = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(GUARD)


class FixtureGuardTest(unittest.TestCase):
    def setUp(self):
        self.key = b'k' * 32
        self.nonce = 'n' * 64
        self.live = dict(server_uuid='disposable-server', mysql_version='8.4.0', schema='us022_dev2_guard_test',
                         desktop_user='guard_desktop@127.0.0.1', manifest_sha256='reviewed-manifest',
                         grants=['reviewed-grants'], triggers={'protective': 'begin reviewed; end'})
        self.att = GUARD.seal(self.live, self.key, self.nonce, now=1000)

    def test_fresh_trusted_artifact(self):
        self.assertTrue(GUARD.verify(self.att, self.live, self.key, self.nonce, now=1001))

    def test_missing_unsigned_tampered_and_wrong_key_rejected(self):
        for artifact, key in [(None, self.key), ({'payload': self.live}, self.key), (self.att, b'x'*32)]:
            with self.subTest(artifact=artifact), self.assertRaises(ValueError):
                GUARD.verify(artifact, self.live, key, self.nonce, now=1001)
        changed = copy.deepcopy(self.att)
        changed['payload']['triggers']['protective'] = 'set @bypass=1'
        with self.assertRaises(ValueError): GUARD.verify(changed, self.live, self.key, self.nonce, now=1001)

    def test_every_live_binding_is_enforced(self):
        for field in self.live:
            changed = dict(self.live, **{field: 'wrong'})
            with self.subTest(field=field), self.assertRaises(ValueError):
                GUARD.verify(self.att, changed, self.key, self.nonce, now=1001)

    def test_stale_future_and_wrong_run_rejected(self):
        for now, nonce in [(1301, self.nonce), (999, self.nonce), (1001, 'different'*8)]:
            with self.subTest(now=now), self.assertRaises(ValueError):
                GUARD.verify(self.att, self.live, self.key, nonce, now=now)


if __name__ == '__main__': unittest.main()
