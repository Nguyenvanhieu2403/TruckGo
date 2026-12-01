-- Sprint 8: driver/vehicle documents for admin review, and profile photos.

CREATE TABLE driver_documents (
    id                UUID PRIMARY KEY,
    driver_profile_id UUID         NOT NULL REFERENCES driver_profiles (id),
    vehicle_id        UUID REFERENCES vehicles (id) ON DELETE CASCADE,
    doc_type          VARCHAR(30)  NOT NULL,
    file_key          VARCHAR(255) NOT NULL,
    file_name         VARCHAR(255) NOT NULL,
    content_type      VARCHAR(50)  NOT NULL,
    file_size         BIGINT       NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_driver_documents_key UNIQUE (file_key),
    CONSTRAINT chk_driver_documents_type CHECK (doc_type IN ('LICENSE_FRONT', 'LICENSE_BACK', 'ID_CARD_FRONT', 'ID_CARD_BACK',
        'VEHICLE_REGISTRATION', 'VEHICLE_INSPECTION', 'VEHICLE_INSURANCE', 'VEHICLE_PHOTO')),
    -- Driver documents have no vehicle; vehicle documents always have one.
    CONSTRAINT chk_driver_documents_scope CHECK ((doc_type LIKE 'VEHICLE_%') = (vehicle_id IS NOT NULL)),
    CONSTRAINT chk_driver_documents_size CHECK (file_size > 0)
);
-- One current file per slot (a replacement deletes the previous row in the same transaction).
CREATE UNIQUE INDEX uq_driver_documents_driver_slot ON driver_documents (driver_profile_id, doc_type) WHERE vehicle_id IS NULL;
CREATE UNIQUE INDEX uq_driver_documents_vehicle_slot ON driver_documents (vehicle_id, doc_type) WHERE vehicle_id IS NOT NULL;

ALTER TABLE users ADD COLUMN avatar_key VARCHAR(255);
ALTER TABLE users ADD COLUMN avatar_content_type VARCHAR(50);
ALTER TABLE users ADD COLUMN avatar_updated_at TIMESTAMPTZ;

ALTER TABLE storage_deletion_tasks DROP CONSTRAINT chk_storage_deletion_reason;
ALTER TABLE storage_deletion_tasks ADD CONSTRAINT chk_storage_deletion_reason CHECK (reason IN ('ATTACHMENT_DELETED', 'DRAFT_DELETED',
    'SHIPMENT_CANCELLED', 'UPLOAD_COMPENSATION', 'ORPHAN', 'DOCUMENT_REPLACED', 'AVATAR_REPLACED'));
