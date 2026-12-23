-- =============================================================================
-- CinePulse Development Seed Data (V100 — DEV / LOCAL PROFILES ONLY)
-- Discovered exclusively via classpath:db/migration/dev (application-dev.yml).
-- Production and staging profiles load ONLY classpath:db/migration/common.
-- Executed as cinepulse_migrator. Every booking, payment, refund, ticket, seat,
-- and coupon transition strictly follows V1 legal state-machine paths.
-- Original fictional data only — zero real brands, external posters, or real PII.
-- =============================================================================

-- =============================================================================
-- SECTION 1: REFERENCE DATA (GENRES, LANGUAGES, FORMATS, SEAT CATEGORIES)
-- =============================================================================
INSERT INTO genres (name)
VALUES
  ('Action'),
  ('Drama'),
  ('Thriller'),
  ('Sci-Fi'),
  ('Comedy'),
  ('Romance'),
  ('Animation'),
  ('Mystery')
ON CONFLICT (name) DO NOTHING;

INSERT INTO languages (code, name)
VALUES
  ('HI', 'Hindi'),
  ('EN', 'English'),
  ('TA', 'Tamil'),
  ('TE', 'Telugu'),
  ('ML', 'Malayalam'),
  ('KN', 'Kannada')
ON CONFLICT (code) DO NOTHING;

INSERT INTO formats (code, name)
VALUES
  ('2D', 'Standard 2D'),
  ('3D', 'RealD 3D'),
  ('IMAX', 'IMAX Laser'),
  ('4DX', '4DX Motion')
ON CONFLICT (code) DO NOTHING;

INSERT INTO seat_categories (name, default_multiplier, display_order)
VALUES
  ('NORMAL', 1.00, 1),
  ('EXECUTIVE', 1.25, 2),
  ('PREMIUM', 1.50, 3),
  ('RECLINER', 2.35, 4)
ON CONFLICT (name) DO NOTHING;

-- =============================================================================
-- SECTION 2: CITIES (8 INDIAN CITIES, INCLUDING COMPOSITE (name, state) TEST)
-- =============================================================================
INSERT INTO cities (name, state, is_popular)
VALUES
  ('Mumbai', 'Maharashtra', TRUE),
  ('Bengaluru', 'Karnataka', TRUE),
  ('Delhi', 'Delhi', TRUE),
  ('Hyderabad', 'Telangana', TRUE),
  ('Pune', 'Maharashtra', TRUE),
  ('Chennai', 'Tamil Nadu', FALSE),
  ('Aurangabad', 'Maharashtra', FALSE),
  ('Aurangabad', 'Bihar', FALSE)
ON CONFLICT (name, state) DO NOTHING;

-- =============================================================================
-- SECTION 3: CATALOG (24 ORIGINAL MOVIES: 20 NOW_SHOWING + 2 ADVANCE + 2 COMING_SOON)
-- =============================================================================
DO $$
DECLARE
  v_ist_today    DATE := (NOW() AT TIME ZONE 'Asia/Kolkata')::date;
  v_movie_id     BIGINT;
  v_idx          INT;
  v_title        TEXT;
  v_slug         TEXT;
  v_desc         TEXT;
  v_dur          INT;
  v_cert         TEXT;
  v_rel          DATE;
  v_g_ids        BIGINT[];
  v_l_ids        BIGINT[];
  v_f_2d         BIGINT;
  v_f_3d         BIGINT;
  v_f_imax       BIGINT;
  v_f_4dx        BIGINT;
  v_actors       TEXT[] := ARRAY[
    'Vikramaditya Rao', 'Nandini Kulkarni', 'Raghav Menon', 'Ishita Chatterjee',
    'Devansh Deshmukh', 'Kavya Nair', 'Samarth Iyer', 'Tara Sengupta',
    'Pranav Joshi', 'Rhea Kapoor', 'Arjun Subramanian', 'Zoya Qureshi',
    'Nikhil Hegde', 'Meenakshi Pillai', 'Siddharth Verma', 'Anjali Malhotra'
  ];
  v_directors    TEXT[] := ARRAY[
    'Hrishikesh Sen', 'Aparna Banerjee', 'Karthikeya Varma', 'Neha Rajadhyaksha',
    'Balaram Krishnan', 'Shalini Gokhale', 'Sameer Patwardhan', 'Deepa Nambiar'
  ];
  v_roles        TEXT[] := ARRAY[
    'Lead Investigator', 'Chief Architect', 'Mission Commander', 'Undercover Courier',
    'Classical Pianist', 'Forensic Analyst', 'Flight Lieutenant', 'Cartographer'
  ];
  v_titles       TEXT[] := ARRAY[
    -- 1..20: NOW_SHOWING (past release_date + active future shows)
    'Monsoon Cipher',
    'Chronicle of Glass',
    'Midnight Deccan Express',
    'Orbit Nine',
    'Saffron Harbour',
    'The Seventh Raga',
    'Iron Monsoon',
    'Zero Signal at Konkan',
    'Paper Lanterns of Kochi',
    'Quantum Bazaars',
    'Echoes in Limestone',
    'Velocity of Dust',
    'A Quiet Almanac',
    'Red Tram to Ballard Pier',
    'Ashes of Kaveri',
    'Mirage on Platform Four',
    'Steel & Monsoon',
    'Clockwork Banyan',
    'Last Ferry from Mandovi',
    'Starlight over Spiti',
    -- 21..22: ADVANCE BOOKING (future release_date + active future shows -> NOW_SHOWING precedence)
    'Eclipse of the Eastern Sea',
    'Hyperloop 2048',
    -- 23..24: COMING_SOON (future release_date + ZERO shows)
    'Winter at Pangong Gate',
    'The Brass Compass'
  ];
  v_certs        TEXT[] := ARRAY['UA', 'UA 13+', 'U', 'UA 16+', 'A'];
BEGIN
  SELECT array_agg(id ORDER BY id) INTO v_g_ids FROM genres;
  SELECT array_agg(id ORDER BY id) INTO v_l_ids FROM languages;
  SELECT id INTO v_f_2d FROM formats WHERE code = '2D';
  SELECT id INTO v_f_3d FROM formats WHERE code = '3D';
  SELECT id INTO v_f_imax FROM formats WHERE code = 'IMAX';
  SELECT id INTO v_f_4dx FROM formats WHERE code = '4DX';

  FOR v_idx IN 1..array_length(v_titles, 1) LOOP
    v_title := v_titles[v_idx];
    v_slug := regexp_replace(lower(v_title), '[^a-z0-9]+', '-', 'g');
    v_dur := 115 + ((v_idx * 7) % 35); -- 115..149 min cleanly inside 4h show slot windows
    v_cert := v_certs[((v_idx - 1) % array_length(v_certs, 1)) + 1];

    IF v_idx <= 20 THEN
      v_rel := v_ist_today - (v_idx * 3 + 2);
      v_desc := 'Original fictional CinePulse feature presentation "' || v_title || '" screening in select auditoriums.';
    ELSIF v_idx <= 22 THEN
      v_rel := v_ist_today + (4 + (v_idx - 20) * 2); -- future release date with advance booking shows
      v_desc := 'Advance-booking special preview engagement for "' || v_title || '". Seats open early across cities.';
    ELSE
      v_rel := v_ist_today + (14 + (v_idx - 22) * 7); -- upcoming release with zero shows
      v_desc := 'Coming soon to CinePulse partner cinemas: "' || v_title || '". Notify and wishlist preview.';
    END IF;

    SELECT id INTO v_movie_id FROM movies WHERE title = v_title LIMIT 1;
    IF v_movie_id IS NULL THEN
      INSERT INTO movies (
        title, description, duration_minutes, certification, rating, votes_count,
        release_date, poster_url, trailer_url, is_active
      )
      VALUES (
        v_title,
        v_desc,
        v_dur,
        v_cert,
        0.0,
        0,
        v_rel,
        'https://placehold.invalid/posters/' || trim(both '-' from v_slug) || '.svg',
        'https://placehold.invalid/trailers/' || trim(both '-' from v_slug),
        TRUE
      )
      RETURNING id INTO v_movie_id;

      -- 2 genres per movie
      INSERT INTO movie_genres (movie_id, genre_id)
      VALUES
        (v_movie_id, v_g_ids[((v_idx - 1) % array_length(v_g_ids, 1)) + 1]),
        (v_movie_id, v_g_ids[((v_idx + 2) % array_length(v_g_ids, 1)) + 1])
      ON CONFLICT DO NOTHING;

      -- HI + EN + 1 regional language deterministically
      INSERT INTO movie_languages (movie_id, language_id)
      SELECT v_movie_id, id FROM languages WHERE code IN ('HI', 'EN')
      ON CONFLICT DO NOTHING;

      INSERT INTO movie_languages (movie_id, language_id)
      VALUES (v_movie_id, v_l_ids[2 + ((v_idx - 1) % 4) + 1])
      ON CONFLICT DO NOTHING;

      -- Formats: 2D + 3D + IMAX everywhere, plus 4DX on movies 1..12
      INSERT INTO movie_formats (movie_id, format_id)
      VALUES
        (v_movie_id, v_f_2d),
        (v_movie_id, v_f_3d),
        (v_movie_id, v_f_imax)
      ON CONFLICT DO NOTHING;

      IF v_idx <= 12 THEN
        INSERT INTO movie_formats (movie_id, format_id)
        VALUES (v_movie_id, v_f_4dx)
        ON CONFLICT DO NOTHING;
      END IF;

      -- 3 cast members per movie (24 * 3 = 72 movie_cast rows cleanly within 48..72 spec)
      INSERT INTO movie_cast (movie_id, person_name, role_type, character_name, display_order)
      VALUES
        (v_movie_id, v_directors[((v_idx - 1) % array_length(v_directors, 1)) + 1], 'DIRECTOR', NULL, 1),
        (v_movie_id, v_actors[((v_idx * 2 - 2) % array_length(v_actors, 1)) + 1], 'ACTOR',
         v_roles[((v_idx - 1) % array_length(v_roles, 1)) + 1], 2),
        (v_movie_id, v_actors[((v_idx * 2 - 1) % array_length(v_actors, 1)) + 1], 'ACTOR',
         v_roles[((v_idx + 3) % array_length(v_roles, 1)) + 1], 3);
    END IF;
  END LOOP;
