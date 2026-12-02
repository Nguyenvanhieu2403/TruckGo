package com.truckgo.payment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PaymentRefundRepository extends JpaRepository<PaymentRefund, UUID> {
    List<PaymentRefund> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);

    @Query("select coalesce(sum(r.amount), 0) from PaymentRefund r where r.paymentId = :paymentId")
    BigDecimal totalForPayment(@Param("paymentId") UUID paymentId);

    @Query("select coalesce(sum(r.amount), 0) from PaymentRefund r where r.createdAt >= :from and r.createdAt < :to")
    BigDecimal totalBetween(@Param("from") Instant from, @Param("to") Instant to);
}
