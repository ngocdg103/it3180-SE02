#!/usr/bin/env python3
"""Independent QA US-023 schema, D1, D2, trigger, restricted-grant, Unicode & concurrency verifier.

Runs against disposable WSL2 MySQL 8.0.46 and 8.4.0 instances without modifying provision.py
or weakening runtime privileges.
"""
import argparse
import importlib.util
import json
import os
import re
import sys
import threading
import uuid
from decimal import Decimal
from pathlib import Path

import pymysql


def split_sql_with_delimiter(text: str):
    """Split SQL respecting DELIMITER $$ ... $$ and stripping -- line comments."""
    delimiter = ";"
    buf = []
    stmts = []
    for line in text.splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("--"):
            continue
        m = re.match(r"^DELIMITER\s+(\S+)$", stripped, re.IGNORECASE)
        if m:
            if buf:
                chunk = "\n".join(buf).strip()
                if chunk:
                    stmts.append(chunk)
                buf = []
            delimiter = m.group(1)
            continue
        buf.append(line)
        joined = "\n".join(buf)
        if joined.rstrip().endswith(delimiter):
            chunk = joined.rstrip()[: -len(delimiter)].strip()
            if chunk:
                stmts.append(chunk)
            buf = []
    if buf:
        chunk = "\n".join(buf).strip()
        if chunk:
            stmts.append(chunk)
    return stmts


def apply_sql_file(cur, path: Path):
    text = path.read_text(encoding="utf-8")
    for stmt in split_sql_with_delimiter(text):
        cur.execute(stmt)


def expect_err(fn, allowed_codes, label):
    try:
        fn()
    except pymysql.MySQLError as e:
        code = e.args[0] if e.args else None
        msg = e.args[1] if len(e.args) > 1 else str(e)
        if code in allowed_codes:
            return {"case": label, "status": "PASS", "code": code, "msg": msg[:120]}
        return {"case": label, "status": "FAIL", "code": code, "msg": f"unexpected code {code}: {msg[:120]}"}
    return {"case": label, "status": "FAIL", "code": None, "msg": "expected error but succeeded"}


