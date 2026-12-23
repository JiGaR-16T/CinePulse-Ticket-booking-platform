-- Dev-only seed for Events & Live Entertainment, Support Tickets, and Demo Loyalty Points

INSERT INTO public.events (title, category, city_id, venue_name, artist_name, description, poster_url, event_date, base_price, available_seats, is_active)
SELECT
    v.title,
    v.category,
    c.id,
    v.venue_name,
    v.artist_name,
    v.description,
    NULL,
    NOW() + (v.days_ahead || ' days')::interval,
    v.base_price,
    v.available_seats,
    TRUE
FROM (
    VALUES
        ('Mumbai', 'Midnight Symphony Live Tour', 'CONCERT', 'CinePulse Arena Bandra (Demo)', 'Aarav & The Echoes', 'Atmospheric live orchestral & indie rock showcase under the stars. Demonstration inventory.', 4, 1499.00, 180),
        ('Mumbai', 'Laugh Out Loud: Late Night Stand-Up', 'COMEDY', 'Velvet Room Comedy Club, Lower Parel (Demo)', 'Rohan Mehta & Guests', '90 minutes of observational comedy and crowd work. Demonstration inventory.', 6, 599.00, 95),
        ('Mumbai', 'The Crimson Curtain — Stage Drama', 'THEATRE', 'Grand Stage Auditorium, Fort (Demo)', 'Natya Ensemble', 'Contemporary theatrical drama with live acoustic score. Demonstration inventory.', 9, 799.00, 120),
        ('Bengaluru', 'Neon Synthwave Live Night', 'CONCERT', 'Indiranagar Sound Dock (Demo)', 'Kiran Rao Collective', 'Electronic & synthwave concert experience with visual projections. Demonstration inventory.', 5, 1199.00, 150),
        ('Bengaluru', 'Tech City Comedy Jam', 'COMEDY', 'Koramangala Loft Stage (Demo)', 'Neha Kapoor', 'Fresh stand-up special recorded live. Demonstration inventory.', 8, 499.00, 80),
        ('Delhi', 'Championship Final — Fan Screening', 'SPORTS', 'Connaught Place Fan Dome (Demo)', 'Official Fan Zone', '4K giant-screen live sports screening with stadium acoustics. Demonstration inventory.', 3, 399.00, 220)
) AS v(city_name, title, category, venue_name, artist_name, description, days_ahead, base_price, available_seats)
JOIN public.cities c ON LOWER(c.name) = LOWER(v.city_name)
WHERE NOT EXISTS (
    SELECT 1 FROM public.events e WHERE e.title = v.title AND e.city_id = c.id
);

-- Demo Support Tickets for aarav@cinepulse.local
INSERT INTO public.support_tickets (ticket_ref, user_id, category, subject, message, status, admin_reply)
SELECT
    'SUP-DEMO-1001',
    u.id,
    'BOOKING',
    'Seat selection question for IMAX 2D',
    'Can I switch seats after completing a mock booking?',
    'RESOLVED',
    'Once confirmed, seats are locked for that booking. You can cancel before the 2-hour cutoff at eligible cinemas and book new seats.'
FROM public.users u
WHERE u.email = 'aarav@cinepulse.local'
ON CONFLICT (ticket_ref) DO NOTHING;

-- Demo Loyalty Points for aarav@cinepulse.local
INSERT INTO public.loyalty_accounts (user_id, points_balance, lifetime_earned)
SELECT u.id, 250, 250
FROM public.users u
WHERE u.email = 'aarav@cinepulse.local'
ON CONFLICT (user_id) DO NOTHING;

INSERT INTO public.loyalty_transactions (user_id, delta_points, reason)
SELECT u.id, 250, 'Welcome Bonus (CinePulse Rewards Demo)'
FROM public.users u
WHERE u.email = 'aarav@cinepulse.local'
  AND NOT EXISTS (
      SELECT 1 FROM public.loyalty_transactions lt
      WHERE lt.user_id = u.id AND lt.reason = 'Welcome Bonus (CinePulse Rewards Demo)'
  );
