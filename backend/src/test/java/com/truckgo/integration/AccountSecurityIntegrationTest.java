package com.truckgo.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sprint 8: verification codes, password reset, immediate access-token revocation and device sessions. */
@Testcontainers(disabledWithoutDocker = true)
@ExtendWith(OutputCaptureExtension.class)
class AccountSecurityIntegrationTest extends IntegrationTestSupport {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");
    @Container @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    /** The development "log" provider writes each message to the log; the code is read back from there (sent asynchronously). */
    static String codeSentTo(CapturedOutput output, String destination) throws InterruptedException {
        Pattern p = Pattern.compile("to=" + Pattern.quote(destination) + " .*? là (\\d{6})");
        for (int i = 0; i < 50; i++) {
            Matcher m = p.matcher(output.getAll());
            String last = null;
            while (m.find()) last = m.group(1);
            if (last != null) return last;
            Thread.sleep(100);
        }
        throw new AssertionError("No code sent to " + destination);
    }

    @Test void passwordResetWithCodeSignsOutEverywhere(CapturedOutput output) throws Exception {
        String email = uniqueEmail();
        registerCustomer(email, null);
        Session before = login(email, PASSWORD);

        postJson("/api/v1/auth/password/forgot", Map.of("identifier", email)).andExpect(status().isAccepted());
        String code = codeSentTo(output, email);

        String wrong = code.equals("000000") ? "111111" : "000000";
        postJson("/api/v1/auth/password/reset", Map.of("identifier", email, "code", wrong, "newPassword", "Brand-New-Pass-9", "confirmNewPassword", "Brand-New-Pass-9"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.data.code").value("INVALID_CODE"));
        postJson("/api/v1/auth/password/reset", Map.of("identifier", email, "code", code, "newPassword", "Brand-New-Pass-9", "confirmNewPassword", "Brand-New-Pass-9"))
                .andExpect(status().isOk());
        // single use
        postJson("/api/v1/auth/password/reset", Map.of("identifier", email, "code", code, "newPassword", "Other-Pass-99", "confirmNewPassword", "Other-Pass-99"))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/api/v1/users/me").header("Authorization", bearer(before))).andExpect(status().isUnauthorized());
        refresh(before.refreshToken()).andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/login", Map.of("identifier", email, "password", PASSWORD)).andExpect(status().isUnauthorized());
        Session after = login(email, "Brand-New-Pass-9");
        assertThat(after.user().get("emailVerified").asBoolean()).isTrue();
    }

    @Test void requestsDoNotRevealWhetherAnAccountExists() throws Exception {
        postJson("/api/v1/auth/password/forgot", Map.of("identifier", uniqueEmail())).andExpect(status().isAccepted());
        postJson("/api/v1/auth/verification/send", Map.of("identifier", uniquePhone())).andExpect(status().isAccepted());
        postJson("/api/v1/auth/verification/confirm", Map.of("identifier", uniqueEmail(), "code", "123456"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.data.code").value("INVALID_CODE"));
    }

    @Test void verificationCodeMarksTheContactVerified(CapturedOutput output) throws Exception {
        String email = uniqueEmail();
        registerCustomer(email, null);
        postJson("/api/v1/auth/verification/send", Map.of("identifier", email)).andExpect(status().isAccepted());
        String code = codeSentTo(output, email);
        postJson("/api/v1/auth/verification/confirm", Map.of("identifier", email, "code", code))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.emailVerified").value(true));
    }

    @Test void logoutRevokesTheAccessTokenImmediately() throws Exception {
        String email = uniqueEmail();
        registerCustomer(email, null);
        Session s = login(email, PASSWORD);
        mvc.perform(get("/api/v1/users/me").header("Authorization", bearer(s))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/logout").header("X-Requested-With", "XMLHttpRequest").cookie(new jakarta.servlet.http.Cookie("tg_refresh", s.refreshToken())))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/users/me").header("Authorization", bearer(s))).andExpect(status().isUnauthorized());
    }

    @Test void devicesCanBeListedAndSignedOut() throws Exception {
        String email = uniqueEmail();
        registerCustomer(email, null);
        Session phone = login(email, PASSWORD);
        Session laptop = login(email, PASSWORD);
        JsonNode list = body(mvc.perform(get("/api/v1/users/me/sessions").header("Authorization", bearer(laptop))).andExpect(status().isOk()).andReturn()).get("data");
        assertThat(list).hasSize(2);
        String other = null;
        for (JsonNode d : list) if (!d.get("current").asBoolean()) other = d.get("id").asText();
        mvc.perform(delete("/api/v1/users/me/sessions/" + other).header("Authorization", bearer(laptop))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/users/me").header("Authorization", bearer(phone))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/users/me").header("Authorization", bearer(laptop))).andExpect(status().isOk());
    }

    @Test void optionsArePublic() throws Exception {
        mvc.perform(get("/api/v1/auth/options")).andExpect(status().isOk()).andExpect(jsonPath("$.data.requireVerification").value(false))
                .andExpect(jsonPath("$.data.emailAvailable").value(true));
    }
}
