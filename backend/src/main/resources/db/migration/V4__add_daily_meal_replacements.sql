-- ===================================================================
-- FLEXFIT STEP 6 PHASE 1: PERSISTENT DAILY MEAL REPLACEMENTS
-- Additive migration only. Preserves all V1-V3 tables and data.
-- ===================================================================

CREATE TABLE IF NOT EXISTS daily_meal_replacements (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    replacement_date DATE NOT NULL,
    meal_slot VARCHAR(20) NOT NULL,
    meal_name VARCHAR(120) NOT NULL,
    category VARCHAR(30) NOT NULL,
    serving_size VARCHAR(80),
    calories INT NOT NULL,
    protein_g INT NOT NULL,
    carbs_g INT NOT NULL,
    fats_g INT NOT NULL,
    reason VARCHAR(255),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT uk_user_date_meal_slot UNIQUE (user_id, replacement_date, meal_slot),
    CONSTRAINT fk_meal_replacements_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_meal_replacements_user_date ON daily_meal_replacements(user_id, replacement_date);
