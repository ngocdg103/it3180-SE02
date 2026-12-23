import base64
import copy
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import tempfile
import time
import pymysql

def get_root_pw(label):
    out = subprocess.check_output(["docker", "inspect", f"qa_mysql_{label}", "--format", "{{json .Config.Env}}"], text=True)
    envs = json.loads(out)
    return next(e.split("=", 1)[1] for e in envs if e.startswith("MYSQL_ROOT_PASSWORD="))

def run_guard(repo, env, runtime_identity):
    cmd = ["python3", str(repo / "tools/managed-export/fixture_guard.py")] + list(runtime_identity)
    return subprocess.run(cmd, env=env, capture_output=True, text=True)

def main():
    label = sys.argv[1]
    repo = Path(sys.argv[2])
    cfg_path = Path(f"/tmp/bluemoon_qa_cfg_{label}.json")
    cfg = json.loads(cfg_path.read_text(encoding="utf-8"))
    root_pw = get_root_pw(label)
    os.environ["ME_ADMIN_USER"] = "root"
    os.environ["ME_ADMIN_PASSWORD"] = root_pw

    sys.path.insert(0, str(repo / "tools/managed-export"))
    import fixture_guard as guard

    snap = guard.snapshot(cfg)
    key = secrets.token_bytes(32)
    nonce = secrets.token_hex(32)
    art = guard.seal(snap, key, nonce)
    runtime_id = [snap["server_uuid"], snap["mysql_version"], snap["schema"], snap["desktop_user"]]
    results = []

    def check(name, expected_pass, fn):
        try:
            ok, detail = fn()
            passed = (ok == expected_pass)
            results.append({"case": name, "passed": passed, "detail": detail})
            print(f"[{'PASS' if passed else 'FAIL'}] {name}: {detail}")
        except Exception as e:
            passed = (not expected_pass)
            results.append({"case": name, "passed": passed, "detail": f"raised {type(e).__name__}: {e}"})
            print(f"[{'PASS' if passed else 'FAIL'}] {name}: raised {type(e).__name__}: {e}")

    with tempfile.TemporaryDirectory(prefix=f"qa_att_{label}_") as tmp:
        tmp = Path(tmp)
        valid_att = tmp / "valid.json"
        valid_att.write_text(json.dumps(art), encoding="utf-8")
        base_env = dict(
            os.environ,
            BLUEMOON_FIXTURE_CONFIG=str(cfg_path),
            BLUEMOON_FIXTURE_ATTESTATION=str(valid_att),
            BLUEMOON_FIXTURE_KEY=base64.b64encode(key).decode("ascii"),
            BLUEMOON_FIXTURE_NONCE=nonce,
        )

        # 1. Valid fresh attestation
        def t_valid():
            r = run_guard(repo, base_env, runtime_id)
            return r.returncode == 0, (r.stdout or r.stderr).strip()
        check("ATT-01_valid_fresh_attestation", True, t_valid)

        # 2. Missing attestation env
        def t_missing():
            e = dict(base_env)
            e.pop("BLUEMOON_FIXTURE_ATTESTATION")
            r = run_guard(repo, e, runtime_id)
            return r.returncode == 0, (r.stdout or r.stderr).strip().splitlines()[-1]
        check("ATT-02_missing_attestation_rejected", False, t_missing)

        # 3. Stale attestation (>300s old)
        def t_stale():
            stale_art = guard.seal(snap, key, nonce, now=time.time() - 360)
            p = tmp / "stale.json"
            p.write_text(json.dumps(stale_art), encoding="utf-8")
            e = dict(base_env, BLUEMOON_FIXTURE_ATTESTATION=str(p))
            r = run_guard(repo, e, runtime_id)
            return r.returncode == 0, (r.stdout or r.stderr).strip().splitlines()[-1]
        check("ATT-03_stale_attestation_rejected", False, t_stale)

        # 4. Wrong-nonce / wrong-run attestation
        def t_wrong_nonce():
            e = dict(base_env, BLUEMOON_FIXTURE_NONCE=secrets.token_hex(32))
            r = run_guard(repo, e, runtime_id)
            return r.returncode == 0, (r.stdout or r.stderr).strip().splitlines()[-1]
        check("ATT-04_wrong_nonce_rejected", False, t_wrong_nonce)

        # 5. Wrong-fixture (mismatched runtime identity / schema)
        def t_wrong_fixture():
            bad_id = list(runtime_id)
            bad_id[2] = "wrong_schema_test"
            r = run_guard(repo, base_env, bad_id)
            return r.returncode == 0, (r.stdout or r.stderr).strip().splitlines()[-1]
        check("ATT-05_wrong_fixture_identity_rejected", False, t_wrong_fixture)

        # 6. Tampered attestation MAC/payload
        def t_tampered():
            tampered = copy.deepcopy(art)
            tampered["payload"]["mysql_version"] = "9.9.9"
            p = tmp / "tampered.json"
            p.write_text(json.dumps(tampered), encoding="utf-8")
            e = dict(base_env, BLUEMOON_FIXTURE_ATTESTATION=str(p))
            r = run_guard(repo, e, runtime_id)
            return r.returncode == 0, (r.stdout or r.stderr).strip().splitlines()[-1]
        check("ATT-06_tampered_attestation_rejected", False, t_tampered)

        # 7 & 8. Missing and tampered protective trigger (live DB mutation + restore!)
        ssl = {"ca": cfg["ca"], "check_hostname": True}
        with pymysql.connect(host=cfg["host"], port=cfg["port"], database=cfg["source"],
                             user="root", password=root_pw, ssl=ssl, autocommit=True) as conn:
            with conn.cursor() as cur:
                cur.execute("SHOW CREATE TRIGGER trg_vpk_immutable_update")
                orig_sql = cur.fetchone()[2]
                # Save clean SQL statement without definer issues
                # Trigger action statement is simple:
                cur.execute("SELECT ACTION_TIMING, EVENT_MANIPULATION, EVENT_OBJECT_TABLE, ACTION_STATEMENT FROM information_schema.triggers WHERE trigger_schema=%s AND trigger_name=%s",
                            (cfg["source"], "trg_vpk_immutable_update"))
                timing, event, table, body = cur.fetchone()
                try:
                    # 7. Missing trigger
                    cur.execute("DROP TRIGGER trg_vpk_immutable_update")
                    r_miss = run_guard(repo, base_env, runtime_id)
                    check("TRG-01_missing_protective_trigger_rejected", False,
                          lambda: (r_miss.returncode == 0, (r_miss.stdout or r_miss.stderr).strip().splitlines()[-1]))

                    # 8. Tampered trigger body
                    cur.execute(f"CREATE TRIGGER trg_vpk_immutable_update {timing} {event} ON {table} FOR EACH ROW BEGIN END")
                    r_tamp = run_guard(repo, base_env, runtime_id)
                    check("TRG-02_tampered_protective_trigger_rejected", False,
                          lambda: (r_tamp.returncode == 0, (r_tamp.stdout or r_tamp.stderr).strip().splitlines()[-1]))
                finally:
                    cur.execute("DROP TRIGGER IF EXISTS trg_vpk_immutable_update")
                    cur.execute(f"CREATE TRIGGER trg_vpk_immutable_update {timing} {event} ON {table} FOR EACH ROW {body}")

        # 9. Verify restored clean DB passes again
        r_restored = run_guard(repo, base_env, runtime_id)
        check("TRG-03_restored_clean_db_passes", True,
              lambda: (r_restored.returncode == 0, (r_restored.stdout or r_restored.stderr).strip()))

    failed = sum(1 for r in results if not r["passed"])
    print(f"SUMMARY {label}: {len(results)-failed}/{len(results)} PASS, {failed} FAIL")
    if failed:
        sys.exit(1)

if __name__ == "__main__":
    main()
