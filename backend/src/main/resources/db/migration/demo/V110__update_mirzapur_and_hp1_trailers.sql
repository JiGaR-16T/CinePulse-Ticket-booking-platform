-- =============================================================================
-- CinePulse Dev Seed Update (V110 — Replace Mirzapur & HP1 Trailers)
-- Uses the official Mirzapur The Movie trailer and the original 2001
-- Harry Potter and the Sorcerer's Stone theatrical trailer.
-- =============================================================================

UPDATE movies
SET trailer_url = 'https://www.youtube.com/watch?v=5vMWZhHPlaw'
WHERE LOWER(title) = 'mirzapur';

UPDATE movies
SET trailer_url = 'https://www.youtube.com/watch?v=VyHV0BRtdxo'
WHERE LOWER(title) = 'harry potter and the sorcerer''s stone';
