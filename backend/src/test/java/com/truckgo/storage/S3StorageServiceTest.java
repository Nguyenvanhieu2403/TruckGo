package com.truckgo.storage;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class S3StorageServiceTest {
    private static StorageProperties props(String prefix) {
        return new StorageProperties("s3", "http://localhost:9000", "k", "s", "bucket", "us-east-1", true, prefix, false);
    }

    @Test void prefixIsNormalised() {
        assertThat(props(null).normalizedKeyPrefix()).isEmpty();
        assertThat(props("  ").normalizedKeyPrefix()).isEmpty();
        assertThat(props("/truckgo/prod/").normalizedKeyPrefix()).isEqualTo("truckgo/prod/");
        assertThat(props("dev").normalizedKeyPrefix()).isEqualTo("dev/");
    }

    @Test void prefixRejectsTraversal() {
        assertThatThrownBy(() -> props("../other").normalizedKeyPrefix()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> props("a\\b").normalizedKeyPrefix()).isInstanceOf(IllegalStateException.class);
    }

    @Test void keysAreMappedBothWays() {
        S3StorageService service = new S3StorageService(props("env/test"));
        assertThat(service.physicalKey("shipments/1/a.jpg")).isEqualTo("env/test/shipments/1/a.jpg");
        assertThat(service.logicalKey("env/test/shipments/1/a.jpg")).isEqualTo("shipments/1/a.jpg");
        S3StorageService plain = new S3StorageService(props(""));
        assertThat(plain.physicalKey("x")).isEqualTo("x");
        assertThat(plain.logicalKey("x")).isEqualTo("x");
    }

    @Test void createBucketDefaultsToTrueForOlderConfigurations() {
        assertThat(new StorageProperties("minio", "http://x", "k", "s", "b", null).shouldCreateBucket()).isTrue();
        assertThat(props(null).shouldCreateBucket()).isFalse();
    }

    @Test void configAcceptsS3AndMinioAlias() {
        StorageConfig config = new StorageConfig();
        assertThat(config.storageService(props(null))).isInstanceOf(S3StorageService.class);
        assertThat(config.storageService(new StorageProperties("minio", "http://x:9000", "k", "s", "b", null))).isInstanceOf(S3StorageService.class);
        assertThat(config.storageService(new StorageProperties("none", null, null, null, null, null))).isInstanceOf(DisabledStorageService.class);
        assertThatThrownBy(() -> config.storageService(new StorageProperties("s3", "", "k", "s", "b", null))).isInstanceOf(IllegalStateException.class);
    }
}
