-- Phase 9 security hardening: durable brute-force throttling.
-- Only a SHA-256 scope key is stored; raw usernames, IP addresses and passwords are never persisted here.
CREATE TABLE auth_login_attempts (
    scope_hash VARCHAR(64) PRIMARY KEY,
    failures INTEGER NOT NULL CHECK (failures BETWEEN 0 AND 1000000),
    first_failed_at TIMESTAMPTZ NOT NULL,
    last_failed_at TIMESTAMPTZ NOT NULL,
    blocked_until TIMESTAMPTZ,
    CHECK (last_failed_at >= first_failed_at)
);
CREATE INDEX auth_login_attempts_blocked_idx ON auth_login_attempts(blocked_until) WHERE blocked_until IS NOT NULL;
CREATE INDEX auth_login_attempts_last_failed_idx ON auth_login_attempts(last_failed_at);
