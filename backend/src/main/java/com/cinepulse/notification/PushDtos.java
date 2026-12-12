package com.cinepulse.notification;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class PushDtos {

    private PushDtos() {
    }

    public record RegisterPushTokenRequest(
            @NotBlank(message = "platform is required")
            @Pattern(regexp = "ANDROID|WEB", message = "platform must be ANDROID or WEB")
            String platform,

            @NotBlank(message = "token is required")
            @Size(max = 2048, message = "token must not exceed 2048 characters")
            String token,

            @Size(max = 128, message = "deviceIdentifier must not exceed 128 characters")
            String deviceIdentifier
    ) {
        public RegisterPushTokenRequest(String platform, String token) {
            this(platform, token, null);
        }
    }

    public record DeletePushTokenRequest(
            @NotBlank(message = "token is required")
            @Size(max = 2048, message = "token must not exceed 2048 characters")
            String token
    ) {
    }

    public record PushTokenResponse(
            Long id,
            String platform,
            String deviceIdentifier,
            boolean active,
            Instant createdAt,
            Instant lastSeenAt,
            String tokenPreview
    ) {
    }

    public record PushTestResponse(
            int activeDeviceCount,
            int sentCount,
            int failedCount,
            boolean firebaseConfigured,
            String message
    ) {
    }
}
