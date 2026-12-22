package com.cinepulse.common;

public enum PaymentMode {
    MOCK,
    /** Retained read-only for historical YouPI PG ledger rows. */
    YOUPI,
    STRIPE
}