END $$;

-- =============================================================================
-- SECTION 4 & 5: VENUES, SCREENS (12 THEATRES, 26 SCREENS) & 96-SEAT LAYOUTS
-- =============================================================================
DO $$
DECLARE
  v_theaters_spec RECORD;
  v_city_id       BIGINT;
  v_theater_id    BIGINT;
  v_screen_id     BIGINT;
  v_screen_idx    INT;
  v_screen_count  INT;
  v_screen_name   TEXT;
  v_sound_type    TEXT;
  v_f_2d          BIGINT;
  v_f_3d          BIGINT;
  v_f_imax        BIGINT;
  v_f_4dx         BIGINT;
  v_cat_normal    BIGINT;
  v_cat_exec      BIGINT;
  v_cat_prem      BIGINT;
  v_cat_recl      BIGINT;
  v_row_idx       INT;
  v_col_idx       INT;
  v_row_char      TEXT;
  v_cat_id        BIGINT;
  v_rows          TEXT[] := ARRAY['A','B','C','D','E','F','G','H'];
BEGIN
  SELECT id INTO v_f_2d FROM formats WHERE code = '2D';
  SELECT id INTO v_f_3d FROM formats WHERE code = '3D';
  SELECT id INTO v_f_imax FROM formats WHERE code = 'IMAX';
  SELECT id INTO v_f_4dx FROM formats WHERE code = '4DX';

  SELECT id INTO v_cat_normal FROM seat_categories WHERE name = 'NORMAL';
  SELECT id INTO v_cat_exec   FROM seat_categories WHERE name = 'EXECUTIVE';
  SELECT id INTO v_cat_prem   FROM seat_categories WHERE name = 'PREMIUM';
  SELECT id INTO v_cat_recl   FROM seat_categories WHERE name = 'RECLINER';

  FOR v_theaters_spec IN
    SELECT * FROM (VALUES
      (1,  'Mumbai',     'Maharashtra', 'Starlight Cinemas Lower Parel',  'Lower Parel',     'High Street Complex, Senapati Bapat Marg, Mumbai', TRUE,  3),
      (2,  'Mumbai',     'Maharashtra', 'Meridian Talkies Bandra West',   'Bandra West',     '24 Linking Promenade, Bandra West, Mumbai',          TRUE,  3),
      (3,  'Bengaluru',  'Karnataka',   'Lumina Multiplex Indiranagar',   'Indiranagar',     '100 Feet Road Arcade, Indiranagar, Bengaluru',       TRUE,  2),
      (4,  'Bengaluru',  'Karnataka',   'Horizon Screens Koramangala',    'Koramangala',     '4th Block Galleria, Koramangala, Bengaluru',         TRUE,  2),
      (5,  'Delhi',      'Delhi',       'Regent Picture House CP',        'Connaught Place', 'Outer Circle Block N, Connaught Place, New Delhi',   FALSE, 2),
      (6,  'Delhi',      'Delhi',       'Solstice Cineplex Saket',        'Saket',           'District Centre Courtyard, Saket, New Delhi',        TRUE,  2),
      (7,  'Hyderabad',  'Telangana',   'Deccan Grand Jubilee Hills',     'Jubilee Hills',   'Road No 36 Plaza, Jubilee Hills, Hyderabad',         TRUE,  2),
      (8,  'Hyderabad',  'Telangana',   'Prism Cinemas Gachibowli',       'Gachibowli',      'Financial District Pavilion, Gachibowli, Hyderabad', FALSE, 2),
      (9,  'Pune',       'Maharashtra', 'Sahyadri Cinemas Kothrud',       'Kothrud',         'Karve Enclave Square, Kothrud, Pune',                TRUE,  2),
      (10, 'Chennai',    'Tamil Nadu',  'Marina Screenworks Adyar',       'Adyar',           'LB Road Cultural Wing, Adyar, Chennai',              TRUE,  2),
      (11, 'Aurangabad', 'Maharashtra', 'Ellora Vista Cinemas',           'Cidco',           'Jalna Road Central Arcade, Aurangabad MH',           TRUE,  2),
      (12, 'Aurangabad', 'Bihar',       'Magadh Pavilion Cinemas',        'Station Road',    'Maharajganj Plaza, Aurangabad BR',                   FALSE, 2)
    ) AS t(seq_no, city_name, state_name, th_name, th_area, th_addr, allow_cancel, sc_count)
    ORDER BY seq_no
  LOOP
    SELECT id INTO v_city_id
    FROM cities
    WHERE name = v_theaters_spec.city_name AND state = v_theaters_spec.state_name;

    SELECT id INTO v_theater_id
    FROM theaters
    WHERE city_id = v_city_id AND name = v_theaters_spec.th_name
    LIMIT 1;

    IF v_theater_id IS NULL THEN
      INSERT INTO theaters (city_id, name, area, address, timezone, logo_url, allows_cancellation, is_active)
      VALUES (
        v_city_id,
        v_theaters_spec.th_name,
        v_theaters_spec.th_area,
        v_theaters_spec.th_addr,
        'Asia/Kolkata',
        'https://placehold.invalid/theaters/venue-' || v_theaters_spec.seq_no || '.svg',
        v_theaters_spec.allow_cancel,
        TRUE
      )
      RETURNING id INTO v_theater_id;
    END IF;

    v_screen_count := v_theaters_spec.sc_count;
    FOR v_screen_idx IN 1..v_screen_count LOOP
      IF v_screen_idx = 1 THEN
        v_screen_name := 'Audi 1 Classic';
        v_sound_type := 'Dolby 7.1 Surround';
      ELSIF v_screen_idx = 2 THEN
        v_screen_name := 'Audi 2 IMAX';
        v_sound_type := 'IMAX 12-Ch Laser';
      ELSE
        v_screen_name := 'Audi 3 4DX';
        v_sound_type := 'Dolby Atmos Motion';
      END IF;

      SELECT id INTO v_screen_id
      FROM screens
      WHERE theater_id = v_theater_id AND name = v_screen_name;

      IF v_screen_id IS NULL THEN
        INSERT INTO screens (theater_id, name, total_seats, sound_type)
        VALUES (v_theater_id, v_screen_name, 96, v_sound_type)
        RETURNING id INTO v_screen_id;

        IF v_screen_idx = 1 THEN
          INSERT INTO screen_formats (screen_id, format_id)
          VALUES (v_screen_id, v_f_2d), (v_screen_id, v_f_3d)
          ON CONFLICT DO NOTHING;
        ELSIF v_screen_idx = 2 THEN
          INSERT INTO screen_formats (screen_id, format_id)
          VALUES (v_screen_id, v_f_2d), (v_screen_id, v_f_imax)
          ON CONFLICT DO NOTHING;
        ELSE
          INSERT INTO screen_formats (screen_id, format_id)
          VALUES (v_screen_id, v_f_2d), (v_screen_id, v_f_4dx)
          ON CONFLICT DO NOTHING;
        END IF;

        -- 96 seats per screen: Rows A..H x Cols 1..12
        FOR v_row_idx IN 1..8 LOOP
          v_row_char := v_rows[v_row_idx];
          IF v_row_idx <= 2 THEN
            v_cat_id := v_cat_normal;
          ELSIF v_row_idx <= 4 THEN
            v_cat_id := v_cat_exec;
          ELSIF v_row_idx <= 6 THEN
            v_cat_id := v_cat_prem;
          ELSE
            v_cat_id := v_cat_recl;
          END IF;

          FOR v_col_idx IN 1..12 LOOP
            INSERT INTO seats (screen_id, seat_category_id, seat_number, seat_row, seat_col, is_active)
            VALUES (v_screen_id, v_cat_id, v_row_char || v_col_idx::text, v_row_char, v_col_idx, TRUE)
            ON CONFLICT DO NOTHING;
          END LOOP;
        END LOOP;
      END IF;
    END LOOP;
  END LOOP;
