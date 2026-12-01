package com.truckgo.account.dto;

import com.truckgo.user.StrongPassword;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AccountDtos {
    private AccountDtos() { }

    public record IdentifierRequest(
            @NotBlank(message = "Vui lòng nhập email hoặc số điện thoại") @Size(max = 254, message = "Giá trị quá dài") String identifier) { }

    public record ConfirmCodeRequest(
            @NotBlank(message = "Vui lòng nhập email hoặc số điện thoại") @Size(max = 254, message = "Giá trị quá dài") String identifier,
            @NotBlank(message = "Vui lòng nhập mã xác nhận") @Pattern(regexp = "\\s*\\d{6}\\s*", message = "Mã xác nhận gồm 6 chữ số") String code) { }

    public record ResetPasswordRequest(
            @NotBlank(message = "Vui lòng nhập email hoặc số điện thoại") @Size(max = 254, message = "Giá trị quá dài") String identifier,
            @NotBlank(message = "Vui lòng nhập mã xác nhận") @Pattern(regexp = "\\s*\\d{6}\\s*", message = "Mã xác nhận gồm 6 chữ số") String code,
            @NotNull(message = "Vui lòng nhập mật khẩu mới") @StrongPassword String newPassword,
            @NotNull(message = "Vui lòng xác nhận mật khẩu mới") String confirmNewPassword) {

        @AssertTrue(message = "Mật khẩu xác nhận không khớp")
        public boolean isConfirmNewPasswordMatching() { return newPassword == null || newPassword.equals(confirmNewPassword); }
    }

    public record VerificationResult(boolean emailVerified, boolean phoneVerified, String status) { }
}
