package com.cinepulse.notification;

import com.cinepulse.common.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Emitted when durable persistence of an incoming Meta webhook event fails,
 * returning HTTP 500 so Meta retries delivery later.
 */
public class WebhookPersistenceException extends ApiException {

    public WebhookPersistenceException(String message) {
        super(HttpStatus.INTERNAL_SERVER_ERROR, "WEBHOOK_PERSISTENCE_FAILED", message);
    }
}
