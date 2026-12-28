package com.cinepulse.common;

/**
 * Port allowing {@code com.cinepulse.auth} to send password-reset emails without creating
 * a cross-module dependency on {@code com.cinepulse.notification}.
 */
public interface PasswordResetEmailPort {

    void sendPasswordResetEmail(
            String recipientEmail,
            String recipientName,
            String rawResetToken,
            long ttlMinutes
    );
}
