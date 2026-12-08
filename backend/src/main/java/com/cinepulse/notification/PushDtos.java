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
            String token
    ) {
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
            boolean active,
            Instant lastSeenAt
    ) {
    }
}
