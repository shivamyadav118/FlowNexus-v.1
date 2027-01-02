-- Phase P-4: Manufacturing MVP & ManufacturingOrderSaga (PostgreSQL 16.14 + H2 compatible)

CREATE TABLE mfg_uoms (
    id          UUID                     PRIMARY KEY,
    tenant_id   UUID                     NOT NULL REFERENCES organizations (tenant_id),
    code        VARCHAR(32)              NOT NULL,
    name        VARCHAR(120)             NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_mfg_uom_tenant_code UNIQUE (tenant_id, code)
);

CREATE TABLE mfg_products (
    id           UUID                     PRIMARY KEY,
    tenant_id    UUID                     NOT NULL REFERENCES organizations (tenant_id),
    sku          VARCHAR(64)              NOT NULL,
    name         VARCHAR(200)             NOT NULL,
    product_type VARCHAR(32)              NOT NULL,
    uom_code     VARCHAR(32)              NOT NULL,
    active       BOOLEAN                  NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_mfg_product_tenant_sku UNIQUE (tenant_id, sku),
    CONSTRAINT chk_mfg_product_type CHECK (product_type IN ('RAW_MATERIAL', 'FINISHED_GOOD', 'SUB_ASSEMBLY'))
);

CREATE INDEX idx_mfg_products_tenant ON mfg_products (tenant_id, product_type, active);

CREATE TABLE mfg_boms (
    id                   UUID                     PRIMARY KEY,
    tenant_id            UUID                     NOT NULL REFERENCES organizations (tenant_id),
    finished_product_id  UUID                     NOT NULL REFERENCES mfg_products (id),
    component_product_id UUID                     NOT NULL REFERENCES mfg_products (id),
    qty_per_unit         BIGINT                   NOT NULL,
    version              INTEGER                  NOT NULL DEFAULT 1,
    active               BOOLEAN                  NOT NULL DEFAULT TRUE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_mfg_bom_item UNIQUE (tenant_id, finished_product_id, component_product_id, version),
    CONSTRAINT chk_mfg_bom_qty CHECK (qty_per_unit > 0)
);

CREATE INDEX idx_mfg_boms_finished ON mfg_boms (tenant_id, finished_product_id, active);

CREATE TABLE mfg_sales_orders (
    id              UUID                     PRIMARY KEY,
    tenant_id       UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id UUID                     NOT NULL REFERENCES organizations (id),
    order_number    VARCHAR(64)              NOT NULL,
    customer_name   VARCHAR(200)             NOT NULL,
    product_id      UUID                     NOT NULL REFERENCES mfg_products (id),
    ordered_qty     BIGINT                   NOT NULL,
    dispatched_qty  BIGINT                   NOT NULL DEFAULT 0,
    status          VARCHAR(40)              NOT NULL,
    idempotency_key VARCHAR(128),
    created_by      UUID                     NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_mfg_so_number UNIQUE (tenant_id, order_number),
    CONSTRAINT uq_mfg_so_idem UNIQUE (tenant_id, idempotency_key),
    CONSTRAINT chk_mfg_so_qty CHECK (ordered_qty > 0 AND dispatched_qty >= 0 AND dispatched_qty <= ordered_qty)
);

CREATE INDEX idx_mfg_so_tenant_status ON mfg_sales_orders (tenant_id, status);

CREATE TABLE mfg_order_sagas (
    id                   UUID                     PRIMARY KEY,
    tenant_id            UUID                     NOT NULL REFERENCES organizations (tenant_id),
    sales_order_id       UUID                     NOT NULL REFERENCES mfg_sales_orders (id),
    correlation_id       VARCHAR(128)             NOT NULL,
    workflow_instance_id UUID,
    state                VARCHAR(48)              NOT NULL,
    rework_count         INTEGER                  NOT NULL DEFAULT 0,
    max_rework           INTEGER                  NOT NULL DEFAULT 3,
    last_error           TEXT,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_mfg_saga_order UNIQUE (tenant_id, sales_order_id),
    CONSTRAINT uq_mfg_saga_corr UNIQUE (tenant_id, correlation_id)
);

CREATE INDEX idx_mfg_saga_tenant_state ON mfg_order_sagas (tenant_id, state);

