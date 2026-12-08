package com.cinepulse.auth;

import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.common.ValidPassword;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Immutable authentication request/response DTOs. No {@code toString()} prints secret fields.
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank(message = "Name is required")
            @Size(min = 2, max = 120, message = "Name must be between 2 and 120 characters")
            String name,

            @NotBlank(message = "Email is required")
            @Email(message = "Invalid email format")
            @Size(max = 255, message = "Email must not exceed 255 characters")
            String email,

            @Size(max = 20, message = "Phone must not exceed 20 characters")
            @Pattern(regexp = "^$|^\\+?[1-9]\\d{6,14}$", message = "Phone must be a valid phone number")
            String phone,

            @NotBlank(message = "Password is required")
            @ValidPassword
            String password,

            @NotBlank(message = "WhatsApp number is required")
            @Pattern(regexp = "^\\+[1-9]\\d{6,14}$", message = "WhatsApp number must be in E.164 format (e.g. +919876543210)")
            String whatsappNumber,

            @NotNull(message = "WhatsApp notification consent is required")
            @AssertTrue(message = "WhatsApp notification consent is required")
            Boolean whatsappOptIn
    ) {
        public RegisterRequest {
            name = name == null ? null : name.trim();
            email = email == null ? null : email.trim();
            phone = phone == null ? null : phone.trim();
            whatsappNumber = whatsappNumber == null ? null : whatsappNumber.trim();
        }

        @Override
        public String toString() {
            return "RegisterRequest[email=" + email + ", password=[REDACTED]]";
        }
    }

    public record RegisterResponse(
            Long userId,
            String name,
            String email,
            String role,
            TicketDeliveryMode ticketMode
    ) {
    }

    public record LoginRequest(
            @NotBlank(message = "Email is required")
            @Email(message = "Invalid email format")
            @Size(max = 255, message = "Email must not exceed 255 characters")
            String email,

            @NotBlank(message = "Password is required")
            @Size(max = 128, message = "Password exceeds allowed length")
            String password
    ) {
        public LoginRequest {
            email = email == null ? null : email.trim();
        }

        @Override
        public String toString() {
            return "LoginRequest[email=" + email + ", password=[REDACTED]]";
        }
    }

    public record UserSummaryDto(
            Long userId,
            String name,
            String email,
            String role,
            TicketDeliveryMode ticketMode
    ) {
    }

    public record WebLoginResponse(
            String accessToken,
            String tokenType,
            long expiresInSec,
            UserSummaryDto user,
            String csrfToken
    ) {
        @Override
        public String toString() {
            return "WebLoginResponse[user=" + user + ", accessToken=[REDACTED], csrfToken=[REDACTED]]";
        }
    }

    public record MobileAuthResponse(
            String accessToken,
            String refreshToken,
            String tokenType,
            long expiresInSec,
            UserSummaryDto user
    ) {
        @Override
        public String toString() {
            return "MobileAuthResponse[user=" + user + ", tokens=[REDACTED]]";
        }
    }

    public record MobileRefreshRequest(
            @NotBlank(message = "Refresh token is required")
            String refreshToken
    ) {
        @Override
        public String toString() {
            return "MobileRefreshRequest[refreshToken=[REDACTED]]";
        }
    }

    public record LogoutRequest(
            Boolean allSessions
    ) {
    }

    public record ForgotPasswordRequest(
            @NotBlank(message = "Email is required")
            @Email(message = "Invalid email format")
            @Size(max = 255, message = "Email must not exceed 255 characters")
            String email
    ) {
        public ForgotPasswordRequest {
            email = email == null ? null : email.trim();
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ForgotPasswordResponse(
            String message,
            String devResetToken
    ) {
        @Override
        public String toString() {
            return "ForgotPasswordResponse[message=" + message + ", devResetToken=[REDACTED]]";
        }
    }

    public record ResetPasswordRequest(
            @NotBlank(message = "Reset token is required")
            String token,

            @NotBlank(message = "New password is required")
            @ValidPassword
            String newPassword
    ) {
        @Override
        public String toString() {
            return "ResetPasswordRequest[token=[REDACTED], newPassword=[REDACTED]]";
        }
    }

    public record ResetPasswordResponse(
            String message
    ) {
    }
}
