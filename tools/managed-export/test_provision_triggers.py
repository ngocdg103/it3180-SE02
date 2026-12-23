import importlib.util
from pathlib import Path
import sys
import types
import unittest

sys.modules.setdefault("pymysql", types.ModuleType("pymysql"))
REPO = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("provision", REPO / "tools/managed-export/provision.py")
PROVISION = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(PROVISION)


class ProvisionTriggerParserTest(unittest.TestCase):
    def test_single_statement_and_custom_delimiter_with_internal_semicolons(self):
        script = """
CREATE TRIGGER trg_simple BEFORE INSERT ON t FOR EACH ROW SET NEW.v = 1;
DELIMITER //
CREATE TRIGGER trg_block BEFORE UPDATE ON t FOR EACH ROW
BEGIN
    IF NEW.a <> OLD.a THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'IMMUTABLE';
    END IF;
END//
CREATE TRIGGER trg_second AFTER INSERT ON t FOR EACH ROW
BEGIN
    SET @x = 1;
    SET @y = 2;
END//
DELIMITER ;
"""
        extracted = PROVISION.extract_triggers(script)
        self.assertEqual(set(extracted.keys()), {"trg_simple", "trg_block", "trg_second"})
        self.assertEqual(extracted["trg_simple"], "set new.v = 1")
        self.assertTrue(extracted["trg_block"].startswith("begin") and extracted["trg_block"].endswith("end"))
        self.assertIn("signal sqlstate '45000'", extracted["trg_block"])
        self.assertTrue(extracted["trg_second"].startswith("begin") and extracted["trg_second"].endswith("end"))

    def test_extracts_all_us022_and_existing_migration_triggers(self):
        expected_us022 = {
            "trg_vir_no_self_insert",
            "trg_vir_immutable_update",
            "trg_vtr_no_self_insert",
            "trg_vtr_immutable_update",
            "trg_vmr_no_self_insert",
            "trg_vmr_immutable_update",
            "trg_bvf_no_id_change",
            "trg_vpk_immutable_update",
        }
        us022_script = (REPO / "database/migrations/us022_vehicles.sql").read_text(encoding="utf-8")
        us022_triggers = PROVISION.extract_triggers(us022_script)
        self.assertEqual(set(us022_triggers.keys()), expected_us022)
        for name, body in us022_triggers.items():
            self.assertTrue(body.startswith("begin"), f"{name} missing BEGIN")
            self.assertTrue(body.endswith("end"), f"{name} truncated before END: {body}")

        # Verify existing managed-export migrations remain compatible
        for filename in ["us003_resident_version.sql", "us019_audit_log.sql"]:
            script = (REPO / "database/migrations" / filename).read_text(encoding="utf-8")
            extracted = PROVISION.extract_triggers(script)
            self.assertTrue(len(extracted) > 0, f"Expected triggers in {filename}")

    def test_grant_desktop_accepts_payload_sha256_and_rejects_bad_column(self):
        import json
        manifest = json.loads((REPO / "database/managed-export/desktop-grants.json").read_text(encoding="utf-8"))
        executed = []
        class FakeCursor:
            def execute(self, sql, params=None): executed.append((sql, params))
        PROVISION.grant_desktop(FakeCursor(), "bluemoon_test", "u_desktop", manifest)
        self.assertTrue(any("payload_sha256" in sql for sql, _ in executed))

        bad_manifest = {"source_tables": {"vehicle_mutation_requests": {"INSERT": ["1bad_col"]}}}
        with self.assertRaises(ValueError):
            PROVISION.grant_desktop(FakeCursor(), "bluemoon_test", "u_desktop", bad_manifest)

    def test_desktop_manifest_fails_closed_when_protective_trigger_missing(self):
        audit_body = (REPO / "database/migrations/us019_desktop_audit.sql").read_text(encoding="utf-8").split("MODIFIES SQL DATA\n", 1)[1].strip().rstrip(";")
        all_triggers = []
        for fn, tbl_map in [
            ("us003_resident_version.sql", {"residents": True}),
            ("us019_audit_log.sql", {"audit_logs": True}),
            ("us022_vehicles.sql", {"vehicle_identity_revisions": True}),
        ]:
            for name, body in PROVISION.extract_triggers((REPO / "database/migrations" / fn).read_text(encoding="utf-8")).items():
                tbl = "audit_logs" if "audit" in name else "vehicle_identity_revisions"
                all_triggers.append((name, tbl, body))
        missing_vpk = [t for t in all_triggers if t[0] != "trg_vpk_immutable_update"]
        class FakeCursor:
            def __init__(self, triggers): self.triggers = triggers; self.last = None
            def execute(self, sql, params=None): self.last = sql
            def fetchone(self):
                if "information_schema.tables" in self.last: return ("BASE TABLE",)
                return (audit_body, "DEFINER", "MODIFIES SQL DATA")
            def fetchall(self): return self.triggers
        with self.assertRaises(ValueError) as ctx:
            PROVISION.desktop_manifest(FakeCursor(missing_vpk), "bluemoon_test", REPO)
        self.assertIn("trg_vpk_immutable_update", str(ctx.exception))

    def test_fixture_attestation_verifies_valid_and_fails_closed_on_tamper_or_mismatch(self):
        triggers = {}
        for fn in ["us003_resident_version.sql", "us019_audit_log.sql", "us022_vehicles.sql"]:
            triggers.update(PROVISION.extract_triggers((REPO / "database/migrations" / fn).read_text(encoding="utf-8")))
        att = PROVISION.build_fixture_attestation("us022_dev2_84_test", "8.4.0", "u22_desktop", triggers, REPO)
        self.assertTrue(PROVISION.verify_fixture_attestation(att, "us022_dev2_84_test", "u22_desktop", REPO))

        # Wrong schema / wrong user fails closed
        with self.assertRaises(ValueError):
            PROVISION.verify_fixture_attestation(att, "other_schema_test", "u22_desktop", REPO)
        with self.assertRaises(ValueError):
            PROVISION.verify_fixture_attestation(att, "us022_dev2_84_test", "other_desktop", REPO)

        # Missing required trigger fails closed
        missing = dict(att, triggers={k: v for k, v in triggers.items() if k != "trg_vpk_immutable_update"})
        with self.assertRaises(ValueError):
            PROVISION.verify_fixture_attestation(missing, "us022_dev2_84_test", "u22_desktop", REPO)

        # Tampered digest fails closed
        tampered = dict(att, attestation_sha256="0" * 64)
        with self.assertRaises(ValueError):
            PROVISION.verify_fixture_attestation(tampered, "us022_dev2_84_test", "u22_desktop", REPO)


if __name__ == "__main__":
    unittest.main()
