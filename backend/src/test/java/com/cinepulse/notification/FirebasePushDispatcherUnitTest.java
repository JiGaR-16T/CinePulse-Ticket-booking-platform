package com.cinepulse.notification;

import com.cinepulse.common.AuditService;
import com.cinepulse.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FirebasePushDispatcherUnitTest {

    private static AppProperties props(boolean firebaseEnabled) {
        return new AppProperties(
                new AppProperties.Booking(10, 10, 2, new BigDecimal("0.10"), new BigDecimal("150.00"), 7, 20, 30000, 100, true, 0.85),
                new AppProperties.Payment("MOCK"),
                new AppProperties.Whatsapp("MOCK", false, false, "v21.0", "", "", "", "", false, "cinepulse_booking_confirmed_v1", 5000, 10000, 20000, 120, "https://graph.facebook.com", true, 5000, 10, true, 30000, List.of(1, 5, 15), 262144, 120),
                new AppProperties.Security("secret", "pepper", Map.of(), 1, List.of(), List.of(), true, 15, 7, 60, 10, 5, 900),
                new AppProperties.Show(25),
                new AppProperties.Tmdb("", "", "https://api.themoviedb.org/3", "https://image.tmdb.org/t/p", 60),
                new AppProperties.Firebase(firebaseEnabled, firebaseEnabled ? "/tmp/fake-firebase.json" : "")
        );
    }

    @Test
    void dispatchesToActiveTokensAndDeactivatesInvalidToken() {
        PushTokenService tokenService = mock(PushTokenService.class);
        AuditService auditService = mock(AuditService.class);
        when(tokenService.findActiveTokensForUser(42L)).thenReturn(List.of("good-token", "stale-token"));

        FirebasePushDispatcher.PushTransport fakeTransport = (token, title, body, data) ->
                "stale-token".equals(token)
                        ? FirebasePushDispatcher.PushSendOutcome.failure(true, "UNREGISTERED")
                        : FirebasePushDispatcher.PushSendOutcome.ok();

        FirebasePushDispatcher dispatcher = new FirebasePushDispatcher(props(true), tokenService, auditService, fakeTransport);
        dispatcher.dispatch(new FirebasePushDispatcher.PushNotificationEvent(
                42L, 99L, "BOOKING_CONFIRMED", "Booking Confirmed", "Ref CP-123", "CP-123"
        ));

        verify(tokenService, never()).markTokenInactive("good-token");
        verify(tokenService).markTokenInactive("stale-token");
        verify(auditService).record(eq(42L), eq("PUSH_DISPATCHED"), eq("BOOKING"), eq(99L), anyMap());
    }

    @Test
    void skipsSafelyWhenFirebaseNotConfigured() {
        PushTokenService tokenService = mock(PushTokenService.class);
        AuditService auditService = mock(AuditService.class);
        when(tokenService.findActiveTokensForUser(42L)).thenReturn(List.of("token-1"));

        FirebasePushDispatcher dispatcher = new FirebasePushDispatcher(
                props(false),
                tokenService,
                auditService,
                (t, title, body, data) -> FirebasePushDispatcher.PushSendOutcome.ok()
        );
        assertThatCode(() -> dispatcher.dispatch(new FirebasePushDispatcher.PushNotificationEvent(
                42L, 99L, "BOOKING_CONFIRMED", "Booking Confirmed", "Ref CP-123", "CP-123"
        ))).doesNotThrowAnyException();

        verify(auditService).record(eq(42L), eq("PUSH_SKIPPED_UNCONFIGURED"), eq("BOOKING"), eq(99L), anyMap());
    }

    @Test
    void transportExceptionNeverPropagatesToCaller() {
        PushTokenService tokenService = mock(PushTokenService.class);
        AuditService auditService = mock(AuditService.class);
        when(tokenService.findActiveTokensForUser(42L)).thenReturn(List.of("token-1"));

        FirebasePushDispatcher dispatcher = new FirebasePushDispatcher(
                props(true),
                tokenService,
                auditService,
                (t, title, body, data) -> {
                    throw new IllegalStateException("Simulated FCM outage");
                }
        );

        assertThatCode(() -> dispatcher.dispatch(new FirebasePushDispatcher.PushNotificationEvent(
                42L, 99L, "BOOKING_CONFIRMED", "Booking Confirmed", "Ref CP-123", "CP-123"
        ))).doesNotThrowAnyException();
    }
}
