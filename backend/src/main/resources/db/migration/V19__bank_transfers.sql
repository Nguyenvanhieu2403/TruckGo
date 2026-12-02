-- Sprint 9: incoming bank transfers reported by SePay's webhook, matched automatically to orders by
-- "<prefix> <order code>" and amount; anything that does not match waits for an admin.
CREATE TABLE bank_transfers (
    id                UUID PRIMARY KEY,
    provider          VARCHAR(20)   NOT NULL,
    provider_txn_id   VARCHAR(64)   NOT NULL,
    bank              VARCHAR(60),
    account_number    VARCHAR(40),
    transaction_date  VARCHAR(30),
    amount            NUMERIC(14,2) NOT NULL,
    content           VARCHAR(500),
    reference_code    VARCHAR(100),
    status            VARCHAR(20)   NOT NULL,
    payment_id        UUID REFERENCES shipment_payments (id),
    note              VARCHAR(500),
    received_at       TIMESTAMPTZ   NOT NULL,
    resolved_by       UUID REFERENCES users (id),
    resolved_at       TIMESTAMPTZ,
    CONSTRAINT uq_bank_transfers_provider_txn UNIQUE (provider, provider_txn_id),
    CONSTRAINT chk_bank_transfers_status CHECK (status IN ('MATCHED', 'UNMATCHED', 'IGNORED', 'RESOLVED'))
);
CREATE INDEX idx_bank_transfers_status ON bank_transfers (status, received_at DESC);
