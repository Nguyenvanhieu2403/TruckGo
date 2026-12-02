package com.truckgo.payment.dto;

import com.truckgo.payment.PaymentMethod;
import com.truckgo.payment.PaymentStatus;
import com.truckgo.payment.PayoutStatus;
import com.truckgo.payment.WalletEntryType;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class PaymentDtos {
    private PaymentDtos() { }

    public record BankInfo(String bankName, String accountNumber, String accountHolder) { }

    /** Customer view: no commission. transferContent is what to write in the bank transfer. */
    public record PaymentView(UUID id, UUID shipmentId, String shipmentCode, BigDecimal amount, PaymentStatus status, PaymentMethod method,
                              String transferReference, String rejectionReason, Instant reportedAt, Instant paidAt, BankInfo bank, String transferContent,
                              BigDecimal refundedAmount) { }

    /** Driver view: the driver's own share of the order. */
    public record DriverPaymentView(UUID id, UUID shipmentId, String shipmentCode, BigDecimal amount, PaymentStatus status, PaymentMethod method, Instant paidAt,
                                    boolean lead, boolean canConfirmCash, BigDecimal myShare, BigDecimal myCommission, BigDecimal myEarning) { }

    public record AdminPaymentView(UUID id, UUID shipmentId, String shipmentCode, String customerName, BigDecimal amount, BigDecimal commissionRate,
                                   BigDecimal commissionAmount, PaymentStatus status, PaymentMethod method, String transferReference, String rejectionReason,
                                   Instant reportedAt, Instant paidAt, Instant createdAt, BigDecimal refundedAmount) { }

    public record ReportTransferRequest(
            @NotBlank(message = "Vui lòng nhập mã giao dịch") @Size(max = 100, message = "Mã giao dịch tối đa 100 ký tự") String reference) { }

    public record ReasonRequest(
            @NotBlank(message = "Vui lòng nhập lý do") @Size(min = 5, max = 500, message = "Lý do dài 5–500 ký tự") String reason) { }

    public record ReferenceRequest(
            @NotBlank(message = "Vui lòng nhập mã giao dịch") @Size(max = 100, message = "Mã giao dịch tối đa 100 ký tự") String reference) { }

    public record WalletView(BigDecimal balance, BigDecimal pendingPayouts, BigDecimal available, BigDecimal payoutMinimum, BankInfo platformBank) { }

    public record WalletEntryView(UUID id, WalletEntryType type, BigDecimal amount, UUID shipmentId, String shipmentCode, UUID payoutId, String note, Instant createdAt) { }

    public record PayoutRequest(
            @NotNull(message = "Vui lòng nhập số tiền") @Positive(message = "Số tiền phải lớn hơn 0") @Digits(integer = 12, fraction = 0, message = "Số tiền là số nguyên đồng") BigDecimal amount,
            @NotBlank(message = "Vui lòng nhập tên ngân hàng") @Size(max = 100, message = "Tên ngân hàng tối đa 100 ký tự") String bankName,
            @NotBlank(message = "Vui lòng nhập số tài khoản") @Pattern(regexp = "^[0-9]{6,20}$", message = "Số tài khoản gồm 6–20 chữ số") String accountNumber,
            @NotBlank(message = "Vui lòng nhập tên chủ tài khoản") @Size(max = 100, message = "Tên chủ tài khoản tối đa 100 ký tự") String accountHolder) { }

    public record PayoutView(UUID id, UUID driverId, String driverName, BigDecimal amount, String bankName, String accountNumber, String accountHolder,
                             PayoutStatus status, String transferReference, String rejectionReason, Instant requestedAt, Instant processedAt) { }

    public record LedgerRequest(
            @NotNull(message = "Vui lòng nhập số tiền") @Digits(integer = 12, fraction = 0, message = "Số tiền là số nguyên đồng") BigDecimal amount,
            @NotBlank(message = "Vui lòng nhập ghi chú") @Size(min = 5, max = 500, message = "Ghi chú dài 5–500 ký tự") String note) { }

    public record FinanceSummary(Instant from, Instant to,
                                 long paidOrders, BigDecimal paidAmount, BigDecimal commission, BigDecimal paidCash, BigDecimal paidTransfer,
                                 long unpaidOrders, BigDecimal unpaidAmount, long awaitingConfirmation,
                                 BigDecimal earnings, BigDecimal cashCollected, BigDecimal payouts, BigDecimal deposits, BigDecimal adjustments,
                                 BigDecimal owedToDrivers, BigDecimal owedByDrivers, long openPayouts, BigDecimal openPayoutAmount) { }

    public record DriverBalance(UUID driverId, String fullName, String phone, BigDecimal balance, Instant lastEntryAt) { }
}
