package com.cinepulse.payment.youpi;

import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.GlobalExceptionHandler;
import com.cinepulse.config.WebhookRawBodyFilter;
import com.cinepulse.payment.youpi.YoupiPaymentDtos.YoupiWebhookAckResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class YoupiWebhookControllerTest {

    private YoupiPaymentService youpiPaymentService;
    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        youpiPaymentService = mock(YoupiPaymentService.class);
        WebhookRawBodyFilter filter = new WebhookRawBodyFilter(262_144, JsonMapper.builder().build(), Clock.systemUTC());
        mockMvc = MockMvcBuilders
                .standaloneSetup(new YoupiWebhookController(youpiPaymentService))
                .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC()))
                .addFilters(filter)
                .build();
    }

    @Test
    void forwardsUntouchedRawBytesAndHeadersToService() throws Exception {
        byte[] raw = "{  \"event\": \"OBSERVED_SUCCESS\", \"paymentId\": \"yp-1\", \"amountPaise\": 10000 }\n"
                .getBytes(StandardCharsets.UTF_8);

        when(youpiPaymentService.handleWebhook(
                eq(raw),
                eq("sha256=sig1"),
                eq("sha256=sig2"),
                eq("deliv-raw-1"),
                eq("1734000000000")
        )).thenReturn(new YoupiWebhookAckResponse(true, false, "CONFIRMED", "deliv-raw-1"));

        mockMvc.perform(post("/api/v1/webhooks/youpi")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Gateway-Signature", "sha256=sig1")
                        .header("X-Gateway-Signature-V2", "sha256=sig2")
                        .header("X-Gateway-Delivery-Id", "deliv-raw-1")
                        .header("X-Gateway-Timestamp", "1734000000000")
                        .content(raw))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(true))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        verify(youpiPaymentService).handleWebhook(eq(raw), eq("sha256=sig1"), eq("sha256=sig2"), eq("deliv-raw-1"), eq("1734000000000"));
    }

    @Test
    void returns403WhenSignatureVerificationFails() throws Exception {
        when(youpiPaymentService.handleWebhook(any(), any(), any(), any(), any()))
                .thenThrow(new ForbiddenException("INVALID_WEBHOOK_SIGNATURE", "X-Gateway-Signature mismatch"));

        mockMvc.perform(post("/api/v1/webhooks/youpi")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Gateway-Signature", "sha256=bad")
                        .header("X-Gateway-Delivery-Id", "deliv-bad")
                        .header("X-Gateway-Timestamp", "1734000000000")
                        .content("{\"event\":\"OBSERVED_SUCCESS\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_WEBHOOK_SIGNATURE"));
    }
}
