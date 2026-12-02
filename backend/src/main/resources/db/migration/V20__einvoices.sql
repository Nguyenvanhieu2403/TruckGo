-- Sprint 9: electronic invoices (VAT) for paid orders. The provider is pluggable (simulated by default).
CREATE TABLE invoice_profiles (
    user_id       UUID PRIMARY KEY REFERENCES users (id),
    buyer_type    VARCHAR(20)  NOT NULL,
    buyer_name    VARCHAR(150),
    company_name  VARCHAR(250),
    tax_code      VARCHAR(20),
    address       VARCHAR(400),
    email         VARCHAR(255),
    auto_issue    BOOLEAN      NOT NULL DEFAULT FALSE,
    updated_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_invoice_profiles_type CHECK (buyer_type IN ('PERSONAL', 'COMPANY')),
    CONSTRAINT chk_invoice_profiles_company CHECK (buyer_type <> 'COMPANY' OR (company_name IS NOT NULL AND tax_code IS NOT NULL AND address IS NOT NULL))
);

CREATE SEQUENCE einvoice_number_seq START 1;

CREATE TABLE einvoices (
    id                 UUID PRIMARY KEY,
    payment_id         UUID          NOT NULL REFERENCES shipment_payments (id),
    shipment_id        UUID          NOT NULL REFERENCES shipments (id),
    customer_id        UUID          NOT NULL REFERENCES users (id),
    status             VARCHAR(20)   NOT NULL,
    provider           VARCHAR(30)   NOT NULL,
    buyer_type         VARCHAR(20)   NOT NULL,
    buyer_name         VARCHAR(150),
    company_name       VARCHAR(250),
    tax_code           VARCHAR(20),
    address            VARCHAR(400),
    email              VARCHAR(255),
    item_name          VARCHAR(300)  NOT NULL,
    amount_before_tax  NUMERIC(14,2) NOT NULL,
    vat_rate           NUMERIC(5,4)  NOT NULL,
    vat_amount         NUMERIC(14,2) NOT NULL,
    total_amount       NUMERIC(14,2) NOT NULL,
    series             VARCHAR(20),
    invoice_no         VARCHAR(20),
    lookup_code        VARCHAR(40),
    provider_ref       VARCHAR(100),
    issued_at          TIMESTAMPTZ,
    failure_reason     VARCHAR(500),
    cancelled_at       TIMESTAMPTZ,
    cancel_reason      VARCHAR(500),
    cancelled_by       UUID REFERENCES users (id),
    created_at         TIMESTAMPTZ   NOT NULL,
    updated_at         TIMESTAMPTZ   NOT NULL,
    version            BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT chk_einvoices_status CHECK (status IN ('PENDING', 'ISSUED', 'FAILED', 'CANCELLED'))
);
-- At most one live invoice per payment; a cancelled one can be replaced.
CREATE UNIQUE INDEX uq_einvoices_payment_live ON einvoices (payment_id) WHERE status <> 'CANCELLED';
CREATE INDEX idx_einvoices_status ON einvoices (status, created_at DESC);
CREATE INDEX idx_einvoices_customer ON einvoices (customer_id, created_at DESC);
