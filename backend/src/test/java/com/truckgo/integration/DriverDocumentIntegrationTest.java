package com.truckgo.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MinIOContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sprint 8: driver documents on S3 (with a key prefix), required before review, visible to the owner and admins only; avatars. */
@Testcontainers(disabledWithoutDocker = true)
class DriverDocumentIntegrationTest extends IntegrationTestSupport {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");
    @Container @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    @Container
    static MinIOContainer minio = new MinIOContainer(DockerImageName.parse(ShipmentIntegrationTest.MINIO_IMAGE).asCompatibleSubstituteFor("minio/minio"));

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("app.storage.provider", () -> "s3");
        registry.add("app.storage.endpoint", minio::getS3URL);
        registry.add("app.storage.access-key", minio::getUserName);
        registry.add("app.storage.secret-key", minio::getPassword);
        registry.add("app.storage.bucket", () -> "truckgo-doc-test");
        registry.add("app.storage.region", () -> "us-east-1");
        registry.add("app.storage.path-style", () -> "true");
        registry.add("app.storage.key-prefix", () -> "env/test");
        registry.add("app.documents.require-for-review", () -> "true");
    }

    @Autowired JdbcTemplate jdbc;

    MockMultipartFile png(String name) { return new MockMultipartFile("file", name, "image/png", ShipmentIntegrationTest.PNG); }

    @Test void requiredDocumentsGateReviewAndAreVisibleToOwnerAndAdminOnly() throws Exception {
        Session admin = newAdmin();
        String email = uniqueEmail();
        registerDriver(email);
        Session driver = login(email, PASSWORD);
        mvc.perform(post("/api/v1/drivers/me/submit-verification").header("Authorization", bearer(driver)))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.data.code").value("DOCUMENTS_MISSING"));

        for (String type : new String[]{"LICENSE_FRONT", "LICENSE_BACK", "ID_CARD_FRONT"})
            mvc.perform(multipart("/api/v1/drivers/me/documents/" + type).file(png(type + ".png")).with(r -> { r.setMethod("PUT"); return r; })
                    .header("Authorization", bearer(driver))).andExpect(status().isOk());
        mvc.perform(multipart("/api/v1/drivers/me/documents/LICENSE_FRONT").file(new MockMultipartFile("file", "x.png", "image/png", "not an image".getBytes()))
                .with(r -> { r.setMethod("PUT"); return r; }).header("Authorization", bearer(driver))).andExpect(status().isUnsupportedMediaType());
        // replacing keeps one row per slot
        mvc.perform(multipart("/api/v1/drivers/me/documents/LICENSE_FRONT").file(png("new.png")).with(r -> { r.setMethod("PUT"); return r; })
                .header("Authorization", bearer(driver))).andExpect(status().isOk());
        JsonNode docs = body(mvc.perform(get("/api/v1/drivers/me/documents").header("Authorization", bearer(driver))).andExpect(status().isOk()).andReturn()).get("data");
        assertThat(docs).hasSize(3);
        assertThat(jdbc.queryForList("select file_key from driver_documents", String.class)).allMatch(k -> k.startsWith("drivers/"));

        String profileId = body(mvc.perform(post("/api/v1/drivers/me/submit-verification").header("Authorization", bearer(driver)))
                .andExpect(status().isOk()).andReturn()).at("/data/id").asText();
        mvc.perform(delete("/api/v1/drivers/me/documents/LICENSE_BACK").header("Authorization", bearer(driver))).andExpect(status().isConflict());

        JsonNode adminDocs = body(mvc.perform(get("/api/v1/admin/drivers/" + profileId + "/documents").header("Authorization", bearer(admin)))
                .andExpect(status().isOk()).andReturn()).get("data");
        String docId = adminDocs.get(0).get("id").asText();
        mvc.perform(get("/api/v1/admin/documents/" + docId + "/content").header("Authorization", bearer(admin))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/drivers/me/documents/files/" + docId).header("Authorization", bearer(driver))).andExpect(status().isOk());

        String otherEmail = uniqueEmail();
        registerDriver(otherEmail);
        Session other = login(otherEmail, PASSWORD);
        mvc.perform(get("/api/v1/drivers/me/documents/files/" + docId).header("Authorization", bearer(other))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/admin/documents/" + docId + "/content").header("Authorization", bearer(other))).andExpect(status().isForbidden());
    }

    @Test void avatarIsStoredAndDriverPhotosAreVisibleToSignedInUsers() throws Exception {
        String email = uniqueEmail();
        registerDriver(email);
        Session driver = login(email, PASSWORD);
        JsonNode user = body(mvc.perform(multipart("/api/v1/users/me/avatar").file(png("me.png")).with(r -> { r.setMethod("PUT"); return r; })
                .header("Authorization", bearer(driver))).andExpect(status().isOk()).andReturn()).get("data");
        assertThat(user.get("avatarVersion").isNull()).isFalse();
        String customerEmail = uniqueEmail();
        registerCustomer(customerEmail, null);
        Session customer = login(customerEmail, PASSWORD);
        mvc.perform(get("/api/v1/users/" + user.get("id").asText() + "/avatar").header("Authorization", bearer(customer))).andExpect(status().isOk());
        mvc.perform(multipart("/api/v1/users/me/avatar").file(png("c.png")).with(r -> { r.setMethod("PUT"); return r; })
                .header("Authorization", bearer(customer))).andExpect(status().isOk());
        String customerId = customer.user().get("id").asText();
        mvc.perform(get("/api/v1/users/" + customerId + "/avatar").header("Authorization", bearer(driver))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/users/" + customerId + "/avatar").header("Authorization", bearer(customer))).andExpect(status().isOk());
        // the object is under the configured prefix in the bucket
        assertThat(jdbc.queryForObject("select avatar_key from users where id = ?::uuid", String.class, customerId)).startsWith("users/" + customerId + "/avatar-");
    }
}
