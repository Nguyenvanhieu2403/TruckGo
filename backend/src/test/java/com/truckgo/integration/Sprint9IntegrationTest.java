package com.truckgo.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sprint 9 admin/finance endpoints: commission rules, SePay reconciliation queue, invoicing profile. */
@Testcontainers(disabledWithoutDocker = true)
class Sprint9IntegrationTest extends IntegrationTestSupport {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");
    @Container @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("app.sepay.api-key", () -> "test-sepay-key");
        registry.add("app.einvoice.provider", () -> "simulated");
    }

    @Autowired JdbcTemplate jdbc;
    Session admin;

    @BeforeEach void setUp() throws Exception { admin = newAdmin(); }

    private ResultActions send(MockHttpServletRequestBuilder req, Session who, Object body) throws Exception {
        if (who != null) req.header("Authorization", bearer(who));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(req);
    }

    @Test void commissionRulesAreValidatedAndUnique() throws Exception {
        String province = "Tỉnh Test " + UUID.randomUUID().toString().substring(0, 6);
        JsonNode created = body(send(post("/api/v1/admin/finance/commission-rules"), admin, Map.of("vehicleTypeCode", "TRUCK_2_5T", "province", province, "rate", 0.12))
                .andExpect(status().isCreated()).andReturn()).get("data");
        assertThat(created.get("rate").decimalValue()).isEqualByComparingTo("0.12");
        send(post("/api/v1/admin/finance/commission-rules"), admin, Map.of("vehicleTypeCode", "TRUCK_2_5T", "province", province, "rate", 0.2))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.data.code").value("COMMISSION_RULE_DUPLICATE"));
        send(post("/api/v1/admin/finance/commission-rules"), admin, Map.of("rate", 1.5))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.data.code").value("COMMISSION_RATE_INVALID"));
        send(put("/api/v1/admin/finance/commission-rules/" + created.get("id").asText()), admin,
                Map.of("vehicleTypeCode", "TRUCK_2_5T", "province", province, "rate", 0.1, "active", false)).andExpect(status().isOk());
        JsonNode list = body(send(get("/api/v1/admin/finance/commission-rules"), admin, null).andExpect(status().isOk()).andReturn()).get("data");
        assertThat(list.get("defaultRate").decimalValue()).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from admin_audit_logs where action like 'COMMISSION_RULE_%'", Long.class)).isGreaterThanOrEqualTo(2);
    }

    @Test void sepayWebhookIsAuthenticatedIdempotentAndQueuesUnknownTransfers() throws Exception {
        String txn = String.valueOf(System.nanoTime());
        Map<String, Object> payload = Map.of("id", txn, "gateway", "Vietcombank", "transactionDate", "2026-12-01 10:00:00", "accountNumber", "0123",
                "content", "chuyen tien khong ro noi dung", "transferType", "in", "transferAmount", 500000, "referenceCode", "FT" + txn);
        send(post("/api/v1/payments/sepay/webhook"), null, payload).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/payments/sepay/webhook").header("Authorization", "Apikey test-sepay-key").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(payload))).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        mvc.perform(post("/api/v1/payments/sepay/webhook").header("Authorization", "Apikey test-sepay-key").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(payload))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from bank_transfers where provider_txn_id = ?", Long.class, txn)).isEqualTo(1);

        JsonNode queue = body(send(get("/api/v1/admin/finance/bank-transfers?status=UNMATCHED"), admin, null).andExpect(status().isOk()).andReturn()).at("/data/items");
        String id = null;
        for (JsonNode row : queue) if (txn.equals(row.get("providerTxnId").asText())) id = row.get("id").asText();
        assertThat(id).isNotNull();
        send(post("/api/v1/admin/finance/bank-transfers/" + id + "/match"), admin, Map.of("shipmentCode", "TG000000-XXXXXX")).andExpect(status().isNotFound());
        send(post("/api/v1/admin/finance/bank-transfers/" + id + "/ignore"), admin, Map.of("reason", "Tiền góp quỹ")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IGNORED"));
        send(post("/api/v1/admin/finance/bank-transfers/" + id + "/ignore"), admin, Map.of("reason", "lần hai")).andExpect(status().isConflict());
    }

    @Test void invoiceProfileRequiresCompanyDetails() throws Exception {
        String email = uniqueEmail();
        registerCustomer(email, null);
        Session customer = login(email, PASSWORD);
        send(put("/api/v1/customer/invoice-profile"), customer, Map.of("buyerType", "COMPANY", "companyName", "Công ty ABC", "autoIssue", false))
                .andExpect(status().is4xxClientError());
        JsonNode saved = body(send(put("/api/v1/customer/invoice-profile"), customer, Map.of("buyerType", "COMPANY", "companyName", "Công ty ABC",
                "taxCode", "0101234567", "address", "Hà Nội", "email", "ketoan@abc.vn", "autoIssue", true)).andExpect(status().isOk()).andReturn()).get("data");
        assertThat(saved.get("taxCode").asText()).isEqualTo("0101234567");
        send(get("/api/v1/customer/invoice-profile"), customer, null).andExpect(status().isOk()).andExpect(jsonPath("$.data.autoIssue").value(true));
    }
}
