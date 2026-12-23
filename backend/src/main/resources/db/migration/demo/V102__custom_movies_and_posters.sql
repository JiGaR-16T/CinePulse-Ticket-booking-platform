-- =============================================================================
-- CinePulse Dev Seed Replacement (V102 — Owner-Provided Movie Catalogue & Posters)
-- Replaces the 24 V100 placeholder titles with the 30 NOW_SHOWING movies from
-- movies_posters.zip and 13 COMING_SOON movies from upcoming_movies.zip (43 total),
-- linking local bundled poster assets under /posters/<slug>.jpg.
-- =============================================================================

DO $$
DECLARE
  v_ist_today   DATE := (NOW() AT TIME ZONE 'Asia/Kolkata')::date;
  v_g_ids       BIGINT[];
  v_l_ids       BIGINT[];
  v_fmt_2d      BIGINT;
  v_fmt_3d      BIGINT;
  v_fmt_imax    BIGINT;
  v_lang_hi     BIGINT;
  v_lang_en     BIGINT;
  v_old_now_ids BIGINT[];
  v_old_soon_ids BIGINT[];
  v_rev_uid     BIGINT;
  v_movie_id    BIGINT;
  v_show_id     BIGINT;
  v_screen_rec  RECORD;
  v_city_rec    RECORD;
  v_start_at    TIMESTAMPTZ;
  v_end_at      TIMESTAMPTZ;
  v_clean_end   TIMESTAMPTZ;
  v_idx         INT;
  v_dur         INT;
  v_cert        TEXT;
  v_title       TEXT;
  v_poster      TEXT;
  v_slot_times  TIME[] := ARRAY[TIME '10:30', TIME '14:30', TIME '18:30'];
  v_certs       TEXT[] := ARRAY['UA', 'UA 13+', 'U', 'UA 16+', 'A'];

  v_now_titles  TEXT[] := ARRAY[
    'Alpha',
    'Animal',
    'Avatar: Fire and Ash',
    'Awarapan 2',
    'Bharat',
    'Bhoot Bangla',
    'Black Panther: Wakanda Forever',
    'Cocktail 2',
    'Deadpool',
    'Dhurandhar: The Revenge',
    'Drishyam: The Conclusion',
    'Drishyam 2',
    'Eetha',
    'Interstellar',
    'Kedarnath',
    'KGF Chapter 2',
    'M.S. Dhoni: The Untold Story',
    'Maatrubhumi',
    'Moon Knight',
    'Pathaan',
    'Pushpa: The Rule',
    'Ramayana',
    'RRR',
    'Saiyaara',
    'Sanam Teri Kasam',
    'Shang-Chi',
    'Sikandar',
    'Spider-Man: Brand New Day',
    'The Fantastic Four: First Steps',
    'Venom'
  ];

  v_now_posters TEXT[] := ARRAY[
    '/posters/alpha.jpg',
    '/posters/animal.jpg',
    '/posters/avatar-fire-and-ash.jpg',
    '/posters/awarapan-2.jpg',
    '/posters/bharat.jpg',
    '/posters/bhoot-bangla.jpg',
    '/posters/black-panther-wakanda-forever.jpg',
    '/posters/cocktail-2.jpg',
    '/posters/deadpool.jpg',
    '/posters/dhurandhar-the-revenge.jpg',
    '/posters/drishyam-the-conclusion.jpg',
    '/posters/drishyam-2.jpg',
    '/posters/eetha.jpg',
    '/posters/interstellar.jpg',
    '/posters/kedarnath.jpg',
    '/posters/kgf-chapter-2.jpg',
    '/posters/m-s-dhoni-the-untold-story.jpg',
    '/posters/maatrubhumi.jpg',
    '/posters/moon-knight.jpg',
    '/posters/pathaan.jpg',
    '/posters/pushpa-the-rule.jpg',
    '/posters/ramayana.jpg',
    '/posters/rrr.jpg',
    '/posters/saiyaara.jpg',
    '/posters/sanam-teri-kasam.jpg',
    '/posters/shangchi.jpg',
    '/posters/sikandar.jpg',
    '/posters/spiderman-brand-new-day.jpg',
    '/posters/the-fantastic-four-first-steps.jpg',
    '/posters/venom.jpg'
  ];

  v_soon_titles TEXT[] := ARRAY[
    'AdalBadal',
    'Avengers Doomsday',
    'Avengers: Secret Wars',
    'Do Deewane Seher Mein',
    'Godzilla Minus Zero',
    'HOPE',
    'KING',
    'Mayday',
    'Paradise',
    'Raaka',
    'SPIRIT',
    'Thunderbolts',
    'Vision Quest'
  ];

  v_soon_posters TEXT[] := ARRAY[
    '/posters/adalbadal.jpg',
    '/posters/avengers-doomsday.jpg',
    '/posters/avengers-secret-wars.jpg',
    '/posters/do-deewane-seher-mein.jpg',
    '/posters/godzilla-minus-zero.jpg',
    '/posters/hope.jpg',
    '/posters/king.jpg',
    '/posters/mayday.jpg',
    '/posters/paradise.jpg',
    '/posters/raaka.jpg',
    '/posters/spirit.jpg',
    '/posters/thunderbolts.jpg',
    '/posters/vision-quest.jpg'
  ];

  v_new_now_ids BIGINT[] := ARRAY[]::BIGINT[];
