#!/usr/bin/env bash
# US-019-S2-AC11: build a SAMPLE dataset CANDIDATE database from the tracked files of ONE commit.
# SAMPLE/SYNTHETIC, TEST ONLY. Not an approval, not BQT data. Never point it at demo/production.
#
#   MYSQL="docker exec -i bluemoon-db mysql -uroot -pXXX" database/test-env/build_sample_candidate.sh <40-hex commit> <db>_test
#
# Files are read with `git show <commit>:<path>` (exact committed bytes, no working-tree CRLF), hashed, then piped
# to the mysql client with utf8mb4 (us001_seed/us002_seed have no SET NAMES). CREATE DATABASE has no IF NOT EXISTS,
# so an existing database is refused: every build starts empty.
set -euo pipefail
commit=${1:?source commit (40 hex)}
db=${2:?database name ending in _test}
[[ $commit =~ ^[0-9a-f]{40}$ ]] || { echo "commit must be 40 hex" >&2; exit 2; }
[[ $db =~ ^[a-z0-9_]+_test$ ]] || { echo "database must match [a-z0-9_]+_test" >&2; exit 2; }
: "${MYSQL:?set MYSQL to the mysql client command with credentials}"

# docs/user-guide/developer-setup.md order with seed.sql (public demo password hashes) replaced by the TEST-only
# no-login users, then the two migrations that guide does not list
# (us003 needed by US-003 writers; us019 creates audit_logs, which backup reads but does not fingerprint).
RECIPE=(database/schema.sql database/test-env/sample_users_test_only.sql
        database/migrations/us001_household_apartment.sql database/migrations/us001_seed.sql
        database/migrations/us002_residents.sql database/migrations/us002_seed.sql
        database/migrations/us005_fee_types.sql database/migrations/us006_fee_rates.sql
        database/migrations/us007_billing.sql database/migrations/us008_receipts.sql
        database/migrations/us003_resident_version.sql database/migrations/us019_audit_log.sql)

$MYSQL --default-character-set=utf8mb4 -e \
  "CREATE DATABASE \`$db\` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"
echo "# source_commit=$commit"
echo "# recipe=$(IFS=,; echo "${RECIPE[*]}")"
for file in "${RECIPE[@]}"; do
  git show "$commit:$file" > /dev/null   # fail fast if the file is not in that commit
  echo "# file $file sha256=$(git show "$commit:$file" | sha256sum | cut -d' ' -f1) blob=$(git rev-parse "$commit:$file")"
  git show "$commit:$file" | $MYSQL --default-character-set=utf8mb4 "$db"
done
$MYSQL -N -e "SELECT CONCAT('# mysql ', VERSION())"
