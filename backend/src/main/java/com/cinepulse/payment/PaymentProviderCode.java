package com.cinepulse.payment;

public enum PaymentProviderCode {
    MOCK_GATEWAY,
    /** Retained read-only for historical YouPI PG ledger rows. */
    YOUPI_PG,
    STRIPE
}
