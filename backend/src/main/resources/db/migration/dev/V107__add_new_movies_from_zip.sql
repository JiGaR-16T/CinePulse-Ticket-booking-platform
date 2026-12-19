-- =============================================================================
-- CinePulse Dev Seed Addition (V107 — 18 New Movies from movies.zip)
-- Adds 18 new NOW_SHOWING movies alongside existing catalog entries with
-- bundled /posters/*.jpg assets, 3-4 line storylines, metadata, and
-- conflict-free scheduled shows in popular cities so they appear on Home.
-- =============================================================================

DO $$
DECLARE
  v_ist_today   DATE := (NOW() AT TIME ZONE 'Asia/Kolkata')::date;
  v_g_ids       BIGINT[];
  v_fmt_2d      BIGINT;
  v_fmt_3d      BIGINT;
  v_fmt_imax    BIGINT;
  v_lang_hi     BIGINT;
  v_lang_en     BIGINT;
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
  v_desc        TEXT;
  v_new_ids     BIGINT[] := ARRAY[]::BIGINT[];
  v_slot_times  TIME[] := ARRAY[TIME '09:30', TIME '13:30', TIME '17:30', TIME '21:15'];
  v_certs       TEXT[] := ARRAY['UA', 'UA 13+', 'U', 'UA 16+', 'A'];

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

  v_posters TEXT[] := ARRAY[
    '/posters/aashiqui-2.jpg',
    '/posters/avengers-endgame.jpg',
    '/posters/dhadak-2.jpg',
    '/posters/harry-potter-deathly-hallows-2.jpg',
    '/posters/harry-potter-sorcerers-stone.jpg',
    '/posters/kabir-singh.jpg',
    '/posters/kgf-chapter-1.jpg',
    '/posters/krrish-3.jpg',
    '/posters/mirzapur.jpg',
    '/posters/prahaar-ujjwal-nikam.jpg',
    '/posters/ra-one.jpg',
    '/posters/rockstar.jpg',
    '/posters/shershaah.jpg',
    '/posters/shiddat.jpg',
    '/posters/spiderman-no-way-home.jpg',
    '/posters/street-fighter.jpg',
    '/posters/tere-ishq-mein.jpg',
    '/posters/the-dark-knight.jpg'
  ];

  v_descs TEXT[] := ARRAY[
    'A fading singing sensation whose career is spiraling downward discovers a raw, extraordinary talent in a small-town bar singer. As he helps her rise to stardom, their passionate love story is tested by his inner demons and self-destructive pride.',
    'Adrift in a shattered universe after Thanos erased half of all life, the surviving Avengers assemble one last time for a daring heist through time. Facing impossible odds and heartbreaking sacrifices, they fight to undo the snap and restore the world.',
    'Two college students from starkly different social backgrounds fall deeply in love despite deep-rooted prejudices around them. When family hostility and societal pressure threaten to tear them apart, they must fight fiercely for their dignity and future.',
    'As the final battle for the wizarding world erupts at Hogwarts, Harry, Ron, and Hermione race to destroy Lord Voldemort''s remaining Horcruxes. With allies falling and secrets from the past revealed, Harry must make the ultimate stand to end the Dark Lord forever.',
    'On his eleventh birthday, an orphaned boy living with his cruel relatives discovers he is a wizard and is invited to Hogwarts School of Witchcraft and Wizardry. Alongside new friends Ron and Hermione, he uncovers a magical secret guarded deep beneath the school.',
    'A brilliant yet short-tempered medical student''s life unravels into self-destruction after the woman he loves is forced into an arranged marriage. Consumed by heartbreak and rage, he battles addiction and loneliness while struggling to find redemption.',
    'Born into poverty with a fierce promise to his dying mother, a ruthless young man rises through the Mumbai underworld to become an unstoppable force. Sent to infiltrate the brutal Kolar Gold Fields, he sparks a rebellion against its tyrannical overlords.',
    'Now living happily with his wife and father, superhero Krrish faces his deadliest threat yet when an evil genius named Kaal unleashes a devastating virus and an army of mutants. To save humanity, Krrish must unlock strength beyond anything he has ever known.',
    'In the lawless heartland of Purvanchal, an iron-fisted mafia don rules a thriving empire of guns and fear until two ambitious brothers cross his path. What begins as a clash of egos escalates into a ruthless war for the throne of Mirzapur.',
    'Inspired by the life of India''s fearless special public prosecutor, a determined lawyer takes on the most dangerous terror and criminal conspiracies in court. Armed with sharp wit and unwavering resolve, he fights relentlessly to deliver justice.',
    'A video game designer creates a virtually unbeatable villain who breaks out of the digital world and hunts down his family in real life. To protect his wife and son, the game''s heroic avatar G.One is brought into the real world for an electrifying showdown.',
    'A naive Delhi college student chasing musical greatness learns that true artistry requires experiencing profound heartbreak. As he transforms into a global rock sensation, his forbidden love for a married woman pushes him toward emotional ruin.',
    'Based on the inspiring true story of Captain Vikram Batra, a spirited young man from Palampur joins the Indian Army and earns his stripes on the battlefield. During the 1999 Kargil War, his fearless leadership and supreme sacrifice turn him into an immortal hero.',
    'Headstrong and hopelessly in love, a young man crosses continents and borders without a passport just to reach the woman who captured his heart. Driven by blind devotion, his daring journey tests the limits of love, fate, and obsession.',
    'With his secret identity exposed to the world, Peter Parker turns to Doctor Strange for a spell to make everyone forget. When the spell fractures the multiverse, iconic villains and unexpected allies from alternate realities pour into New York.',
    'Elite martial artists and underground warriors from around the globe are drawn into a high-stakes tournament orchestrated by a ruthless crime syndicate. As rivalries ignite in the arena, they must unite their signature skills to stop global domination.',
    'Bound by an intense, tumultuous passion, two souls collide in a story of fierce devotion, heartbreak, and unspoken longing. As fate pulls them through emotional storms, their love refuses to fade even when everything stands against them.',
    'With Gotham City''s organized crime on the ropes, a chaotic mastermind known as the Joker emerges to plunge the city into anarchy. Pushed to his moral limits, Batman must confront his greatest psychological test yet to save the soul of Gotham.'
  ];
BEGIN
  SELECT array_agg(id ORDER BY id) INTO v_g_ids FROM genres;
  SELECT id INTO v_fmt_2d FROM formats WHERE UPPER(code) = '2D' LIMIT 1;
  SELECT id INTO v_fmt_3d FROM formats WHERE UPPER(code) = '3D' LIMIT 1;
  SELECT id INTO v_fmt_imax FROM formats WHERE UPPER(code) = 'IMAX' LIMIT 1;
  SELECT id INTO v_lang_hi FROM languages WHERE LOWER(name) = 'hindi' LIMIT 1;
  SELECT id INTO v_lang_en FROM languages WHERE LOWER(name) = 'english' LIMIT 1;
  SELECT id INTO v_rev_uid FROM users ORDER BY id ASC LIMIT 1;

  FOR v_idx IN 1..array_length(v_titles, 1) LOOP
    v_title := v_titles[v_idx];
    v_poster := v_posters[v_idx];
    v_desc := v_descs[v_idx];
    v_dur := 128 + ((v_idx * 9) % 45);
    v_cert := v_certs[((v_idx - 1) % array_length(v_certs, 1)) + 1];

    SELECT id INTO v_movie_id FROM movies WHERE LOWER(title) = LOWER(v_title) LIMIT 1;

    IF v_movie_id IS NULL THEN
      INSERT INTO movies (
        title, description, duration_minutes, certification, rating, votes_count,
        release_date, poster_url, backdrop_url, trailer_url, is_active
      )
      VALUES (
        v_title,
        v_desc,
        v_dur,
        v_cert,
        8.2 + ((v_idx % 7) * 0.1),
        120 + (v_idx * 35),
        v_ist_today - (v_idx % 14 + 1),
        v_poster,
        v_poster,
        NULL,
        TRUE
      )
      RETURNING id INTO v_movie_id;

      IF v_g_ids IS NOT NULL AND array_length(v_g_ids, 1) > 0 THEN
        INSERT INTO movie_genres (movie_id, genre_id)
        VALUES
          (v_movie_id, v_g_ids[((v_idx - 1) % array_length(v_g_ids, 1)) + 1]),
          (v_movie_id, v_g_ids[((v_idx + 1) % array_length(v_g_ids, 1)) + 1])
        ON CONFLICT DO NOTHING;
      END IF;

      IF v_lang_hi IS NOT NULL THEN
        INSERT INTO movie_languages (movie_id, language_id)
        VALUES (v_movie_id, v_lang_hi)
        ON CONFLICT DO NOTHING;
      END IF;
      IF v_lang_en IS NOT NULL THEN
        INSERT INTO movie_languages (movie_id, language_id)
        VALUES (v_movie_id, v_lang_en)
        ON CONFLICT DO NOTHING;
      END IF;

      IF v_fmt_2d IS NOT NULL THEN
        INSERT INTO movie_formats (movie_id, format_id) VALUES (v_movie_id, v_fmt_2d) ON CONFLICT DO NOTHING;
      END IF;
      IF v_fmt_3d IS NOT NULL THEN
        INSERT INTO movie_formats (movie_id, format_id) VALUES (v_movie_id, v_fmt_3d) ON CONFLICT DO NOTHING;
      END IF;
      IF v_fmt_imax IS NOT NULL THEN
        INSERT INTO movie_formats (movie_id, format_id) VALUES (v_movie_id, v_fmt_imax) ON CONFLICT DO NOTHING;
      END IF;

      INSERT INTO movie_cast (movie_id, person_name, role_type, character_name, display_order)
      VALUES
        (v_movie_id, 'Lead Star ' || v_idx, 'ACTOR', 'Lead Role', 1),
        (v_movie_id, 'Director ' || v_idx, 'DIRECTOR', NULL, 2)
      ON CONFLICT DO NOTHING;

      IF v_rev_uid IS NOT NULL THEN
        INSERT INTO reviews (user_id, movie_id, rating, comment, created_at, updated_at)
        VALUES (
          v_rev_uid, v_movie_id, 8 + (v_idx % 3),
          'Captivating cinema experience with memorable performances.',
          NOW() - INTERVAL '1 day', NOW() - INTERVAL '1 day'
        )
        ON CONFLICT (user_id, movie_id) DO NOTHING;
      END IF;
    END IF;

    v_new_ids := array_append(v_new_ids, v_movie_id);
  END LOOP;

  -- Schedule conflict-free shows across popular cities so all 18 new movies appear as NOW_SHOWING on Home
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
      AND t.is_active = TRUE
      AND EXISTS (SELECT 1 FROM screen_formats sf WHERE sf.screen_id = sc.id AND sf.format_id = v_fmt_2d)
    ORDER BY sc.id DESC
    LIMIT 1;

    IF v_screen_rec.screen_id IS NOT NULL THEN
      FOR v_idx IN 1..array_length(v_new_ids, 1) LOOP
        v_movie_id := v_new_ids[v_idx];
        SELECT duration_minutes INTO v_dur FROM movies WHERE id = v_movie_id;
        -- Spread across Day +2..Day +6 (4 slots/day -> 20 slots capacity for 18 movies)
        v_start_at := (((v_ist_today + 2 + ((v_idx - 1) / 4))::timestamp + v_slot_times[((v_idx - 1) % 4) + 1]) AT TIME ZONE 'Asia/Kolkata');
        v_end_at := v_start_at + (v_dur || ' minutes')::interval;
        v_clean_end := v_end_at + INTERVAL '20 minutes';

        IF NOT EXISTS (
          SELECT 1 FROM shows sh
          WHERE sh.screen_id = v_screen_rec.screen_id
            AND tstzrange(sh.start_at, sh.cleaning_end_at, '[)') && tstzrange(v_start_at, v_clean_end, '[)')
        ) THEN
          INSERT INTO shows (
            movie_id, screen_id, language_id, format_id, start_at, end_at,
            buffer_minutes, cleaning_end_at, base_price, status
          )
          VALUES (
            v_movie_id, v_screen_rec.screen_id, COALESCE(v_lang_hi, v_lang_en), v_fmt_2d, v_start_at, v_end_at,
            20, v_clean_end, 240.00, 'SCHEDULED'
          )
          RETURNING id INTO v_show_id;

          INSERT INTO show_seats (show_id, seat_id, screen_id, price, status)
          SELECT v_show_id, s.id, v_screen_rec.screen_id,
                 ROUND(240.00 * sc.default_multiplier, 2), 'AVAILABLE'
          FROM seats s
          INNER JOIN seat_categories sc ON sc.id = s.seat_category_id
          WHERE s.screen_id = v_screen_rec.screen_id AND s.is_active = TRUE
          ORDER BY s.id ASC;
        END IF;
      END LOOP;
    END IF;
  END LOOP;
END $$;