END $$;

-- =============================================================================
-- SECTION 6: SHOWS & MATERIALIZED SHOW_SEATS (>= 60 SHOWS, CROSS-MIDNIGHT INCL.)
-- Uses same frozen-price rule: ROUND(base_price * category_multiplier, 2)
-- =============================================================================
DO $$
DECLARE
  v_ist_today      DATE := (NOW() AT TIME ZONE 'Asia/Kolkata')::date;
  v_local_now      TIMESTAMP := NOW() AT TIME ZONE 'Asia/Kolkata';
  v_existing_shows INT;
  v_bookable_ids   BIGINT[];
  v_lang_hi        BIGINT;
  v_lang_en        BIGINT;
  v_fmt_2d         BIGINT;
  v_fmt_3d         BIGINT;
  v_fmt_imax       BIGINT;
  v_fmt_4dx        BIGINT;
  v_screen_rec     RECORD;
  v_movie_id       BIGINT;
  v_movie_dur      INT;
  v_lang_id        BIGINT;
  v_fmt_id         BIGINT;
  v_day_offset     INT;
  v_slot_idx       INT;
  v_start_at       TIMESTAMPTZ;
  v_end_at         TIMESTAMPTZ;
  v_clean_end      TIMESTAMPTZ;
  v_base_price     NUMERIC(10,2);
  v_show_id        BIGINT;
  v_movie_idx      INT := 0;
  v_slots          TIME[] := ARRAY[TIME '10:30', TIME '14:30', TIME '18:30', TIME '22:45'];
  v_prices         NUMERIC[] := ARRAY[180.00, 200.00, 220.00, 250.00, 300.00];
BEGIN
  SELECT COUNT(*) INTO v_existing_shows
  FROM shows sh
  INNER JOIN movies m ON m.id = sh.movie_id
  WHERE m.title = 'Monsoon Cipher';
  IF v_existing_shows > 0 THEN
    RETURN;
  END IF;

  -- Bookable movies 1..22 (20 NOW_SHOWING + 2 Advance-Booking; 23..24 COMING_SOON remain with 0 shows)
  SELECT array_agg(m.id ORDER BY m.id) INTO v_bookable_ids
  FROM (
    SELECT id FROM movies ORDER BY id LIMIT 22
  ) m;

  SELECT id INTO v_lang_hi FROM languages WHERE code = 'HI';
  SELECT id INTO v_lang_en FROM languages WHERE code = 'EN';
  SELECT id INTO v_fmt_2d FROM formats WHERE code = '2D';
  SELECT id INTO v_fmt_3d FROM formats WHERE code = '3D';
  SELECT id INTO v_fmt_imax FROM formats WHERE code = 'IMAX';
  SELECT id INTO v_fmt_4dx FROM formats WHERE code = '4DX';

  -- Day 0 (Today): ensure active future shows today across all 26 screens (first 22 screens cover Movies 1..22)
  IF v_local_now < (v_ist_today::timestamp + TIME '23:50') THEN
    IF v_local_now < (v_ist_today::timestamp + TIME '22:15') THEN
      v_start_at := (v_ist_today::timestamp + TIME '22:45') AT TIME ZONE 'Asia/Kolkata';
    ELSE
      v_start_at := date_trunc('minute', NOW() + INTERVAL '5 minutes');
    END IF;

    v_movie_idx := 0;
    FOR v_screen_rec IN
      SELECT sc.id AS screen_id, sc.name AS screen_name, t.city_id, c.name AS city_name
      FROM screens sc
      INNER JOIN theaters t ON t.id = sc.theater_id
      INNER JOIN cities c ON c.id = t.city_id
      ORDER BY t.id ASC, sc.id ASC
    LOOP
      v_movie_idx := v_movie_idx + 1;
      v_movie_id := v_bookable_ids[((v_movie_idx - 1) % array_length(v_bookable_ids, 1)) + 1];
      SELECT duration_minutes INTO v_movie_dur FROM movies WHERE id = v_movie_id;
      v_lang_id := CASE WHEN v_movie_idx % 2 = 0 THEN v_lang_en ELSE v_lang_hi END;
      v_fmt_id := v_fmt_2d;

      -- Keep base_price = 200.00 on Screen 1 Day 0 for deterministic demo pricing, else modular price
      v_base_price := CASE WHEN v_movie_idx <= 4 THEN 200.00 ELSE v_prices[((v_movie_idx - 1) % 5) + 1] END;
      v_end_at := v_start_at + (v_movie_dur || ' minutes')::interval;
      v_clean_end := v_end_at + INTERVAL '20 minutes';

      INSERT INTO shows (
        movie_id, screen_id, language_id, format_id, start_at, end_at,
        buffer_minutes, cleaning_end_at, base_price, status
      )
      VALUES (
        v_movie_id, v_screen_rec.screen_id, v_lang_id, v_fmt_id, v_start_at, v_end_at,
        20, v_clean_end, v_base_price, 'SCHEDULED'
      )
      RETURNING id INTO v_show_id;

      INSERT INTO show_seats (show_id, seat_id, screen_id, price, status)
      SELECT v_show_id, s.id, v_screen_rec.screen_id,
             ROUND(v_base_price * sc.default_multiplier, 2), 'AVAILABLE'
      FROM seats s
      INNER JOIN seat_categories sc ON sc.id = s.seat_category_id
      WHERE s.screen_id = v_screen_rec.screen_id AND s.is_active = TRUE
      ORDER BY s.id ASC;
    END LOOP;
  END IF;

  -- Days +1..+5 across all 26 screens (each screen runs 10:30, 14:30, 18:30, 22:45 cross-midnight)
  -- Cycles every bookable movie (1..22) across Mumbai and partner cities.
  v_movie_idx := 0;
  FOR v_screen_rec IN
    SELECT sc.id AS screen_id, sc.name AS screen_name,
           ROW_NUMBER() OVER (ORDER BY t.id ASC, sc.id ASC) AS sc_seq
    FROM screens sc
    INNER JOIN theaters t ON t.id = sc.theater_id
    ORDER BY t.id ASC, sc.id ASC
  LOOP
    FOR v_day_offset IN 1..5 LOOP
      -- Populate 2-4 slots per day (full 4 slots on first 8 screens including all Mumbai/Bengaluru screens,
      -- 2 slots on others -> > 250 total shows comfortably exceeding 60+ with realistic density).
      FOR v_slot_idx IN 1..(CASE WHEN v_screen_rec.sc_seq <= 8 THEN 4 ELSE 2 END) LOOP
        v_movie_idx := v_movie_idx + 1;
        v_movie_id := v_bookable_ids[((v_movie_idx - 1) % array_length(v_bookable_ids, 1)) + 1];
        SELECT duration_minutes INTO v_movie_dur FROM movies WHERE id = v_movie_id;
        v_lang_id := CASE WHEN (v_day_offset + v_slot_idx) % 2 = 0 THEN v_lang_en ELSE v_lang_hi END;

        -- Respect screen_formats & movie_formats compatibility FKs cleanly
        IF v_screen_rec.screen_name LIKE '%4DX%' AND EXISTS (
          SELECT 1 FROM movie_formats mf WHERE mf.movie_id = v_movie_id AND mf.format_id = v_fmt_4dx
        ) AND (v_slot_idx % 2 = 1) THEN
          v_fmt_id := v_fmt_4dx;
        ELSIF v_screen_rec.screen_name LIKE '%IMAX%' AND (v_slot_idx % 2 = 0) THEN
          v_fmt_id := v_fmt_imax;
        ELSIF v_screen_rec.screen_name LIKE '%Classic%' AND (v_slot_idx = 3) THEN
          v_fmt_id := v_fmt_3d;
        ELSE
          v_fmt_id := v_fmt_2d;
        END IF;

        -- Ensure cross-midnight duration cleanly >= 150 min on the 22:45 slot so 22:45 -> 01:15+1
        IF v_slot_idx = 4 THEN
          v_end_at := (((v_ist_today + v_day_offset)::timestamp + v_slots[v_slot_idx]) AT TIME ZONE 'Asia/Kolkata')
                      + INTERVAL '150 minutes';
        ELSE
          v_end_at := (((v_ist_today + v_day_offset)::timestamp + v_slots[v_slot_idx]) AT TIME ZONE 'Asia/Kolkata')
                      + (v_movie_dur || ' minutes')::interval;
        END IF;

        v_start_at := ((v_ist_today + v_day_offset)::timestamp + v_slots[v_slot_idx]) AT TIME ZONE 'Asia/Kolkata';
        v_clean_end := v_end_at + INTERVAL '20 minutes';

        -- Special Rs 90.00 base price on sc_seq=1 day_offset=2 slot=4 for deterministic Rs 0.00 FLAT100 scenario
        IF v_screen_rec.sc_seq = 1 AND v_day_offset = 2 AND v_slot_idx = 4 THEN
          v_base_price := 90.00;
        ELSIF v_screen_rec.sc_seq IN (1, 2, 3, 4) AND v_day_offset IN (2, 3) THEN
          v_base_price := 200.00;
        ELSE
          v_base_price := v_prices[((v_movie_idx - 1) % 5) + 1];
        END IF;

        INSERT INTO shows (
          movie_id, screen_id, language_id, format_id, start_at, end_at,
          buffer_minutes, cleaning_end_at, base_price, status
        )
        VALUES (
          v_movie_id, v_screen_rec.screen_id, v_lang_id, v_fmt_id, v_start_at, v_end_at,
          20, v_clean_end, v_base_price, 'SCHEDULED'
        )
        RETURNING id INTO v_show_id;

        INSERT INTO show_seats (show_id, seat_id, screen_id, price, status)
        SELECT v_show_id, s.id, v_screen_rec.screen_id,
               ROUND(v_base_price * sc.default_multiplier, 2), 'AVAILABLE'
        FROM seats s
        INNER JOIN seat_categories sc ON sc.id = s.seat_category_id
        WHERE s.screen_id = v_screen_rec.screen_id AND s.is_active = TRUE
        ORDER BY s.id ASC;
      END LOOP;
    END LOOP;
  END LOOP;
