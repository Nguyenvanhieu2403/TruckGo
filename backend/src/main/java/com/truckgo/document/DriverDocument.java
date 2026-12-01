package com.truckgo.document;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "driver_documents")
public class DriverDocument {
    @Id private UUID id;
    @Column(name = "driver_profile_id", nullable = false, updatable = false) private UUID driverProfileId;
    @Column(name = "vehicle_id", updatable = false) private UUID vehicleId;
    @Enumerated(EnumType.STRING) @Column(name = "doc_type", nullable = false, updatable = false) private DocumentType docType;
    @Column(name = "file_key", nullable = false, updatable = false) private String fileKey;
    @Column(name = "file_name", nullable = false) private String fileName;
    @Column(name = "content_type", nullable = false) private String contentType;
    @Column(name = "file_size", nullable = false) private long fileSize;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    protected DriverDocument() { }

    public DriverDocument(UUID id, UUID driverProfileId, UUID vehicleId, DocumentType docType, String fileKey, String fileName, String contentType, long fileSize, Instant now) {
        this.id = id;
        this.driverProfileId = driverProfileId;
        this.vehicleId = vehicleId;
        this.docType = docType;
        this.fileKey = fileKey;
        this.fileName = fileName;
        this.contentType = contentType;
        this.fileSize = fileSize;
        this.createdAt = now;
    }

    public UUID getId() { return id; }
    public UUID getDriverProfileId() { return driverProfileId; }
    public UUID getVehicleId() { return vehicleId; }
    public DocumentType getDocType() { return docType; }
    public String getFileKey() { return fileKey; }
    public String getFileName() { return fileName; }
    public String getContentType() { return contentType; }
    public long getFileSize() { return fileSize; }
    public Instant getCreatedAt() { return createdAt; }
}
