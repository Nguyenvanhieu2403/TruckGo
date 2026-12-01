package com.truckgo.storage;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.ListObjectsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.messages.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * S3-compatible adapter (AWS S3, MinIO, Cloudflare R2, DigitalOcean Spaces…), built on the MinIO Java SDK which speaks
 * plain S3 (SigV4). The bucket stays private (no anonymous policy) and objects are only ever streamed through the API
 * after an ownership check, so neither the endpoint nor credentials reach the client.
 * <p>Keys passed in and returned are logical keys; the optional {@link StorageProperties#keyPrefix()} is added on the
 * way out and stripped on the way back.
 */
public class S3StorageService implements StorageService {
    private static final Logger log = LoggerFactory.getLogger(S3StorageService.class);
    private static final String UNAVAILABLE = "Dịch vụ lưu trữ tệp tạm thời không khả dụng";

    private final MinioClient client;
    private final String bucket;
    private final String prefix;
    private final boolean createBucket;
    private volatile boolean bucketReady;

    public S3StorageService(StorageProperties properties) {
        this(buildClient(properties), properties);
    }

    S3StorageService(MinioClient client, StorageProperties properties) {
        this.client = client;
        this.bucket = properties.bucket();
        this.prefix = properties.normalizedKeyPrefix();
        this.createBucket = properties.shouldCreateBucket();
    }

    static MinioClient buildClient(StorageProperties properties) {
        MinioClient.Builder builder = MinioClient.builder().endpoint(properties.endpoint()).credentials(properties.accessKey(), properties.secretKey());
        if (properties.region() != null && !properties.region().isBlank()) builder.region(properties.region().trim());
        MinioClient client = builder.build();
        if (Boolean.TRUE.equals(properties.pathStyle())) client.disableVirtualStyleEndpoint();
        else if (Boolean.FALSE.equals(properties.pathStyle())) client.enableVirtualStyleEndpoint();
        return client;
    }

    String physicalKey(String key) { return prefix + key; }

    String logicalKey(String objectName) {
        return prefix.isEmpty() || !objectName.startsWith(prefix) ? objectName : objectName.substring(prefix.length());
    }

    @Override public void put(String key, InputStream data, long size, String contentType) {
        try {
            ensureBucket();
            client.putObject(PutObjectArgs.builder().bucket(bucket).object(physicalKey(key)).stream(data, size, -1).contentType(contentType).build());
        } catch (StorageUnavailableException ex) {
            throw ex;
        } catch (Exception ex) {
            throw unavailable("put", ex);
        }
    }

    @Override public InputStream get(String key) {
        try { return client.getObject(GetObjectArgs.builder().bucket(bucket).object(physicalKey(key)).build()); }
        catch (Exception ex) { throw unavailable("get", ex); }
    }

    @Override public void delete(String key) {
        try { client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(physicalKey(key)).build()); }
        catch (Exception ex) { throw unavailable("delete", ex); }
    }

    @Override public List<StoredObject> list(String listPrefix, String startAfter, int max) {
        try {
            ListObjectsArgs.Builder args = ListObjectsArgs.builder().bucket(bucket).prefix(physicalKey(listPrefix == null ? "" : listPrefix))
                    .recursive(true).maxKeys(Math.min(max, 1000));
            if (startAfter != null) args.startAfter(physicalKey(startAfter));
            List<StoredObject> objects = new ArrayList<>();
            for (Result<Item> result : client.listObjects(args.build())) {
                Item item = result.get();
                if (item.isDir()) continue;
                objects.add(new StoredObject(logicalKey(item.objectName()), item.lastModified() == null ? null : item.lastModified().toInstant(), item.size()));
                if (objects.size() >= max) break;
            }
            return objects;
        } catch (Exception ex) {
            throw unavailable("list", ex);
        }
    }

    private void ensureBucket() throws Exception {
        if (bucketReady || !createBucket) return;
        synchronized (this) {
            if (bucketReady) return;
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                log.info("Created private storage bucket {}", bucket);
            }
            bucketReady = true;
        }
    }

    private StorageUnavailableException unavailable(String operation, Exception ex) {
        log.error("Object storage {} failed: {}", operation, ex.getClass().getSimpleName());
        return new StorageUnavailableException(UNAVAILABLE, ex);
    }
}
