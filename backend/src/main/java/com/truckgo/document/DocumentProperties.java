package com.truckgo.document;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.util.List;

/** requireForReview: driver profiles and vehicles cannot be submitted for review until their required documents are uploaded. */
@ConfigurationProperties("app.documents")
public record DocumentProperties(Boolean requireForReview, DataSize maxSize, List<String> allowedTypes, DataSize avatarMaxSize) {
    public DocumentProperties {
        if (requireForReview == null) requireForReview = true;
        if (maxSize == null) maxSize = DataSize.ofMegabytes(5);
        if (allowedTypes == null || allowedTypes.isEmpty()) allowedTypes = List.of("image/jpeg", "image/png", "image/webp");
        if (avatarMaxSize == null) avatarMaxSize = DataSize.ofMegabytes(2);
    }
}
