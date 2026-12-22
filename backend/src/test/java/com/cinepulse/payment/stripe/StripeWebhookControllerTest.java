package com.cinepulse.payment.stripe;

import com.cinepulse.config.WebhookRawBodyFilter;
import com.cinepulse.payment.stripe.StripePaymentDtos.StripeWebhookAckResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StripeWebhookControllerTest {

    @Test
    void forwardsRawBodyAndStripeSignatureHeader() throws Exception {
        StripePaymentService service = mock(StripePaymentService.class);
        byte[] raw = "{\"id\":\"evt_1\",\"type\":\"payment_intent.succeeded\"}".getBytes(StandardCharsets.UTF_8);
        when(service.handleWebhook(eq(raw), eq("t=123,v1=abc")))
                .thenReturn(new StripeWebhookAckResponse(true, false, "CONFIRMED", "evt_1"));

        MockMvc mvc = MockMvcBuilders.standaloneSetup(new StripeWebhookController(service)).build();

        mvc.perform(post("/api/v1/webhooks/stripe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Stripe-Signature", "t=123,v1=abc")
                        .requestAttr(WebhookRawBodyFilter.RAW_BODY_ATTR, raw)
                        .content(raw))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(true))
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.outcome").value("CONFIRMED"))
                .andExpect(jsonPath("$.eventId").value("evt_1"));

        verify(service).handleWebhook(eq(raw), eq("t=123,v1=abc"));
    }
}
