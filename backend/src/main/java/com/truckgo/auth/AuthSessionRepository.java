package com.truckgo.auth;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuthSessionRepository extends JpaRepository<AuthSession, UUID> {
    /** Row lock serialises concurrent refresh requests that present the same token. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AuthSession s where s.tokenHash = :hash")
    Optional<AuthSession> findByTokenHashForUpdate(@Param("hash") String hash);

    Optional<AuthSession> findByTokenHash(String hash);

    List<AuthSession> findByFamilyId(UUID familyId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthSession s set s.revokedAt = :now, s.revokeReason = :reason where s.familyId = :familyId and s.revokedAt is null")
    int revokeFamily(@Param("familyId") UUID familyId, @Param("reason") SessionRevokeReason reason, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthSession s set s.revokedAt = :now, s.revokeReason = :reason where s.userId = :userId and s.revokedAt is null")
    int revokeAllForUser(@Param("userId") UUID userId, @Param("reason") SessionRevokeReason reason, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthSession s set s.revokedAt = :now, s.revokeReason = :reason where s.userId = :userId and s.familyId <> :keepFamilyId and s.revokedAt is null")
    int revokeAllForUserExceptFamily(@Param("userId") UUID userId, @Param("keepFamilyId") UUID keepFamilyId, @Param("reason") SessionRevokeReason reason, @Param("now") Instant now);

    /** Live (not revoked, not expired) session rows of a user; one per signed-in device after rotation. */
    @Query("select s from AuthSession s where s.userId = :userId and s.revokedAt is null and s.expiresAt > :now order by s.createdAt desc")
    List<AuthSession> findLiveByUser(@Param("userId") UUID userId, @Param("now") Instant now);

    /** True while the family (one signed-in device) still has a usable refresh session. */
    @Query("select count(s) > 0 from AuthSession s where s.familyId = :familyId and s.revokedAt is null and s.expiresAt > :now")
    boolean isFamilyLive(@Param("familyId") UUID familyId, @Param("now") Instant now);

    @Query("select min(s.createdAt) from AuthSession s where s.familyId = :familyId")
    Instant familyStartedAt(@Param("familyId") UUID familyId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthSession s set s.revokedAt = :now, s.revokeReason = :reason where s.userId = :userId and s.familyId = :familyId and s.revokedAt is null")
    int revokeFamilyOfUser(@Param("userId") UUID userId, @Param("familyId") UUID familyId, @Param("reason") SessionRevokeReason reason, @Param("now") Instant now);

    /** Sessions that expired before {@code cutoff}, oldest first, so a rotated session goes before its successor. */
    @Query("select s.id from AuthSession s where s.expiresAt < :cutoff order by s.expiresAt")
    List<UUID> findExpiredBefore(@Param("cutoff") Instant cutoff, Pageable pageable);

    /** Detaches rows that point at sessions about to be deleted (self-referencing replaced_by_session_id). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthSession s set s.replacedBySessionId = null where s.replacedBySessionId in :ids")
    int detachReplacedBy(@Param("ids") List<UUID> ids);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AuthSession s where s.id in :ids")
    int deleteByIds(@Param("ids") List<UUID> ids);
}
