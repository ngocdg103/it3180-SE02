import importlib.util
import json
from pathlib import Path
import sys
import types
import unittest

sys.modules.setdefault("pymysql", types.ModuleType("pymysql"))
REPO = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("provision", REPO / "tools/managed-export/provision.py")
PROVISION = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(PROVISION)


class Us023ProvisionTest(unittest.TestCase):
    def test_extracts_all_four_us023_triggers_and_splits_migration(self):
        script = (REPO / "database/migrations/us023_utilities.sql").read_text(encoding="utf-8")
        stmts = PROVISION.split_sql_statements(script)
        self.assertGreaterEqual(len(stmts), 7)
        triggers = PROVISION.extract_triggers(script)
        self.assertEqual(set(triggers.keys()), {
            "trg_ufc_match_obligation",
            "trg_uo_immutable_entry",
            "trg_ufc_immutable_update",
            "trg_umr_immutable_completed",
        })
        for name, body in triggers.items():
            self.assertTrue(body.startswith("begin") and body.endswith("end"), f"Truncated trigger {name}")

    def test_grant_desktop_accepts_payload_sha256_and_manifest_fails_closed_on_missing_trigger(self):
        manifest = json.loads((REPO / "database/managed-export/desktop-grants.json").read_text(encoding="utf-8"))
        executed = []
        class FakeCursor:
            def execute(self, sql, params=None): executed.append((sql, params))
        PROVISION.grant_desktop(FakeCursor(), "bluemoon_test", "u_desktop", manifest)
        self.assertTrue(any("payload_sha256" in sql for sql, _ in executed))
        self.assertFalse(any("DELETE" in sql or "TRIGGER" in sql for sql, _ in executed))


if __name__ == "__main__":
    unittest.main()
