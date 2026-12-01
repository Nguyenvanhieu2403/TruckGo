package com.truckgo.account;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface VerificationCodeRepository extends JpaRepository<VerificationCode, UUID> {
    /** Latest code still open for the user and purpose; locked so two confirmations cannot both use it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from VerificationCode c where c.userId = :userId and c.purpose = :purpose and c.consumedAt is null and c.supersededAt is null order by c.createdAt desc limit 1")
    Optional<VerificationCode> findLatestOpenForUpdate(@Param("userId") UUID userId, @Param("purpose") VerificationPurpose purpose);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update VerificationCode c set c.supersededAt = :now where c.userId = :userId and c.purpose = :purpose and c.consumedAt is null and c.supersededAt is null")
    int supersedeOpen(@Param("userId") UUID userId, @Param("purpose") VerificationPurpose purpose, @Param("now") Instant now);

    long countByUserIdAndPurposeAndCreatedAtAfter(UUID userId, VerificationPurpose purpose, Instant after);

    @Modifying
    @Query("delete from VerificationCode c where c.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);
}
