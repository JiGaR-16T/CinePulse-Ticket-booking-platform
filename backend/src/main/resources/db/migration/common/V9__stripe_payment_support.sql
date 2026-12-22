-- Stripe payment integration schema extension (backward compatible with MOCK_GATEWAY and historical YOUPI_PG rows)

-- 1. Extend payments & refunds check constraints to permit STRIPE while keeping MOCK and YOUPI readable
DO $$
DECLARE
    r RECORD;
BEGIN
    FOR r IN
        SELECT c.conname
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        WHERE n.nspname = 'public'
          AND t.relname = 'payments'
          AND c.contype = 'c'
          AND (
            pg_get_constraintdef(c.oid) ~ 'payment_mode'
            OR pg_get_constraintdef(c.oid) ~ 'provider_code'
            OR pg_get_constraintdef(c.oid) ~ 'payment_status'
            OR c.conname = 'chk_pay_paid_at_strict'
          )
    LOOP
        EXECUTE format('ALTER TABLE public.payments DROP CONSTRAINT %I', r.conname);
    END LOOP;

    FOR r IN
        SELECT c.conname
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        WHERE n.nspname = 'public'
          AND t.relname = 'refunds'
          AND c.contype = 'c'
          AND pg_get_constraintdef(c.oid) ~ 'refund_mode'
    LOOP
        EXECUTE format('ALTER TABLE public.refunds DROP CONSTRAINT %I', r.conname);
    END LOOP;
END $$;

ALTER TABLE public.payments
    ADD CONSTRAINT chk_payments_payment_mode CHECK (payment_mode IN ('MOCK', 'YOUPI', 'STRIPE')),
    ADD CONSTRAINT chk_payments_provider_code CHECK (provider_code IN ('MOCK_GATEWAY', 'YOUPI_PG', 'STRIPE')),
    ADD CONSTRAINT chk_payments_payment_status CHECK (payment_status IN ('PENDING', 'SUCCESS', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'NEEDS_REFUND')),
    ADD CONSTRAINT chk_pay_paid_at_strict CHECK (
        (payment_status IN ('SUCCESS', 'NEEDS_REFUND') AND paid_at IS NOT NULL)
        OR
        (payment_status IN ('PENDING', 'FAILED', 'CANCELLED', 'TIMED_OUT') AND paid_at IS NULL)
    );

ALTER TABLE public.refunds
    ADD CONSTRAINT chk_refunds_refund_mode CHECK (refund_mode IN ('MOCK', 'YOUPI', 'STRIPE'));

-- 2. Update payment state-machine & immutability trigger to accept STRIPE/STRIPE
--    while keeping MOCK/MOCK_GATEWAY, historical YOUPI/YOUPI_PG, and all immutability rules intact
CREATE OR REPLACE FUNCTION fn_protect_successful_payment()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_bk_status VARCHAR(16);
  v_bk_total  NUMERIC(10,2);
