-- 12 more public meals: with four, every search on the demo site gave the same answers.
--
-- ILLUSTRATIVE DEMO VALUES ONLY - NOT REAL NUTRITION, PRICE OR ALLERGEN DATA.
-- NULL means UNKNOWN and [] means "known to contain none" (see V4). Two meals have unknown facts on purpose, to show
-- that unknown never passes a limit: the allergens of the kimchi fried rice and the price of the market fish.
-- No ids are given: in a database that is in use, personal meals already have the next ones.
INSERT INTO meal_item (source_type, owner_user_id, name,
                       meal_time, mood, scene, health_goal, cuisine, taste, convenience,
                       price, protein_g, calories, allergens) VALUES
('PUBLIC', NULL, 'Greek Yogurt with Honey and Walnuts',
 '["Breakfast", "Snack"]', '["Calm", "Tired"]', '["Home", "Work"]',
 '["High Protein", "Light", "Energy Boost"]', '["Mediterranean", "Healthy Food", "Vegetarian"]', '["Sweet", "Creamy"]', '["Quick", "Single Serving", "Eat on the Go"]',
 5.50, 20.0, 310, '["milk", "tree_nut"]'),

('PUBLIC', NULL, 'Lentil Soup with Flatbread',
 '["Lunch", "Dinner"]', '["Tired", "Feeling Down"]', '["Home", "Work"]',
 '["Warming", "Stomach-Friendly", "Balanced"]', '["Middle Eastern", "Soup & Congee", "Vegetarian"]', '["Savory"]', '["Quick", "Meal-Prep Friendly"]',
 7.50, 19.0, 430, '["wheat"]'),

('PUBLIC', NULL, 'Egg and Avocado Toast',
 '["Breakfast", "Brunch"]', '["Happy", "Calm"]', '["Weekend", "Home"]',
 '["Balanced", "Energy Boost"]', '["Western", "Healthy Food", "Vegetarian"]', '["Savory", "Creamy"]', '["Quick", "Single Serving"]',
 8.00, 16.0, 420, '["egg", "wheat"]'),

('PUBLIC', NULL, 'Chickpea Spinach Curry with Rice',
 '["Lunch", "Dinner"]', '["Stressed", "Want to Relax"]', '["Home", "Campus"]',
 '["Warming", "Balanced"]', '["Indian", "Vegetarian"]', '["Curry", "Mild Spicy"]', '["Meal-Prep Friendly", "Easy Takeout"]',
 9.00, 17.0, 560, '[]'),

('PUBLIC', NULL, 'Kimchi Fried Rice',
 '["Lunch", "Dinner", "Late-Night Snack"]', '["Tired", "Stressed"]', '["Working Overtime", "Alone Time"]',
 '["Energy Boost"]', '["Korean", "Home-Style"]', '["Spicy", "Umami"]', '["Quick", "Easy Takeout", "Single Serving"]',
 9.50, 14.0, 590, NULL),

('PUBLIC', NULL, 'Turkey and Quinoa Salad',
 '["Lunch", "Dinner"]', '["Calm", "Tired"]', '["Work", "Post-Workout"]',
 '["High Protein", "Fat Loss", "Muscle Gain", "Light"]', '["Healthy Food", "American"]', '["Savory"]', '["Quick", "Meal-Prep Friendly", "Single Serving"]',
 10.50, 42.0, 450, '[]'),

('PUBLIC', NULL, 'Chicken Noodle Soup, Vietnamese Style',
 '["Lunch", "Dinner"]', '["No Appetite", "Tired", "Calm"]', '["Work", "Alone Time"]',
 '["High Protein", "Warming", "Easy to Digest"]', '["Southeast Asian", "Noodles", "Soup & Congee"]', '["Umami", "Savory"]', '["Short Wait", "Comfortable Dine-In"]',
 11.50, 32.0, 480, '["fish"]'),

('PUBLIC', NULL, 'Beef Burrito Bowl',
 '["Lunch", "Dinner"]', '["Happy", "Want to Treat Myself"]', '["Work", "Post-Workout", "Campus"]',
 '["High Protein", "Muscle Gain", "Energy Boost"]', '["Mexican"]', '["Medium Spicy", "Savory"]', '["Easy Takeout", "Single Serving"]',
 12.00, 40.0, 720, '["milk"]'),

('PUBLIC', NULL, 'Mushroom Risotto',
 '["Dinner"]', '["Want to Relax", "Feeling Down"]', '["Home", "Weekend"]',
 '["Warming"]', '["Italian", "Vegetarian"]', '["Creamy", "Umami"]', '["Leisurely", "Comfortable Dine-In"]',
 12.50, 13.0, 610, '["milk"]'),

('PUBLIC', NULL, 'Shrimp Pad Thai',
 '["Lunch", "Dinner"]', '["Happy", "Want to Treat Myself"]', '["Weekend", "Travel"]',
 '["Energy Boost"]', '["Thai", "Noodles", "Seafood"]', '["Sweet and Sour", "Mild Spicy"]', '["Easy Takeout", "Short Wait"]',
 13.50, 27.0, 690, '["shellfish", "peanut", "egg", "fish", "soy"]'),

('PUBLIC', NULL, 'Teriyaki Salmon Rice Bowl',
 '["Lunch", "Dinner"]', '["Calm", "Want to Relax"]', '["Work", "Post-Workout"]',
 '["High Protein", "Balanced"]', '["Japanese", "Seafood"]', '["Sweet", "Savory Sauce"]', '["Easy Takeout", "Single Serving"]',
 14.50, 36.0, 640, '["fish", "soy", "wheat", "sesame"]'),

('PUBLIC', NULL, 'Market Fish of the Day',
 '["Dinner"]', '["Want to Treat Myself", "Want to Relax"]', '["Weekend", "Travel"]',
 '["High Protein", "Low Carb"]', '["Seafood", "French"]', '["Savory"]', '["Leisurely", "Comfortable Dine-In"]',
 NULL, 35.0, NULL, '["fish", "milk"]');
