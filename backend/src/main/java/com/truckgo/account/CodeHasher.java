package com.truckgo.account;

import com.truckgo.security.SecurityProperties;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;

/** Six-digit codes stored as HMAC-SHA256(key, id + ":" + code), compared in constant time. */
@Component
public class CodeHasher {
    private final SecureRandom random = new SecureRandom();
    private final byte[] key;

    public CodeHasher(AccountProperties account, SecurityProperties security) {
        String secret = account.codeSecret() != null && !account.codeSecret().isBlank() ? account.codeSecret()
                : security.jwt() == null ? null : security.jwt().secret();
        if (secret == null || secret.isBlank()) {
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            this.key = bytes;
            LoggerFactory.getLogger(CodeHasher.class).warn("No ACCOUNT_CODE_SECRET or JWT secret; verification codes use a random per-process key");
        } else {
            this.key = ("truckgo-account-code:" + secret).getBytes(StandardCharsets.UTF_8);
        }
    }

    public String newCode() { return String.format("%06d", random.nextInt(1_000_000)); }

    public String hash(UUID id, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((id + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public boolean matches(UUID id, String code, String storedHash) {
        if (code == null || !code.trim().matches("\\d{6}")) return false;
        return MessageDigest.isEqual(hash(id, code.trim()).getBytes(StandardCharsets.US_ASCII), storedHash.getBytes(StandardCharsets.US_ASCII));
    }
}
