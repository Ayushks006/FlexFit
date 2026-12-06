-- ===================================================================
-- FLEXFIT 2.0 - STEP 6, PHASE 3A: INTELLIGENT BONUS TASKS
-- Additive migration only. Preserves V1-V4 tables and existing data.
-- Bonus tasks award ZERO points and are isolated from daily_task_completions.
-- ===================================================================

CREATE TABLE IF NOT EXISTS daily_bonus_tasks (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    task_date DATE NOT NULL,
    task_key VARCHAR(80) NOT NULL,
    title VARCHAR(150) NOT NULL,
    category VARCHAR(40) NOT NULL,
    rationale VARCHAR(255) NULL,
    completed BOOLEAN NOT NULL DEFAULT FALSE,
    completed_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_daily_bonus_user_date_key UNIQUE (user_id, task_date, task_key),
    CONSTRAINT fk_daily_bonus_tasks_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_daily_bonus_user_date ON daily_bonus_tasks(user_id, task_date);
