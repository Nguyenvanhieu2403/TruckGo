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

    public ChatController(ChatService chat) {
        this.chat = chat;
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
