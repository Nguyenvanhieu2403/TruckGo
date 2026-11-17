-- Payments, platform commission, driver wallets (ledger), payouts, reconciliation and per-order chat.
-- Money is whole VND in NUMERIC(14,0).

-- ---------------------------------------------------------------- payment of a completed order
-- One row per order, created when the order becomes COMPLETED. The commission rate is a snapshot.
CREATE TABLE shipment_payments (
    id                  UUID PRIMARY KEY,
    shipment_id         UUID          NOT NULL REFERENCES shipments (id),
    customer_id         UUID          NOT NULL REFERENCES users (id),
    amount              NUMERIC(14,0) NOT NULL,
    commission_rate     NUMERIC(5,4)  NOT NULL,
    commission_amount   NUMERIC(14,0) NOT NULL,
    status              VARCHAR(30)   NOT NULL,
    method              VARCHAR(20),
    transfer_reference  VARCHAR(100),
    rejection_reason    VARCHAR(500),
    reported_at         TIMESTAMPTZ,
    paid_at             TIMESTAMPTZ,
    confirmed_by        UUID REFERENCES users (id),
    collected_by_driver UUID REFERENCES driver_profiles (id),
    created_at          TIMESTAMPTZ   NOT NULL,
    updated_at          TIMESTAMPTZ   NOT NULL,
    version             BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT uq_shipment_payments_shipment UNIQUE (shipment_id),
    CONSTRAINT chk_payments_amount CHECK (amount >= 0 AND commission_amount >= 0 AND commission_amount <= amount),
    CONSTRAINT chk_payments_rate CHECK (commission_rate >= 0 AND commission_rate <= 1),
    CONSTRAINT chk_payments_status CHECK (status IN ('PENDING', 'AWAITING_CONFIRMATION', 'PAID')),
    CONSTRAINT chk_payments_method CHECK (method IS NULL OR method IN ('CASH', 'BANK_TRANSFER')),
    CONSTRAINT chk_payments_paid CHECK ((status = 'PAID') = (paid_at IS NOT NULL) AND (status <> 'PAID' OR method IS NOT NULL)),
    CONSTRAINT chk_payments_reported CHECK (status <> 'AWAITING_CONFIRMATION' OR (method = 'BANK_TRANSFER' AND transfer_reference IS NOT NULL))
);
CREATE INDEX idx_shipment_payments_status ON shipment_payments (status, created_at);
CREATE INDEX idx_shipment_payments_paid ON shipment_payments (paid_at) WHERE paid_at IS NOT NULL;

-- Orders completed before this migration owe their agreed price with the default 10% commission.
INSERT INTO shipment_payments (id, shipment_id, customer_id, amount, commission_rate, commission_amount, status, created_at, updated_at)
SELECT gen_random_uuid(), s.id, s.customer_id, ROUND(s.estimated_price), 0.1000, ROUND(ROUND(s.estimated_price) * 0.1), 'PENDING', now(), now()
  FROM shipments s
 WHERE s.status = 'COMPLETED' AND s.estimated_price IS NOT NULL;
UPDATE shipments SET final_price = estimated_price WHERE status = 'COMPLETED' AND final_price IS NULL AND estimated_price IS NOT NULL;

-- ---------------------------------------------------------------- payouts to drivers
CREATE TABLE driver_payouts (
    id                UUID PRIMARY KEY,
    driver_id         UUID          NOT NULL REFERENCES driver_profiles (id),
    amount            NUMERIC(14,0) NOT NULL,
    bank_name         VARCHAR(100)  NOT NULL,
    account_number    VARCHAR(30)   NOT NULL,
    account_holder    VARCHAR(100)  NOT NULL,
    status            VARCHAR(20)   NOT NULL,
    transfer_reference VARCHAR(100),
    rejection_reason  VARCHAR(500),
    requested_at      TIMESTAMPTZ   NOT NULL,
    processed_at      TIMESTAMPTZ,
    processed_by      UUID REFERENCES users (id),
    version           BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT chk_payouts_amount CHECK (amount > 0),
    CONSTRAINT chk_payouts_status CHECK (status IN ('REQUESTED', 'PAID', 'REJECTED', 'CANCELLED')),
    CONSTRAINT chk_payouts_processed CHECK ((status = 'REQUESTED') = (processed_at IS NULL)),
    CONSTRAINT chk_payouts_paid CHECK (status <> 'PAID' OR transfer_reference IS NOT NULL),
    CONSTRAINT chk_payouts_rejected CHECK (status <> 'REJECTED' OR rejection_reason IS NOT NULL)
);
CREATE INDEX idx_driver_payouts_driver ON driver_payouts (driver_id, requested_at DESC);
CREATE INDEX idx_driver_payouts_status ON driver_payouts (status, requested_at);
-- At most one open request per driver.
CREATE UNIQUE INDEX uq_driver_payouts_open ON driver_payouts (driver_id) WHERE status = 'REQUESTED';

