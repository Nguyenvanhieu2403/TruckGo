package com.truckgo.account;

import com.truckgo.account.dto.AccountDtos.ConfirmCodeRequest;
import com.truckgo.account.dto.AccountDtos.IdentifierRequest;
import com.truckgo.account.dto.AccountDtos.ResetPasswordRequest;
import com.truckgo.account.dto.AccountDtos.VerificationResult;
import com.truckgo.common.response.ApiResponse;
import com.truckgo.user.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public account-recovery endpoints. Request endpoints answer identically whether or not the account exists. */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Account", description = "Xác minh email/SĐT và đặt lại mật khẩu")
public class AccountController {
    private static final String SENT = "Nếu thông tin thuộc một tài khoản TruckGo, mã xác nhận đã được gửi.";
    private final VerificationService verification;

    public AccountController(VerificationService verification) { this.verification = verification; }

    @GetMapping("/options")
    @Operation(summary = "Cấu hình xác minh", description = "Cho giao diện biết có bắt buộc xác minh và kênh email/SMS nào đang hoạt động.")
    public ApiResponse<VerificationService.ChannelStatus> options(HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", verification.channels(), request.getRequestURI());
    }

    @PostMapping("/verification/send")
    @Operation(summary = "Gửi mã xác minh email/SĐT", description = "Luôn trả 202, kể cả khi tài khoản không tồn tại hoặc đã xác minh.")
    public ResponseEntity<ApiResponse<Void>> sendVerification(@Valid @RequestBody IdentifierRequest body, HttpServletRequest request) {
        verification.requestVerification(body.identifier(), request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.success(SENT, null, request.getRequestURI()));
    }

    @PostMapping("/verification/confirm")
    @Operation(summary = "Xác nhận mã xác minh", description = "Đánh dấu email/SĐT đã xác minh; tài khoản chờ xác minh được kích hoạt.")
    public ApiResponse<VerificationResult> confirmVerification(@Valid @RequestBody ConfirmCodeRequest body, HttpServletRequest request) {
        User user = verification.confirmVerification(body.identifier(), body.code(), request.getRemoteAddr());
        return ApiResponse.success("Verified", new VerificationResult(user.isEmailVerified(), user.isPhoneVerified(), user.getStatus().name()), request.getRequestURI());
    }

    @PostMapping("/password/forgot")
    @Operation(summary = "Quên mật khẩu", description = "Gửi mã đặt lại mật khẩu. Luôn trả 202.")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(@Valid @RequestBody IdentifierRequest body, HttpServletRequest request) {
        verification.requestPasswordReset(body.identifier(), request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.success(SENT, null, request.getRequestURI()));
    }

    @PostMapping("/password/reset")
    @Operation(summary = "Đặt lại mật khẩu bằng mã", description = "Đăng xuất mọi thiết bị của tài khoản.")
    public ApiResponse<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest body, HttpServletRequest request) {
        verification.resetPassword(body.identifier(), body.code(), body.newPassword(), request.getRemoteAddr());
        return ApiResponse.success("Password reset", null, request.getRequestURI());
    }
}
