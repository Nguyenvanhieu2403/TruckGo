-- Sprint 9: commission by vehicle type and pickup province, and per-vehicle earnings split for multi-vehicle orders.

CREATE TABLE commission_rules (
    id                UUID PRIMARY KEY,
    vehicle_type_code VARCHAR(40) REFERENCES vehicle_types (code),
    province          VARCHAR(100),
    -- Normalised province (lower case, no accents, no "tinh"/"thanh pho" prefix) used for matching.
    province_key      VARCHAR(100),
    rate              NUMERIC(5,4) NOT NULL,
    active            BOOLEAN      NOT NULL DEFAULT TRUE,
    note              VARCHAR(255),
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_commission_rules_rate CHECK (rate >= 0 AND rate <= 1),
    CONSTRAINT chk_commission_rules_province CHECK ((province IS NULL) = (province_key IS NULL))
);
-- At most one active rule per (vehicle type, province) combination, "any" included.
CREATE UNIQUE INDEX uq_commission_rules_scope ON commission_rules (COALESCE(vehicle_type_code, '*'), COALESCE(province_key, '*')) WHERE active;

-- Which rule priced the commission (NULL = the default rate) and how the earnings were split.
ALTER TABLE shipment_payments ADD COLUMN commission_rule_id UUID REFERENCES commission_rules (id);
ALTER TABLE shipment_payments ADD COLUMN split_mode VARCHAR(20) NOT NULL DEFAULT 'EQUAL';
ALTER TABLE shipment_payments ADD CONSTRAINT chk_payments_split_mode CHECK (split_mode IN ('EQUAL', 'PAYLOAD'));