CREATE TABLE mfg_inventory_ledger (
    id            UUID                     PRIMARY KEY,
    tenant_id     UUID                     NOT NULL REFERENCES organizations (tenant_id),
    product_id    UUID                     NOT NULL REFERENCES mfg_products (id),
    available_qty BIGINT                   NOT NULL DEFAULT 0,
    reserved_qty  BIGINT                   NOT NULL DEFAULT 0,
    version       BIGINT                   NOT NULL DEFAULT 0,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_mfg_ledger_product UNIQUE (tenant_id, product_id),
    CONSTRAINT chk_mfg_ledger_nonneg CHECK (available_qty >= 0 AND reserved_qty >= 0)
);

CREATE TABLE mfg_inventory_ledger_entries (
    id             UUID                     PRIMARY KEY,
    tenant_id      UUID                     NOT NULL REFERENCES organizations (tenant_id),
    product_id     UUID                     NOT NULL REFERENCES mfg_products (id),
    entry_type     VARCHAR(40)              NOT NULL,
    qty_delta      BIGINT                   NOT NULL,
    reference_type VARCHAR(48)              NOT NULL,
    reference_id   UUID                     NOT NULL,
    lot_number     VARCHAR(64),
    created_by     UUID                     NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_mfg_ledger_entries_prod ON mfg_inventory_ledger_entries (tenant_id, product_id, created_at);

CREATE TABLE mfg_stock_reservations (
    id             UUID                     PRIMARY KEY,
    tenant_id      UUID                     NOT NULL REFERENCES organizations (tenant_id),
    sales_order_id UUID                     NOT NULL REFERENCES mfg_sales_orders (id),
    saga_id        UUID                     NOT NULL REFERENCES mfg_order_sagas (id),
    product_id     UUID                     NOT NULL REFERENCES mfg_products (id),
    reserved_qty   BIGINT                   NOT NULL,
    consumed_qty   BIGINT                   NOT NULL DEFAULT 0,
    status         VARCHAR(32)              NOT NULL,
    expires_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_mfg_res_qty CHECK (reserved_qty > 0 AND consumed_qty >= 0 AND consumed_qty <= reserved_qty),
    CONSTRAINT chk_mfg_res_status CHECK (status IN ('ACTIVE', 'CONSUMED', 'RELEASED', 'EXPIRED'))
);

CREATE INDEX idx_mfg_res_saga ON mfg_stock_reservations (tenant_id, saga_id, status);
CREATE INDEX idx_mfg_res_expiry ON mfg_stock_reservations (status, expires_at);

CREATE TABLE mfg_purchase_requisitions (
    id                   UUID                     PRIMARY KEY,
    tenant_id            UUID                     NOT NULL REFERENCES organizations (tenant_id),
    sales_order_id       UUID                     NOT NULL REFERENCES mfg_sales_orders (id),
    saga_id              UUID                     NOT NULL REFERENCES mfg_order_sagas (id),
    product_id           UUID                     NOT NULL REFERENCES mfg_products (id),
    requested_qty        BIGINT                   NOT NULL,
    received_qty         BIGINT                   NOT NULL DEFAULT 0,
    status               VARCHAR(32)              NOT NULL,
    workflow_instance_id UUID,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_mfg_pr_qty CHECK (requested_qty > 0 AND received_qty >= 0)
);

CREATE INDEX idx_mfg_pr_saga ON mfg_purchase_requisitions (tenant_id, saga_id, status);

CREATE TABLE mfg_goods_receipts (
    id                      UUID                     PRIMARY KEY,
    tenant_id               UUID                     NOT NULL REFERENCES organizations (tenant_id),
    purchase_requisition_id UUID                     NOT NULL REFERENCES mfg_purchase_requisitions (id),
    product_id              UUID                     NOT NULL REFERENCES mfg_products (id),
    received_qty            BIGINT                   NOT NULL,
    receipt_reference_no    VARCHAR(128)             NOT NULL,
    lot_number              VARCHAR(64),
    received_by             UUID                     NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_mfg_grn_ref UNIQUE (tenant_id, receipt_reference_no),
    CONSTRAINT chk_mfg_grn_qty CHECK (received_qty > 0)
);

CREATE TABLE mfg_work_orders (
    id                   UUID                     PRIMARY KEY,
    tenant_id            UUID                     NOT NULL REFERENCES organizations (tenant_id),
    sales_order_id       UUID                     NOT NULL REFERENCES mfg_sales_orders (id),
    saga_id              UUID                     NOT NULL REFERENCES mfg_order_sagas (id),
    product_id           UUID                     NOT NULL REFERENCES mfg_products (id),
    department_id        UUID,
    team_id              UUID,
    target_qty           BIGINT                   NOT NULL,
    completed_qty        BIGINT                   NOT NULL DEFAULT 0,
    status               VARCHAR(32)              NOT NULL,
    is_rework            BOOLEAN                  NOT NULL DEFAULT FALSE,
    parent_work_order_id UUID,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_mfg_wo_qty CHECK (target_qty > 0 AND completed_qty >= 0)
);

CREATE INDEX idx_mfg_wo_saga ON mfg_work_orders (tenant_id, saga_id, status);

CREATE TABLE mfg_production_batches (
    id                      UUID                     PRIMARY KEY,
    tenant_id               UUID                     NOT NULL REFERENCES organizations (tenant_id),
    work_order_id           UUID                     NOT NULL REFERENCES mfg_work_orders (id),
    batch_number            VARCHAR(64)              NOT NULL,
    input_qty               BIGINT                   NOT NULL,
    good_qty                BIGINT                   NOT NULL,
    scrap_qty               BIGINT                   NOT NULL DEFAULT 0,
    rework_qty              BIGINT                   NOT NULL DEFAULT 0,
    status                  VARCHAR(32)              NOT NULL,
    qc_workflow_instance_id UUID,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_mfg_batch_num UNIQUE (tenant_id, batch_number),
    CONSTRAINT chk_mfg_batch_yield CHECK (input_qty > 0 AND good_qty >= 0 AND scrap_qty >= 0 AND rework_qty >= 0 AND input_qty = good_qty + scrap_qty + rework_qty)
);

CREATE INDEX idx_mfg_batch_wo ON mfg_production_batches (tenant_id, work_order_id, status);

CREATE TABLE mfg_qc_inspections (
    id                   UUID                     PRIMARY KEY,
    tenant_id            UUID                     NOT NULL REFERENCES organizations (tenant_id),
    batch_id             UUID                     NOT NULL REFERENCES mfg_production_batches (id),
    work_order_id        UUID                     NOT NULL REFERENCES mfg_work_orders (id),
    workflow_instance_id UUID,
    outcome              VARCHAR(24)              NOT NULL,
    inspected_qty        BIGINT                   NOT NULL,
    notes                TEXT,
    inspected_by         UUID                     NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_mfg_qc_outcome CHECK (outcome IN ('PASS', 'REWORK', 'FAIL'))
);

CREATE TABLE mfg_finished_goods_lots (
    id                      UUID                     PRIMARY KEY,
    tenant_id               UUID                     NOT NULL REFERENCES organizations (tenant_id),
    product_id              UUID                     NOT NULL REFERENCES mfg_products (id),
    work_order_id           UUID                     NOT NULL REFERENCES mfg_work_orders (id),
    batch_id                UUID                     NOT NULL REFERENCES mfg_production_batches (id),
    qc_inspection_id        UUID                     NOT NULL REFERENCES mfg_qc_inspections (id),
    lot_number              VARCHAR(64)              NOT NULL,
    raw_material_lots_json  TEXT,
    available_qty           BIGINT                   NOT NULL,
    dispatched_qty          BIGINT                   NOT NULL DEFAULT 0,
    status                  VARCHAR(32)              NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_mfg_fg_lot UNIQUE (tenant_id, lot_number),
    CONSTRAINT chk_mfg_fg_qty CHECK (available_qty >= 0 AND dispatched_qty >= 0)
);

CREATE INDEX idx_mfg_fg_prod_status ON mfg_finished_goods_lots (tenant_id, product_id, status);

CREATE TABLE mfg_dispatch_orders (
    id                      UUID                     PRIMARY KEY,
    tenant_id               UUID                     NOT NULL REFERENCES organizations (tenant_id),
    sales_order_id          UUID                     NOT NULL REFERENCES mfg_sales_orders (id),
    finished_goods_lot_id   UUID                     NOT NULL REFERENCES mfg_finished_goods_lots (id),
    dispatch_qty            BIGINT                   NOT NULL,
    carrier_ref             VARCHAR(128),
    dispatch_idempotency_key VARCHAR(128)            NOT NULL,
    status                  VARCHAR(32)              NOT NULL,
    dispatched_by           UUID                     NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_mfg_dispatch_idem UNIQUE (tenant_id, dispatch_idempotency_key),
    CONSTRAINT chk_mfg_dispatch_qty CHECK (dispatch_qty > 0)
);

CREATE INDEX idx_mfg_dispatch_so ON mfg_dispatch_orders (tenant_id, sales_order_id);
