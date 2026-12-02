-- Sprint 8: exceptions during a trip (skipped stops, failed delivery and returns, cancellation and driver handover)
-- plus customer disputes and refunds.

-- New statuses: DELIVERY_FAILED (driver could not hand the goods over at the last stop), RETURNING (bringing the goods
-- back to the pickup address) and RETURNED (goods back with the sender; the trip is over).
ALTER TABLE shipments DROP CONSTRAINT chk_shipments_status;
ALTER TABLE shipments ADD CONSTRAINT chk_shipments_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'ASSIGNED', 'DRIVER_ARRIVED', 'PICKED_UP',
    'IN_TRANSIT', 'DELIVERY_FAILED', 'RETURNING', 'RETURNED', 'DELIVERED', 'COMPLETED', 'CANCELLED', 'EXPIRED'));

ALTER TABLE shipments ADD COLUMN delivery_failed_at TIMESTAMPTZ;
ALTER TABLE shipments ADD COLUMN delivery_failure_reason VARCHAR(30);
ALTER TABLE shipments ADD COLUMN delivery_failure_note VARCHAR(500);
ALTER TABLE shipments ADD COLUMN returning_at TIMESTAMPTZ;
ALTER TABLE shipments ADD COLUMN returned_at TIMESTAMPTZ;
ALTER TABLE shipments ADD COLUMN delivery_attempts INT NOT NULL DEFAULT 0;
ALTER TABLE shipments ADD CONSTRAINT chk_shipments_failure_reason CHECK (delivery_failure_reason IS NULL OR delivery_failure_reason IN
    ('RECEIVER_ABSENT', 'RECEIVER_REFUSED', 'WRONG_ADDRESS', 'INACCESSIBLE', 'GOODS_DAMAGED', 'OTHER'));

ALTER TABLE shipments DROP CONSTRAINT chk_shipments_trip_milestones;
ALTER TABLE shipments ADD CONSTRAINT chk_shipments_trip_milestones CHECK (
    (status <> 'DRIVER_ARRIVED' OR driver_arrived_at IS NOT NULL)
    AND (status <> 'PICKED_UP' OR picked_up_at IS NOT NULL)
    AND (status <> 'IN_TRANSIT' OR in_transit_at IS NOT NULL)
    AND (status <> 'DELIVERY_FAILED' OR (delivery_failed_at IS NOT NULL AND delivery_failure_reason IS NOT NULL))
    AND (status <> 'RETURNING' OR returning_at IS NOT NULL)
    AND (status <> 'RETURNED' OR returned_at IS NOT NULL)
    AND (status <> 'DELIVERED' OR delivered_at IS NOT NULL)
    AND (status <> 'COMPLETED' OR completed_at IS NOT NULL));

ALTER TABLE shipments DROP CONSTRAINT chk_shipments_assignment;
ALTER TABLE shipments ADD CONSTRAINT chk_shipments_assignment CHECK (
    (status IN ('DRAFT', 'PUBLISHED') AND assigned_driver_id IS NULL AND assigned_vehicle_id IS NULL AND assigned_at IS NULL)
    OR (status IN ('ASSIGNED', 'DRIVER_ARRIVED', 'PICKED_UP', 'IN_TRANSIT', 'DELIVERY_FAILED', 'RETURNING', 'RETURNED', 'DELIVERED', 'COMPLETED')
        AND assigned_driver_id IS NOT NULL AND assigned_vehicle_id IS NOT NULL AND assigned_at IS NOT NULL)
    OR status IN ('CANCELLED', 'EXPIRED'));

-- Skipped intermediate stops keep why and when.
ALTER TABLE shipment_stop_progress ADD COLUMN skip_reason VARCHAR(30);
ALTER TABLE shipment_stop_progress ADD COLUMN skipped_at TIMESTAMPTZ;
ALTER TABLE shipment_stop_progress ADD CONSTRAINT chk_stop_progress_skip CHECK (status <> 'SKIPPED' OR (skip_reason IS NOT NULL AND skipped_at IS NOT NULL));

