package com.truckgo.document;

import com.truckgo.common.exception.BusinessRuleException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Checks that the documents an admin needs are present before a profile or vehicle goes to review. */
@Component
public class DocumentRequirements {
    private final DriverDocumentRepository documents;
    private final DocumentProperties properties;

    public DocumentRequirements(DriverDocumentRepository documents, DocumentProperties properties) {
        this.documents = documents;
        this.properties = properties;
    }

    public void requireDriverDocuments(UUID driverProfileId) {
        if (properties.requireForReview()) check(DocumentType.REQUIRED_FOR_DRIVER, documents.driverTypes(driverProfileId));
    }

    public void requireVehicleDocuments(UUID vehicleId) {
        if (properties.requireForReview()) check(DocumentType.REQUIRED_FOR_VEHICLE, documents.vehicleTypes(vehicleId));
    }

    private static void check(Set<DocumentType> required, List<DocumentType> present) {
        Set<DocumentType> missing = EnumSet.noneOf(DocumentType.class);
        missing.addAll(required);
        missing.removeAll(present);
        if (missing.isEmpty()) return;
        List<String> names = missing.stream().map(DocumentType::name).toList();
        String labels = String.join(", ", missing.stream().map(DocumentType::label).toList());
        throw new BusinessRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "DOCUMENTS_MISSING", "Vui lòng tải lên: " + labels, Map.of("missing", names));
    }
}
