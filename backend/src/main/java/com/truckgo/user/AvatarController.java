package com.truckgo.user;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.security.AuthenticatedUser;
import com.truckgo.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.UUID;

@RestController
@PreAuthorize("isAuthenticated()")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "User", description = "Hồ sơ cá nhân của người dùng hiện tại")
public class AvatarController {
    private final AvatarService avatars;

    public AvatarController(AvatarService avatars) { this.avatars = avatars; }

    @PutMapping(value = "/api/v1/users/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Đổi ảnh đại diện", description = "JPEG/PNG/WebP, tối đa 2 MB.")
    public ApiResponse<UserResponse> upload(@AuthenticationPrincipal AuthenticatedUser me, @RequestParam("file") MultipartFile file, HttpServletRequest request) {
        return ApiResponse.success("Avatar updated", avatars.upload(me.id(), file), request.getRequestURI());
    }

    @DeleteMapping("/api/v1/users/me/avatar")
    @Operation(summary = "Xóa ảnh đại diện")
    public ApiResponse<UserResponse> remove(@AuthenticationPrincipal AuthenticatedUser me, HttpServletRequest request) {
        return ApiResponse.success("Avatar removed", avatars.remove(me.id()), request.getRequestURI());
    }

    @GetMapping("/api/v1/users/{userId}/avatar")
    @Operation(summary = "Ảnh đại diện", description = "Của chính mình, của tài xế (mọi người đã đăng nhập) hoặc bất kỳ ai (ADMIN).")
    public ResponseEntity<InputStreamResource> content(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID userId) {
        AvatarService.Content content = avatars.open(me, userId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(content.contentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .body(new InputStreamResource(content.stream()));
    }
}
