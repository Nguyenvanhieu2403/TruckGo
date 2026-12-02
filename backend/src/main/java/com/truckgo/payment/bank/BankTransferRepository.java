package com.truckgo.payment.bank;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface BankTransferRepository extends JpaRepository<BankTransfer, UUID> {
    boolean existsByProviderAndProviderTxnId(String provider, String providerTxnId);
    Page<BankTransfer> findByStatus(BankTransfer.Status status, Pageable pageable);
    long countByStatus(BankTransfer.Status status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from BankTransfer t where t.id = :id")
    Optional<BankTransfer> findByIdForUpdate(@Param("id") UUID id);
}