BEGIN
  IF TG_OP = 'DELETE' THEN
    IF OLD.payment_status <> 'PENDING' THEN
      RAISE EXCEPTION 'Immutability violation: settled/terminal payment % (status=%) cannot be deleted', OLD.id, OLD.payment_status;
    END IF;
    RETURN OLD;
  END IF;

  IF TG_OP = 'INSERT' THEN
    IF NEW.payment_status <> 'PENDING' OR NEW.paid_at IS NOT NULL THEN
      RAISE EXCEPTION 'State-machine violation: new payment must start as PENDING with paid_at NULL (got %, paid_at=%)', NEW.payment_status, NEW.paid_at;
    END IF;
    IF NOT (
      (NEW.payment_mode = 'MOCK' AND NEW.provider_code = 'MOCK_GATEWAY')
      OR
      (NEW.payment_mode = 'YOUPI' AND NEW.provider_code = 'YOUPI_PG')
      OR
      (NEW.payment_mode = 'STRIPE' AND NEW.provider_code = 'STRIPE')
    ) THEN
      RAISE EXCEPTION 'Security violation: unsupported payment_mode/provider_code combination (%, %)', NEW.payment_mode, NEW.provider_code;
    END IF;
    -- Plain SELECT relies on caller's prior global-order FOR UPDATE lock on bookings without lock inversion
    SELECT b.status, b.total_price INTO v_bk_status, v_bk_total FROM bookings b WHERE b.id = NEW.booking_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Payment rejected: booking % does not exist', NEW.booking_id;
    END IF;
    IF v_bk_status <> 'HOLD' THEN
      RAISE EXCEPTION 'Payment rejected: booking % has status %, expected HOLD', NEW.booking_id, v_bk_status;
    END IF;
    IF NEW.amount <> v_bk_total THEN
      RAISE EXCEPTION 'Amount mismatch: payment amount (%) must equal booking total_price (%)', NEW.amount, v_bk_total;
    END IF;
    RETURN NEW;
  END IF;

  IF TG_OP = 'UPDATE' THEN
    IF OLD.payment_status = 'SUCCESS'
       AND OLD.provider_code = 'YOUPI_PG'
       AND NEW.payment_status = OLD.payment_status
       AND NEW.id IS NOT DISTINCT FROM OLD.id
       AND NEW.booking_id IS NOT DISTINCT FROM OLD.booking_id
       AND NEW.idempotency_key IS NOT DISTINCT FROM OLD.idempotency_key
       AND NEW.payment_mode IS NOT DISTINCT FROM OLD.payment_mode
       AND NEW.provider_code IS NOT DISTINCT FROM OLD.provider_code
       AND NEW.amount IS NOT DISTINCT FROM OLD.amount
       AND NEW.payment_method IS NOT DISTINCT FROM OLD.payment_method
       AND NEW.transaction_ref IS NOT DISTINCT FROM OLD.transaction_ref
       AND NEW.created_at IS NOT DISTINCT FROM OLD.created_at
       AND NEW.paid_at IS NOT DISTINCT FROM OLD.paid_at
       AND NEW.external_payment_id IS NOT DISTINCT FROM OLD.external_payment_id THEN
      -- Preserve historical YOUPI_PG idempotent reconciliation enrichment
      RETURN NEW;
    END IF;

    IF OLD.payment_status = 'NEEDS_REFUND'
       AND OLD.provider_code = 'STRIPE'
       AND NEW.payment_status = OLD.payment_status
       AND NEW.id IS NOT DISTINCT FROM OLD.id
       AND NEW.booking_id IS NOT DISTINCT FROM OLD.booking_id
       AND NEW.idempotency_key IS NOT DISTINCT FROM OLD.idempotency_key
       AND NEW.payment_mode IS NOT DISTINCT FROM OLD.payment_mode
       AND NEW.provider_code IS NOT DISTINCT FROM OLD.provider_code
       AND NEW.amount IS NOT DISTINCT FROM OLD.amount
       AND NEW.payment_method IS NOT DISTINCT FROM OLD.payment_method
       AND NEW.transaction_ref IS NOT DISTINCT FROM OLD.transaction_ref
       AND NEW.created_at IS NOT DISTINCT FROM OLD.created_at
       AND NEW.paid_at IS NOT DISTINCT FROM OLD.paid_at
       AND NEW.external_payment_id IS NOT DISTINCT FROM OLD.external_payment_id THEN
      -- Allow settlement_state / last_webhook_delivery_id enrichment on NEEDS_REFUND Stripe payments (e.g. REFUNDED)
      RETURN NEW;
    END IF;

    IF OLD.payment_status <> 'PENDING' THEN
      RAISE EXCEPTION 'State-machine/immutability violation: terminal payment % (status=%) is completely immutable and cannot be updated', OLD.id, OLD.payment_status;
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.booking_id IS DISTINCT FROM OLD.booking_id
       OR NEW.idempotency_key IS DISTINCT FROM OLD.idempotency_key
       OR NEW.payment_mode IS DISTINCT FROM OLD.payment_mode
       OR NEW.provider_code IS DISTINCT FROM OLD.provider_code
       OR NEW.amount IS DISTINCT FROM OLD.amount
       OR NEW.payment_method IS DISTINCT FROM OLD.payment_method
       OR NEW.transaction_ref IS DISTINCT FROM OLD.transaction_ref
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
      RAISE EXCEPTION 'Immutability violation: immutable payment attributes on % cannot be modified during settlement', OLD.id;
    END IF;
    IF NEW.payment_status NOT IN ('SUCCESS', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'NEEDS_REFUND') THEN
      RAISE EXCEPTION 'Invalid payment state transition: PENDING -> % on payment %', NEW.payment_status, OLD.id;
    END IF;
  END IF;

  RETURN NEW;
