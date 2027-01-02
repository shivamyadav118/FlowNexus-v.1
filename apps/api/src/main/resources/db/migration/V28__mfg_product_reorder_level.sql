-- V28: Configurable per-SKU inventory reorder level (PostgreSQL 16.14 + H2 compatible)
ALTER TABLE mfg_products ADD COLUMN reorder_level BIGINT NOT NULL DEFAULT 0;
ALTER TABLE mfg_products ADD CONSTRAINT chk_mfg_product_reorder_nonneg CHECK (reorder_level >= 0);
