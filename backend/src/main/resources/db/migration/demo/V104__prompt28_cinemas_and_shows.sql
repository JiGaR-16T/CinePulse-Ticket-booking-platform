-- Prompt #28 (D1, D2, D3, D4, D8):
-- 1. Clean invalid placeholder trailer URLs (never invent YouTube IDs)
-- 2. Expand popular/major cities to 12 fictional cinemas with real localities & facilities
-- 3. Generate 15-day advance shows (~10+ per cinema/day) + set-based show_seats

UPDATE public.movies
SET trailer_url = NULL
WHERE trailer_url IS NOT NULL
  AND trailer_url LIKE '%placehold.invalid%';

UPDATE public.theaters
SET facilities = ARRAY['M_TICKET', 'PARKING', 'FOOD_COURT', 'DOLBY_ATMOS', 'ONLINE_FOOD_ORDER']::TEXT[]
WHERE id % 3 = 0;

UPDATE public.theaters
SET facilities = ARRAY['M_TICKET', 'PARKING', 'WHEELCHAIR_ACCESS', 'RECLINER_SEATS', 'LASER_PROJECTION']::TEXT[]
WHERE id % 3 = 1;

UPDATE public.theaters
SET facilities = ARRAY['M_TICKET', 'FOOD_COURT', 'WHEELCHAIR_ACCESS', 'ONLINE_FOOD_ORDER']::TEXT[]
WHERE id % 3 = 2;

DO $$
DECLARE
  v_city RECORD;
  v_existing_count INT;
  v_idx INT;
  v_theater_id BIGINT;
  v_screen_id BIGINT;
  v_fmt_2d BIGINT;
  v_fmt_3d BIGINT;
  v_fmt_imax BIGINT;
  v_fmt_4dx BIGINT;
  v_cat_normal BIGINT;
  v_cat_exec BIGINT;
  v_cat_prem BIGINT;
  v_cat_rec BIGINT;
  v_brands TEXT[] := ARRAY[
    'CinePulse Grand',
    'Lumina Multiplex',
    'Starlight Cinemas',
    'Aurora Screens',
    'Velvet Screenhouse',
    'Prism Cineplex',
    'Solstice Talkies',
    'Marquee Premiere',
    'Horizon Megaplex',
    'Crest Auditorium',
    'Aether Cinema',
    'Nova Picturehouse'
  ];
  v_mumbai_areas TEXT[] := ARRAY[
    'Bandra West', 'Lower Parel', 'Andheri West', 'Powai',
    'Juhu', 'Goregaon East', 'Malad West', 'Thane West',
    'Dadar East', 'Wadala', 'Worli', 'Colaba'
  ];
  v_delhi_areas TEXT[] := ARRAY[
    'Connaught Place', 'Saket', 'Vasant Kunj', 'Noida Sector 18',
    'Gurugram CyberHub', 'Dwarka', 'Rajouri Garden', 'Rohini',
    'Nehru Place', 'Janakpuri', 'Indirapuram', 'Karol Bagh'
  ];
  v_blr_areas TEXT[] := ARRAY[
    'Indiranagar', 'Koramangala', 'Whitefield', 'Jayanagar',
    'Malleshwaram', 'MG Road', 'Electronic City', 'Yelahanka',
    'HSR Layout', 'JP Nagar', 'Hebbal', 'Marathahalli'
  ];
  v_generic_areas TEXT[] := ARRAY[
    'City Center', 'Park Street', 'Riverfront Mall', 'Tech Hub',
    'Heritage Chowk', 'Lakeview Enclave', 'Metro Plaza', 'Civic Square',
    'Botanical Avenue', 'Residency Road', 'Station Square', 'Hillside Galleria'
  ];
  v_areas TEXT[];
  v_area TEXT;
  v_name TEXT;
  v_facilities TEXT[];
  v_sc INT;
  v_r INT;
  v_c INT;
  v_row_label TEXT;
  v_cat_id BIGINT;