END;
$$;

-- 3. Update full-refund invariant trigger to permit STRIPE refund_mode and NEEDS_REFUND late payments
CREATE OR REPLACE FUNCTION fn_enforce_full_refund_invariant()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
  v_pay_status VARCHAR(16);
  v_pay_amount NUMERIC(10,2);
BEGIN
  IF TG_OP = 'DELETE' THEN
    IF OLD.refund_status = 'PROCESSED' THEN
      RAISE EXCEPTION 'Immutability violation: PROCESSED refund % cannot be deleted', OLD.id;
    END IF;
    RETURN OLD;
  END IF;

  IF TG_OP = 'INSERT' THEN
    IF NEW.refund_status <> 'INITIATED' OR NEW.completed_at IS NOT NULL THEN
      RAISE EXCEPTION 'State-machine violation: new refund must start as INITIATED with completed_at NULL (got %)', NEW.refund_status;
    END IF;
    IF NEW.refund_mode NOT IN ('MOCK', 'YOUPI', 'STRIPE') THEN
      RAISE EXCEPTION 'Security violation: unsupported refund_mode %', NEW.refund_mode;
    END IF;
  END IF;

  IF TG_OP = 'UPDATE' THEN
    IF OLD.refund_status = 'PROCESSED' THEN
      RAISE EXCEPTION 'Immutability violation: PROCESSED refund % is terminal and cannot be modified', OLD.id;
    END IF;
    IF NOT (
      (OLD.refund_status = 'INITIATED' AND NEW.refund_status IN ('PROCESSED', 'FAILED'))
      OR
      (OLD.refund_status = 'FAILED' AND NEW.refund_status = 'PROCESSED')
    ) THEN
      RAISE EXCEPTION 'Invalid refund state transition: % -> % on refund %', OLD.refund_status, NEW.refund_status, OLD.id;
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.payment_id IS DISTINCT FROM OLD.payment_id
       OR NEW.booking_id IS DISTINCT FROM OLD.booking_id
       OR NEW.refund_mode IS DISTINCT FROM OLD.refund_mode
       OR NEW.amount IS DISTINCT FROM OLD.amount
       OR NEW.refund_ref IS DISTINCT FROM OLD.refund_ref
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
      RAISE EXCEPTION 'Immutability violation: immutable attributes on refund % cannot be altered', OLD.id;
    END IF;
  END IF;

  SELECT p.payment_status, p.amount
  INTO v_pay_status, v_pay_amount
  FROM payments p
  WHERE p.id = NEW.payment_id AND p.booking_id = NEW.booking_id
  FOR SHARE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Linked payment (% for booking %) not found', NEW.payment_id, NEW.booking_id;
  END IF;
  IF v_pay_status NOT IN ('SUCCESS', 'NEEDS_REFUND') THEN
    RAISE EXCEPTION 'Refund denied: payment % has status %, expected SUCCESS or NEEDS_REFUND', NEW.payment_id, v_pay_status;
  END IF;
  IF v_pay_amount <= 0.00 THEN
    RAISE EXCEPTION 'Refund denied: zero-amount payment % cannot produce a positive refund row', NEW.payment_id;
  END IF;
  IF NEW.amount <> v_pay_amount THEN
    RAISE EXCEPTION 'Full-refund invariant violated: refund amount (%) must equal collected payment amount (%)', NEW.amount, v_pay_amount;
  END IF;
  RETURN NEW;
END;
$$;

-- 4. Durable Stripe webhook event deduplication table (idempotency on Stripe event.id)
CREATE TABLE IF NOT EXISTS public.stripe_webhook_events (
    event_id VARCHAR(128) PRIMARY KEY,
    event_type VARCHAR(64) NOT NULL,
    payment_intent_id VARCHAR(128),
    outcome_status VARCHAR(32) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_stripe_webhook_events_pi
    ON public.stripe_webhook_events (payment_intent_id);

GRANT SELECT, INSERT ON public.stripe_webhook_events TO cinepulse_app;
