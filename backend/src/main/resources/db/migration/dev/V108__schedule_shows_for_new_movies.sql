-- =============================================================================
-- CinePulse Dev Seed Addition (V108 — Schedule Shows for V107 New Movies)
-- Finds conflict-free time slots across each popular city's active 2D screens
-- so all 18 movies added in V107 appear in NOW_SHOWING on Home & Movies.
-- =============================================================================

DO $$
DECLARE
  v_ist_today   DATE := (NOW() AT TIME ZONE 'Asia/Kolkata')::date;
  v_fmt_2d      BIGINT;
  v_lang_hi     BIGINT;
  v_lang_en     BIGINT;
  v_city_rec    RECORD;
  v_movie_rec   RECORD;
  v_screen_rec  RECORD;
  v_day_off     INT;
  v_slot_time   TIME;
  v_slot_times  TIME[] := ARRAY[
    TIME '08:05', TIME '11:50', TIME '15:35', TIME '19:20', TIME '23:05', TIME '05:00'
  ];
  v_start_at    TIMESTAMPTZ;
  v_end_at      TIMESTAMPTZ;
  v_clean_end   TIMESTAMPTZ;
  v_show_id     BIGINT;
  v_scheduled   BOOLEAN;

  v_titles TEXT[] := ARRAY[
    'Aashiqui 2',
    'Avengers: Endgame',
    'Dhadak 2',
    'Harry Potter and the Deathly Hallows: Part 2',
    'Harry Potter and the Sorcerer''s Stone',
    'Kabir Singh',
    'KGF Chapter 1',
    'Krrish 3',
    'Mirzapur',
    'Prahaar: The Untold Story of Ujjwal Nikam',
    'Ra.One',
    'Rockstar',
    'Shershaah',
    'Shiddat',
    'Spider-Man: No Way Home',
    'Street Fighter',
    'Tere Ishq Mein',
    'The Dark Knight'
  ];
BEGIN
  SELECT id INTO v_fmt_2d FROM formats WHERE UPPER(code) = '2D' LIMIT 1;
  SELECT id INTO v_lang_hi FROM languages WHERE LOWER(name) = 'hindi' LIMIT 1;
  SELECT id INTO v_lang_en FROM languages WHERE LOWER(name) = 'english' LIMIT 1;

  IF v_fmt_2d IS NULL THEN
    RETURN;
  END IF;

  FOR v_city_rec IN
    SELECT DISTINCT c.id AS city_id
    FROM cities c
    INNER JOIN theaters t ON t.city_id = c.id
    WHERE c.is_popular = TRUE
      AND t.is_active = TRUE
    ORDER BY c.id ASC
  LOOP
    FOR v_movie_rec IN
      SELECT m.id, m.duration_minutes
      FROM movies m
      WHERE m.title = ANY(v_titles)
        AND m.is_active = TRUE
      ORDER BY m.id ASC
    LOOP
      -- Skip if this movie already has a future SCHEDULED show in this city
      IF EXISTS (
        SELECT 1
        FROM shows sh
        INNER JOIN screens sc ON sc.id = sh.screen_id
        INNER JOIN theaters t ON t.id = sc.theater_id
        WHERE sh.movie_id = v_movie_rec.id
          AND t.city_id = v_city_rec.city_id
          AND t.is_active = TRUE
          AND sh.status = 'SCHEDULED'
          AND sh.start_at > NOW()
      ) THEN
        CONTINUE;
      END IF;

      v_scheduled := FALSE;

      <<slot_search>>
      FOR v_day_off IN 1..6 LOOP
        FOREACH v_slot_time IN ARRAY v_slot_times LOOP
          v_start_at := (((v_ist_today + v_day_off)::timestamp + v_slot_time) AT TIME ZONE 'Asia/Kolkata');
          v_end_at := v_start_at + (v_movie_rec.duration_minutes || ' minutes')::interval;
          v_clean_end := v_end_at + INTERVAL '20 minutes';

          FOR v_screen_rec IN
            SELECT sc.id AS screen_id
            FROM screens sc
            INNER JOIN theaters t ON t.id = sc.theater_id
            WHERE t.city_id = v_city_rec.city_id
              AND t.is_active = TRUE
              AND EXISTS (
                SELECT 1 FROM screen_formats sf
                WHERE sf.screen_id = sc.id AND sf.format_id = v_fmt_2d
              )
              AND NOT EXISTS (
                SELECT 1 FROM shows sh
                WHERE sh.screen_id = sc.id
                  AND tstzrange(sh.start_at, sh.cleaning_end_at, '[)') && tstzrange(v_start_at, v_clean_end, '[)')
              )
            ORDER BY sc.id ASC
            LIMIT 1
          LOOP
            INSERT INTO shows (
              movie_id, screen_id, language_id, format_id, start_at, end_at,
              buffer_minutes, cleaning_end_at, base_price, status
            )
            VALUES (
              v_movie_rec.id, v_screen_rec.screen_id, COALESCE(v_lang_hi, v_lang_en), v_fmt_2d,
              v_start_at, v_end_at, 20, v_clean_end, 240.00, 'SCHEDULED'
            )
            RETURNING id INTO v_show_id;

            INSERT INTO show_seats (show_id, seat_id, screen_id, price, status)
            SELECT v_show_id, s.id, v_screen_rec.screen_id,
                   ROUND(240.00 * sc.default_multiplier, 2), 'AVAILABLE'
            FROM seats s
            INNER JOIN seat_categories sc ON sc.id = s.seat_category_id
            WHERE s.screen_id = v_screen_rec.screen_id AND s.is_active = TRUE
            ORDER BY s.id ASC;

            v_scheduled := TRUE;
            EXIT slot_search;
          END LOOP;
        END LOOP;
      END LOOP slot_search;
    END LOOP;
  END LOOP;
END $$;
