package com.truckgo.account;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users/me/sessions")
@PreAuthorize("isAuthenticated()")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "User", description = "Hồ sơ cá nhân của người dùng hiện tại")
public class SessionController {
    private final SessionService sessions;

    public SessionController(SessionService sessions) { this.sessions = sessions; }

    @GetMapping
    @Operation(summary = "Thiết bị đang đăng nhập")
    public ApiResponse<List<SessionService.DeviceSession>> list(@AuthenticationPrincipal AuthenticatedUser me, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", sessions.list(me.id(), me.sessionFamilyId()), request.getRequestURI());
    }

    @DeleteMapping("/{sessionId}")
    @Operation(summary = "Đăng xuất một thiết bị", description = "Có hiệu lực ngay, kể cả access token của thiết bị đó.")
    public ApiResponse<Void> revoke(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID sessionId, HttpServletRequest request) {
        sessions.revoke(me.id(), sessionId);
        return ApiResponse.success("Session revoked", null, request.getRequestURI());
    }

    @PostMapping("/revoke-others")
    @Operation(summary = "Đăng xuất mọi thiết bị khác")
    public ApiResponse<Map<String, Integer>> revokeOthers(@AuthenticationPrincipal AuthenticatedUser me, HttpServletRequest request) {
        return ApiResponse.success("Sessions revoked", Map.of("revoked", sessions.revokeOthers(me.id(), me.sessionFamilyId())), request.getRequestURI());
    }
}