-- ---------------------------------------------------------------- driver wallet ledger (append-only)
-- Balance = SUM(amount). Positive: the platform owes the driver; negative: the driver owes the platform
-- (commission on cash the driver collected).
CREATE TABLE wallet_entries (
    id          UUID PRIMARY KEY,
    driver_id   UUID          NOT NULL REFERENCES driver_profiles (id),
    entry_type  VARCHAR(30)   NOT NULL,
    amount      NUMERIC(14,0) NOT NULL,
    shipment_id UUID REFERENCES shipments (id),
    payout_id   UUID REFERENCES driver_payouts (id),
    note        VARCHAR(500),
    created_by  UUID REFERENCES users (id),
    created_at  TIMESTAMPTZ   NOT NULL,
    CONSTRAINT chk_wallet_type CHECK (entry_type IN ('EARNING', 'CASH_COLLECTED', 'PAYOUT', 'DEPOSIT', 'ADJUSTMENT')),
    CONSTRAINT chk_wallet_amount CHECK (amount <> 0),
    CONSTRAINT chk_wallet_sign CHECK (
        (entry_type = 'EARNING' AND amount > 0) OR (entry_type = 'CASH_COLLECTED' AND amount < 0) OR
        (entry_type = 'PAYOUT' AND amount < 0) OR (entry_type = 'DEPOSIT' AND amount > 0) OR entry_type = 'ADJUSTMENT'),
    CONSTRAINT chk_wallet_links CHECK (
        (entry_type IN ('EARNING', 'CASH_COLLECTED')) = (shipment_id IS NOT NULL) AND (entry_type = 'PAYOUT') = (payout_id IS NOT NULL))
);
-- Settling one order can never be booked twice for the same driver.
CREATE UNIQUE INDEX uq_wallet_shipment_entry ON wallet_entries (driver_id, shipment_id, entry_type) WHERE shipment_id IS NOT NULL;
CREATE UNIQUE INDEX uq_wallet_payout_entry ON wallet_entries (payout_id) WHERE payout_id IS NOT NULL;
CREATE INDEX idx_wallet_entries_driver ON wallet_entries (driver_id, created_at DESC);
CREATE INDEX idx_wallet_entries_created ON wallet_entries (created_at);

-- ---------------------------------------------------------------- chat per order
CREATE TABLE shipment_messages (
    id             UUID PRIMARY KEY,
    shipment_id    UUID          NOT NULL REFERENCES shipments (id),
    sender_user_id UUID          NOT NULL REFERENCES users (id),
    sender_role    VARCHAR(20)   NOT NULL,
    body           VARCHAR(1000) NOT NULL,
    created_at     TIMESTAMPTZ   NOT NULL,
    CONSTRAINT chk_messages_role CHECK (sender_role IN ('CUSTOMER', 'DRIVER')),
    CONSTRAINT chk_messages_body CHECK (length(btrim(body)) > 0)
);
CREATE INDEX idx_shipment_messages_shipment ON shipment_messages (shipment_id, created_at);
CREATE INDEX idx_shipment_messages_sender ON shipment_messages (sender_user_id, created_at);

CREATE TABLE shipment_chat_reads (
    shipment_id  UUID        NOT NULL REFERENCES shipments (id),
    user_id      UUID        NOT NULL REFERENCES users (id),
    last_read_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (shipment_id, user_id)
);
