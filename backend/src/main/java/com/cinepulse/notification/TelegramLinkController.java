package com.cinepulse.notification;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.ServiceUnavailableException;
import com.cinepulse.config.WebhookRawBodyFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;

/**
 * Per-user Telegram linking flow:
 * <ul>
 *   <li>{@code GET /api/v1/notifications/telegram/link} creates a signed opaque deep-link token so
 *       each customer connects their OWN Telegram chat (never a shared/admin chat).</li>
 *   <li>{@code POST /api/v1/webhooks/telegram} verifies {@code X-Telegram-Bot-Api-Secret-Token},
 *       binds {@code userId -> chatId} in Redis, and sends that booking's ticket directly to them.</li>
 * </ul>
 */
@RestController
@Profile("!foundation-smoke")
public class TelegramLinkController {

    private static final Logger log = LoggerFactory.getLogger(TelegramLinkController.class);
    private static final SecureRandom RNG = new SecureRandom();

    public record TelegramLinkResponse(
            boolean enabled,
            boolean linked,
            String botUsername,
            String deepLink
    ) {
    }

    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final BookingConfirmationNotifier notifier;
    private final JsonMapper jsonMapper;
    private final boolean telegramEnabled;
    private final String botUsername;
    private final String webhookSecret;

    public TelegramLinkController(
            ObjectProvider<StringRedisTemplate> redisProvider,
            BookingConfirmationNotifier notifier,
            JsonMapper jsonMapper,
            @Value("${cinepulse.telegram.enabled:false}") boolean telegramEnabled,
            @Value("${cinepulse.telegram.bot-username:cinepluse_bot}") String botUsername,
            @Value("${cinepulse.telegram.webhook-secret:}") String webhookSecret
    ) {
        this.redisProvider = redisProvider;
        this.notifier = notifier;
        this.jsonMapper = jsonMapper;
        this.telegramEnabled = telegramEnabled;
        this.botUsername = botUsername == null || botUsername.isBlank() ? "cinepluse_bot" : botUsername.trim().replaceFirst("^@", "");
        this.webhookSecret = webhookSecret == null ? "" : webhookSecret.trim();
    }

    @GetMapping("/api/v1/notifications/telegram/link")
    public ResponseEntity<TelegramLinkResponse> createLink(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(name = "bookingId", required = false) Long bookingId
    ) {
        if (!telegramEnabled) {
            return ResponseEntity.ok(new TelegramLinkResponse(false, false, botUsername, null));
        }
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            throw new ServiceUnavailableException("Telegram linking store temporarily unavailable");
        }
        long userId = principal.uid();
        boolean linked = StringUtils.hasText(redis.opsForValue().get(BookingConfirmationNotifier.telegramUserKey(userId)));
        byte[] bytes = new byte[12];
        RNG.nextBytes(bytes);
        String token = "t_" + HexFormat.of().formatHex(bytes);
        String payload = userId + ":" + (bookingId != null && bookingId > 0 ? bookingId : "");
        redis.opsForValue().set(BookingConfirmationNotifier.telegramLinkKey(token), payload, Duration.ofHours(24));
        String deepLink = "https://t.me/" + botUsername + "?start=" + token;
        return ResponseEntity.ok(new TelegramLinkResponse(true, linked, botUsername, deepLink));
    }

    @PostMapping("/api/v1/webhooks/telegram")
    public ResponseEntity<Map<String, Object>> handleTelegramWebhook(
            @RequestHeader(name = "X-Telegram-Bot-Api-Secret-Token", required = false) String secretHeader,
            HttpServletRequest request
    ) {
        if (!StringUtils.hasText(webhookSecret)) {
            log.warn("Rejected Telegram webhook: TELEGRAM_WEBHOOK_SECRET is not configured");
            throw new ForbiddenException("INVALID_TELEGRAM_SECRET", "Telegram webhook secret token is not configured");
        }
        byte[] expected = webhookSecret.getBytes(StandardCharsets.UTF_8);
        byte[] actual = (secretHeader == null ? "" : secretHeader.trim()).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new ForbiddenException("INVALID_TELEGRAM_SECRET", "Invalid Telegram webhook secret token");
        }
        byte[] raw = WebhookRawBodyFilter.getRawBody(request);
        if (raw == null || raw.length == 0) {
            return ResponseEntity.ok(Map.of("ok", true));
        }
        try {
            JsonNode root = jsonMapper.readTree(raw);
            JsonNode msg = root.path("message");
            String chatId = msg.path("chat").path("id").asString("");
            String text = msg.path("text").asString("").trim();
            if (!StringUtils.hasText(chatId) || !text.startsWith("/start")) {
                return ResponseEntity.ok(Map.of("ok", true));
            }
            String[] parts = text.split("\\s+");
            if (parts.length < 2 || !parts[1].startsWith("t_")) {
                notifier.sendTelegramTextMessage(
                        chatId,
                        "Hi! Open your Booking Confirmation page on CinePulse and tap 'Get Ticket on Telegram' to link your account."
                );
                return ResponseEntity.ok(Map.of("ok", true));
            }
            String token = parts[1].trim();
            StringRedisTemplate redis = redisProvider.getIfAvailable();
            if (redis == null) {
                return ResponseEntity.ok(Map.of("ok", true));
            }
            String mapping = redis.opsForValue().getAndDelete(BookingConfirmationNotifier.telegramLinkKey(token));
            if (!StringUtils.hasText(mapping)) {
                notifier.sendTelegramTextMessage(
                        chatId,
                        "This Telegram link has expired. Please tap 'Get Ticket on Telegram' on CinePulse again."
                );
                return ResponseEntity.ok(Map.of("ok", true));
            }
            String[] ids = mapping.split(":", -1);
            long userId = Long.parseLong(ids[0]);
            redis.opsForValue().set(BookingConfirmationNotifier.telegramUserKey(userId), chatId);
            log.info("Linked personal Telegram chat for userId={}", userId);
            notifier.sendTelegramTextMessage(
                    chatId,
                    "\u2705 Your Telegram is now connected to CinePulse! All your movie ticket confirmations will arrive right here."
            );
            if (ids.length > 1 && StringUtils.hasText(ids[1])) {
                long bookingId = Long.parseLong(ids[1]);
                notifier.sendBookingConfirmationToTelegramChat(bookingId, chatId);
            }
        } catch (RuntimeException ex) {
            log.warn("Telegram webhook processing skipped: {}", ex.getClass().getSimpleName());
        }
        return ResponseEntity.ok(Map.of("ok", true));
    }
}