END $$;

-- =============================================================================
-- SECTION 7: COUPONS (EXACTLY 4 ACTIVE COUPONS PER SPEC 11.3)
-- Note: used_count starts strictly at 0 per trg_coupons_protect_used_count BEFORE INSERT.
-- =============================================================================
INSERT INTO coupons (
  code, description, discount_type, discount_value, max_discount, min_order_amount,
  valid_from, valid_until, usage_limit, used_count, max_uses_per_user, is_active
)
VALUES
  ('WELCOME20', '20% off on your movie booking up to Rs 150', 'PERCENTAGE', 20.00, 150.00, 200.00,
   NOW() - INTERVAL '1 day', NOW() + INTERVAL '90 days', 1000, 0, 2, TRUE),
  ('FLAT100',   'Flat Rs 100 instant off on CinePulse bookings', 'FLAT', 100.00, NULL, 0.00,
   NOW() - INTERVAL '1 day', NOW() + INTERVAL '90 days', 1000, 0, 2, TRUE),
  ('WEEKEND15', '15% off up to Rs 200 on orders Rs 300+', 'PERCENTAGE', 15.00, 200.00, 300.00,
   NOW() - INTERVAL '1 day', NOW() + INTERVAL '90 days', 500, 0, 3, TRUE),
  ('IMAX50',    'Flat Rs 50 off on premium IMAX bookings Rs 400+', 'FLAT', 50.00, NULL, 400.00,
   NOW() - INTERVAL '1 day', NOW() + INTERVAL '90 days', 500, 0, 2, TRUE)
ON CONFLICT (code) DO NOTHING;

-- =============================================================================
-- SECTION 8: DEMO USERS (DEV ONLY — BCRYPT COST 12 HASHES, WHATSAPP OPT-OUT)
-- =============================================================================
DO $$
DECLARE
  v_admin_role BIGINT;
  v_user_role  BIGINT;
  v_u          RECORD;
BEGIN
  SELECT id INTO v_admin_role FROM roles WHERE name = 'ADMIN';
  SELECT id INTO v_user_role  FROM roles WHERE name = 'USER';

  INSERT INTO users (
    role_id, name, email, password, phone,
    whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at, whatsapp_consent_source,
    ticket_mode, fb_preference, is_active, authz_version
  )
  VALUES (
    v_admin_role,
    'CinePulse Admin',
    'admin@cinepulse.local',
    public.crypt(encode(public.gen_random_bytes(32), 'hex'), public.gen_salt('bf', 12)),
    '+919000000001',
    NULL, FALSE, NULL, NULL,
    'M_TICKET', TRUE, TRUE, 1
  )
  ON CONFLICT (email) DO NOTHING;

  FOR v_u IN
    SELECT * FROM (VALUES
      ('Aarav Sharma',   'aarav@cinepulse.local',  '+919000000002', 'M_TICKET'),
      ('Diya Nair',      'diya@cinepulse.local',   '+919000000003', 'M_TICKET'),
      ('Rohan Deshmukh', 'rohan@cinepulse.local',  '+919000000004', 'BOX_OFFICE_PICKUP'),
      ('Meera Iyer',     'meera@cinepulse.local',  '+919000000005', 'M_TICKET'),
      ('Kabir Kulkarni', 'kabir@cinepulse.local',  '+919000000006', 'M_TICKET'),
      ('Ananya Verma',   'ananya@cinepulse.local', '+919000000007', 'M_TICKET')
    ) AS u(u_name, u_email, u_phone, u_mode)
  LOOP
    INSERT INTO users (
      role_id, name, email, password, phone,
      whatsapp_number, whatsapp_opt_in, whatsapp_opted_in_at, whatsapp_consent_source,
      ticket_mode, fb_preference, is_active, authz_version
    )
    VALUES (
      v_user_role,
      v_u.u_name,
      v_u.u_email,
      public.crypt(encode(public.gen_random_bytes(32), 'hex'), public.gen_salt('bf', 12)),
      v_u.u_phone,
      NULL, FALSE, NULL, NULL,
      v_u.u_mode, TRUE, TRUE, 1
    )
    ON CONFLICT (email) DO NOTHING;
  END LOOP;
END $$;

-- =============================================================================
-- SECTION 9: REVIEWS (36 REVIEWS -> TRIGGER AUTO-CALCULATES RATING & VOTES_COUNT)
-- =============================================================================
DO $$
DECLARE
  v_users       BIGINT[];
  v_movies      BIGINT[];
  v_m_idx       INT;
  v_u_offset    INT;
  v_user_id     BIGINT;
  v_movie_id    BIGINT;
  v_rating      SMALLINT;
  v_comments    TEXT[] := ARRAY[
    'Sharp sound design and immersive pacing throughout.',
    'Worth watching on the largest screen available.',
    'Strong performances and a memorable musical score.',
    'Tight screenplay with an engaging third-act twist.',
    'Crisp cinematography and grounded dialogue.',
    'Enjoyable weekend watch with great audience energy.'
  ];
BEGIN
  SELECT array_agg(id ORDER BY id) INTO v_users
  FROM users
  WHERE email IN (
    'aarav@cinepulse.local', 'diya@cinepulse.local', 'rohan@cinepulse.local',
    'meera@cinepulse.local', 'kabir@cinepulse.local', 'ananya@cinepulse.local'
  );

  -- Only first 18 NOW_SHOWING movies get reviews (leaving advance & coming-soon clean)
  SELECT array_agg(m.id ORDER BY m.id) INTO v_movies
  FROM (SELECT id FROM movies ORDER BY id LIMIT 18) m;

  FOR v_m_idx IN 1..array_length(v_movies, 1) LOOP
    v_movie_id := v_movies[v_m_idx];
    FOR v_u_offset IN 0..1 LOOP -- 18 * 2 = 36 distinct reviews (>= 30 target)
      v_user_id := v_users[((v_m_idx + v_u_offset - 1) % array_length(v_users, 1)) + 1];
      v_rating := (6 + ((v_m_idx * 3 + v_u_offset * 2) % 5))::smallint; -- ratings 6..10
      INSERT INTO reviews (user_id, movie_id, rating, comment, created_at, updated_at)
      VALUES (
        v_user_id,
        v_movie_id,
        v_rating,
        v_comments[((v_m_idx + v_u_offset - 1) % array_length(v_comments, 1)) + 1],
        NOW() - ((v_m_idx + v_u_offset) || ' hours')::interval,
        NOW() - ((v_m_idx + v_u_offset) || ' hours')::interval
      )
      ON CONFLICT (user_id, movie_id) DO NOTHING;
    END LOOP;
  END LOOP;
