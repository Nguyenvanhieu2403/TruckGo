package com.truckgo.document;

import java.time.Instant;
import java.util.UUID;

public record DocumentResponse(UUID id, DocumentType type, String label, UUID vehicleId, String fileName, String contentType, long fileSize, Instant uploadedAt) {
    public static DocumentResponse from(DriverDocument d) {
        return new DocumentResponse(d.getId(), d.getDocType(), d.getDocType().label(), d.getVehicleId(), d.getFileName(), d.getContentType(), d.getFileSize(), d.getCreatedAt());
    }
}
