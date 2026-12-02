-- Sprint 8: chat images, drivers rating customers, moderated driver reviews, online payment (VNPay).

ALTER TABLE shipment_messages ADD COLUMN attachment_id UUID REFERENCES shipment_attachments (id);
ALTER TABLE shipment_messages DROP CONSTRAINT chk_messages_body;
ALTER TABLE shipment_messages ADD CONSTRAINT chk_messages_body CHECK (length(btrim(body)) > 0 OR attachment_id IS NOT NULL);

-- Drivers rate the customer of an order they carried (same window and once-per-order rule as customer ratings).
CREATE TABLE customer_ratings (
    id          UUID PRIMARY KEY,
    shipment_id UUID        NOT NULL REFERENCES shipments (id),
    customer_id UUID        NOT NULL REFERENCES users (id),
    driver_id   UUID        NOT NULL REFERENCES driver_profiles (id),
    stars       INTEGER     NOT NULL,
    comment     VARCHAR(500),
    hidden      BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ NOT NULL,
    CONSTRAINT chk_customer_ratings_stars CHECK (stars BETWEEN 1 AND 5),
    CONSTRAINT uq_customer_ratings_shipment_driver UNIQUE (shipment_id, driver_id)
);
CREATE INDEX idx_customer_ratings_customer ON customer_ratings (customer_id, created_at DESC);

-- Admins can hide a driver review (abusive or off-topic). Hidden reviews keep their stars out of averages.
ALTER TABLE driver_ratings ADD COLUMN hidden BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE driver_ratings ADD COLUMN hidden_reason VARCHAR(500);
ALTER TABLE driver_ratings ADD COLUMN hidden_by UUID REFERENCES users (id);
ALTER TABLE driver_ratings ADD COLUMN hidden_at TIMESTAMPTZ;
ALTER TABLE driver_ratings ADD CONSTRAINT chk_driver_ratings_hidden CHECK (NOT hidden OR (hidden_reason IS NOT NULL AND hidden_at IS NOT NULL));

-- Online payment attempts. One payment can have several attempts; at most one succeeds (the payment is then PAID).
ALTER TABLE shipment_payments DROP CONSTRAINT chk_payments_method;
ALTER TABLE shipment_payments ADD CONSTRAINT chk_payments_method CHECK (method IS NULL OR method IN ('CASH', 'BANK_TRANSFER', 'ONLINE'));
CREATE TABLE payment_transactions (
    id               UUID PRIMARY KEY,
    payment_id       UUID          NOT NULL REFERENCES shipment_payments (id),
    provider         VARCHAR(20)   NOT NULL,
    txn_ref          VARCHAR(40)   NOT NULL,
    amount           NUMERIC(14,2) NOT NULL,
    status           VARCHAR(20)   NOT NULL,
    provider_txn_no  VARCHAR(64),
    response_code    VARCHAR(10),
    bank_code        VARCHAR(20),
    created_at       TIMESTAMPTZ   NOT NULL,
    updated_at       TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_payment_transactions_ref UNIQUE (provider, txn_ref),
    CONSTRAINT chk_payment_transactions_status CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT chk_payment_transactions_amount CHECK (amount > 0)
);
CREATE INDEX idx_payment_transactions_payment ON payment_transactions (payment_id, created_at DESC);
CREATE UNIQUE INDEX uq_payment_transactions_success ON payment_transactions (payment_id) WHERE status = 'SUCCEEDED';
