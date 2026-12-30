package com.cinepulse.notification;

import com.cinepulse.common.PasswordResetEmailPort;
import com.cinepulse.ticket.QrTokenService;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Free, zero-business-verification booking confirmation notifier supporting:
 * <ul>
 *   <li>Telegram Bot API ({@code TELEGRAM_ENABLED=true}, {@code TELEGRAM_BOT_TOKEN}, {@code TELEGRAM_CHAT_ID})</li>
 *   <li>Resend HTTPS Email API ({@code EMAIL_ENABLED=true}, {@code RESEND_API_KEY}, {@code EMAIL_FROM}, optional {@code RESEND_OVERRIDE_TO})</li>
 * </ul>
 * Dispatches synchronously post-commit so Vercel serverless containers complete the HTTP calls
 * before freezing. Any error is logged and swallowed so paid bookings are never affected.
 */
@Service
@Profile("!foundation-smoke")
public class BookingConfirmationNotifier implements PasswordResetEmailPort {

    private static final Logger log = LoggerFactory.getLogger(BookingConfirmationNotifier.class);

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH);

    private static final String BOOKING_DETAIL_SQL = """
            SELECT b.id AS booking_id,
                   b.booking_reference,
                   b.total_price,
                   u.name AS user_name,
                   u.email AS user_email,
                   m.title AS movie_title,
                   m.certification AS movie_cert,
                   f.code AS format_code,
                   l.name AS language_name,
                   sc.name AS screen_name,
                   t.name AS theater_name,
                   c.name AS city_name,
                   t.timezone AS theater_timezone,
                   sh.start_at,
                   tk.ticket_code,
                   tk.qr_nonce,
                   tk.key_version,
                   tk.status AS ticket_status
            FROM public.bookings b
            INNER JOIN public.users u ON u.id = b.user_id
            INNER JOIN public.shows sh ON sh.id = b.show_id
            INNER JOIN public.movies m ON m.id = sh.movie_id
            INNER JOIN public.formats f ON f.id = sh.format_id
            INNER JOIN public.languages l ON l.id = sh.language_id
            INNER JOIN public.screens sc ON sc.id = sh.screen_id
            INNER JOIN public.theaters t ON t.id = sc.theater_id
            INNER JOIN public.cities c ON c.id = t.city_id
            LEFT JOIN LATERAL (
                SELECT t1.ticket_code, t1.qr_nonce, t1.key_version, t1.status
                FROM public.tickets t1
                WHERE t1.booking_id = b.id
                ORDER BY t1.id DESC
                LIMIT 1
            ) tk ON TRUE
            WHERE b.id = ?
            """;

    private static final String BOOKING_SEATS_SQL = """
            SELECT seat_category_snapshot, seat_number_snapshot
            FROM public.booking_seats
            WHERE booking_id = ?
            ORDER BY seat_id ASC
            """;

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;
    private final RestClient restClient;
    private final boolean telegramEnabled;
    private final String telegramBotToken;
    private final String telegramChatId;
    private final String telegramBaseUrl;
    private final boolean emailEnabled;
    private final String resendApiKey;
    private final String emailFrom;
    private final String emailOverrideTo;
    private final String resendBaseUrl;
    private final String publicBaseUrl;
    private final boolean smtpEnabled;
    private final String smtpHost;
    private final int smtpPort;
    private final String smtpUsername;
    private final String smtpPassword;
    private final String smtpFromName;
    private final SmtpHtmlSender smtpSender;
    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private ObjectProvider<QrTokenService> qrTokenServiceProvider;
    private boolean gmailScriptEnabled;
    private String gmailScriptUrl = "";
    private String gmailScriptSecret = "";
    private RestClient gmailScriptRestClient;

    @FunctionalInterface
    interface SmtpHtmlSender {
        void send(String to, String subject, String html, byte[] inlineQrPng) throws Exception;

        default void send(String to, String subject, String html) throws Exception {
            send(to, subject, html, null);
        }
    }

    @Autowired
    public BookingConfirmationNotifier(
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            ObjectProvider<StringRedisTemplate> redisProvider,
            ObjectProvider<QrTokenService> qrTokenServiceProvider,
            @Value("${cinepulse.telegram.enabled:false}") boolean telegramEnabled,
            @Value("${cinepulse.telegram.bot-token:}") String telegramBotToken,
            @Value("${cinepulse.telegram.chat-id:}") String telegramChatId,
            @Value("${cinepulse.telegram.base-url:https://api.telegram.org}") String telegramBaseUrl,
            @Value("${cinepulse.email.enabled:false}") boolean emailEnabled,
            @Value("${cinepulse.email.resend-api-key:}") String resendApiKey,
            @Value("${cinepulse.email.from:CinePulse <onboarding@resend.dev>}") String emailFrom,
            @Value("${cinepulse.email.override-to:}") String emailOverrideTo,
            @Value("${cinepulse.email.resend-base-url:https://api.resend.com}") String resendBaseUrl,
            @Value("${CORS_ALLOWED_ORIGINS:http://localhost:5173}") String corsAllowedOrigins,
            @Value("${cinepulse.email.smtp-enabled:false}") boolean smtpEnabled,
            @Value("${cinepulse.email.smtp-host:smtp.gmail.com}") String smtpHost,
            @Value("${cinepulse.email.smtp-port:587}") int smtpPort,
            @Value("${cinepulse.email.smtp-username:}") String smtpUsername,
            @Value("${cinepulse.email.smtp-password:}") String smtpPassword,
            @Value("${cinepulse.email.smtp-from-name:CinePulse}") String smtpFromName,
            @Value("${cinepulse.email.gmail-script-enabled:false}") boolean gmailScriptEnabled,
            @Value("${cinepulse.email.gmail-script-url:}") String gmailScriptUrl,
            @Value("${cinepulse.email.gmail-script-secret:}") String gmailScriptSecret
    ) {
        this(
                jdbcTemplate, jsonMapper, buildRestClient(),
                telegramEnabled, telegramBotToken, telegramChatId, telegramBaseUrl,
                emailEnabled, resendApiKey, emailFrom, emailOverrideTo, resendBaseUrl,
                resolvePublicBaseUrl(corsAllowedOrigins),
                smtpEnabled, smtpHost, smtpPort, smtpUsername, smtpPassword, smtpFromName, null,
                redisProvider
        );
        this.qrTokenServiceProvider = qrTokenServiceProvider;
        configureGmailScript(gmailScriptEnabled, gmailScriptUrl, gmailScriptSecret, buildRedirectRestClient());
    }

    void configureGmailScript(boolean enabled, String url, String secret, RestClient client) {
        this.gmailScriptEnabled = enabled;
        this.gmailScriptUrl = url == null ? "" : url.trim();
        this.gmailScriptSecret = secret == null ? "" : secret.trim();
        this.gmailScriptRestClient = client != null ? client : buildRedirectRestClient();
    }

    BookingConfirmationNotifier(
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            RestClient restClient,
            boolean telegramEnabled,
            String telegramBotToken,
            String telegramChatId,
            String telegramBaseUrl,
            boolean emailEnabled,
            String resendApiKey,
            String emailFrom,
            String emailOverrideTo,
            String resendBaseUrl
    ) {
        this(
                jdbcTemplate, jsonMapper, restClient,
                telegramEnabled, telegramBotToken, telegramChatId, telegramBaseUrl,
                emailEnabled, resendApiKey, emailFrom, emailOverrideTo, resendBaseUrl,
                "http://localhost:5173",
                false, "smtp.gmail.com", 587, "", "", "CinePulse", null
        );
    }

    BookingConfirmationNotifier(
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            RestClient restClient,
            boolean telegramEnabled,
            String telegramBotToken,
            String telegramChatId,
            String telegramBaseUrl,
            boolean emailEnabled,
            String resendApiKey,
            String emailFrom,
            String emailOverrideTo,
            String resendBaseUrl,
            String publicBaseUrl
    ) {
        this(
                jdbcTemplate, jsonMapper, restClient,
                telegramEnabled, telegramBotToken, telegramChatId, telegramBaseUrl,
                emailEnabled, resendApiKey, emailFrom, emailOverrideTo, resendBaseUrl,
                publicBaseUrl,
                false, "smtp.gmail.com", 587, "", "", "CinePulse", null
        );
    }

    BookingConfirmationNotifier(
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            RestClient restClient,
            boolean telegramEnabled,
            String telegramBotToken,
            String telegramChatId,
            String telegramBaseUrl,
            boolean emailEnabled,
            String resendApiKey,
            String emailFrom,
            String emailOverrideTo,
            String resendBaseUrl,
            String publicBaseUrl,
            boolean smtpEnabled,
            String smtpHost,
            int smtpPort,
            String smtpUsername,
            String smtpPassword,
            String smtpFromName,
            SmtpHtmlSender smtpSender
    ) {
        this(
                jdbcTemplate, jsonMapper, restClient,
                telegramEnabled, telegramBotToken, telegramChatId, telegramBaseUrl,
                emailEnabled, resendApiKey, emailFrom, emailOverrideTo, resendBaseUrl,
                publicBaseUrl,
                smtpEnabled, smtpHost, smtpPort, smtpUsername, smtpPassword, smtpFromName, smtpSender,
                null
        );
    }

    BookingConfirmationNotifier(
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            RestClient restClient,
            boolean telegramEnabled,
            String telegramBotToken,
            String telegramChatId,
            String telegramBaseUrl,
            boolean emailEnabled,
            String resendApiKey,
            String emailFrom,
            String emailOverrideTo,
            String resendBaseUrl,
            String publicBaseUrl,
            boolean smtpEnabled,
            String smtpHost,
            int smtpPort,
            String smtpUsername,
            String smtpPassword,
            String smtpFromName,
            SmtpHtmlSender smtpSender,
            ObjectProvider<StringRedisTemplate> redisProvider
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
        this.restClient = restClient;
        this.telegramEnabled = telegramEnabled;
        this.telegramBotToken = telegramBotToken == null ? "" : telegramBotToken.trim();
        this.telegramChatId = telegramChatId == null ? "" : telegramChatId.trim();
        this.telegramBaseUrl = (telegramBaseUrl == null || telegramBaseUrl.isBlank()
                ? "https://api.telegram.org" : telegramBaseUrl.trim()).replaceAll("/+$", "");
        this.emailEnabled = emailEnabled;
        this.resendApiKey = resendApiKey == null ? "" : resendApiKey.trim();
        this.emailFrom = emailFrom == null || emailFrom.isBlank()
                ? "CinePulse <onboarding@resend.dev>" : emailFrom.trim();
        this.emailOverrideTo = emailOverrideTo == null ? "" : emailOverrideTo.trim();
        this.resendBaseUrl = (resendBaseUrl == null || resendBaseUrl.isBlank()
                ? "https://api.resend.com" : resendBaseUrl.trim()).replaceAll("/+$", "");
        this.publicBaseUrl = (publicBaseUrl == null || publicBaseUrl.isBlank()
                ? "http://localhost:5173" : publicBaseUrl.trim()).replaceAll("/+$", "");
        this.smtpEnabled = smtpEnabled;
        this.smtpHost = smtpHost == null || smtpHost.isBlank() ? "smtp.gmail.com" : smtpHost.trim();
        this.smtpPort = smtpPort > 0 ? smtpPort : 587;
        this.smtpUsername = smtpUsername == null ? "" : smtpUsername.trim();
        // Google displays 16-char App Passwords with spaces; strip spaces for SMTP auth.
        this.smtpPassword = smtpPassword == null ? "" : smtpPassword.replace(" ", "").trim();
        this.smtpFromName = smtpFromName == null || smtpFromName.isBlank() ? "CinePulse" : smtpFromName.trim();
        this.smtpSender = smtpSender != null ? smtpSender : this::defaultSmtpSend;
        this.redisProvider = redisProvider;
    }

    public static String telegramUserKey(long userId) {
        return "cinepulse:telegram:user:" + userId;
    }

    public static String telegramLinkKey(String token) {
        return "cinepulse:telegram:link:" + token;
    }

    String lookupUserTelegramChatId(long userId) {
        StringRedisTemplate redis = redisProvider != null ? redisProvider.getIfAvailable() : null;
        if (redis == null) {
            return null;
        }
        try {
            String val = redis.opsForValue().get(telegramUserKey(userId));
            return StringUtils.hasText(val) ? val.trim() : null;
        } catch (RuntimeException ex) {
            log.debug("Telegram user chat lookup skipped for userId={}: {}", userId, ex.getClass().getSimpleName());
            return null;
        }
    }

    private boolean isGmailScriptActive() {
        return gmailScriptEnabled && StringUtils.hasText(gmailScriptUrl) && StringUtils.hasText(gmailScriptSecret);
    }

    private boolean isSmtpActive() {
        return smtpEnabled && StringUtils.hasText(smtpUsername) && StringUtils.hasText(smtpPassword);
    }

    private boolean isResendActive() {
        return emailEnabled && StringUtils.hasText(resendApiKey);
    }

    private boolean isAnyEmailChannelActive() {
        return isGmailScriptActive() || isSmtpActive() || isResendActive();
    }

    private void sendViaGmailScript(String to, String subject, String html, byte[] inlineQrPng, String logLabel) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("secret", gmailScriptSecret);
            payload.put("to", to);
            payload.put("subject", subject);
            payload.put("html", html);
            payload.put("name", smtpFromName);
            if (inlineQrPng != null && inlineQrPng.length > 0) {
                payload.put("qrBase64", Base64.getEncoder().encodeToString(inlineQrPng));
            }
            RestClient client = gmailScriptRestClient != null ? gmailScriptRestClient : restClient;
            String[] responseHolder = new String[1];
            Integer status = client.post()
                    .uri(gmailScriptUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(jsonMapper.writeValueAsString(payload))
                    .exchange((req, res) -> {
                        responseHolder[0] = res.bodyTo(String.class);
                        return res.getStatusCode().value();
                    });
            String body = responseHolder[0] == null ? "" : responseHolder[0];
            if (status != null && status >= 200 && status < 300 && body.contains("\"ok\":true")) {
                log.info("{} sent via Gmail Script httpStatus={}", logLabel, status);
            } else {
                log.warn("{} Gmail Script rejected httpStatus={}", logLabel, status);
            }
        } catch (Exception ex) {
            log.warn("{} Gmail Script failed: {}", logLabel, ex.getClass().getSimpleName());
        }
    }

    private void defaultSmtpSend(String to, String subject, String html, byte[] inlineQrPng) throws Exception {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(smtpHost);
        sender.setPort(smtpPort);
        sender.setUsername(smtpUsername);
        sender.setPassword(smtpPassword);
        Properties props = sender.getJavaMailProperties();
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.starttls.required", "true");
        props.put("mail.smtp.connectiontimeout", "5000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");

        MimeMessage message = sender.createMimeMessage();
        boolean multipart = inlineQrPng != null && inlineQrPng.length > 0;
        MimeMessageHelper helper = new MimeMessageHelper(message, multipart, "UTF-8");
        helper.setFrom(smtpUsername, smtpFromName);
        helper.setTo(to);
        helper.setSubject(subject);
        helper.setText(html, true);
        if (multipart) {
            helper.addInline("ticket-qr", new ByteArrayResource(inlineQrPng), "image/png");
        }
        sender.send(message);
    }

    private static RestClient buildRestClient() {
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(10));
        return RestClient.builder().requestFactory(factory).build();
    }

    private static RestClient buildRedirectRestClient() {
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(15));
        return RestClient.builder().requestFactory(factory).build();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBookingConfirmed(FirebasePushDispatcher.PushNotificationEvent event) {
        if (event == null || !"BOOKING_CONFIRMED".equals(event.eventType())) {
            return;
        }
        String userTelegramChatId = (telegramEnabled && StringUtils.hasText(telegramBotToken))
                ? lookupUserTelegramChatId(event.userId())
                : null;
        boolean doTelegram = StringUtils.hasText(userTelegramChatId);
        boolean doEmail = isAnyEmailChannelActive();
        if (!doTelegram && !doEmail) {
            return;
        }

        BookingSummary summary;
        try {
            summary = loadBookingSummary(event.bookingId());
        } catch (RuntimeException ex) {
            log.warn("Booking confirmation notifier failed to load bookingId={}: {}", event.bookingId(), ex.getClass().getSimpleName());
            return;
        }
        if (summary == null) {
            return;
        }

        // Send strictly to THIS user's linked Telegram chat (never to a global/owner chat).
        if (doTelegram) {
            sendTelegramToChat(summary, userTelegramChatId);
        }
        if (doEmail) {
            sendEmailQuietly(summary);
        }
    }

    BookingSummary loadBookingSummary(long bookingId) {
        QrTokenService qrTokenService = qrTokenServiceProvider != null ? qrTokenServiceProvider.getIfAvailable() : null;
        List<BookingSummary> rows = jdbcTemplate.query(
                BOOKING_DETAIL_SQL,
                (rs, rowNum) -> {
                    Timestamp ts = rs.getTimestamp("start_at");
                    String tz = rs.getString("theater_timezone");
                    ZoneId zone = StringUtils.hasText(tz) ? ZoneId.of(tz) : ZoneId.of("Asia/Kolkata");
                    ZonedDateTime local = ts != null ? ts.toInstant().atZone(zone) : ZonedDateTime.now(zone);
                    BigDecimal total = rs.getBigDecimal("total_price");
                    String totalStr = total != null ? total.setScale(2, RoundingMode.HALF_UP).toPlainString() : "0.00";
                    String ticketCode = rs.getString("ticket_code");
                    String qrNonce = rs.getString("qr_nonce");
                    Number keyVerObj = (Number) rs.getObject("key_version");
                    String qrPayload = null;
                    if (qrTokenService != null && StringUtils.hasText(ticketCode)
                            && StringUtils.hasText(qrNonce) && keyVerObj != null) {
                        try {
                            qrPayload = qrTokenService.regenerate(ticketCode, bookingId, qrNonce, keyVerObj.intValue());
                        } catch (RuntimeException ex) {
                            log.debug("QR regeneration skipped bookingId={}: {}", bookingId, ex.getClass().getSimpleName());
                        }
                    }
                    String cert = rs.getString("movie_cert");
                    String fmt = rs.getString("format_code");
                    String lang = rs.getString("language_name");
                    String metaLine = (StringUtils.hasText(cert) ? cert : "UA")
                            + " · " + (StringUtils.hasText(fmt) ? fmt : "2D")
                            + " · " + (StringUtils.hasText(lang) ? lang : "");
                    String screen = rs.getString("screen_name");
                    String ticketStatus = rs.getString("ticket_status");
                    return new BookingSummary(
                            rs.getLong("booking_id"),
                            rs.getString("booking_reference"),
                            rs.getString("user_name"),
                            rs.getString("user_email"),
                            rs.getString("movie_title"),
                            rs.getString("theater_name"),
                            rs.getString("city_name"),
                            local.format(DATE_FMT),
                            local.format(TIME_FMT),
                            "",
                            totalStr,
                            ticketCode,
                            metaLine,
                            StringUtils.hasText(screen) ? screen : "",
                            StringUtils.hasText(ticketStatus) ? ticketStatus : "ACTIVE",
                            qrPayload
                    );
                },
                bookingId
        );
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, List<String>> byCategory = new LinkedHashMap<>();
        jdbcTemplate.query(
                BOOKING_SEATS_SQL,
                rs -> {
                    String cat = rs.getString("seat_category_snapshot");
                    String num = rs.getString("seat_number_snapshot");
                    String key = StringUtils.hasText(cat) ? cat.trim().toUpperCase(Locale.ROOT) : "SEATS";
                    byCategory.computeIfAbsent(key, k -> new java.util.ArrayList<>()).add(num);
                },
                bookingId
        );
        String seatsText = byCategory.isEmpty()
                ? "N/A"
                : byCategory.entrySet().stream()
                        .map(e -> e.getKey() + ": " + String.join(", ", e.getValue()))
                        .reduce((a, b) -> a + " | " + b)
                        .orElse("N/A");
        BookingSummary base = rows.getFirst();
        return new BookingSummary(
                base.bookingId(), base.bookingReference(), base.customerName(), base.customerEmail(),
                base.movieTitle(), base.theaterName(), base.cityName(), base.showDate(), base.showTime(),
                seatsText, base.totalAmountInr(), base.ticketCode(),
                base.metaLine(), base.screenName(), base.ticketStatus(), base.qrPayload()
        );
    }

    void sendTelegramQuietly(BookingSummary s) {
        sendTelegramToChat(s, telegramChatId);
    }

    public void sendBookingConfirmationToTelegramChat(long bookingId, String chatId) {
        if (!telegramEnabled || !StringUtils.hasText(telegramBotToken) || !StringUtils.hasText(chatId)) {
            return;
        }
        try {
            BookingSummary summary = loadBookingSummary(bookingId);
            if (summary != null) {
                sendTelegramToChat(summary, chatId);
            }
        } catch (RuntimeException ex) {
            log.warn("Telegram replay send failed bookingId={}: {}", bookingId, ex.getClass().getSimpleName());
        }
    }

    public void sendTelegramTextMessage(String chatId, String text) {
        if (!telegramEnabled || !StringUtils.hasText(telegramBotToken) || !StringUtils.hasText(chatId)) {
            return;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("chat_id", chatId);
            body.put("text", text);
            String url = telegramBaseUrl + "/bot" + telegramBotToken + "/sendMessage";
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(jsonMapper.writeValueAsString(body))
                    .exchange((req, res) -> res.getStatusCode().value());
        } catch (RuntimeException ex) {
            log.warn("Telegram text message failed: {}", ex.getClass().getSimpleName());
        }
    }

    void sendTelegramToChat(BookingSummary s, String targetChatId) {
        if (!StringUtils.hasText(targetChatId)) {
            return;
        }
        String caption = "\uD83C\uDFAC *" + escapeMd(s.movieTitle()) + "* — Confirmed!\n"
                + escapeMd(venueLine(s)) + "\n"
                + escapeMd(s.showDate() + " · " + s.showTime()) + "\n"
                + "*Seats:* " + escapeMd(s.seatsText()) + "\n"
                + "*Booking Ref:* `" + s.bookingReference() + "`"
                + (StringUtils.hasText(s.ticketCode()) ? "\n*Ticket Code:* `" + s.ticketCode() + "`" : "")
                + "\n\nShow this QR at the cinema gate \uD83C\uDF7F";

        // Send rendered digital ticket stub PNG (with real scannable QR) when ticket payload is available.
        byte[] qrPng = buildQrPngSafely(s);
        if (qrPng != null) {
            try {
                TicketCardRenderer.TicketCardData cardData = new TicketCardRenderer.TicketCardData(
                        s.movieTitle(),
                        s.metaLine(),
                        venueLine(s),
                        s.showDate() + " · " + s.showTime(),
                        s.seatsText(),
                        s.bookingReference(),
                        s.ticketCode(),
                        s.ticketStatus()
                );
                byte[] stubPng = TicketCardRenderer.renderTicketStubPng(cardData, qrPng);
                MultiValueMap<String, Object> multipart = new LinkedMultiValueMap<>();
                multipart.add("chat_id", targetChatId);
                multipart.add("caption", caption);
                multipart.add("parse_mode", "Markdown");
                multipart.add("photo", new ByteArrayResource(stubPng) {
                    @Override
                    public String getFilename() {
                        return "cinepulse-ticket.png";
                    }
                });
                String photoUrl = telegramBaseUrl + "/bot" + telegramBotToken + "/sendPhoto";
                Integer status = restClient.post()
                        .uri(photoUrl)
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(multipart)
                        .exchange((req, res) -> res.getStatusCode().value());
                if (status != null && status >= 200 && status < 300) {
                    log.info("Telegram ticket photo sent bookingId={} httpStatus={}", s.bookingId(), status);
                    return;
                }
                log.warn("Telegram ticket photo rejected bookingId={} httpStatus={}; falling back to text", s.bookingId(), status);
            } catch (Exception ex) {
                log.warn("Telegram ticket photo render/send failed bookingId={}: {}; falling back to text",
                        s.bookingId(), ex.getClass().getSimpleName());
            }
        }

        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("chat_id", targetChatId);
            body.put("text", caption);
            body.put("parse_mode", "Markdown");
            String url = telegramBaseUrl + "/bot" + telegramBotToken + "/sendMessage";
            Integer status = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(jsonMapper.writeValueAsString(body))
                    .exchange((req, res) -> res.getStatusCode().value());
            if (status != null && status >= 200 && status < 300) {
                log.info("Telegram booking confirmation sent bookingId={} httpStatus={}", s.bookingId(), status);
            } else {
                log.warn("Telegram booking confirmation rejected bookingId={} httpStatus={}", s.bookingId(), status);
            }
        } catch (RuntimeException ex) {
            log.warn("Telegram booking confirmation failed bookingId={}: {}", s.bookingId(), ex.getClass().getSimpleName());
        }
    }

    private byte[] buildQrPngSafely(BookingSummary s) {
        String qrContent = StringUtils.hasText(s.qrPayload()) ? s.qrPayload() : s.ticketCode();
        if (!StringUtils.hasText(qrContent)) {
            return null;
        }
        try {
            return TicketCardRenderer.renderQrPng(qrContent, 420);
        } catch (Exception ex) {
            log.warn("QR PNG generation failed bookingId={}: {}", s.bookingId(), ex.getClass().getSimpleName());
            return null;
        }
    }

    private static String venueLine(BookingSummary s) {
        String base = StringUtils.hasText(s.theaterName()) ? s.theaterName() : s.cityName();
        return StringUtils.hasText(s.screenName()) ? base + " · " + s.screenName() : base;
    }

    void sendEmailQuietly(BookingSummary s) {
        byte[] qrPng = buildQrPngSafely(s);
        boolean hasQr = qrPng != null && qrPng.length > 0;
        String statusBadge = StringUtils.hasText(s.ticketStatus()) ? s.ticketStatus() : "ACTIVE";
        String qrBlock = hasQr
                ? "<div style=\"padding:26px 24px 22px;text-align:center;\">"
                        + "<div style=\"display:inline-block;background:#ffffff;border-radius:14px;padding:12px;\">"
                        + "<img src=\"cid:ticket-qr\" alt=\"Ticket QR Code\" width=\"200\" height=\"200\" "
                        + "style=\"display:block;width:200px;height:200px;border:0;\"/>"
                        + "</div>"
                        + "<p style=\"margin:14px 0 2px;font-size:12px;color:#7f8ca8;\">Ticket Code</p>"
                        + "<p style=\"margin:0;font-family:Consolas,monospace;font-size:15px;font-weight:700;"
                        + "letter-spacing:0.6px;color:#f8fafc;\">" + escapeHtml(s.ticketCode()) + "</p>"
                        + "</div>"
                : "";
        String html = "<div style=\"font-family:Segoe UI,Arial,sans-serif;max-width:600px;margin:0 auto;"
                + "background:#0f1526;color:#f8fafc;border-radius:18px;overflow:hidden;border:1px solid #28314e;\">"
                + "<div style=\"background:linear-gradient(120deg,#161b33 0%,#52182c 100%);padding:22px 26px;"
                + "border-bottom:1px solid rgba(255,255,255,0.08);\">"
                + "<table style=\"width:100%;border-collapse:collapse;\"><tr>"
                + "<td style=\"vertical-align:top;\">"
                + "<h2 style=\"margin:0;font-size:22px;color:#f8fafc;line-height:1.25;\">" + escapeHtml(s.movieTitle()) + "</h2>"
                + (StringUtils.hasText(s.metaLine())
                        ? "<p style=\"margin:6px 0 0;font-size:13px;color:#b6c0d6;\">" + escapeHtml(s.metaLine()) + "</p>" : "")
                + "<p style=\"margin:4px 0 0;font-size:13px;color:#b6c0d6;\">" + escapeHtml(venueLine(s)) + "</p>"
                + "<p style=\"margin:3px 0 0;font-size:13px;color:#8e9ab5;\">" + escapeHtml(s.showDate() + " · " + s.showTime()) + "</p>"
                + "</td>"
                + "<td style=\"vertical-align:top;text-align:right;width:90px;\">"
                + "<span style=\"display:inline-block;background:#0d3527;color:#34d399;border:1px solid #1b6b4f;"
                + "border-radius:999px;padding:4px 12px;font-size:11px;font-weight:700;letter-spacing:0.5px;\">"
                + escapeHtml(statusBadge) + "</span>"
                + "</td>"
                + "</tr></table>"
                + "</div>"
                + "<div style=\"padding:18px 26px;border-bottom:2px dashed #28314e;\">"
                + "<table style=\"width:100%;border-collapse:collapse;\"><tr>"
                + "<td style=\"vertical-align:top;\">"
                + "<p style=\"margin:0 0 4px;font-size:11px;font-weight:700;color:#7f8ca8;letter-spacing:0.6px;\">SEATS</p>"
                + "<p style=\"margin:0;font-size:14px;font-weight:700;color:#f8fafc;\">" + escapeHtml(s.seatsText()) + "</p>"
                + "</td>"
                + "<td style=\"vertical-align:top;text-align:right;\">"
                + "<p style=\"margin:0 0 4px;font-size:11px;font-weight:700;color:#7f8ca8;letter-spacing:0.6px;\">BOOKING REF</p>"
                + "<p style=\"margin:0;font-family:Consolas,monospace;font-size:14px;font-weight:700;color:#f8fafc;\">"
                + escapeHtml(s.bookingReference()) + "</p>"
                + "</td>"
                + "</tr></table>"
                + "</div>"
                + qrBlock
                + "<div style=\"padding:0 26px 20px;text-align:center;\">"
                + "<p style=\"margin:0;font-size:12px;color:#7f8ca8;\">Amount Paid: &#8377;"
                + escapeHtml(s.totalAmountInr()) + " · Scan this QR at the cinema gate</p>"
                + "</div>"
                + "</div>";
        String subject = "CinePulse Ticket — " + s.movieTitle() + " (" + s.bookingReference() + ")";
        sendHtmlEmail(s.customerEmail(), subject, html, qrPng, "Email booking confirmation bookingId=" + s.bookingId());
    }

    @Override
    public void sendPasswordResetEmail(
            String recipientEmail,
            String recipientName,
            String rawResetToken,
            long ttlMinutes
    ) {
        if (!isAnyEmailChannelActive() || !StringUtils.hasText(rawResetToken)) {
            return;
        }
        String encodedToken = URLEncoder.encode(rawResetToken.trim(), StandardCharsets.UTF_8);
        String resetUrl = publicBaseUrl + "/reset-password?token=" + encodedToken;
        String displayName = StringUtils.hasText(recipientName) ? recipientName.trim() : "there";
        String html = "<div style=\"font-family:Segoe UI,Arial,sans-serif;max-width:560px;margin:0 auto;"
                + "background:#0f1221;color:#f5f7ff;border-radius:14px;overflow:hidden;border:1px solid #262b45;\">"
                + "<div style=\"background:linear-gradient(135deg,#e11d48,#fb7185);padding:20px 24px;\">"
                + "<h2 style=\"margin:0;color:#fff;font-size:20px;\">CinePulse — Reset Your Password</h2>"
                + "<p style=\"margin:4px 0 0;color:#ffe4e6;font-size:13px;\">Link expires in " + ttlMinutes + " minutes</p>"
                + "</div>"
                + "<div style=\"padding:22px 24px;font-size:14px;line-height:1.6;\">"
                + "<p style=\"margin:0 0 14px;\">Hi <strong>" + escapeHtml(displayName) + "</strong>,</p>"
                + "<p style=\"margin:0 0 18px;color:#e2e8f0;\">We received a request to reset your password for <strong>"
                + escapeHtml(recipientEmail) + "</strong>. Click below to choose a new password:</p>"
                + "<p style=\"margin:0 0 20px;\"><a href=\"" + escapeHtml(resetUrl) + "\" "
                + "style=\"display:inline-block;background:#e11d48;color:#fff;text-decoration:none;"
                + "font-weight:700;padding:12px 22px;border-radius:8px;\">Reset Password</a></p>"
                + "<p style=\"margin:18px 0 0;color:#94a3b8;font-size:12px;\">If you did not request a password reset, you can safely ignore this email.</p>"
                + "</div></div>";
        sendHtmlEmail(recipientEmail, "Reset your CinePulse password", html, null, "Password reset email");
    }

    private void sendHtmlEmail(String userEmail, String subject, String html, byte[] inlineQrPng, String logLabel) {
        if (isGmailScriptActive()) {
            if (!StringUtils.hasText(userEmail)) {
                return;
            }
            sendViaGmailScript(userEmail.trim(), subject, html, inlineQrPng, logLabel);
            return;
        }
        if (isSmtpActive()) {
            if (!StringUtils.hasText(userEmail)) {
                return;
            }
            try {
                smtpSender.send(userEmail.trim(), subject, html, inlineQrPng);
                log.info("{} sent via SMTP", logLabel);
            } catch (Exception ex) {
                log.warn("{} SMTP failed: {}", logLabel, ex.getClass().getSimpleName());
            }
            return;
        }
        if (!isResendActive()) {
            return;
        }
        String recipient = StringUtils.hasText(emailOverrideTo) ? emailOverrideTo : userEmail;
        if (!StringUtils.hasText(recipient)) {
            return;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("from", emailFrom);
            body.put("to", List.of(recipient));
            body.put("subject", subject);
            body.put("html", html);

            Integer status = restClient.post()
                    .uri(resendBaseUrl + "/emails")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + resendApiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(jsonMapper.writeValueAsString(body))
                    .exchange((req, res) -> res.getStatusCode().value());
            if (status != null && status >= 200 && status < 300) {
                log.info("{} sent via Resend httpStatus={}", logLabel, status);
            } else {
                log.warn("{} Resend rejected httpStatus={}", logLabel, status);
            }
        } catch (RuntimeException ex) {
            log.warn("{} Resend failed: {}", logLabel, ex.getClass().getSimpleName());
        }
    }

    static String resolvePublicBaseUrl(String corsAllowedOrigins) {
        if (StringUtils.hasText(corsAllowedOrigins)) {
            for (String origin : corsAllowedOrigins.split(",")) {
                String trimmed = origin.trim().replaceAll("/+$", "");
                if (trimmed.startsWith("https://") && !trimmed.contains("localhost")) {
                    return trimmed;
                }
            }
            for (String origin : corsAllowedOrigins.split(",")) {
                String trimmed = origin.trim().replaceAll("/+$", "");
                if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                    return trimmed;
                }
            }
        }
        return "http://localhost:5173";
    }

    private static String row(String label, String value) {
        return "<tr><td style=\"padding:6px 0;color:#94a3b8;width:120px;\">" + escapeHtml(label)
                + "</td><td style=\"padding:6px 0;font-weight:600;color:#fff;\">" + escapeHtml(value) + "</td></tr>";
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String escapeMd(String s) {
        if (s == null) return "";
        return s.replace("_", "\\_").replace("*", "\\*").replace("`", "'");
    }

    record BookingSummary(
            long bookingId,
            String bookingReference,
            String customerName,
            String customerEmail,
            String movieTitle,
            String theaterName,
            String cityName,
            String showDate,
            String showTime,
            String seatsText,
            String totalAmountInr,
            String ticketCode,
            String metaLine,
            String screenName,
            String ticketStatus,
            String qrPayload
    ) {
        BookingSummary(
                long bookingId,
                String bookingReference,
                String customerName,
                String customerEmail,
                String movieTitle,
                String theaterName,
                String cityName,
                String showDate,
                String showTime,
                String seatsText,
                String totalAmountInr,
                String ticketCode
        ) {
            this(bookingId, bookingReference, customerName, customerEmail, movieTitle, theaterName,
                    cityName, showDate, showTime, seatsText, totalAmountInr, ticketCode,
                    "UA · 2D · Hindi", "", "ACTIVE", null);
        }
    }
}
