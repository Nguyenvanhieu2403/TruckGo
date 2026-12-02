-- Sprint 9: every vehicle of a multi-vehicle order runs its own trip (progress, GPS, proof photos, delivery code).
-- The lead vehicle keeps using the order's own status; each other assignment gets one row here.
CREATE TABLE vehicle_legs (
    id                 UUID PRIMARY KEY,
    shipment_id        UUID          NOT NULL REFERENCES shipments (id),
    assignment_id      UUID          NOT NULL UNIQUE REFERENCES shipment_assignments (id),
    driver_id          UUID          NOT NULL,
    vehicle_id         UUID          NOT NULL,
    slot_no            INT           NOT NULL,
    status             VARCHAR(20)   NOT NULL,
    arrived_at         TIMESTAMPTZ,
    picked_up_at       TIMESTAMPTZ,
    started_at         TIMESTAMPTZ,
    delivered_at       TIMESTAMPTZ,
    confirmed_at       TIMESTAMPTZ,
    confirmed_by       UUID,
    confirm_note       VARCHAR(500),
    last_latitude      NUMERIC(9, 6),
    last_longitude     NUMERIC(9, 6),
    last_accuracy      NUMERIC(10, 2),
    last_recorded_at   TIMESTAMPTZ,
    last_received_at   TIMESTAMPTZ,
    sharing_paused     BOOLEAN       NOT NULL DEFAULT FALSE,
    otp_hash           VARCHAR(128),
    otp_expires_at     TIMESTAMPTZ,
    otp_failed         INT           NOT NULL DEFAULT 0,
    otp_max_attempts   INT           NOT NULL DEFAULT 5,
    otp_send_count     INT           NOT NULL DEFAULT 0,
    otp_last_sent_at   TIMESTAMPTZ,
    created_at         TIMESTAMPTZ   NOT NULL,
    updated_at         TIMESTAMPTZ   NOT NULL,
    version            BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT chk_vehicle_legs_status CHECK (status IN ('ASSIGNED', 'ARRIVED', 'PICKED_UP', 'IN_TRANSIT', 'DELIVERED', 'CONFIRMED'))
);
CREATE INDEX idx_vehicle_legs_shipment ON vehicle_legs (shipment_id, slot_no);
CREATE INDEX idx_vehicle_legs_driver ON vehicle_legs (driver_id, created_at DESC);

CREATE TABLE vehicle_leg_locations (
    id           UUID PRIMARY KEY,
    leg_id       UUID          NOT NULL REFERENCES vehicle_legs (id) ON DELETE CASCADE,
    latitude     NUMERIC(9, 6) NOT NULL,
    longitude    NUMERIC(9, 6) NOT NULL,
    accuracy     NUMERIC(10, 2),
    speed        NUMERIC(6, 2),
    heading      NUMERIC(5, 2),
    recorded_at  TIMESTAMPTZ   NOT NULL,
    received_at  TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_vehicle_leg_locations UNIQUE (leg_id, recorded_at)
);
CREATE INDEX idx_vehicle_leg_locations_received ON vehicle_leg_locations (received_at);

-- Proof photos of a vehicle leg are linked like the lead's, tagged with the leg.
ALTER TABLE shipment_milestone_attachments ADD COLUMN leg_id UUID REFERENCES vehicle_legs (id);
