-- US-019-S2-AC11 SAMPLE dataset, TEST ONLY: replaces database/seed.sql in the dataset recipe.
-- seed.sql holds bcrypt hashes of the public demo passwords (README); a TEST dataset must not carry them.
-- These accounts cannot log in: password_hash is not a bcrypt hash, and LOCKED with locked_until NULL is an
-- administrative lock that AuthService refuses before any password check. Never run on demo/production.
-- Fixed ids so the dataset is deterministic. Synthetic names; no real person.
INSERT INTO users (id, username, password_hash, ho_ten, role, trang_thai, so_lan_sai, locked_until) VALUES
    (1, 'sampleadmin', '!test-only-no-login', 'Quan Tri Mau', 'ADMIN', 'LOCKED', 0, NULL),
    (2, 'sampleaccountant', '!test-only-no-login', 'Ke Toan Mau', 'ACCOUNTANT', 'LOCKED', 0, NULL),
    (3, 'sampleresident', '!test-only-no-login', 'Cu Dan Mau', 'RESIDENT', 'LOCKED', 0, NULL);
