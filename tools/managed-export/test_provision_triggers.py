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


if __name__ == "__main__":
    unittest.main()
