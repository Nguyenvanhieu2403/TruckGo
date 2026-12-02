package com.truckgo.dispute;

import com.truckgo.payment.PaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class DisputeDtos {
    private DisputeDtos() { }

    public record CreateDisputeRequest(@NotNull(message = "Vui lòng chọn loại khiếu nại") Dispute.Category category,
                                       @NotBlank(message = "Vui lòng mô tả vấn đề") @Size(min = 10, max = 2000, message = "Mô tả từ 10 đến 2000 ký tự") String description,
                                       @Size(max = 5, message = "Tối đa 5 ảnh") List<UUID> attachments) {
        public List<UUID> attachmentIds() { return attachments == null ? List.of() : attachments; }
    }

    public record RefundRequest(@NotNull(message = "Vui lòng nhập số tiền") @DecimalMin(value = "1", message = "Số tiền phải lớn hơn 0") BigDecimal amount,
                                @NotNull(message = "Vui lòng chọn hình thức") PaymentMethod method,
                                @Size(max = 100, message = "Mã giao dịch tối đa 100 ký tự") String reference,
                                @NotBlank(message = "Vui lòng nhập lý do") @Size(max = 500, message = "Lý do tối đa 500 ký tự") String reason,
                                @DecimalMin(value = "0", message = "Phần trừ tài xế không được âm") BigDecimal driverDeduction) { }

    /** accepted=false rejects the complaint. refund is optional and only for accepted complaints on a paid order. */
    public record ResolveDisputeRequest(@NotNull(message = "Vui lòng chọn chấp nhận hoặc từ chối") Boolean accepted,
                                        @NotBlank(message = "Vui lòng nhập kết quả xử lý") @Size(max = 2000, message = "Tối đa 2000 ký tự") String resolution,
                                        @Valid RefundRequest refund) { }

    public record DisputeView(UUID id, UUID shipmentId, String shipmentCode, UUID customerId, String customerName, Dispute.Category category,
                              String description, Dispute.Status status, String resolution, UUID refundId, BigDecimal refundAmount,
                              Instant resolvedAt, Instant createdAt, List<UUID> attachmentIds) { }
}
