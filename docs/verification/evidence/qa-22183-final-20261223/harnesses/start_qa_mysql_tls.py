#!/usr/bin/env python3
"""Reusable QA helper: generate fresh TLS certs (SAN=127.0.0.1,localhost) and start isolated RAM-backed MySQL container in WSL2 Docker."""
import argparse
import datetime
import ipaddress
import json
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import time

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID
import pymysql


def generate_tls(tls_dir: Path):
    if tls_dir.exists():
        shutil.rmtree(tls_dir)
    tls_dir.mkdir(parents=True, exist_ok=True)
    now = datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(minutes=5)

    ca_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    ca_name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "BlueMoon-QA-Test-CA")])
    ca_cert = (
        x509.CertificateBuilder()
        .subject_name(ca_name)
        .issuer_name(ca_name)
        .public_key(ca_key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now)
        .not_valid_after(now + datetime.timedelta(days=3))
        .add_extension(x509.BasicConstraints(ca=True, path_length=None), critical=True)
        .sign(ca_key, hashes.SHA256())
    )

    srv_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    srv_name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "127.0.0.1")])
    srv_cert = (
        x509.CertificateBuilder()
        .subject_name(srv_name)
        .issuer_name(ca_name)
        .public_key(srv_key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now)
        .not_valid_after(now + datetime.timedelta(days=3))
        .add_extension(
            x509.SubjectAlternativeName([
                x509.DNSName("localhost"),
                x509.IPAddress(ipaddress.ip_address("127.0.0.1")),
            ]),
            critical=False,
        )
        .sign(ca_key, hashes.SHA256())
    )

    (tls_dir / "ca.pem").write_bytes(ca_cert.public_bytes(serialization.Encoding.PEM))
    (tls_dir / "server-cert.pem").write_bytes(srv_cert.public_bytes(serialization.Encoding.PEM))
    (tls_dir / "server-key.pem").write_bytes(
        srv_key.private_bytes(
            serialization.Encoding.PEM,
            serialization.PrivateFormat.TraditionalOpenSSL,
            serialization.NoEncryption(),
        )
    )
    for p in tls_dir.iterdir():
        os.chmod(p, 0o644)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--image", required=True, choices=["mysql:8.0", "mysql:8.4.0"])
    ap.add_argument("--port", type=int, required=True)
    ap.add_argument("--label", required=True)
    ap.add_argument("--scratch-wsl", type=Path, required=True)
    args = ap.parse_args()

    container = f"qa_mysql_{args.label}"
    subprocess.run(["docker", "rm", "-f", container], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    tls_dir = args.scratch_wsl / f"tls_{args.label}"
    generate_tls(tls_dir)
    # Copy certs into /tmp inside WSL Linux filesystem so MySQL user (uid 999) has clean POSIX permissions (0600 on server-key.pem)
    linux_tls = Path(f"/tmp/qa_tls_{args.label}")
    if linux_tls.exists():
        shutil.rmtree(linux_tls)
    shutil.copytree(tls_dir, linux_tls)
    os.chmod(linux_tls, 0o755)
    os.chmod(linux_tls / "ca.pem", 0o644)
    os.chmod(linux_tls / "server-cert.pem", 0o644)
    os.chmod(linux_tls / "server-key.pem", 0o644)

    root_pw = "QaRoot!" + secrets.token_hex(12)
    cmd = [
        "docker", "run", "-d", "--rm",
        "--name", container,
        "--network", "host",
        "--tmpfs", "/var/lib/mysql:rw,size=1g",
        "-v", f"{linux_tls}:/etc/mysql-tls:ro",
        "-e", f"MYSQL_ROOT_PASSWORD={root_pw}",
        "-e", "MYSQL_ROOT_HOST=%",
        args.image,
        "--bind-address=0.0.0.0",
        f"--port={args.port}",
        f"--socket=/tmp/{container}.sock",
        "--mysqlx=OFF",
        "--innodb-flush-log-at-trx-commit=0",
        "--sync-binlog=0",
        "--skip-log-bin",
        "--max-connections=300",
        "--ssl-ca=/etc/mysql-tls/ca.pem",
        "--ssl-cert=/etc/mysql-tls/server-cert.pem",
        "--ssl-key=/etc/mysql-tls/server-key.pem",
        "--require-secure-transport=ON",
    ]
    cid = subprocess.check_output(cmd, text=True).strip()

    deadline = time.time() + 75
    version = None
    cipher = None
    last_err = None
    while time.time() < deadline:
        try:
            with pymysql.connect(
                host="127.0.0.1",
                port=args.port,
                user="root",
                password=root_pw,
                autocommit=True,
                connect_timeout=3,
                ssl={"ca": str(tls_dir / "ca.pem"), "check_hostname": True},
            ) as conn:
                with conn.cursor() as cur:
                    cur.execute("SELECT VERSION(), @@require_secure_transport")
                    version, req_tls = cur.fetchone()
                    assert int(req_tls) == 1, f"require_secure_transport={req_tls}"
                    cur.execute("SHOW STATUS LIKE 'Ssl_cipher'")
                    cipher = cur.fetchone()[1]
                    cur.execute("CREATE USER IF NOT EXISTS 'root'@'127.0.0.1' IDENTIFIED BY %s REQUIRE SSL", (root_pw,))
                    cur.execute("ALTER USER 'root'@'127.0.0.1' IDENTIFIED BY %s REQUIRE SSL", (root_pw,))
                    cur.execute("GRANT ALL PRIVILEGES ON *.* TO 'root'@'127.0.0.1' WITH GRANT OPTION")
                    cur.execute("FLUSH PRIVILEGES")
            break
        except Exception as exc:
            last_err = f"{type(exc).__name__}: {exc}"
            time.sleep(1.0)

    if not version:
        logs = subprocess.run(["docker", "logs", "--tail", "50", container], capture_output=True, text=True).stdout
        raise RuntimeError(f"Container {container} did not become ready ({last_err}). Logs:\n{logs}")

    meta = {
        "container": container,
        "cid": cid[:12],
        "image": args.image,
        "port": args.port,
        "mysql_version": version,
        "ssl_cipher": cipher,
        "ca_wsl": str(tls_dir / "ca.pem"),
        "root_user": "root",
        "root_password": root_pw,
    }
    meta_path = args.scratch_wsl / f"mysql_{args.label}.json"
    meta_path.write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({k: v for k, v in meta.items() if k != "root_password"}))


if __name__ == "__main__":
    main()
