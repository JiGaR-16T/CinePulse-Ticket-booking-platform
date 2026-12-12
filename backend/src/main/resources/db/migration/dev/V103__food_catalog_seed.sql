-- Dev Seed for Food Categories, Items, and Combos (using bundled /fnb/* assets)
DO $$
DECLARE
  v_cat_popcorn  BIGINT;
  v_cat_nachos   BIGINT;
  v_cat_drinks   BIGINT;
  v_cat_combos   BIGINT;
  v_salted_id    BIGINT;
  v_fries_id     BIGINT;
  v_coke_id      BIGINT;
  v_combo_id     BIGINT;
BEGIN
  INSERT INTO food_categories (name, display_order, is_active) VALUES
    ('Popcorn', 1, TRUE),
    ('Nachos & Snacks', 2, TRUE),
    ('Cold Drinks', 3, TRUE),
    ('Combos', 4, TRUE)
  ON CONFLICT (name) DO NOTHING;

  SELECT id INTO v_cat_popcorn FROM food_categories WHERE name = 'Popcorn';
  SELECT id INTO v_cat_nachos  FROM food_categories WHERE name = 'Nachos & Snacks';
  SELECT id INTO v_cat_drinks  FROM food_categories WHERE name = 'Cold Drinks';
  SELECT id INTO v_cat_combos  FROM food_categories WHERE name = 'Combos';

  INSERT INTO food_items (category_id, name, description, portion_label, price, image_url, is_veg, is_available, is_active, max_qty_per_order) VALUES
    (v_cat_popcorn, 'Salted Popcorn', 'Freshly popped golden kernels with classic theatre butter & salt', 'Classic Tub (150g)', 210.00, '/fnb/salted-popcorn.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_popcorn, 'Caramelized Popcorn', 'Crunchy gourmet caramel-glazed popcorn made fresh before showtime', 'Regular Tub (150g)', 240.00, '/fnb/caramelized-popcorn.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_popcorn, 'Family Pack Popcorn', 'Extra-large sharing tub ideal for 3–4 moviegoers', 'Jumbo Tub (320g)', 390.00, '/fnb/family-pack-popcorn.jpg', TRUE, TRUE, TRUE, 5),
    (v_cat_nachos,  'Cheese Nachos', 'Crispy tortilla chips served with warm jalapeño cheddar & salsa', '180g + 2 Dips', 220.00, '/fnb/cheese-nachos.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_nachos,  'Cheese Fries', 'Golden crinkle fries topped with rich melted cheddar sauce', 'Regular Bowl', 200.00, '/fnb/cheese-fries.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_nachos,  'French Fries', 'Crisp salted potato fries served piping hot', 'Regular (180g)', 160.00, '/fnb/french-fries.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_nachos,  'Paneer Puff', 'Flaky bakery puff stuffed with spiced paneer & herbs', '1 Piece', 140.00, '/fnb/paneer-puff.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_nachos,  'Samosa', 'Crispy Punjabi samosas served with mint & tamarind chutney', '2 Pieces', 120.00, '/fnb/samosa.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_nachos,  'Veg Puff', 'Golden baked puff pastry with savoury spiced vegetables', '1 Piece', 110.00, '/fnb/veg-puff.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_drinks,  'Coca-Cola', 'Chilled fountain Coca-Cola served with ice', '500ml Cup', 130.00, '/fnb/coca-cola.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_drinks,  'Diet Coke', 'Zero-sugar chilled Diet Coke can', '330ml Can', 140.00, '/fnb/deit-coke.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_drinks,  'Thums Up', 'Strong sparkling cola served ice-cold', '500ml Cup', 130.00, '/fnb/thumpsup.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_drinks,  'Cold Coffee', 'Creamy iced espresso cold coffee topped with cocoa', '350ml Bottle', 180.00, '/fnb/cold-coffee.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_drinks,  'Hot Chocolate', 'Rich steamed Belgian dark cocoa', '300ml Cup', 190.00, '/fnb/hot-chocolate.jpg', TRUE, TRUE, TRUE, 10),
    (v_cat_drinks,  'Monster Energy Drink', 'Chilled Monster Energy original can', '350ml Can', 175.00, '/fnb/monster-drink.png', TRUE, TRUE, TRUE, 6),
    (v_cat_drinks,  'Other Cold Drinks', 'Sprite, Fanta, or Limca served chilled', '500ml Cup', 120.00, '/fnb/other-cold-drinks.jpg', TRUE, TRUE, TRUE, 10)
  ON CONFLICT (name) DO NOTHING;

  SELECT id INTO v_salted_id FROM food_items WHERE name = 'Salted Popcorn';
  SELECT id INTO v_fries_id  FROM food_items WHERE name = 'French Fries';
  SELECT id INTO v_coke_id   FROM food_items WHERE name = 'Coca-Cola';

  INSERT INTO food_combos (category_id, name, description, price, image_url, is_veg, is_available, is_active, max_qty_per_order)
  VALUES (v_cat_combos, 'Coke + Popcorn Combo', 'Classic Salted Popcorn (150g) paired with chilled Coca-Cola (500ml)', 320.00, '/fnb/coke-popcorn-combo.jpg', TRUE, TRUE, TRUE, 5)
  ON CONFLICT (name) DO NOTHING;

  SELECT id INTO v_combo_id FROM food_combos WHERE name = 'Coke + Popcorn Combo';
  IF v_combo_id IS NOT NULL AND v_salted_id IS NOT NULL AND v_coke_id IS NOT NULL THEN
    INSERT INTO food_combo_items (combo_id, food_item_id, quantity) VALUES
      (v_combo_id, v_salted_id, 1),
      (v_combo_id, v_coke_id, 1)
    ON CONFLICT DO NOTHING;
  END IF;

  INSERT INTO food_combos (category_id, name, description, price, image_url, is_veg, is_available, is_active, max_qty_per_order)
  VALUES (v_cat_combos, 'Fries + Coke Combo', 'Crispy French Fries (180g) paired with chilled Coca-Cola (500ml)', 260.00, '/fnb/fries-coke-combo.jpg', TRUE, TRUE, TRUE, 5)
  ON CONFLICT (name) DO NOTHING;

  SELECT id INTO v_combo_id FROM food_combos WHERE name = 'Fries + Coke Combo';
  IF v_combo_id IS NOT NULL AND v_fries_id IS NOT NULL AND v_coke_id IS NOT NULL THEN
    INSERT INTO food_combo_items (combo_id, food_item_id, quantity) VALUES
      (v_combo_id, v_fries_id, 1),
      (v_combo_id, v_coke_id, 1)
    ON CONFLICT DO NOTHING;
  END IF;

  -- Seed default ambient poster colors on existing movies so color-adaptive UI works immediately
  UPDATE movies
  SET poster_accent_hex = COALESCE(poster_accent_hex, '#E11D48'),
      poster_glow_hex   = COALESCE(poster_glow_hex, '#BE123C')
  WHERE poster_accent_hex IS NULL;
END $$;
