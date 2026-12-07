package com.cinepulse.notification;

import com.cinepulse.common.AuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class WhatsAppWebhookSecurityUnitTest {

    private static final String APP_SECRET = "super-secret-meta-app-secret-value-1234";
    private static final String VERIFY_TOKEN = "verify-token-secret-value-1234";

    @Test
    void verifyTokenRejectsMismatchedBlankAndNullValuesInConstantTime() {
        assertThat(WhatsAppWebhookSignatureVerifier.verifyVerifyToken(VERIFY_TOKEN, VERIFY_TOKEN)).isTrue();
        assertThat(WhatsAppWebhookSignatureVerifier.verifyVerifyToken(VERIFY_TOKEN, VERIFY_TOKEN + "x")).isFalse();
        assertThat(WhatsAppWebhookSignatureVerifier.verifyVerifyToken(VERIFY_TOKEN, "")).isFalse();
        assertThat(WhatsAppWebhookSignatureVerifier.verifyVerifyToken(VERIFY_TOKEN, null)).isFalse();
        assertThat(WhatsAppWebhookSignatureVerifier.verifyVerifyToken("", "")).isFalse();
    }

    @Test
    void hmacSignatureEnforcesExactRawBytesPrefixLengthAndHexFormat() {
        byte[] raw = "{\"entry\": [{\"changes\": [{\"value\": {\"statuses\": [{\"id\": \"wamid.1\", \"status\": \"sent\"}]}}]}]}"
                .getBytes(StandardCharsets.UTF_8);
        byte[] reserializedCompact = "{\"entry\":[{\"changes\":[{\"value\":{\"statuses\":[{\"id\":\"wamid.1\",\"status\":\"sent\"}]}}]}]}"
                .getBytes(StandardCharsets.UTF_8);

        String validSig = WhatsAppWebhookSignatureVerifier.signHexForTestOrHeader(APP_SECRET, raw);

        assertThat(WhatsAppWebhookSignatureVerifier.verifySignature(APP_SECRET, raw, validSig)).isTrue();
        // Re-serialized compact JSON must NOT validate against raw-byte signature
        assertThat(WhatsAppWebhookSignatureVerifier.verifySignature(APP_SECRET, reserializedCompact, validSig)).isFalse();
        assertThat(WhatsAppWebhookSignatureVerifier.verifySignature(APP_SECRET, raw, null)).isFalse();
        assertThat(WhatsAppWebhookSignatureVerifier.verifySignature(APP_SECRET, raw, "")).isFalse();
        assertThat(WhatsAppWebhookSignatureVerifier.verifySignature(APP_SECRET, raw, validSig.replace("sha256=", ""))).isFalse();
        assertThat(WhatsAppWebhookSignatureVerifier.verifySignature(APP_SECRET, raw, "sha256=zzzz")).isFalse();
        assertThat(WhatsAppWebhookSignatureVerifier.verifySignature(APP_SECRET, raw, validSig.substring(0, validSig.length() - 2))).isFalse();
        assertThat(WhatsAppWebhookSignatureVerifier.verifySignature("wrong-secret", raw, validSig)).isFalse();
    }

    @Test
    void buildsDeterministicPiiFreeDedupKeysAndParsesStatusesSafely() {
        String rawPhone = "+919876543210";
        String k1 = WhatsAppWebhookService.buildDeterministicDedupKey(
                "wamid.ABC", "SENT", "1733500000", rawPhone, null, "CP_NOTIF:10:1");
        String k2 = WhatsAppWebhookService.buildDeterministicDedupKey(
                "wamid.ABC", "SENT", "1733500000", rawPhone, null, "CP_NOTIF:10:1");
        String kDiffStatus = WhatsAppWebhookService.buildDeterministicDedupKey(
                "wamid.ABC", "DELIVERED", "1733500000", rawPhone, null, "CP_NOTIF:10:1");
        String kDiffTs = WhatsAppWebhookService.buildDeterministicDedupKey(
                "wamid.ABC", "SENT", "1733500001", rawPhone, null, "CP_NOTIF:10:1");

        assertThat(k1).isEqualTo(k2)
                .startsWith("WA_EVT:")
                .hasSize(71)
                .doesNotContain("9876543210");
        assertThat(kDiffStatus).isNotEqualTo(k1);
        assertThat(kDiffTs).isNotEqualTo(k1);

        @SuppressWarnings("unchecked")
        ObjectProvider<WebhookPersistenceHook> hookProvider = mock(ObjectProvider.class);
        WhatsAppWebhookService service = new WhatsAppWebhookService(
                JsonMapper.builder().build(),
                mock(AuditService.class),
                mock(JdbcTemplate.class),
                mock(WhatsAppWebhookReconciler.class),
                hookProvider,
                mock(PlatformTransactionManager.class)
        );

        String metaPayload = """
                {
                  "object": "whatsapp_business_account",
                  "entry": [{
                    "changes": [{
                      "field": "messages",
                      "value": {
                        "messages": [{"id": "wamid.INBOUND", "from": "919876543210", "text": {"body": "Hi"}}],
                        "statuses": [{
                          "id": "wamid.OUT_1",
                          "status": "failed",
                          "timestamp": "1733500100",
                          "recipient_id": "919876543210",
                          "biz_opaque_callback_data": "CP_NOTIF:99:1",
                          "errors": [{"code": 131026, "message": "Recipient +919876543210 undeliverable"}]
                        }]
                      }
                    }]
                  }]
                }
                """;
        List<WhatsAppWebhookService.ParsedStatusEvent> parsed = service.parseStatusEvents(
                metaPayload.getBytes(StandardCharsets.UTF_8));
        assertThat(parsed).hasSize(1);
        WhatsAppWebhookService.ParsedStatusEvent ev = parsed.getFirst();
        assertThat(ev.providerMessageId()).isEqualTo("wamid.OUT_1");
        assertThat(ev.webhookStatus()).isEqualTo("FAILED");
        assertThat(ev.bizOpaqueRef()).isEqualTo("CP_NOTIF:99:1");
        assertThat(ev.safeDetails().get("errorCode")).isEqualTo("131026");
        assertThat(String.valueOf(ev.safeDetails().get("errorDetail"))).doesNotContain("9876543210");
    }
}