BEGIN
  SELECT id INTO v_fmt_2d FROM public.formats WHERE code = '2D';
  SELECT id INTO v_fmt_3d FROM public.formats WHERE code = '3D';
  SELECT id INTO v_fmt_imax FROM public.formats WHERE code = 'IMAX';
  SELECT id INTO v_fmt_4dx FROM public.formats WHERE code = '4DX';

  SELECT id INTO v_cat_normal FROM public.seat_categories WHERE name = 'NORMAL';
  SELECT id INTO v_cat_exec FROM public.seat_categories WHERE name = 'EXECUTIVE';
  SELECT id INTO v_cat_prem FROM public.seat_categories WHERE name = 'PREMIUM';
  SELECT id INTO v_cat_rec FROM public.seat_categories WHERE name = 'RECLINER';

  FOR v_city IN
    SELECT id, name
    FROM public.cities
    WHERE is_popular = TRUE
       OR name IN ('Jaipur', 'Kochi', 'Chandigarh', 'Lucknow', 'Pune', 'Hyderabad', 'Chennai', 'Kolkata', 'Ahmedabad')
    ORDER BY id ASC
  LOOP
    SELECT COUNT(*) INTO v_existing_count
    FROM public.theaters
    WHERE city_id = v_city.id AND is_active = TRUE;

    IF v_city.name ILIKE '%Mumbai%' THEN
      v_areas := v_mumbai_areas;
    ELSIF v_city.name ILIKE '%Delhi%' THEN
      v_areas := v_delhi_areas;
    ELSIF v_city.name ILIKE '%Bengaluru%' OR v_city.name ILIKE '%Bangalore%' THEN
      v_areas := v_blr_areas;
    ELSE
      v_areas := v_generic_areas;
    END IF;

    v_idx := 1;
    WHILE v_existing_count < 10 AND v_idx <= 10 LOOP
      v_area := v_areas[v_idx];
      v_name := v_brands[v_idx] || ' ' || v_area;

      IF NOT EXISTS (
        SELECT 1 FROM public.theaters
        WHERE city_id = v_city.id
          AND LOWER(name) = LOWER(v_name)
          AND COALESCE(LOWER(area), '') = LOWER(v_area)
      ) THEN
        v_facilities := CASE (v_idx % 3)
          WHEN 0 THEN ARRAY['M_TICKET', 'PARKING', 'FOOD_COURT', 'DOLBY_ATMOS', 'ONLINE_FOOD_ORDER']::TEXT[]
          WHEN 1 THEN ARRAY['M_TICKET', 'PARKING', 'WHEELCHAIR_ACCESS', 'RECLINER_SEATS', 'LASER_PROJECTION']::TEXT[]
          ELSE ARRAY['M_TICKET', 'FOOD_COURT', 'WHEELCHAIR_ACCESS', 'ONLINE_FOOD_ORDER']::TEXT[]
        END;

        INSERT INTO public.theaters (city_id, name, area, address, timezone, allows_cancellation, is_active, facilities)
        VALUES (
          v_city.id,
          v_name,
          v_area,
          (10 + v_idx * 11) || ' ' || v_area || ' Main Road, ' || v_city.name,
          'Asia/Kolkata',
          TRUE,
          TRUE,
          v_facilities
        )
        RETURNING id INTO v_theater_id;

        v_existing_count := v_existing_count + 1;

        FOR v_sc IN 1..2 LOOP
          INSERT INTO public.screens (theater_id, name, sound_type, total_seats)
          VALUES (
            v_theater_id,
            'Audi ' || v_sc,
            CASE WHEN v_sc = 1 THEN 'Dolby Atmos' ELSE 'IMAX Laser Sound' END,
            40
          )
          RETURNING id INTO v_screen_id;

          IF v_fmt_2d IS NOT NULL THEN
            INSERT INTO public.screen_formats (screen_id, format_id) VALUES (v_screen_id, v_fmt_2d) ON CONFLICT DO NOTHING;
          END IF;
          IF v_fmt_3d IS NOT NULL THEN
            INSERT INTO public.screen_formats (screen_id, format_id) VALUES (v_screen_id, v_fmt_3d) ON CONFLICT DO NOTHING;
          END IF;
          IF v_sc = 2 AND v_fmt_imax IS NOT NULL THEN
            INSERT INTO public.screen_formats (screen_id, format_id) VALUES (v_screen_id, v_fmt_imax) ON CONFLICT DO NOTHING;
          END IF;
          IF v_sc = 2 AND v_fmt_4dx IS NOT NULL AND (v_idx % 2 = 0) THEN
            INSERT INTO public.screen_formats (screen_id, format_id) VALUES (v_screen_id, v_fmt_4dx) ON CONFLICT DO NOTHING;
          END IF;

          INSERT INTO public.seats (screen_id, seat_category_id, seat_number, seat_row, seat_col, is_active)
          SELECT
            v_screen_id,
            CASE r
              WHEN 1 THEN v_cat_normal
              WHEN 2 THEN v_cat_exec
              WHEN 3 THEN v_cat_prem
              ELSE v_cat_rec
            END,
            CHR(64 + r) || c,
            CHR(64 + r),
            c,
            TRUE
          FROM generate_series(1, 4) AS r
          CROSS JOIN generate_series(1, 10) AS c
          ON CONFLICT DO NOTHING;
        END LOOP;
      END IF;

      v_idx := v_idx + 1;
    END LOOP;
  END LOOP;
