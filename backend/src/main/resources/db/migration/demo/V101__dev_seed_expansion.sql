-- =============================================================================
-- CinePulse Phase 1 Dev Seed Expansion (V101 — DEV / LOCAL PROFILES ONLY)
-- Never edits V100. Strictly idempotent; respects all V1/V3 triggers & constraints.
-- Zero real PII or real-looking phone numbers; all fictional venues & accounts.
-- =============================================================================

-- 1. Tag V100 placeholder movies as DEMO without deleting any rows
UPDATE movies
SET metadata_source = 'DEMO'
WHERE poster_url LIKE 'https://placehold.invalid/%'
  AND metadata_source = 'ADMIN';

-- 2. Additional regional languages for TMDB IN imports
INSERT INTO languages (code, name)
VALUES
  ('MR', 'Marathi'),
  ('BN', 'Bengali'),
  ('PA', 'Punjabi'),
  ('GU', 'Gujarati'),
  ('BH', 'Bhojpuri')
ON CONFLICT (code) DO NOTHING;

-- 3. Expand to 12+ Indian cities
INSERT INTO cities (name, state, is_popular)
VALUES
  ('Kolkata', 'West Bengal', TRUE),
  ('Ahmedabad', 'Gujarat', TRUE),
  ('Jaipur', 'Rajasthan', FALSE),
  ('Kochi', 'Kerala', FALSE),
  ('Chandigarh', 'Chandigarh', FALSE),
  ('Lucknow', 'Uttar Pradesh', FALSE)
ON CONFLICT (name, state) DO NOTHING;

-- 4. Additional coupons / offers
INSERT INTO coupons (
  code, description, discount_type, discount_value, max_discount, min_order_amount,
  valid_from, valid_until, usage_limit, used_count, max_uses_per_user, is_active
)
VALUES
  ('CINEFEST25', '25% off up to Rs 250 on weekend festival shows', 'PERCENTAGE', 25.00, 250.00, 350.00,
   NOW() - INTERVAL '1 day', NOW() + INTERVAL '120 days', 1000, 0, 3, TRUE),
  ('MATINEE75', 'Flat Rs 75 off on morning and afternoon shows', 'FLAT', 75.00, NULL, 250.00,
   NOW() - INTERVAL '1 day', NOW() + INTERVAL '120 days', 1000, 0, 3, TRUE),
  ('FIRSTIMAX', 'Flat Rs 120 off on your first IMAX Laser ticket', 'FLAT', 120.00, NULL, 500.00,
   NOW() - INTERVAL '1 day', NOW() + INTERVAL '120 days', 500, 0, 1, TRUE)
ON CONFLICT (code) DO NOTHING;

-- 5. Ensure every city has at least 3 fictional theatres, 2 screens each, formats & seats
DO $$
DECLARE
  v_city RECORD;
  v_existing_count INT;
  v_th_idx INT;
  v_theater_id BIGINT;
  v_screen_id BIGINT;
  v_sc_idx INT;
  v_row_idx INT;
  v_col_idx INT;
  v_row_label TEXT;
  v_cat_normal BIGINT;
  v_cat_exec BIGINT;
  v_cat_prem BIGINT;
  v_cat_id BIGINT;
  v_fmt_2d BIGINT;
  v_fmt_3d BIGINT;
  v_fmt_imax BIGINT;
  v_fmt_4dx BIGINT;
  v_area_names TEXT[] := ARRAY['Central Plaza', 'Riverside District', 'Tech Park Avenue', 'Heritage Square'];
  v_th_prefixes TEXT[] := ARRAY['CinePulse Grand', 'Lumina Multiplex', 'Starlight Cinemas', 'Aurora Screens'];