def check_ok(fn, label):
    try:
        detail = fn()
        return {"case": label, "status": "PASS", "detail": str(detail) if detail is not None else "ok"}
    except Exception as e:
        return {"case": label, "status": "FAIL", "detail": f"{type(e).__name__}: {e}"}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, required=True)
    ap.add_argument("--root-password", required=True)
    ap.add_argument("--db", required=True)
    ap.add_argument("--desktop-user", required=True)
    ap.add_argument("--desktop-password", required=True)
    ap.add_argument("--repo", default="<candidate-worktree>")
    ap.add_argument("--out", required=True)
    args = ap.parse_args()

    repo = Path(args.repo)
    results = []
    meta = {"port": args.port, "db": args.db, "desktop_user": args.desktop_user}

    conn_root = pymysql.connect(
        host=args.host, port=args.port, user="root", password=args.root_password,
        charset="utf8mb4", autocommit=True,
    )
    try:
        with conn_root.cursor() as q:
            q.execute("SELECT VERSION()")
            meta["mysql_version"] = q.fetchone()[0]
            q.execute(f"DROP DATABASE IF EXISTS `{args.db}`")
            q.execute(f"CREATE DATABASE `{args.db}` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci")
            q.execute(f"USE `{args.db}`")

            # Minimal prerequisite migrations matching us023_utilities.sql header + audit procedure
            for rel in [
                "database/schema.sql",
                "database/migrations/us001_household_apartment.sql",
                "database/migrations/us019_audit_log.sql",
                "database/migrations/us019_desktop_audit.sql",
                "database/migrations/us023_utilities.sql",
            ]:
                apply_sql_file(q, repo / rel)

            # Verify trigger count & names
            q.execute(
                "SELECT TRIGGER_NAME, EVENT_OBJECT_TABLE FROM information_schema.triggers "
                "WHERE trigger_schema=%s AND EVENT_OBJECT_TABLE LIKE 'utility_%%' ORDER BY TRIGGER_NAME",
                (args.db,),
            )
            trgs = q.fetchall()
            meta["us023_triggers"] = [list(r) for r in trgs]
            expected_trgs = {
                "trg_ufc_immutable_update",
                "trg_ufc_match_obligation",
                "trg_umr_immutable_completed",
                "trg_uo_immutable_entry",
            }
            actual_trgs = {r[0] for r in trgs}
            results.append({
                "case": "SCHEMA-01_four_triggers_present",
                "status": "PASS" if actual_trgs == expected_trgs else "FAIL",
                "detail": sorted(actual_trgs),
            })

            # Probe official provision.py desktop_manifest() compatibility (MUST NOT modify provision.py)
            try:
                spec = importlib.util.spec_from_file_location("prov", repo / "tools/managed-export/provision.py")
                prov = importlib.util.module_from_spec(spec)
                spec.loader.exec_module(prov)
                prov.desktop_manifest(q, args.db, repo)
                results.append({"case": "PROV-01_official_provision_manifest", "status": "PASS", "detail": "accepted"})
            except Exception as e:
                results.append({
                    "case": "PROV-01_official_provision_manifest",
                    "status": "FAIL",
                    "detail": f"{type(e).__name__}: {e}",
                })

            # Create synthetic apartments & households matching us001 CHECK (^P[0-9]{4}$)
            q.execute(
                "INSERT INTO apartments (so_can_ho, tang, dien_tich, trang_thai) "
                "VALUES ('P0101', 1, 75.50, 'DANG_O'), ('P0102', 1, 80.00, 'DANG_O')"
            )
            q.execute(
                "INSERT INTO households (ma_ho, so_can_ho, ngay_nhan_nha) "
                "VALUES ('H-DEMO', 'P0101', '2026-01-01'), ('H-DEMO-2', 'P0102', '2026-01-01')"
            )
            manifest = json.loads((repo / "database/managed-export/desktop-grants.json").read_text(encoding="utf-8"))
            q.execute(f"DROP USER IF EXISTS '{args.desktop_user}'@'127.0.0.1'")
            q.execute(
                f"CREATE USER '{args.desktop_user}'@'127.0.0.1' IDENTIFIED BY %s",
                (args.desktop_password,),
            )
            for table in ["utility_obligations", "utility_full_confirmations", "utility_mutation_requests", "households", "audit_logs"]:
                perms = manifest["source_tables"].get(table, {})
                for priv, cols in perms.items():
                    if cols is True:
                        q.execute(f"GRANT {priv} ON `{args.db}`.`{table}` TO '{args.desktop_user}'@'127.0.0.1'")
                    else:
                        col_sql = ",".join(cols)
                        q.execute(f"GRANT {priv}({col_sql}) ON `{args.db}`.`{table}` TO '{args.desktop_user}'@'127.0.0.1'")
            q.execute(f"GRANT EXECUTE ON PROCEDURE `{args.db}`.append_desktop_audit TO '{args.desktop_user}'@'127.0.0.1'")
            q.execute("FLUSH PRIVILEGES")

        # Connect as restricted desktop user
        conn_dk = pymysql.connect(
            host=args.host, port=args.port, user=args.desktop_user, password=args.desktop_password,
            database=args.db, charset="utf8mb4", autocommit=True,
        )
        try:
            with conn_dk.cursor() as d:
                # F2: Unicode & boundary checks
                def f2_run():
                    # 1 cp, 50 supplementary cps (100 UTF-16 units = 50 Unicode cps)
                    cp1 = "a"
                    cp50_emoji = "\U0001F600" * 50
                    d.execute(
                        "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, entry_apartment_code, period, amount, status, version, created_by, created_at) "
                        "VALUES ('PWR_DEMO', %s, 'H-DEMO', 'P0101', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6)), "
                        "('PWR_DEMO', %s, 'H-DEMO', 'P0101', '2027-01', 99999999999999999.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6)), "
                        "('PWR_DEMO', '000Ab-01', 'H-DEMO', 'P0101', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6)), "
                        "('PWR_DEMO', '000ab-01', 'H-DEMO', 'P0101', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6)), "
                        "('PWR_DEMO', '0001', 'H-DEMO', 'P0101', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6)), "
                        "('PWR_DEMO', '01', 'H-DEMO', 'P0101', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6)), "
                        "('PWR_DEMO', 'A B', 'H-DEMO', 'P0101', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6)), "
                        "('PWR_DEMO', 'A  B', 'H-DEMO', 'P0101', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6)), "
                        "('PWR_DEMO', 'X ', 'H-DEMO', 'P0101', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6)), "
                        "('PWR_DEMO', 'X', 'H-DEMO', 'P0101', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6))",
                        (cp1, cp50_emoji),
                    )
                    d.execute("SELECT COUNT(*) FROM utility_obligations WHERE provider_code='PWR_DEMO'")
                    cnt = d.fetchone()[0]
                    assert cnt == 10, f"expected 10 distinct binary rows, got {cnt}"
                    return cnt

                results.append(check_ok(f2_run, "F2-01_unicode_case_zeros_nopad_max17"))

                # 51 code points rejected (Data too long 1406 or CHECK 3819)
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, entry_apartment_code, period, amount, status, version, created_by, created_at) "
                        "VALUES ('PWR_DEMO', %s, 'H-DEMO', 'A-DEMO-01', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6))",
                        ("\U0001F600" * 51,),
                    ),
                    {1406, 3819},
                    "F2-02_51_supplementary_codepoints_rejected",
                ))
                # Empty string invoice key rejected
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, entry_apartment_code, period, amount, status, version, created_by, created_at) "
                        "VALUES ('PWR_DEMO', '', 'H-DEMO', 'A-DEMO-01', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6))"
                    ),
                    {3819},
                    "F2-03_empty_invoice_key_rejected",
                ))
                # Duplicate exact binary key rejected (1062)
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, entry_apartment_code, period, amount, status, version, created_by, created_at) "
                        "VALUES ('PWR_DEMO', '000Ab-01', 'H-DEMO', 'A-DEMO-01', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6))"
                    ),
                    {1062},
                    "F2-04_duplicate_binary_key_1062",
                ))
                # Bad period & bad amounts
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, entry_apartment_code, period, amount, status, version, created_by, created_at) "
                        "VALUES ('PWR_DEMO', 'BAD-PER-1', 'H-DEMO', 'A-DEMO-01', '2027-13', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6))"
                    ),
                    {3819},
                    "CHECK-01_bad_period_2027_13_rejected",
                ))
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, entry_apartment_code, period, amount, status, version, created_by, created_at) "
                        "VALUES ('PWR_DEMO', 'BAD-AMT-0', 'H-DEMO', 'A-DEMO-01', '2027-01', 0.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6))"
                    ),
                    {3819},
                    "CHECK-02_zero_amount_rejected",
                ))
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, entry_apartment_code, period, amount, status, version, created_by, created_at) "
                        "VALUES ('PWR_DEMO', 'BAD-AMT-FRAC', 'H-DEMO', 'A-DEMO-01', '2027-01', 100.50, 'UNPAID', 0, 2, UTC_TIMESTAMP(6))"
                    ),
                    {3819},
                    "CHECK-03_fractional_amount_rejected",
                ))
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, entry_apartment_code, period, amount, status, version, created_by, created_at) "
                        "VALUES ('PWR_DEMO', 'BAD-AMT-18', 'H-DEMO', 'A-DEMO-01', '2027-01', 100000000000000000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6))"
                    ),
                    {1264, 3819},
                    "CHECK-04_18digit_amount_rejected",
                ))

                # Unknown provider rejected (1265 Data truncated for ENUM)
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, entry_apartment_code, period, amount, status, version, created_by, created_at) "
                        "VALUES ('power', 'ALIAS-1', 'H-DEMO', 'A-DEMO-01', '2027-01', 250000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6))"
                    ),
                    {1265},
                    "CHECK-05_unknown_provider_alias_rejected",
                ))

                # Grab two obligation IDs (A and B)
                d.execute("SELECT obligation_id FROM utility_obligations WHERE external_invoice_key='000Ab-01'")
                obl_a = d.fetchone()[0]
                d.execute("SELECT obligation_id FROM utility_obligations WHERE external_invoice_key='000ab-01'")
                obl_b = d.fetchone()[0]

                # Trigger protection as restricted user
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO utility_full_confirmations (obligation_id, confirmed_amount, confirmed_by, confirmed_at) "
                        "VALUES (%s, 200000.00, 2, UTC_TIMESTAMP(6))",
                        (obl_a,),
                    ),
                    {1644},
                    "TRG-01_partial_confirmation_blocked_45000",
                ))
                results.append(expect_err(
                    lambda: d.execute(
                        "UPDATE utility_obligations SET status='PAID', version=1 WHERE obligation_id=%s",
                        (obl_a,),
                    ),
                    {1644},
                    "TRG-02_paid_without_confirmation_blocked_45000",
                ))

                # Proper confirmation flow for obl_a & obl_b
                d.execute(
                    "INSERT INTO utility_full_confirmations (obligation_id, confirmed_amount, confirmed_by, confirmed_at) "
                    "VALUES (%s, 250000.00, 2, UTC_TIMESTAMP(6))",
                    (obl_a,),
                )
                conf_a = d.lastrowid
                d.execute("UPDATE utility_obligations SET status='PAID', version=1 WHERE obligation_id=%s", (obl_a,))
                d.execute(
                    "INSERT INTO utility_full_confirmations (obligation_id, confirmed_amount, confirmed_by, confirmed_at) "
                    "VALUES (%s, 250000.00, 2, UTC_TIMESTAMP(6))",
                    (obl_b,),
                )
                conf_b = d.lastrowid
                d.execute("UPDATE utility_obligations SET status='PAID', version=1 WHERE obligation_id=%s", (obl_b,))

                # Double confirm rejected (1062 uq_ufc_obligation or 1644 trg_ufc_match_obligation)
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO utility_full_confirmations (obligation_id, confirmed_amount, confirmed_by, confirmed_at) "
                        "VALUES (%s, 250000.00, 2, UTC_TIMESTAMP(6))",
                        (obl_a,),
                    ),
                    {1062, 1644},
                    "TRG-03_double_confirm_blocked",
                ))
                # Reopen PAID->UNPAID blocked
                results.append(expect_err(
                    lambda: d.execute(
                        "UPDATE utility_obligations SET status='UNPAID', version=2 WHERE obligation_id=%s",
                        (obl_a,),
                    ),
                    {1644},
                    "TRG-04_reopen_paid_blocked_45000",
                ))

                # D1 Ledger state matrix via restricted desktop user
                sha = "a" * 64
                u_pending = str(uuid.uuid4())
                u_rec_unpaid = str(uuid.uuid4())
                u_rec_paid = str(uuid.uuid4())
                u_conf_paid = str(uuid.uuid4())

                def d1_allowed():
                    d.execute(
                        "INSERT INTO utility_mutation_requests (request_id, action_kind, actor_user_id, payload_version, payload_sha256, state, created_at) "
                        "VALUES (%s, 'RECORD_OBLIGATION', 2, 1, %s, 'PENDING', UTC_TIMESTAMP(6))",
                        (u_pending, sha),
                    )
                    d.execute(
                        "INSERT INTO utility_mutation_requests (request_id, action_kind, actor_user_id, payload_version, payload_sha256, state, created_at) "
                        "VALUES (%s, 'RECORD_OBLIGATION', 2, 1, %s, 'PENDING', UTC_TIMESTAMP(6))",
                        (u_rec_unpaid, sha),
                    )
                    d.execute(
                        "UPDATE utility_mutation_requests SET state='COMPLETED', obligation_id=%s, confirmation_id=NULL, "
                        "result_status='UNPAID', result_version=0, completed_at=UTC_TIMESTAMP(6) WHERE request_id=%s",
                        (obl_a, u_rec_unpaid),
                    )
                    d.execute(
                        "INSERT INTO utility_mutation_requests (request_id, action_kind, actor_user_id, payload_version, payload_sha256, state, created_at) "
                        "VALUES (%s, 'RECORD_OBLIGATION', 2, 1, %s, 'PENDING', UTC_TIMESTAMP(6))",
                        (u_rec_paid, sha),
                    )
                    d.execute(
                        "UPDATE utility_mutation_requests SET state='COMPLETED', obligation_id=%s, confirmation_id=%s, "
                        "result_status='PAID', result_version=1, completed_at=UTC_TIMESTAMP(6) WHERE request_id=%s",
                        (obl_a, conf_a, u_rec_paid),
                    )
                    d.execute(
                        "INSERT INTO utility_mutation_requests (request_id, action_kind, actor_user_id, payload_version, payload_sha256, state, created_at) "
                        "VALUES (%s, 'CONFIRM_FULL', 2, 1, %s, 'PENDING', UTC_TIMESTAMP(6))",
                        (u_conf_paid, sha),
                    )
                    d.execute(
                        "UPDATE utility_mutation_requests SET state='COMPLETED', obligation_id=%s, confirmation_id=%s, "
                        "result_status='PAID', result_version=1, completed_at=UTC_TIMESTAMP(6) WHERE request_id=%s",
                        (obl_a, conf_a, u_conf_paid),
                    )
                    return "4 allowed states ok"

                results.append(check_ok(d1_allowed, "D1-01_four_allowed_ledger_states"))

                # D1 rejected states (cross-obligation FK, bad CHECK combinations, completed immutability)
                u_cross = str(uuid.uuid4())
                d.execute(
                    "INSERT INTO utility_mutation_requests (request_id, action_kind, actor_user_id, payload_version, payload_sha256, state, created_at) "
                    "VALUES (%s, 'CONFIRM_FULL', 2, 1, %s, 'PENDING', UTC_TIMESTAMP(6))",
                    (u_cross, sha),
                )
                results.append(expect_err(
                    lambda: d.execute(
                        "UPDATE utility_mutation_requests SET state='COMPLETED', obligation_id=%s, confirmation_id=%s, "
                        "result_status='PAID', result_version=1, completed_at=UTC_TIMESTAMP(6) WHERE request_id=%s",
                        (obl_a, conf_b, u_cross),
                    ),
                    {1452},
                    "D1-02_cross_obligation_conf_fk_rejected",
                ))
                results.append(expect_err(
                    lambda: d.execute(
                        "UPDATE utility_mutation_requests SET state='COMPLETED', obligation_id=%s, confirmation_id=NULL, "
                        "result_status='UNPAID', result_version=0, completed_at=UTC_TIMESTAMP(6) WHERE request_id=%s",
                        (obl_a, u_cross),
                    ),
                    {3819},
                    "D1-03_confirm_full_unpaid_rejected",
                ))
                results.append(expect_err(
                    lambda: d.execute(
                        "UPDATE utility_mutation_requests SET state='COMPLETED', obligation_id=%s, confirmation_id=NULL, "
                        "result_status='PAID', result_version=1, completed_at=UTC_TIMESTAMP(6) WHERE request_id=%s",
                        (obl_a, u_cross),
                    ),
                    {3819},
                    "D1-04_paid_null_confirmation_rejected",
                ))
                results.append(expect_err(
                    lambda: d.execute(
                        "UPDATE utility_mutation_requests SET state='COMPLETED', obligation_id=%s, confirmation_id=%s, "
                        "result_status='UNPAID', result_version=0, completed_at=UTC_TIMESTAMP(6) WHERE request_id=%s",
                        (obl_a, conf_a, u_cross),
                    ),
                    {3819},
                    "D1-05_unpaid_nonnull_confirmation_rejected",
                ))
                results.append(expect_err(
                    lambda: d.execute(
                        "UPDATE utility_mutation_requests SET state='PENDING', completed_at=NULL WHERE request_id=%s",
                        (u_conf_paid,),
                    ),
                    {1644},
                    "TRG-05_completed_ledger_immutable_45000",
                ))

                # D2 restricted grants checks
                results.append(expect_err(
                    lambda: d.execute("DELETE FROM utility_obligations WHERE obligation_id=%s", (obl_a,)),
                    {1142},
                    "GRANT-01_delete_obligation_denied_1142",
                ))
                results.append(expect_err(
                    lambda: d.execute("DELETE FROM utility_full_confirmations WHERE confirmation_id=%s", (conf_a,)),
                    {1142},
                    "GRANT-02_delete_confirmation_denied_1142",
                ))
                results.append(expect_err(
                    lambda: d.execute("DELETE FROM utility_mutation_requests WHERE request_id=%s", (u_pending,)),
                    {1142},
                    "GRANT-03_delete_ledger_denied_1142",
                ))
                results.append(expect_err(
                    lambda: d.execute("UPDATE utility_obligations SET amount=1.00 WHERE obligation_id=%s", (obl_a,)),
                    {1142, 1143},
                    "GRANT-04_update_amount_denied",
                ))
                results.append(expect_err(
                    lambda: d.execute("UPDATE utility_full_confirmations SET confirmed_amount=1.00 WHERE confirmation_id=%s", (conf_a,)),
                    {1142, 1143},
                    "GRANT-05_update_confirmation_denied",
                ))
                results.append(expect_err(
                    lambda: d.execute("UPDATE utility_mutation_requests SET payload_sha256=%s WHERE request_id=%s", ("b" * 64, u_pending)),
                    {1142, 1143},
                    "GRANT-06_update_ledger_sha_denied",
                ))
                results.append(expect_err(
                    lambda: d.execute(
                        "INSERT INTO audit_logs (occurred_at, actor_user_id, actor_username, actor_role, action, object_type, object_id, outcome) "
                        "VALUES (UTC_TIMESTAMP(6), 2, 'acc', 'ACCOUNTANT', 'UTILITY_OBLIGATION_CREATE', 'UTILITY_OBLIGATION', '1', 'SUCCESS')"
                    ),
                    {1142},
                    "GRANT-07_direct_audit_insert_denied_1142",
                ))

                # append_desktop_audit capability check
                def audit_cap():
                    d.execute(
                        "CALL append_desktop_audit(UTC_TIMESTAMP(6), 2, 'acc', 'ACCOUNTANT', 'UTILITY_OBLIGATION_CREATE', "
                        "'UTILITY_OBLIGATION', %s, 'SUCCESS', NULL, %s)",
                        (str(obl_a), json.dumps({"request_id": u_rec_unpaid})),
                    )
                    d.execute(
                        "CALL append_desktop_audit(UTC_TIMESTAMP(6), 2, 'acc', 'ACCOUNTANT', 'UTILITY_FULL_CONFIRM', "
                        "'UTILITY_OBLIGATION', %s, 'SUCCESS', NULL, %s)",
                        (str(obl_a), json.dumps({"request_id": u_conf_paid})),
                    )
                    d.execute(
                        "CALL append_desktop_audit(UTC_TIMESTAMP(6), 2, 'acc', 'ACCOUNTANT', 'FORBIDDEN_ACTION', "
                        "'UTILITY_OBLIGATION', %s, 'SUCCESS', NULL, '{}')",
                        (str(obl_a),),
                    )
                    with conn_root.cursor() as rq:
                        rq.execute(f"SELECT action FROM `{args.db}`.audit_logs ORDER BY id")
                        acts = [r[0] for r in rq.fetchall()]
                    assert acts == ["UTILITY_OBLIGATION_CREATE", "UTILITY_FULL_CONFIRM"], f"unexpected audit actions: {acts}"
                    return acts

                results.append(check_ok(audit_cap, "AUDIT-01_append_desktop_audit_allowlist"))

                # Root trigger check: trg_ufc_immutable_update and case-only external_invoice_key change
                with conn_root.cursor() as rq:
                    results.append(expect_err(
                        lambda: rq.execute(
                            f"UPDATE `{args.db}`.utility_full_confirmations SET confirmed_amount=250000.00 WHERE confirmation_id=%s",
                            (conf_a,),
                        ),
                        {1644},
                        "ROOT-TRG-01_ufc_immutable_update_45000",
                    ))
                    results.append(expect_err(
                        lambda: rq.execute(
                            f"UPDATE `{args.db}`.utility_obligations SET external_invoice_key='000ab-01' WHERE obligation_id=%s",
                            (obl_a,),
                        ),
                        {1644},
                        "ROOT-TRG-02_byte_exact_invoice_key_immutable_45000",
                    ))
                    results.append(expect_err(
                        lambda: rq.execute(
                            f"UPDATE `{args.db}`.utility_mutation_requests SET payload_sha256=%s WHERE request_id=%s",
                            ("B" * 64, u_pending),
                        ),
                        {1644},
                        "ROOT-TRG-03_pending_ledger_sha_immutable_45000",
                    ))
                    results.append(expect_err(
                        lambda: rq.execute(f"DELETE FROM `{args.db}`.households WHERE ma_ho='H-DEMO'"),
                        {1451},
                        "FK-01_household_delete_restricted_1451",
                    ))

                # Concurrent duplicate business key race (2 threads)
                race_barrier = threading.Barrier(2)
                race_out = []
                race_lock = threading.Lock()

                def race_insert_obl():
                    c = pymysql.connect(
                        host=args.host, port=args.port, user=args.desktop_user, password=args.desktop_password,
                        database=args.db, charset="utf8mb4", autocommit=True,
                    )
                    try:
                        race_barrier.wait(timeout=10)
                        with c.cursor() as rc:
                            rc.execute(
                                "INSERT INTO utility_obligations (provider_code, external_invoice_key, ma_ho, entry_apartment_code, period, amount, status, version, created_by, created_at) "
                                "VALUES ('WATER_DEMO', 'RACE-KEY-01', 'H-DEMO', 'A-DEMO-01', '2027-01', 150000.00, 'UNPAID', 0, 2, UTC_TIMESTAMP(6))"
                            )
                        with race_lock:
                            race_out.append("OK")
                    except pymysql.MySQLError as e:
                        with race_lock:
                            race_out.append(e.args[0])
                    finally:
                        c.close()

                t1 = threading.Thread(target=race_insert_obl)
                t2 = threading.Thread(target=race_insert_obl)
                t1.start(); t2.start(); t1.join(); t2.join()
                results.append({
                    "case": "CONC-01_duplicate_business_key_race",
                    "status": "PASS" if sorted(race_out, key=str) == [1062, "OK"] else "FAIL",
                    "detail": race_out,
                })
        finally:
            conn_dk.close()
    finally:
        conn_root.close()

    summary = {
        "meta": meta,
        "passed": sum(1 for r in results if r["status"] == "PASS"),
        "failed": sum(1 for r in results if r["status"] == "FAIL"),
        "results": results,
    }
    Path(args.out).write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"DB={args.db} MYSQL={meta.get('mysql_version')} PASS={summary['passed']} FAIL={summary['failed']}")
    for r in results:
        if r["status"] != "PASS":
            print(f"  FAIL: {r['case']} -> {r.get('detail') or r.get('msg')}")


if __name__ == "__main__":
    main()
