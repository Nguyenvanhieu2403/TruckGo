package com.truckgo.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Object storage settings.
 * <ul>
 *   <li>{@code provider}: {@code s3} (any S3-compatible service: AWS S3, MinIO, Cloudflare R2, DigitalOcean Spaces,
 *   Wasabi…), {@code minio} (alias of s3, kept for existing configurations) or {@code none} (uploads return 503).</li>
 *   <li>{@code endpoint}: e.g. {@code https://s3.ap-southeast-1.amazonaws.com}, {@code http://minio:9000},
 *   {@code https://<account>.r2.cloudflarestorage.com}.</li>
 *   <li>{@code pathStyle}: {@code true} = {@code endpoint/bucket/key} (MinIO, R2), {@code false} = virtual-host
 *   {@code bucket.endpoint/key} (AWS, Spaces). Empty = let the client decide (virtual-host for amazonaws.com).</li>
 *   <li>{@code keyPrefix}: optional folder inside the bucket (e.g. {@code truckgo/prod}) so one bucket can hold
 *   several environments; callers never see it.</li>
 *   <li>{@code createBucket}: create the bucket on first write if missing (handy locally; production buckets are
 *   usually provisioned by infrastructure and the application key has no CreateBucket permission).</li>
 * </ul>
 */
@ConfigurationProperties("app.storage")
public record StorageProperties(String provider, String endpoint, String accessKey, String secretKey, String bucket, String region,
                                Boolean pathStyle, String keyPrefix, Boolean createBucket) {

    /** Binding target: a record with a second constructor needs this, otherwise Spring looks for a no-arg one. */
    @ConstructorBinding
    public StorageProperties {
    }

    public StorageProperties(String provider, String endpoint, String accessKey, String secretKey, String bucket, String region) {
        this(provider, endpoint, accessKey, secretKey, bucket, region, null, null, null);
    }

    /** Normalised prefix: no leading slash, exactly one trailing slash, or empty. */
    public String normalizedKeyPrefix() {
        if (keyPrefix == null) return "";
        String trimmed = keyPrefix.trim().replaceAll("^/+", "").replaceAll("/+$", "");
        if (trimmed.isEmpty()) return "";
        if (trimmed.contains("..") || trimmed.contains("\\")) throw new IllegalStateException("app.storage.key-prefix must be a plain folder name");
        return trimmed + "/";
    }

    public boolean shouldCreateBucket() { return createBucket == null || createBucket; }
}
