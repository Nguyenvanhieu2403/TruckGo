package com.truckgo.account;

import com.truckgo.messaging.OutboundMessage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "verification_codes")
public class VerificationCode {
    @Id private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false) private UUID userId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private VerificationPurpose purpose;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private OutboundMessage.Channel channel;
    @Column(nullable = false, updatable = false) private String destination;
    @Column(name = "code_hash", nullable = false) private String codeHash;
    @Column(name = "expires_at", nullable = false) private Instant expiresAt;
    @Column(nullable = false) private int attempts;
    @Column(name = "max_attempts", nullable = false) private int maxAttempts;
    @Column(name = "consumed_at") private Instant consumedAt;
    @Column(name = "superseded_at") private Instant supersededAt;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    protected VerificationCode() { }

    VerificationCode(UUID id, UUID userId, VerificationPurpose purpose, OutboundMessage.Channel channel, String destination,
                     Instant expiresAt, int maxAttempts, Instant now) {
        this.id = id;
        this.userId = userId;
        this.purpose = purpose;
        this.channel = channel;
        this.destination = destination;
        this.expiresAt = expiresAt;
        this.maxAttempts = maxAttempts;
        this.createdAt = now;
    }

    boolean isUsable(Instant now) { return consumedAt == null && supersededAt == null && expiresAt.isAfter(now) && attempts < maxAttempts; }

    void recordAttempt() { attempts++; }
    void consume(Instant now) { consumedAt = now; }
    void setCodeHash(String codeHash) { this.codeHash = codeHash; }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public VerificationPurpose getPurpose() { return purpose; }
    public OutboundMessage.Channel getChannel() { return channel; }
    public String getDestination() { return destination; }
    public String getCodeHash() { return codeHash; }
    public Instant getExpiresAt() { return expiresAt; }
    public int getAttempts() { return attempts; }
    public int getMaxAttempts() { return maxAttempts; }
    public Instant getConsumedAt() { return consumedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