END $$;

-- =============================================================================
-- SECTION 10: TRANSACTION SCENARIOS (A-F, STRICT LEGAL TRANSITION ORDER)
-- All demo bookings use CP-DEMO-* references on Aarav Sharma (aarav@cinepulse.local).
-- Note: Confirmed bookings A, B, E intentionally have NO tickets row in V100;
--       DemoTicketBootstrapRunner creates their real signed ACTIVE tickets.
-- =============================================================================
DO $$
DECLARE
  v_aarav_id     BIGINT;
  v_admin_id     BIGINT;
  v_welcome_id   BIGINT;
  v_flat100_id   BIGINT;
  v_show_a       BIGINT;
  v_show_b       BIGINT;
  v_show_e       BIGINT;
  v_bk_id        BIGINT;
  v_pay_id       BIGINT;
  v_tkt_id       BIGINT;
  v_ref_id       BIGINT;
  v_seat1        BIGINT;
  v_seat2        BIGINT;
  v_p1           NUMERIC(10,2);
  v_p2           NUMERIC(10,2);
  v_num1         VARCHAR(16);
  v_num2         VARCHAR(16);
  v_hold_exp     TIMESTAMPTZ := NOW() + INTERVAL '10 minutes';
BEGIN
  IF EXISTS (SELECT 1 FROM bookings WHERE booking_reference = 'CP-DEMO-CONF-A01') THEN
    RETURN;
  END IF;

  SELECT id INTO v_aarav_id   FROM users WHERE email = 'aarav@cinepulse.local';
  SELECT id INTO v_admin_id   FROM users WHERE email = 'admin@cinepulse.local';
  SELECT id INTO v_welcome_id FROM coupons WHERE code = 'WELCOME20';
  SELECT id INTO v_flat100_id FROM coupons WHERE code = 'FLAT100';

  -- Pick distinct future Mumbai shows belonging to seeded movies (> 24h out)
  SELECT sh.id INTO v_show_a
  FROM shows sh
  INNER JOIN movies m ON m.id = sh.movie_id
  WHERE m.title = 'Monsoon Cipher' AND sh.base_price = 200.00 AND sh.start_at > NOW() + INTERVAL '24 hours'
  ORDER BY sh.id ASC LIMIT 1;

  SELECT sh.id INTO v_show_b
  FROM shows sh
  INNER JOIN movies m ON m.id = sh.movie_id
  WHERE m.title IN ('Monsoon Cipher', 'Chronicle of Glass', 'Midnight Deccan Express', 'Orbit Nine')
    AND sh.base_price = 200.00 AND sh.start_at > NOW() + INTERVAL '24 hours' AND sh.id <> v_show_a
  ORDER BY sh.id ASC LIMIT 1;

  SELECT sh.id INTO v_show_e
  FROM shows sh
  INNER JOIN movies m ON m.id = sh.movie_id
  WHERE sh.base_price = 90.00 AND sh.start_at > NOW() + INTERVAL '24 hours'
  ORDER BY sh.id ASC LIMIT 1;

  -- ---------------------------------------------------------------------------
  -- SCENARIO (a): CP-DEMO-CONF-A01 — CONFIRMED without coupon (2 NORMAL seats = 400 + 40 = 440.00)
  -- No ticket row in SQL -> DemoTicketBootstrapRunner issues real ACTIVE ticket!
  -- ---------------------------------------------------------------------------
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat1, v_p1, v_num1
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_a AND s.seat_number = 'A1';
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat2, v_p2, v_num2
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_a AND s.seat_number = 'A2';

  INSERT INTO bookings (
    booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee,
    discount_amount, total_price, status, idempotency_key, hold_expires_at, created_at
  )
  VALUES (
    'CP-DEMO-CONF-A01', v_aarav_id, v_show_a, NULL, (v_p1 + v_p2), 40.00,
    0.00, 440.00, 'HOLD', '11111111-1111-4111-8111-000000000001'::uuid,
    v_hold_exp, NOW() - INTERVAL '3 hours'
  )
  RETURNING id INTO v_bk_id;

  UPDATE show_seats SET status = 'HOLD', held_by_user_id = v_aarav_id, hold_expires_at = v_hold_exp
  WHERE show_id = v_show_a AND seat_id IN (v_seat1, v_seat2);

  INSERT INTO booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot)
  VALUES
    (v_bk_id, v_show_a, v_seat1, v_p1, v_num1, 'NORMAL'),
    (v_bk_id, v_show_a, v_seat2, v_p2, v_num2, 'NORMAL');

  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, NULL, 'HOLD', 'Seed seat hold created', NOW() - INTERVAL '3 hours');

  INSERT INTO payments (
    booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method,
    payment_status, transaction_ref, created_at, paid_at
  )
  VALUES (
    v_bk_id, '22222222-2222-4222-8222-000000000001'::uuid, 'MOCK', 'MOCK_GATEWAY', 440.00, 'UPI',
    'PENDING', 'SIM-TXN-DEMOCONFA01', NOW() - INTERVAL '3 hours', NULL
  )
  RETURNING id INTO v_pay_id;

  UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() - INTERVAL '179 minutes' WHERE id = v_pay_id;
  UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() - INTERVAL '179 minutes' WHERE id = v_bk_id;
  UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL
  WHERE show_id = v_show_a AND seat_id IN (v_seat1, v_seat2);

  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, 'HOLD', 'CONFIRMED', 'Mock UPI payment settled', NOW() - INTERVAL '179 minutes');

  INSERT INTO notifications (
    user_id, booking_id, event_type, channel, delivery_mode, destination_masked, template_name,
    rendered_message, idempotency_key, in_app_read, status, created_at, updated_at, delivered_at
  )
  VALUES
    (v_aarav_id, v_bk_id, 'BOOKING_CONFIRMED', 'IN_APP', 'MOCK', NULL, NULL,
     'Booking CP-DEMO-CONF-A01 confirmed (Seats: A1, A2, Amount: ₹440.00, Demo Payment – No real money charged). Visit My Bookings to view your ticket.',
     'BOOKING_CONFIRMED:' || v_bk_id || ':IN_APP', FALSE, 'DELIVERED',
     NOW() - INTERVAL '179 minutes', NOW() - INTERVAL '179 minutes', NOW() - INTERVAL '179 minutes'),
    (v_aarav_id, v_bk_id, 'BOOKING_CONFIRMED', 'WHATSAPP', 'MOCK', NULL, 'cinepulse_booking_confirmed_v1',
     E'🎉 Your CinePulse movie booking is confirmed!\n\nBooking ID: CP-DEMO-CONF-A01 | Seats: A1, A2 | Amount: ₹440.00\n\nDemo WhatsApp Preview — Not Externally Delivered',
     'BOOKING_CONFIRMED:' || v_bk_id || ':WHATSAPP', FALSE, 'MOCK_GENERATED',
     NOW() - INTERVAL '179 minutes', NOW() - INTERVAL '179 minutes', NULL);

  -- ---------------------------------------------------------------------------
  -- SCENARIO (b): CP-DEMO-CONF-B02 — Coupon WELCOME20 CONFIRMED (2 EXECUTIVE = 500 + 50 - 110 = 440.00)
  -- ---------------------------------------------------------------------------
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat1, v_p1, v_num1
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_b AND s.seat_number = 'C1';
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat2, v_p2, v_num2
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_b AND s.seat_number = 'C2';

  INSERT INTO bookings (
    booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee,
    discount_amount, total_price, status, idempotency_key, hold_expires_at, created_at
  )
  VALUES (
    'CP-DEMO-CONF-B02', v_aarav_id, v_show_b, v_welcome_id, (v_p1 + v_p2), 50.00,
    110.00, 440.00, 'HOLD', '11111111-1111-4111-8111-000000000002'::uuid,
    v_hold_exp, NOW() - INTERVAL '2 hours'
  )
  RETURNING id INTO v_bk_id;

  UPDATE show_seats SET status = 'HOLD', held_by_user_id = v_aarav_id, hold_expires_at = v_hold_exp
  WHERE show_id = v_show_b AND seat_id IN (v_seat1, v_seat2);

  INSERT INTO booking_seats (booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot)
  VALUES
    (v_bk_id, v_show_b, v_seat1, v_p1, v_num1, 'EXECUTIVE'),
    (v_bk_id, v_show_b, v_seat2, v_p2, v_num2, 'EXECUTIVE');

  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, NULL, 'HOLD', 'Seed hold created', NOW() - INTERVAL '2 hours');

  INSERT INTO payments (
    booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method,
    payment_status, transaction_ref, created_at, paid_at
  )
  VALUES (
    v_bk_id, '22222222-2222-4222-8222-000000000002'::uuid, 'MOCK', 'MOCK_GATEWAY', 440.00, 'CARD',
    'PENDING', 'SIM-TXN-DEMOCONFB02', NOW() - INTERVAL '2 hours', NULL
  )
  RETURNING id INTO v_pay_id;

  UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() - INTERVAL '119 minutes' WHERE id = v_pay_id;
  UPDATE coupons SET used_count = used_count + 1 WHERE id = v_welcome_id;
  INSERT INTO coupon_usage (coupon_id, user_id, booking_id, discount_applied, used_at)
  VALUES (v_welcome_id, v_aarav_id, v_bk_id, 110.00, NOW() - INTERVAL '119 minutes');

  UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() - INTERVAL '119 minutes' WHERE id = v_bk_id;
  UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL
  WHERE show_id = v_show_b AND seat_id IN (v_seat1, v_seat2);

  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, 'HOLD', 'CONFIRMED', 'Mock CARD payment with WELCOME20', NOW() - INTERVAL '119 minutes');

  INSERT INTO notifications (
    user_id, booking_id, event_type, channel, delivery_mode, destination_masked, template_name,
    rendered_message, idempotency_key, in_app_read, status, created_at, updated_at, delivered_at
  )
  VALUES
    (v_aarav_id, v_bk_id, 'BOOKING_CONFIRMED', 'IN_APP', 'MOCK', NULL, NULL,
     'Booking CP-DEMO-CONF-B02 confirmed (Seats: C1, C2, Coupon: WELCOME20, Amount: ₹440.00, Demo Payment – No real money charged).',
     'BOOKING_CONFIRMED:' || v_bk_id || ':IN_APP', TRUE, 'DELIVERED',
     NOW() - INTERVAL '119 minutes', NOW() - INTERVAL '119 minutes', NOW() - INTERVAL '119 minutes'),
    (v_aarav_id, v_bk_id, 'BOOKING_CONFIRMED', 'WHATSAPP', 'MOCK', NULL, 'cinepulse_booking_confirmed_v1',
     E'🎉 Your CinePulse movie booking is confirmed!\n\nBooking ID: CP-DEMO-CONF-B02 | Seats: C1, C2 | Amount: ₹440.00\n\nDemo WhatsApp Preview — Not Externally Delivered',
     'BOOKING_CONFIRMED:' || v_bk_id || ':WHATSAPP', FALSE, 'MOCK_GENERATED',
     NOW() - INTERVAL '119 minutes', NOW() - INTERVAL '119 minutes', NULL);

  -- ---------------------------------------------------------------------------
  -- SCENARIO (c1): CP-DEMO-FAIL-C01 — FAILED payment -> FAILED booking, seats released
  -- ---------------------------------------------------------------------------
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat1, v_p1, v_num1
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_a AND s.seat_number = 'B1';

  INSERT INTO bookings (
    booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee,
    discount_amount, total_price, status, idempotency_key, hold_expires_at, created_at
  )
  VALUES (
    'CP-DEMO-FAIL-C01', v_aarav_id, v_show_a, NULL, v_p1, 20.00, 0.00, 220.00,
    'HOLD', '11111111-1111-4111-8111-000000000003'::uuid, v_hold_exp, NOW() - INTERVAL '90 minutes'
  ) RETURNING id INTO v_bk_id;

  UPDATE show_seats SET status = 'HOLD', held_by_user_id = v_aarav_id, hold_expires_at = v_hold_exp
  WHERE show_id = v_show_a AND seat_id = v_seat1;
  INSERT INTO booking_seats VALUES (v_bk_id, v_show_a, v_seat1, v_p1, v_num1, 'NORMAL');
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, NULL, 'HOLD', 'Seed hold created', NOW() - INTERVAL '90 minutes');

  INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, created_at, paid_at)
  VALUES (v_bk_id, '22222222-2222-4222-8222-000000000003'::uuid, 'MOCK', 'MOCK_GATEWAY', 220.00, 'CARD', 'PENDING', 'SIM-TXN-DEMOFAILC01', NOW() - INTERVAL '90 minutes', NULL)
  RETURNING id INTO v_pay_id;
  UPDATE payments SET payment_status = 'FAILED' WHERE id = v_pay_id;
  UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL
  WHERE show_id = v_show_a AND seat_id = v_seat1;
  UPDATE bookings SET status = 'FAILED' WHERE id = v_bk_id;
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, 'HOLD', 'FAILED', 'Simulated payment failure', NOW() - INTERVAL '89 minutes');

  -- ---------------------------------------------------------------------------
  -- SCENARIO (c2): CP-DEMO-CANC-C02 — CANCELLED payment -> CANCELLED booking, seats released
  -- ---------------------------------------------------------------------------
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat1, v_p1, v_num1
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_a AND s.seat_number = 'B2';

  INSERT INTO bookings (
    booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee,
    discount_amount, total_price, status, idempotency_key, hold_expires_at, created_at
  )
  VALUES (
    'CP-DEMO-CANC-C02', v_aarav_id, v_show_a, NULL, v_p1, 20.00, 0.00, 220.00,
    'HOLD', '11111111-1111-4111-8111-000000000004'::uuid, v_hold_exp, NOW() - INTERVAL '85 minutes'
  ) RETURNING id INTO v_bk_id;

  UPDATE show_seats SET status = 'HOLD', held_by_user_id = v_aarav_id, hold_expires_at = v_hold_exp
  WHERE show_id = v_show_a AND seat_id = v_seat1;
  INSERT INTO booking_seats VALUES (v_bk_id, v_show_a, v_seat1, v_p1, v_num1, 'NORMAL');
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, NULL, 'HOLD', 'Seed hold created', NOW() - INTERVAL '85 minutes');

  INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, created_at, paid_at)
  VALUES (v_bk_id, '22222222-2222-4222-8222-000000000004'::uuid, 'MOCK', 'MOCK_GATEWAY', 220.00, 'WALLET', 'PENDING', 'SIM-TXN-DEMOCANCC02', NOW() - INTERVAL '85 minutes', NULL)
  RETURNING id INTO v_pay_id;
  UPDATE payments SET payment_status = 'CANCELLED' WHERE id = v_pay_id;
  UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL
  WHERE show_id = v_show_a AND seat_id = v_seat1;
  UPDATE bookings SET status = 'CANCELLED', cancelled_at = NOW() - INTERVAL '84 minutes' WHERE id = v_bk_id;
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, 'HOLD', 'CANCELLED', 'Simulated payment cancelled by customer', NOW() - INTERVAL '84 minutes');

  -- ---------------------------------------------------------------------------
  -- SCENARIO (c3): CP-DEMO-TOUT-C03 — TIMED_OUT payment -> EXPIRED booking, seats released
  -- ---------------------------------------------------------------------------
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat1, v_p1, v_num1
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_a AND s.seat_number = 'B3';

  INSERT INTO bookings (
    booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee,
    discount_amount, total_price, status, idempotency_key, hold_expires_at, created_at
  )
  VALUES (
    'CP-DEMO-TOUT-C03', v_aarav_id, v_show_a, NULL, v_p1, 20.00, 0.00, 220.00,
    'HOLD', '11111111-1111-4111-8111-000000000005'::uuid, v_hold_exp, NOW() - INTERVAL '80 minutes'
  ) RETURNING id INTO v_bk_id;

  UPDATE show_seats SET status = 'HOLD', held_by_user_id = v_aarav_id, hold_expires_at = v_hold_exp
  WHERE show_id = v_show_a AND seat_id = v_seat1;
  INSERT INTO booking_seats VALUES (v_bk_id, v_show_a, v_seat1, v_p1, v_num1, 'NORMAL');
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, NULL, 'HOLD', 'Seed hold created', NOW() - INTERVAL '80 minutes');

  INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, created_at, paid_at)
  VALUES (v_bk_id, '22222222-2222-4222-8222-000000000005'::uuid, 'MOCK', 'MOCK_GATEWAY', 220.00, 'NET_BANKING', 'PENDING', 'SIM-TXN-DEMOTOUTC03', NOW() - INTERVAL '80 minutes', NULL)
  RETURNING id INTO v_pay_id;
  UPDATE payments SET payment_status = 'TIMED_OUT' WHERE id = v_pay_id;
  UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL
  WHERE show_id = v_show_a AND seat_id = v_seat1;
  UPDATE bookings SET status = 'EXPIRED' WHERE id = v_bk_id;
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, 'HOLD', 'EXPIRED', 'Simulated payment timeout', NOW() - INTERVAL '79 minutes');

  -- ---------------------------------------------------------------------------
  -- SCENARIO (d): CP-DEMO-VOID-D01 — CONFIRMED -> CANCELLED + VOIDED ticket + PROCESSED MOCK refund
  -- ---------------------------------------------------------------------------
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat1, v_p1, v_num1
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_b AND s.seat_number = 'D1';
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat2, v_p2, v_num2
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_b AND s.seat_number = 'D2';

  INSERT INTO bookings (
    booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee,
    discount_amount, total_price, status, idempotency_key, hold_expires_at, created_at
  )
  VALUES (
    'CP-DEMO-VOID-D01', v_aarav_id, v_show_b, NULL, (v_p1 + v_p2), 50.00, 0.00, 550.00,
    'HOLD', '11111111-1111-4111-8111-000000000006'::uuid, v_hold_exp, NOW() - INTERVAL '70 minutes'
  ) RETURNING id INTO v_bk_id;

  UPDATE show_seats SET status = 'HOLD', held_by_user_id = v_aarav_id, hold_expires_at = v_hold_exp
  WHERE show_id = v_show_b AND seat_id IN (v_seat1, v_seat2);
  INSERT INTO booking_seats VALUES
    (v_bk_id, v_show_b, v_seat1, v_p1, v_num1, 'EXECUTIVE'),
    (v_bk_id, v_show_b, v_seat2, v_p2, v_num2, 'EXECUTIVE');
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, NULL, 'HOLD', 'Seed hold created', NOW() - INTERVAL '70 minutes');

  INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, created_at, paid_at)
  VALUES (v_bk_id, '22222222-2222-4222-8222-000000000006'::uuid, 'MOCK', 'MOCK_GATEWAY', 550.00, 'UPI', 'PENDING', 'SIM-TXN-DEMOVOIDD01', NOW() - INTERVAL '70 minutes', NULL)
  RETURNING id INTO v_pay_id;
  UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() - INTERVAL '69 minutes' WHERE id = v_pay_id;
  UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() - INTERVAL '69 minutes' WHERE id = v_bk_id;
  UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL
  WHERE show_id = v_show_b AND seat_id IN (v_seat1, v_seat2);
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, 'HOLD', 'CONFIRMED', 'Mock payment settled', NOW() - INTERVAL '69 minutes');

  -- demo voided pass, not scannable
  INSERT INTO tickets (booking_id, ticket_code, qr_nonce, key_version, qr_token_hash, delivery_mode, status, issued_at)
  VALUES (
    v_bk_id, 'TKT-DEMOVOIDPASS0001', 'demo-void-pass-not-scannable', 1,
    repeat('d', 64), 'M_TICKET', 'ACTIVE', NOW() - INTERVAL '69 minutes'
  ) RETURNING id INTO v_tkt_id;
  UPDATE tickets SET status = 'VOIDED', voided_at = NOW() - INTERVAL '40 minutes' WHERE id = v_tkt_id;

  INSERT INTO refunds (payment_id, booking_id, refund_mode, amount, refund_status, reason, refund_ref, initiated_by_user_id, created_at, completed_at)
  VALUES (v_pay_id, v_bk_id, 'MOCK', 550.00, 'INITIATED', 'Customer demo cancellation', 'RFND-DEMO-VOIDD01', v_aarav_id, NOW() - INTERVAL '40 minutes', NULL)
  RETURNING id INTO v_ref_id;
  UPDATE refunds SET refund_status = 'PROCESSED', completed_at = NOW() - INTERVAL '40 minutes' WHERE id = v_ref_id;

  UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL
  WHERE show_id = v_show_b AND seat_id IN (v_seat1, v_seat2);
  UPDATE bookings SET status = 'CANCELLED', cancelled_at = NOW() - INTERVAL '40 minutes' WHERE id = v_bk_id;
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, 'CONFIRMED', 'CANCELLED', 'Customer cancelled demo booking', NOW() - INTERVAL '40 minutes');

  INSERT INTO notifications (
    user_id, booking_id, event_type, channel, delivery_mode, rendered_message,
    idempotency_key, in_app_read, status, created_at, updated_at, delivered_at
  )
  VALUES
    (v_aarav_id, v_bk_id, 'BOOKING_CANCELLED', 'IN_APP', 'MOCK',
     'Booking CP-DEMO-VOID-D01 cancelled. Simulated MOCK refund of ₹550.00 (RFND-DEMO-VOIDD01) processed.',
     'BOOKING_CANCELLED:' || v_bk_id || ':IN_APP', FALSE, 'DELIVERED',
     NOW() - INTERVAL '40 minutes', NOW() - INTERVAL '40 minutes', NOW() - INTERVAL '40 minutes');

  -- ---------------------------------------------------------------------------
  -- SCENARIO (e): CP-DEMO-ZERO-E01 — Zero-amount CONFIRMED booking via FLAT100 (90 + 9 - 99 = 0.00)
  -- No ticket row in SQL -> DemoTicketBootstrapRunner issues real ACTIVE ticket!
  -- ---------------------------------------------------------------------------
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat1, v_p1, v_num1
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_e AND s.seat_number = 'A1';

  INSERT INTO bookings (
    booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee,
    discount_amount, total_price, status, idempotency_key, hold_expires_at, created_at
  )
  VALUES (
    'CP-DEMO-ZERO-E01', v_aarav_id, v_show_e, v_flat100_id, v_p1, 9.00, 99.00, 0.00,
    'HOLD', '11111111-1111-4111-8111-000000000007'::uuid, v_hold_exp, NOW() - INTERVAL '50 minutes'
  ) RETURNING id INTO v_bk_id;

  UPDATE show_seats SET status = 'HOLD', held_by_user_id = v_aarav_id, hold_expires_at = v_hold_exp
  WHERE show_id = v_show_e AND seat_id = v_seat1;
  INSERT INTO booking_seats VALUES (v_bk_id, v_show_e, v_seat1, v_p1, v_num1, 'NORMAL');
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, NULL, 'HOLD', 'Seed hold created', NOW() - INTERVAL '50 minutes');

  INSERT INTO payments (booking_id, idempotency_key, payment_mode, provider_code, amount, payment_method, payment_status, transaction_ref, created_at, paid_at)
  VALUES (v_bk_id, '22222222-2222-4222-8222-000000000007'::uuid, 'MOCK', 'MOCK_GATEWAY', 0.00, 'UPI', 'PENDING', 'SIM-TXN-DEMOZEROE01', NOW() - INTERVAL '50 minutes', NULL)
  RETURNING id INTO v_pay_id;
  UPDATE payments SET payment_status = 'SUCCESS', paid_at = NOW() - INTERVAL '49 minutes' WHERE id = v_pay_id;
  UPDATE coupons SET used_count = used_count + 1 WHERE id = v_flat100_id;
  INSERT INTO coupon_usage (coupon_id, user_id, booking_id, discount_applied, used_at)
  VALUES (v_flat100_id, v_aarav_id, v_bk_id, 99.00, NOW() - INTERVAL '49 minutes');

  UPDATE bookings SET status = 'CONFIRMED', confirmed_at = NOW() - INTERVAL '49 minutes' WHERE id = v_bk_id;
  UPDATE show_seats SET status = 'BOOKED', held_by_user_id = NULL, hold_expires_at = NULL
  WHERE show_id = v_show_e AND seat_id = v_seat1;
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, 'HOLD', 'CONFIRMED', 'Zero-amount coupon confirmation', NOW() - INTERVAL '49 minutes');

  -- ---------------------------------------------------------------------------
  -- SCENARIO (f): CP-DEMO-EXPD-F01 — Expired HOLD booking -> EXPIRED, seat released
  -- ---------------------------------------------------------------------------
  SELECT ss.seat_id, ss.price, s.seat_number INTO v_seat1, v_p1, v_num1
  FROM show_seats ss INNER JOIN seats s ON s.id = ss.seat_id
  WHERE ss.show_id = v_show_a AND s.seat_number = 'B4';

  INSERT INTO bookings (
    booking_reference, user_id, show_id, coupon_id, ticket_subtotal, convenience_fee,
    discount_amount, total_price, status, idempotency_key, hold_expires_at, created_at
  )
  VALUES (
    'CP-DEMO-EXPD-F01', v_aarav_id, v_show_a, NULL, v_p1, 20.00, 0.00, 220.00,
    'HOLD', '11111111-1111-4111-8111-000000000008'::uuid, NOW() - INTERVAL '25 minutes', NOW() - INTERVAL '35 minutes'
  ) RETURNING id INTO v_bk_id;

  UPDATE show_seats SET status = 'HOLD', held_by_user_id = v_aarav_id, hold_expires_at = NOW() - INTERVAL '25 minutes'
  WHERE show_id = v_show_a AND seat_id = v_seat1;
  INSERT INTO booking_seats VALUES (v_bk_id, v_show_a, v_seat1, v_p1, v_num1, 'NORMAL');
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, NULL, 'HOLD', 'Seed hold created', NOW() - INTERVAL '35 minutes');

  UPDATE show_seats SET status = 'AVAILABLE', held_by_user_id = NULL, hold_expires_at = NULL
  WHERE show_id = v_show_a AND seat_id = v_seat1;
  UPDATE bookings SET status = 'EXPIRED' WHERE id = v_bk_id;
  INSERT INTO booking_status_history (booking_id, old_status, new_status, reason, changed_at)
  VALUES (v_bk_id, 'HOLD', 'EXPIRED', 'Hold window elapsed without payment', NOW() - INTERVAL '25 minutes');
