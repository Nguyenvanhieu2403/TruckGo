package com.truckgo.payment.bank;

import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.payment.FinanceProperties;
import com.truckgo.payment.PaymentService;
import com.truckgo.payment.ShipmentPayment;
import com.truckgo.payment.ShipmentPaymentRepository;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BankReconciliationServiceTest {
    private final BankTransferRepository transfers = mock(BankTransferRepository.class);
    private final ShipmentRepository shipments = mock(ShipmentRepository.class);
    private final ShipmentPaymentRepository payments = mock(ShipmentPaymentRepository.class);
    private final PaymentService paymentService = mock(PaymentService.class);
    private final FinanceProperties finance = new FinanceProperties(null, null, null, null, null, "TRUCKGO", null);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);
    private final BankReconciliationService service = new BankReconciliationService(transfers, shipments, payments, paymentService, finance,
            new SepayProperties("secret-key", null), null, clock);

    private ShipmentPayment payment(UUID shipmentId) {
        return new ShipmentPayment(shipmentId, UUID.randomUUID(), new BigDecimal("350000"), new BigDecimal("0.1"), clock.instant());
    }

    private Shipment shipment(UUID id) {
        Shipment s = mock(Shipment.class);
        when(s.getId()).thenReturn(id);
        when(s.getShipmentCode()).thenReturn("TG261201-ABC123");
        return s;
    }

    @Test void apiKeyIsChecked() {
        service.authenticate("Apikey secret-key");
        assertThatThrownBy(() -> service.authenticate("Apikey wrong")).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.authenticate(null)).isInstanceOf(BusinessRuleException.class);
    }

    @Test void exactTransferWithCodeSettlesAutomatically() {
        UUID shipmentId = UUID.randomUUID();
        Shipment s = shipment(shipmentId);
        ShipmentPayment p = payment(shipmentId);
        when(shipments.findByShipmentCode("TG261201-ABC123")).thenReturn(Optional.of(s));
        when(payments.findByShipmentId(shipmentId)).thenReturn(Optional.of(p));
        var view = service.receive(Map.of("id", 92704, "transferType", "in", "transferAmount", 350000, "content", "TRUCKGO TG261201ABC123 chuyen khoan",
                "referenceCode", "MBVCB.1", "accountNumber", "0123"));
        assertThat(view.status()).isEqualTo(BankTransfer.Status.MATCHED);
        verify(paymentService).markPaidByBankStatement(eq(p.getId()), eq("SePay MBVCB.1"), isNull());
    }

    @Test void wrongAmountWaitsForAdmin() {
        UUID shipmentId = UUID.randomUUID();
        Shipment s = shipment(shipmentId);
        when(shipments.findByShipmentCode("TG261201-ABC123")).thenReturn(Optional.of(s));
        when(payments.findByShipmentId(shipmentId)).thenReturn(Optional.of(payment(shipmentId)));
        var view = service.receive(Map.of("id", "1", "transferType", "in", "transferAmount", "300000", "content", "TRUCKGO TG261201-ABC123"));
        assertThat(view.status()).isEqualTo(BankTransfer.Status.UNMATCHED);
        assertThat(view.note()).contains("khác số cần thanh toán");
        verify(paymentService, never()).markPaidByBankStatement(any(), any(), any());
    }

    @Test void outgoingAndDuplicatesAreNotMatched() {
        var out = service.receive(Map.of("id", "2", "transferType", "out", "transferAmount", "5000", "content", "phi"));
        assertThat(out.status()).isEqualTo(BankTransfer.Status.IGNORED);
        when(transfers.existsByProviderAndProviderTxnId("SEPAY", "3")).thenReturn(true);
        assertThat(service.receive(Map.of("id", "3", "transferType", "in", "transferAmount", "5000"))).isNull();
    }
}
