-- Prompt #28 (D3, Step 2A): Add theater facilities (TEXT[] with allowed CHECK)
-- and enforce per-city theater uniqueness (city_id, LOWER(name), COALESCE(LOWER(area), '')).

ALTER TABLE theaters
  ADD COLUMN IF NOT EXISTS facilities TEXT[] NOT NULL DEFAULT ARRAY['M_TICKET', 'PARKING']::TEXT[];

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint WHERE conname = 'chk_theaters_facilities_allowed'
  ) THEN
    ALTER TABLE theaters
      ADD CONSTRAINT chk_theaters_facilities_allowed
      CHECK (facilities <@ ARRAY[
        'PARKING',
        'FOOD_COURT',
        'WHEELCHAIR_ACCESS',
        'DOLBY_ATMOS',
        'LASER_PROJECTION',
        'RECLINER_SEATS',
        'M_TICKET',
        'ONLINE_FOOD_ORDER'
      ]::TEXT[]);
  END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_theaters_city_name_area
  ON theaters (city_id, LOWER(name), COALESCE(LOWER(area), ''));