END $$;

-- =============================================================================
-- SECTION 11: ADMIN NOTIFICATION MONITOR SAMPLES (SCENARIO G — DEMO MARKED)
-- =============================================================================
DO $$
DECLARE
  v_aarav_id BIGINT;
  v_bk_a_id  BIGINT;
  v_bk_b_id  BIGINT;
  v_notif_id BIGINT;
BEGIN
  IF EXISTS (SELECT 1 FROM notifications WHERE idempotency_key = 'DEMO-WA-SAMPLE-SENT-01') THEN
    RETURN;
  END IF;

  SELECT id INTO v_aarav_id FROM users WHERE email = 'aarav@cinepulse.local';
  SELECT id INTO v_bk_a_id  FROM bookings WHERE booking_reference = 'CP-DEMO-CONF-A01';
  SELECT id INTO v_bk_b_id  FROM bookings WHERE booking_reference = 'CP-DEMO-CONF-B02';

  -- 1. TEST-mode SENT sample with 1 delivery attempt row
  INSERT INTO notifications (
    user_id, booking_id, event_type, channel, delivery_mode, destination_masked, template_name,
    rendered_message, idempotency_key, in_app_read, status, is_auto_retry_safe,
    provider_message_id, last_reserved_attempt_seq, retry_count, sent_at, created_at, updated_at
  )
  VALUES (
    v_aarav_id, v_bk_a_id, 'BOOKING_CONFIRMED', 'WHATSAPP', 'TEST', '+91******0002', 'cinepulse_booking_confirmed_v1',
    '[DEMONSTRATION SAMPLE] Meta Cloud API test dispatch accepted for CP-DEMO-CONF-A01',
    'DEMO-WA-SAMPLE-SENT-01', FALSE, 'SENT', FALSE,
    'wamid.DEMO_SAMPLE_SENT_01', 1, 0, NOW() - INTERVAL '2 hours', NOW() - INTERVAL '2 hours', NOW() - INTERVAL '2 hours'
  ) RETURNING id INTO v_notif_id;

  INSERT INTO notification_delivery_attempts (
    notification_id, attempt_number, delivery_mode, http_status, provider_status, provider_message_id, attempted_at
  )
  VALUES (v_notif_id, 1, 'TEST', 200, 'SENT', 'wamid.DEMO_SAMPLE_SENT_01', NOW() - INTERVAL '2 hours');

  -- 2. TEST-mode FAILED auto-retry-safe sample with retry_count = 1 and 2 attempt rows
  INSERT INTO notifications (
    user_id, booking_id, event_type, channel, delivery_mode, destination_masked, template_name,
    rendered_message, idempotency_key, in_app_read, status, is_auto_retry_safe,
    last_reserved_attempt_seq, retry_count, next_retry_at, failure_reason, created_at, updated_at
  )
  VALUES (
    v_aarav_id, v_bk_b_id, 'BOOKING_CONFIRMED', 'WHATSAPP', 'TEST', '+91******0002', 'cinepulse_booking_confirmed_v1',
    '[DEMONSTRATION SAMPLE] Retryable HTTP 503 failure for CP-DEMO-CONF-B02',
    'DEMO-WA-SAMPLE-FAILED-02', FALSE, 'FAILED', TRUE,
    2, 1, NOW() + INTERVAL '5 minutes', 'HTTP 503 Service Unavailable from Meta Graph API (DEMO sample)',
    NOW() - INTERVAL '90 minutes', NOW() - INTERVAL '85 minutes'
  ) RETURNING id INTO v_notif_id;

  INSERT INTO notification_delivery_attempts (
    notification_id, attempt_number, delivery_mode, http_status, provider_status, error_code, error_detail, attempted_at
  )
  VALUES
    (v_notif_id, 1, 'TEST', 503, 'FAILED', 'HTTP_503', 'Initial attempt timed/unavailable (DEMO sample)', NOW() - INTERVAL '90 minutes'),
    (v_notif_id, 2, 'TEST', 503, 'FAILED', 'HTTP_503', 'Automatic retry #1 failed (DEMO sample)', NOW() - INTERVAL '85 minutes');

  -- 3. DELIVERY_UNKNOWN sample (is_auto_retry_safe = FALSE enforced by chk_notif_retry_safety)
  INSERT INTO notifications (
    user_id, booking_id, event_type, channel, delivery_mode, destination_masked, template_name,
    rendered_message, idempotency_key, in_app_read, status, is_auto_retry_safe,
    last_reserved_attempt_seq, retry_count, failure_reason, created_at, updated_at
  )
  VALUES (
    v_aarav_id, v_bk_b_id, 'BOOKING_CONFIRMED', 'WHATSAPP', 'TEST', '+91******0002', 'cinepulse_booking_confirmed_v1',
    '[DEMONSTRATION SAMPLE] Post-send read timeout requiring operator duplicate-risk confirmation',
    'DEMO-WA-SAMPLE-UNKNOWN-03', FALSE, 'DELIVERY_UNKNOWN', FALSE,
    1, 0, 'Read timeout after HTTP POST dispatch (DEMO sample)',
    NOW() - INTERVAL '60 minutes', NOW() - INTERVAL '60 minutes'
  ) RETURNING id INTO v_notif_id;

  INSERT INTO notification_delivery_attempts (
    notification_id, attempt_number, delivery_mode, http_status, provider_status, error_code, error_detail, attempted_at
  )
  VALUES (v_notif_id, 1, 'TEST', NULL, 'DELIVERY_UNKNOWN', 'READ_TIMEOUT', 'Ambiguous post-write timeout (DEMO sample)', NOW() - INTERVAL '60 minutes');

  -- 4. SKIPPED_NO_CONSENT sample (destination_masked NULL)
  INSERT INTO notifications (
    user_id, booking_id, event_type, channel, delivery_mode, destination_masked, template_name,
    rendered_message, idempotency_key, in_app_read, status, is_auto_retry_safe,
    last_reserved_attempt_seq, retry_count, failure_reason, created_at, updated_at
  )
  VALUES (
    v_aarav_id, v_bk_a_id, 'BOOKING_CONFIRMED', 'WHATSAPP', 'TEST', NULL, 'cinepulse_booking_confirmed_v1',
    '[DEMONSTRATION SAMPLE] WhatsApp skipped cleanly — user opt-in consent not granted',
    'DEMO-WA-SAMPLE-NOCONSENT-04', FALSE, 'SKIPPED_NO_CONSENT', FALSE,
    0, 0, 'Customer whatsapp_opt_in is FALSE (DEMO sample)',
    NOW() - INTERVAL '45 minutes', NOW() - INTERVAL '45 minutes'
  );
