package com.truckgo.chat;

import com.truckgo.chat.ChatService.ChatView;
import com.truckgo.chat.ChatService.MessageView;
import com.truckgo.common.response.ApiResponse;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The same conversation seen from the customer's order, the driver's trip and the admin's order screen. */
@RestController
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Chat", description = "Nhắn tin giữa khách hàng và tài xế theo từng đơn")
public class ChatController {
    private final ChatService chat;
    private final com.truckgo.shipment.ShipmentAttachmentService attachments;

    public ChatController(ChatService chat, com.truckgo.shipment.ShipmentAttachmentService attachments) {
        this.chat = chat;
        this.attachments = attachments;
    }

    @PostMapping(value = {"/api/v1/customer/shipments/{shipmentId}/chat/images", "/api/v1/driver/trips/{shipmentId}/chat/images"},
            consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('CUSTOMER', 'DRIVER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Gửi ảnh trong cuộc trò chuyện (JPEG/PNG/WebP), kèm chú thích tùy chọn")
    public ApiResponse<MessageView> sendImage(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId,
                                              @org.springframework.web.bind.annotation.RequestParam("file") org.springframework.web.multipart.MultipartFile file,
                                              @org.springframework.web.bind.annotation.RequestParam(value = "caption", required = false) String caption,
                                              HttpServletRequest request) {
        if (caption != null && caption.strip().length() > 1000)
            throw new com.truckgo.common.exception.BusinessRuleException(HttpStatus.BAD_REQUEST, "INVALID_MESSAGE", "Chú thích tối đa 1000 ký tự");
        var saved = attachments.store(shipmentId, file, com.truckgo.shipment.AttachmentFileType.CHAT_IMAGE, me.id(),
                s -> chat.requireWritable(me.id(), me.role(), shipmentId));
        return ApiResponse.success("Message sent", chat.send(me.id(), me.role(), shipmentId, caption, saved.getId()), request.getRequestURI());
    }

    @GetMapping({"/api/v1/customer/shipments/{shipmentId}/chat/images/{attachmentId}", "/api/v1/driver/trips/{shipmentId}/chat/images/{attachmentId}",
            "/api/v1/admin/shipments/{shipmentId}/chat/images/{attachmentId}"})
    @PreAuthorize("hasAnyRole('CUSTOMER', 'DRIVER', 'ADMIN')")
    @Operation(summary = "Ảnh trong cuộc trò chuyện")
    public org.springframework.http.ResponseEntity<org.springframework.core.io.InputStreamResource> image(@AuthenticationPrincipal AuthenticatedUser me,
                                                                                                       @PathVariable UUID shipmentId, @PathVariable UUID attachmentId) {
        chat.requireChatImage(me.id(), me.role(), shipmentId, attachmentId);
        var content = attachments.openAuthorised(shipmentId, attachmentId);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(content.contentType()))
                .contentLength(content.size())
                .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofHours(1)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .body(new org.springframework.core.io.InputStreamResource(content.stream()));
    }

    @GetMapping({"/api/v1/customer/shipments/{shipmentId}/chat", "/api/v1/driver/trips/{shipmentId}/chat", "/api/v1/admin/shipments/{shipmentId}/chat"})
    @PreAuthorize("hasAnyRole('CUSTOMER', 'DRIVER', 'ADMIN')")
    @Operation(summary = "200 tin nhắn gần nhất (cũ trước), số tin chưa đọc, có gửi được không")
    public ApiResponse<ChatView> view(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", chat.view(me.id(), me.role(), shipmentId), request.getRequestURI());
    }

    @PostMapping({"/api/v1/customer/shipments/{shipmentId}/chat", "/api/v1/driver/trips/{shipmentId}/chat"})
    @PreAuthorize("hasAnyRole('CUSTOMER', 'DRIVER')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Gửi tin nhắn (1–1000 ký tự)")
    public ApiResponse<MessageView> send(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, @Valid @RequestBody SendMessageRequest body,
                                         HttpServletRequest request) {
        return ApiResponse.success("Message sent", chat.send(me.id(), me.role(), shipmentId, body.body()), request.getRequestURI());
    }

    @PostMapping({"/api/v1/customer/shipments/{shipmentId}/chat/read", "/api/v1/driver/trips/{shipmentId}/chat/read"})
    @PreAuthorize("hasAnyRole('CUSTOMER', 'DRIVER')")
    @Operation(summary = "Đánh dấu đã đọc")
    public ApiResponse<Void> read(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID shipmentId, HttpServletRequest request) {
        chat.read(me.id(), me.role(), shipmentId);
        return ApiResponse.success("Chat marked as read", null, request.getRequestURI());
    }
}