BEGIN
  SELECT array_agg(id ORDER BY id) INTO v_g_ids FROM genres;
  SELECT array_agg(id ORDER BY id) INTO v_l_ids FROM languages;
  SELECT id INTO v_fmt_2d   FROM formats WHERE code = '2D';
  SELECT id INTO v_fmt_3d   FROM formats WHERE code = '3D';
  SELECT id INTO v_fmt_imax FROM formats WHERE code = 'IMAX';
  SELECT id INTO v_lang_hi  FROM languages WHERE code = 'HI';
  SELECT id INTO v_lang_en  FROM languages WHERE code = 'EN';
  IF v_lang_hi IS NULL THEN v_lang_hi := v_l_ids[1]; END IF;
  IF v_lang_en IS NULL THEN v_lang_en := v_l_ids[1]; END IF;

  -- Identify V100's 22 NOW_SHOWING movies (have shows) and 2 COMING_SOON movies (no shows)
  SELECT array_agg(id ORDER BY id) INTO v_old_now_ids
  FROM movies
  WHERE id IN (SELECT DISTINCT movie_id FROM shows);

  SELECT array_agg(id ORDER BY id) INTO v_old_soon_ids
  FROM movies
  WHERE id NOT IN (SELECT DISTINCT movie_id FROM shows);

  -- 1. Update the 22 existing NOW_SHOWING movies in-place (preserving shows, bookings, tickets, reviews)
  FOR v_idx IN 1..LEAST(22, COALESCE(array_length(v_old_now_ids, 1), 0)) LOOP
    UPDATE movies
    SET title = v_now_titles[v_idx],
        description = 'Now showing in theatres: "' || v_now_titles[v_idx] || '". Book seats in 2D, 3D & IMAX.',
        poster_url = v_now_posters[v_idx],
        backdrop_url = v_now_posters[v_idx]
    WHERE id = v_old_now_ids[v_idx];
  END LOOP;

  -- 2. Insert remaining 8 NOW_SHOWING movies (indices 23..30)
  SELECT id INTO v_rev_uid FROM users WHERE email = 'reviewer1@cinepulse.local' LIMIT 1;
  IF v_rev_uid IS NULL THEN
    SELECT id INTO v_rev_uid FROM users ORDER BY id ASC LIMIT 1;
  END IF;

  FOR v_idx IN 23..30 LOOP
    v_title := v_now_titles[v_idx];
    v_poster := v_now_posters[v_idx];
    v_dur := 128 + ((v_idx * 5) % 30);
    v_cert := v_certs[((v_idx - 1) % array_length(v_certs, 1)) + 1];

    SELECT id INTO v_movie_id FROM movies WHERE title = v_title LIMIT 1;
    IF v_movie_id IS NULL THEN
      INSERT INTO movies (
        title, description, duration_minutes, certification, rating, votes_count,
        release_date, poster_url, backdrop_url, trailer_url, is_active
      )
      VALUES (
        v_title,
        'Now showing in theatres: "' || v_title || '". Experience it on the big screen.',
        v_dur,
        v_cert,
        0.0,
        0,
        v_ist_today - (v_idx % 12 + 1),
        v_poster,
        v_poster,
        NULL,
        TRUE
      )
      RETURNING id INTO v_movie_id;

      INSERT INTO movie_genres (movie_id, genre_id)
      VALUES
        (v_movie_id, v_g_ids[((v_idx - 1) % array_length(v_g_ids, 1)) + 1]),
        (v_movie_id, v_g_ids[((v_idx + 1) % array_length(v_g_ids, 1)) + 1])
      ON CONFLICT DO NOTHING;

      INSERT INTO movie_languages (movie_id, language_id)
      VALUES (v_movie_id, v_lang_hi), (v_movie_id, v_lang_en)
      ON CONFLICT DO NOTHING;

      INSERT INTO movie_formats (movie_id, format_id)
      VALUES (v_movie_id, v_fmt_2d), (v_movie_id, v_fmt_3d), (v_movie_id, v_fmt_imax)
      ON CONFLICT DO NOTHING;

      INSERT INTO movie_cast (movie_id, person_name, role_type, character_name, display_order)
      VALUES
        (v_movie_id, 'Lead Cast ' || v_idx, 'ACTOR', 'Protagonist', 1),
        (v_movie_id, 'Director ' || v_idx, 'DIRECTOR', NULL, 2)
      ON CONFLICT DO NOTHING;

      IF v_rev_uid IS NOT NULL THEN
        INSERT INTO reviews (user_id, movie_id, rating, comment, created_at, updated_at)
        VALUES (
          v_rev_uid, v_movie_id, 8 + (v_idx % 3),
          'Terrific big-screen spectacle with strong performances.',
          NOW() - INTERVAL '1 day', NOW() - INTERVAL '1 day'
        )
        ON CONFLICT (user_id, movie_id) DO NOTHING;
      END IF;
    END IF;

    v_new_now_ids := array_append(v_new_now_ids, v_movie_id);
  END LOOP;

  -- Schedule Day +6 & Day +7 shows in every popular city (including Mumbai) for the 8 new NOW_SHOWING movies
  -- Day +6/+7 has zero V100 shows, guaranteeing zero overlap with btree_gist exclusion constraints.
  FOR v_city_rec IN
    SELECT DISTINCT c.id AS city_id
    FROM cities c
    INNER JOIN theaters t ON t.city_id = c.id
    WHERE c.is_popular = TRUE
    ORDER BY c.id ASC
  LOOP
    SELECT sc.id AS screen_id INTO v_screen_rec
    FROM screens sc
    INNER JOIN theaters t ON t.id = sc.theater_id
    WHERE t.city_id = v_city_rec.city_id
      AND EXISTS (SELECT 1 FROM screen_formats sf WHERE sf.screen_id = sc.id AND sf.format_id = v_fmt_2d)
    ORDER BY sc.id ASC
    LIMIT 1;

    IF v_screen_rec.screen_id IS NOT NULL THEN
      FOR v_idx IN 1..array_length(v_new_now_ids, 1) LOOP
        v_movie_id := v_new_now_ids[v_idx];
        SELECT duration_minutes INTO v_dur FROM movies WHERE id = v_movie_id;
        -- Spread across Day +6, Day +7, Day +8 (3 slots/day -> 9 slots capacity for 8 movies)
        v_start_at := (((v_ist_today + 6 + ((v_idx - 1) / 3))::timestamp + v_slot_times[((v_idx - 1) % 3) + 1]) AT TIME ZONE 'Asia/Kolkata');
        v_end_at := v_start_at + (v_dur || ' minutes')::interval;
        v_clean_end := v_end_at + INTERVAL '20 minutes';

        IF NOT EXISTS (
          SELECT 1 FROM shows sh
          WHERE sh.screen_id = v_screen_rec.screen_id
            AND sh.start_at = v_start_at
        ) THEN
          INSERT INTO shows (
            movie_id, screen_id, language_id, format_id, start_at, end_at,
            buffer_minutes, cleaning_end_at, base_price, status
          )
          VALUES (
            v_movie_id, v_screen_rec.screen_id, v_lang_hi, v_fmt_2d, v_start_at, v_end_at,
            20, v_clean_end, 220.00, 'SCHEDULED'
          )
          RETURNING id INTO v_show_id;

          INSERT INTO show_seats (show_id, seat_id, screen_id, price, status)
          SELECT v_show_id, s.id, v_screen_rec.screen_id,
                 ROUND(220.00 * sc.default_multiplier, 2), 'AVAILABLE'
          FROM seats s
          INNER JOIN seat_categories sc ON sc.id = s.seat_category_id
          WHERE s.screen_id = v_screen_rec.screen_id AND s.is_active = TRUE
          ORDER BY s.id ASC;
        END IF;
      END LOOP;
    END IF;
  END LOOP;

  -- 3. Update the 2 existing COMING_SOON movies in-place
  FOR v_idx IN 1..LEAST(2, COALESCE(array_length(v_old_soon_ids, 1), 0)) LOOP
    UPDATE movies
    SET title = v_soon_titles[v_idx],
        description = 'Coming soon to CinePulse partner cinemas: "' || v_soon_titles[v_idx] || '". Tap Remind Me for release alerts.',
        poster_url = v_soon_posters[v_idx],
        backdrop_url = v_soon_posters[v_idx],
        release_date = v_ist_today + (14 + v_idx * 5)
    WHERE id = v_old_soon_ids[v_idx];
  END LOOP;

  -- 4. Insert remaining 11 COMING_SOON movies (indices 3..13, zero shows)
  FOR v_idx IN 3..13 LOOP
    v_title := v_soon_titles[v_idx];
    v_poster := v_soon_posters[v_idx];
    v_dur := 130 + ((v_idx * 4) % 25);
    v_cert := v_certs[((v_idx - 1) % array_length(v_certs, 1)) + 1];

    SELECT id INTO v_movie_id FROM movies WHERE title = v_title LIMIT 1;
    IF v_movie_id IS NULL THEN
      INSERT INTO movies (
        title, description, duration_minutes, certification, rating, votes_count,
        release_date, poster_url, backdrop_url, trailer_url, is_active
      )
      VALUES (
        v_title,
        'Coming soon to CinePulse partner cinemas: "' || v_title || '". Tap Remind Me for release alerts.',
        v_dur,
        v_cert,
        0.0,
        0,
        v_ist_today + (20 + v_idx * 4),
        v_poster,
        v_poster,
        NULL,
        TRUE
      )
      RETURNING id INTO v_movie_id;

      INSERT INTO movie_genres (movie_id, genre_id)
      VALUES
        (v_movie_id, v_g_ids[((v_idx - 1) % array_length(v_g_ids, 1)) + 1]),
        (v_movie_id, v_g_ids[((v_idx + 2) % array_length(v_g_ids, 1)) + 1])
      ON CONFLICT DO NOTHING;

      INSERT INTO movie_languages (movie_id, language_id)
      VALUES (v_movie_id, v_lang_hi), (v_movie_id, v_lang_en)
      ON CONFLICT DO NOTHING;

      INSERT INTO movie_formats (movie_id, format_id)
      VALUES (v_movie_id, v_fmt_2d), (v_movie_id, v_fmt_3d), (v_movie_id, v_fmt_imax)
      ON CONFLICT DO NOTHING;

      INSERT INTO movie_cast (movie_id, person_name, role_type, character_name, display_order)
      VALUES
        (v_movie_id, 'Featured Star ' || v_idx, 'ACTOR', 'Lead Role', 1),
        (v_movie_id, 'Filmmaker ' || v_idx, 'DIRECTOR', NULL, 2)
      ON CONFLICT DO NOTHING;
    END IF;
  END LOOP;
END $$;