END $$;

-- =============================================================================
-- SECTION 12: AUDIT LOG SAMPLES (ZERO SECRETS OR RAW TOKENS)
-- =============================================================================
DO $$
DECLARE
  v_admin_id BIGINT;
  v_bk_d_id  BIGINT;
BEGIN
  IF EXISTS (SELECT 1 FROM audit_logs WHERE event_dedup_key = 'DEMO-SEED-AUDIT-01') THEN
    RETURN;
  END IF;

  SELECT id INTO v_admin_id FROM users WHERE email = 'admin@cinepulse.local';
  SELECT id INTO v_bk_d_id  FROM bookings WHERE booking_reference = 'CP-DEMO-VOID-D01';

  INSERT INTO audit_logs (
    actor_user_id, action, entity_type, entity_id,
    event_dedup_key, details, created_at
  )
  VALUES
    (v_admin_id, 'DEV_SEED_INITIALIZED', 'SYSTEM', NULL, 'DEMO-SEED-AUDIT-01',
     '{"note":"V100 dev seed initialized fictional demo catalog and scenarios","environment":"dev"}',
     NOW() - INTERVAL '2 hours'),
    (v_admin_id, 'REFUND_SIMULATED', 'BOOKING', v_bk_d_id, 'DEMO-SEED-AUDIT-02',
     '{"bookingReference":"CP-DEMO-VOID-D01","refundMode":"MOCK","refundStatus":"PROCESSED","amount":"550.00"}',
     NOW() - INTERVAL '40 minutes');
END $$;
