package com.cinepulse.user;

import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.common.ValidPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * Profile and administrative user management DTOs (never exposing password hashes or secrets).
 */
public final class UserDtos {

    private UserDtos() {
    }

    public record UserProfileDto(
            Long userId,
            String name,
            String email,
            String phone,
            String whatsappNumber,
            boolean whatsappOptIn,
            Instant whatsappOptedInAt,
            String role,
            TicketDeliveryMode ticketMode,
            boolean fbPreference,
            Instant createdAt
    ) {
    }

    public record UpdateProfileRequest(
            @NotBlank(message = "Name is required")
            @Size(min = 2, max = 120, message = "Name must be between 2 and 120 characters")
            String name,

            @Size(max = 20, message = "Phone must not exceed 20 characters")
            @Pattern(regexp = "^$|^\\+?[1-9]\\d{6,14}$", message = "Phone must be a valid phone number")
            String phone,

            @Size(max = 20, message = "WhatsApp number must not exceed 20 characters")
            String whatsappNumber,

            @NotNull(message = "whatsappOptIn is required")
            Boolean whatsappOptIn,

            @NotNull(message = "ticketMode is required")
            TicketDeliveryMode ticketMode,

            @NotNull(message = "fbPreference is required")
            Boolean fbPreference
    ) {
    }

    public record ChangePasswordRequest(
            @NotBlank(message = "Current password is required")
            @Size(max = 128, message = "Current password exceeds allowed length")
            String currentPassword,

            @NotBlank(message = "New password is required")
            @ValidPassword
            String newPassword
    ) {
        @Override
        public String toString() {
            return "ChangePasswordRequest[passwords=[REDACTED]]";
        }
    }

    public record AdminUserSummaryDto(
            Long userId,
            String name,
            String email,
            String phone,
            String role,
            boolean isActive,
            long authzVersion,
            TicketDeliveryMode ticketMode,
            boolean whatsappOptIn,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record UpdateUserStatusRequest(
            @NotNull(message = "isActive is required")
            Boolean isActive
    ) {
    }

    public record UserStatusResponse(
            Long userId,
            String email,
            String role,
            boolean isActive,
            long authzVersion,
            Instant updatedAt
    ) {
    }

    public record ChangeUserRoleRequest(
            @NotBlank(message = "roleName is required")
            String roleName,

            @Size(max = 255, message = "Reason must not exceed 255 characters")
            String reason
    ) {
    }

    public record UserRoleChangeResponse(
            Long userId,
            String email,
            String previousRole,
            String role,
            long authzVersion,
            Instant updatedAt
    ) {
    }
}