BEGIN
  SELECT id INTO v_cat_normal FROM seat_categories WHERE name = 'NORMAL';
  SELECT id INTO v_cat_exec FROM seat_categories WHERE name = 'EXECUTIVE';
  SELECT id INTO v_cat_prem FROM seat_categories WHERE name = 'PREMIUM';
  SELECT id INTO v_fmt_2d FROM formats WHERE code = '2D';
  SELECT id INTO v_fmt_3d FROM formats WHERE code = '3D';
  SELECT id INTO v_fmt_imax FROM formats WHERE code = 'IMAX';
  SELECT id INTO v_fmt_4dx FROM formats WHERE code = '4DX';

  FOR v_city IN SELECT id, name FROM cities ORDER BY id LOOP
    SELECT COUNT(*) INTO v_existing_count FROM theaters WHERE city_id = v_city.id;
    FOR v_th_idx IN (v_existing_count + 1)..3 LOOP
      INSERT INTO theaters (city_id, name, area, address, timezone, logo_url, allows_cancellation, is_active)
      VALUES (
        v_city.id,
        v_th_prefixes[((v_city.id + v_th_idx) % 4) + 1] || ' ' || v_city.name,
        v_area_names[((v_th_idx - 1) % 4) + 1],
        'Plot ' || (10 + v_th_idx * 7) || ', ' || v_area_names[((v_th_idx - 1) % 4) + 1] || ', ' || v_city.name,
        'Asia/Kolkata',
        'https://placehold.invalid/theaters/venue-' || v_city.id || '-' || v_th_idx || '.svg',
        TRUE,
        TRUE
      )
      RETURNING id INTO v_theater_id;

      FOR v_sc_idx IN 1..2 LOOP
        INSERT INTO screens (theater_id, name, total_seats, sound_type)
        VALUES (
          v_theater_id,
          CASE WHEN v_sc_idx = 1 THEN 'Audi 1 (Laser)' ELSE 'Audi 2 (Dolby)' END,
          40,
          CASE WHEN v_sc_idx = 1 THEN 'Dolby Atmos' ELSE 'DTS:X' END
        )
        RETURNING id INTO v_screen_id;

        INSERT INTO screen_formats (screen_id, format_id)
        VALUES (v_screen_id, v_fmt_2d), (v_screen_id, v_fmt_3d)
        ON CONFLICT DO NOTHING;

        IF v_sc_idx = 1 AND v_fmt_imax IS NOT NULL THEN
          INSERT INTO screen_formats (screen_id, format_id) VALUES (v_screen_id, v_fmt_imax) ON CONFLICT DO NOTHING;
        END IF;
        IF v_sc_idx = 2 AND v_fmt_4dx IS NOT NULL THEN
          INSERT INTO screen_formats (screen_id, format_id) VALUES (v_screen_id, v_fmt_4dx) ON CONFLICT DO NOTHING;
        END IF;

        FOR v_row_idx IN 1..5 LOOP
          v_row_label := chr(64 + v_row_idx);
          v_cat_id := CASE
            WHEN v_row_idx <= 2 THEN v_cat_normal
            WHEN v_row_idx <= 4 THEN v_cat_exec
            ELSE v_cat_prem
          END;
          FOR v_col_idx IN 1..8 LOOP
            INSERT INTO seats (screen_id, seat_category_id, seat_number, seat_row, seat_col, is_active)
            VALUES (v_screen_id, v_cat_id, v_row_label || v_col_idx::text, v_row_label, v_col_idx, TRUE)
            ON CONFLICT DO NOTHING;
          END LOOP;
        END LOOP;
      END LOOP;
    END LOOP;
  END LOOP;
END $$;

-- 6. Fictional reviewer accounts + 80+ realistic reviews (fn_sync_movie_rating maintains movie ratings)
DO $$
DECLARE
  v_user_role BIGINT;
  v_rev_idx INT;
  v_uid BIGINT;
  v_movie RECORD;
  v_reviews TEXT[] := ARRAY[
    'Gripping screenplay with phenomenal sound design in the auditorium.',
    'Strong performances from the lead cast and crisp second-half pacing.',
    'Worth watching on the big screen for the cinematography alone.',
    'Emotional core lands well even when the runtime stretches slightly.',
    'Clean direction, memorable score, and a satisfying final act.',
    'Fun weekend watch with the family; great crowd energy in IMAX.'
  ];
  v_reviewer_ids BIGINT[] := ARRAY[]::BIGINT[];
  v_m_idx INT := 0;
BEGIN
  SELECT id INTO v_user_role FROM roles WHERE name = 'USER';

  FOR v_rev_idx IN 1..6 LOOP
    SELECT id INTO v_uid FROM users WHERE email = 'reviewer' || v_rev_idx || '@cinepulse.local';
    IF v_uid IS NULL THEN
      INSERT INTO users (
        role_id, name, email, password, phone,
        whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at, whatsapp_consent_source,
        ticket_mode, fb_preference, is_active, authz_version
      )
      VALUES (
        v_user_role,
        'CinePulse Reviewer ' || v_rev_idx,
        'reviewer' || v_rev_idx || '@cinepulse.local',
        public.crypt(encode(public.gen_random_bytes(32), 'hex'), public.gen_salt('bf', 12)),
        '+91900000010' || v_rev_idx,
        NULL, FALSE, NULL, NULL,
        'M_TICKET', TRUE, TRUE, 1
      )
      RETURNING id INTO v_uid;
    END IF;
    v_reviewer_ids := array_append(v_reviewer_ids, v_uid);
  END LOOP;

  FOR v_movie IN SELECT id FROM movies WHERE is_active = TRUE ORDER BY id LOOP
    v_m_idx := v_m_idx + 1;
    FOR v_rev_idx IN 1..4 LOOP
      v_uid := v_reviewer_ids[((v_m_idx + v_rev_idx - 1) % array_length(v_reviewer_ids, 1)) + 1];
      INSERT INTO reviews (user_id, movie_id, rating, comment, created_at, updated_at)
      VALUES (
        v_uid,
        v_movie.id,
        6 + ((v_m_idx + v_rev_idx) % 5),
        v_reviews[((v_m_idx + v_rev_idx - 1) % array_length(v_reviews, 1)) + 1],
        NOW() - ((v_m_idx + v_rev_idx) || ' hours')::interval,
        NOW() - ((v_m_idx + v_rev_idx) || ' hours')::interval
      )
      ON CONFLICT (user_id, movie_id) DO NOTHING;
    END LOOP;
  END LOOP;
END $$;
