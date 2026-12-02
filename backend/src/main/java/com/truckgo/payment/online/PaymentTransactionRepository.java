package com.truckgo.payment.online;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from PaymentTransaction t where t.provider = :provider and t.txnRef = :ref")
    Optional<PaymentTransaction> findForUpdate(@Param("provider") String provider, @Param("ref") String txnRef);

    Optional<PaymentTransaction> findFirstByPaymentIdAndStatus(UUID paymentId, PaymentTransaction.Status status);
}