END $$;

-- 4. Pure set-based 15-day show generation (5 slots/screen/day -> 10-20 shows/cinema/day)
DO $$
DECLARE
  v_prev_max_show_id BIGINT;
BEGIN
  SELECT COALESCE(MAX(id), 0) INTO v_prev_max_show_id FROM public.shows;

  WITH active_movies AS (
    SELECT ARRAY_AGG(id ORDER BY id) AS ids
    FROM public.movies
    WHERE is_active = TRUE
      AND release_date <= CURRENT_DATE
  ),
  screen_slots AS (
    SELECT
      sc.id AS screen_id,
      sc.theater_id,
      t.timezone,
      d AS day_offset,
      s_idx AS slot_idx,
      (ARRAY['08:00'::TIME, '11:45'::TIME, '15:30'::TIME, '19:15'::TIME, '23:00'::TIME])[s_idx] AS slot_time,
      am.ids[1 + ((sc.id + d * 3 + s_idx) % ARRAY_LENGTH(am.ids, 1))] AS movie_id
    FROM public.screens sc
    INNER JOIN public.theaters t ON t.id = sc.theater_id
    CROSS JOIN active_movies am
    CROSS JOIN generate_series(0, 14) AS d
    CROSS JOIN generate_series(1, 5) AS s_idx
    WHERE t.is_active = TRUE
      AND t.city_id IN (SELECT id FROM public.cities WHERE is_popular = TRUE)
      AND ARRAY_LENGTH(am.ids, 1) > 0
  ),
  resolved_shows AS (
    SELECT
      ss.movie_id,
      ss.screen_id,
      (
        SELECT ml.language_id
        FROM public.movie_languages ml
        WHERE ml.movie_id = ss.movie_id
        ORDER BY ml.language_id ASC
        LIMIT 1
      ) AS language_id,
      (
        SELECT mf.format_id
        FROM public.movie_formats mf
        INNER JOIN public.screen_formats sf
          ON sf.format_id = mf.format_id AND sf.screen_id = ss.screen_id
        WHERE mf.movie_id = ss.movie_id
        ORDER BY mf.format_id ASC
        LIMIT 1
      ) AS format_id,
      (((NOW() AT TIME ZONE 'Asia/Kolkata')::date + ss.day_offset)
        + ss.slot_time
        + ((((ss.theater_id * 7 + ss.movie_id * 3) % 3) * 5) || ' minutes')::INTERVAL) AT TIME ZONE ss.timezone AS start_at,
      COALESCE(m.duration_minutes, 130) AS duration_minutes,
      CASE WHEN ss.slot_idx >= 4 THEN 260.00 ELSE 220.00 END AS base_price
    FROM screen_slots ss
    INNER JOIN public.movies m ON m.id = ss.movie_id
  )
  INSERT INTO public.shows (
    movie_id, screen_id, language_id, format_id, start_at, end_at, buffer_minutes, cleaning_end_at, base_price, status
  )
  SELECT
    r.movie_id,
    r.screen_id,
    r.language_id,
    r.format_id,
    r.start_at,
    r.start_at + (r.duration_minutes || ' minutes')::INTERVAL,
    20,
    r.start_at + ((r.duration_minutes + 20) || ' minutes')::INTERVAL,
    r.base_price,
    'SCHEDULED'
  FROM resolved_shows r
  WHERE r.language_id IS NOT NULL
    AND r.format_id IS NOT NULL
    AND r.start_at > NOW() + INTERVAL '15 minutes'
  ON CONFLICT DO NOTHING;

  -- Set-based show_seats generation for all newly created shows
  INSERT INTO public.show_seats (show_id, seat_id, screen_id, price, status)
  SELECT sh.id, s.id, sh.screen_id, ROUND(sh.base_price * sc.default_multiplier, 2), 'AVAILABLE'
  FROM public.shows sh
  INNER JOIN public.seats s ON s.screen_id = sh.screen_id AND s.is_active = TRUE
  INNER JOIN public.seat_categories sc ON sc.id = s.seat_category_id
  WHERE sh.id > v_prev_max_show_id
  ON CONFLICT DO NOTHING;
END $$;
