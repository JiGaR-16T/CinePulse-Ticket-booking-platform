-- =============================================================================
-- CinePulse Dev Seed Addition (V109 — Populate Missing Movie Trailers)
-- Ensures all 61 movies (including the 18 V107 movies and 7 earlier titles)
-- have a verified YouTube watch URL so trailers play in-app via TrailerModal
-- and on the 3D Cinema Seat Preview screen.
-- =============================================================================

UPDATE movies SET trailer_url = CASE LOWER(title)
  WHEN 'eetha' THEN 'https://www.youtube.com/watch?v=t3yMaCNusoU'
  WHEN 'maatrubhumi' THEN 'https://www.youtube.com/watch?v=fA8-gXDoAk8'
  WHEN 'adalbadal' THEN 'https://www.youtube.com/watch?v=b_04moggCCQ'
  WHEN 'avengers: secret wars' THEN 'https://www.youtube.com/watch?v=qn7kGhbdKS8'
  WHEN 'hope' THEN 'https://www.youtube.com/watch?v=jeI0zKmpXO0'
  WHEN 'mayday' THEN 'https://www.youtube.com/watch?v=om5Un9X720M'
  WHEN 'raaka' THEN 'https://www.youtube.com/watch?v=RKBgVPN0kSk'
  WHEN 'aashiqui 2' THEN 'https://www.youtube.com/watch?v=FyXXgpPqe6w'
  WHEN 'avengers: endgame' THEN 'https://www.youtube.com/watch?v=TcMBFSGVi1c'
  WHEN 'dhadak 2' THEN 'https://www.youtube.com/watch?v=GRq6nXiJdug'
  WHEN 'harry potter and the deathly hallows: part 2' THEN 'https://www.youtube.com/watch?v=mObK5XD8udk'
  WHEN 'harry potter and the sorcerer''s stone' THEN 'https://www.youtube.com/watch?v=5wUzpKCAD6k'
  WHEN 'kabir singh' THEN 'https://www.youtube.com/watch?v=RiANSSgCuJk'
  WHEN 'kgf chapter 1' THEN 'https://www.youtube.com/watch?v=-KfsY-qwBS0'
  WHEN 'krrish 3' THEN 'https://www.youtube.com/watch?v=_6Ix1VF_yWM'
  WHEN 'mirzapur' THEN 'https://www.youtube.com/watch?v=kH_nXDtCQlM'
  WHEN 'prahaar: the untold story of ujjwal nikam' THEN 'https://www.youtube.com/watch?v=qGbvEhKhaWA'
  WHEN 'ra.one' THEN 'https://www.youtube.com/watch?v=d9PlHc_qVKw'
  WHEN 'rockstar' THEN 'https://www.youtube.com/watch?v=bD5FShPZdpw'
  WHEN 'shershaah' THEN 'https://www.youtube.com/watch?v=Q0FTXnefVBA'
  WHEN 'shiddat' THEN 'https://www.youtube.com/watch?v=x60tMH7Pz9s'
  WHEN 'spider-man: no way home' THEN 'https://www.youtube.com/watch?v=JfVOs4VSpmA'
  WHEN 'street fighter' THEN 'https://www.youtube.com/watch?v=Xt4X4FvXk2A'
  WHEN 'tere ishq mein' THEN 'https://www.youtube.com/watch?v=9AJsFRNJGZ8'
  WHEN 'the dark knight' THEN 'https://www.youtube.com/watch?v=EXeTwQWrcwY'
  ELSE trailer_url
END
WHERE (trailer_url IS NULL OR BTRIM(trailer_url) = '')
  AND LOWER(title) IN (
    'eetha', 'maatrubhumi', 'adalbadal', 'avengers: secret wars', 'hope', 'mayday', 'raaka',
    'aashiqui 2', 'avengers: endgame', 'dhadak 2',
    'harry potter and the deathly hallows: part 2', 'harry potter and the sorcerer''s stone',
    'kabir singh', 'kgf chapter 1', 'krrish 3', 'mirzapur',
    'prahaar: the untold story of ujjwal nikam', 'ra.one', 'rockstar', 'shershaah',
    'shiddat', 'spider-man: no way home', 'street fighter', 'tere ishq mein', 'the dark knight'
  );
