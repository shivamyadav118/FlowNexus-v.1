-- V27: Sequential User ID generator (TNT01, TNT02, ...) for Organization Admins (PostgreSQL 16 + H2 compatible)
CREATE SEQUENCE IF NOT EXISTS tenant_user_code_seq START WITH 1 INCREMENT BY 1;