-- Proof photos for a failed delivery and for the return.
ALTER TABLE shipment_attachments DROP CONSTRAINT chk_shipment_attachments_type;
ALTER TABLE shipment_attachments ADD CONSTRAINT chk_shipment_attachments_type
    CHECK (file_type IN ('GOODS_PHOTO', 'PICKUP_PHOTO', 'DELIVERY_PHOTO', 'INCIDENT_PHOTO', 'FAILED_DELIVERY_PHOTO', 'RETURN_PHOTO', 'CHAT_IMAGE', 'DISPUTE_PHOTO'));
ALTER TABLE shipment_milestone_attachments DROP CONSTRAINT chk_milestone_attachments_milestone;
ALTER TABLE shipment_milestone_attachments ADD CONSTRAINT chk_milestone_attachments_milestone
    CHECK (milestone IN ('PICKUP', 'DELIVERY', 'FAILED_DELIVERY', 'RETURN'));

-- Customer complaints about an order, resolved by an admin (optionally with a refund).
CREATE TABLE disputes (
    id               UUID PRIMARY KEY,
    shipment_id      UUID          NOT NULL REFERENCES shipments (id),
    customer_id      UUID          NOT NULL REFERENCES users (id),
    category         VARCHAR(30)   NOT NULL,
    description      VARCHAR(2000) NOT NULL,
    status           VARCHAR(20)   NOT NULL,
    resolution       VARCHAR(2000),
    refund_id        UUID,
    resolved_by      UUID REFERENCES users (id),
    resolved_at      TIMESTAMPTZ,
    created_at       TIMESTAMPTZ   NOT NULL,
    updated_at       TIMESTAMPTZ   NOT NULL,
    version          BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT chk_disputes_category CHECK (category IN ('DAMAGED_GOODS', 'LOST_GOODS', 'LATE_DELIVERY', 'OVERCHARGED', 'DRIVER_BEHAVIOR', 'PAYMENT', 'OTHER')),
    CONSTRAINT chk_disputes_status CHECK (status IN ('OPEN', 'IN_REVIEW', 'RESOLVED', 'REJECTED')),
    CONSTRAINT chk_disputes_closed CHECK ((status IN ('RESOLVED', 'REJECTED')) = (resolved_at IS NOT NULL AND resolution IS NOT NULL))
);
CREATE INDEX idx_disputes_status ON disputes (status, created_at);
CREATE INDEX idx_disputes_shipment ON disputes (shipment_id);
-- At most one open complaint per order at a time.
CREATE UNIQUE INDEX uq_disputes_open_per_shipment ON disputes (shipment_id) WHERE status IN ('OPEN', 'IN_REVIEW');

CREATE TABLE dispute_attachments (
    dispute_id    UUID NOT NULL REFERENCES disputes (id),
    attachment_id UUID NOT NULL REFERENCES shipment_attachments (id),
    PRIMARY KEY (dispute_id, attachment_id)
);

-- Money given back to a customer for a paid order. The sum never exceeds what was paid (enforced in the service under
-- the payment row lock).
CREATE TABLE payment_refunds (
    id                 UUID PRIMARY KEY,
    payment_id         UUID          NOT NULL REFERENCES shipment_payments (id),
    shipment_id        UUID          NOT NULL REFERENCES shipments (id),
    amount             NUMERIC(14,2) NOT NULL,
    method             VARCHAR(20)   NOT NULL,
    reference          VARCHAR(100),
    reason             VARCHAR(500)  NOT NULL,
    driver_deduction   NUMERIC(14,2) NOT NULL DEFAULT 0,
    dispute_id         UUID REFERENCES disputes (id),
    created_by         UUID          NOT NULL REFERENCES users (id),
    created_at         TIMESTAMPTZ   NOT NULL,
    CONSTRAINT chk_refunds_amount CHECK (amount > 0 AND driver_deduction >= 0 AND driver_deduction <= amount),
    CONSTRAINT chk_refunds_method CHECK (method IN ('CASH', 'BANK_TRANSFER'))
);
CREATE INDEX idx_refunds_payment ON payment_refunds (payment_id);
ALTER TABLE disputes ADD CONSTRAINT fk_disputes_refund FOREIGN KEY (refund_id) REFERENCES payment_refunds (id);
