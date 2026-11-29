-- ===================================================================
-- FLEXFIT STAGE 3: DAILY TASK COMPLETION & AUTOMATIC POINTS SYSTEM
-- Additive migration only. Does not alter V1/V2 tables or existing data.
-- ===================================================================

CREATE TABLE IF NOT EXISTS daily_task_completions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    task_date DATE NOT NULL,
    task_type VARCHAR(30) NOT NULL,
    task_title VARCHAR(120) NOT NULL,
    points_awarded INT NOT NULL DEFAULT 0,
    reference_id BIGINT NULL,
    completed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_user_date_task UNIQUE (user_id, task_date, task_type),
    CONSTRAINT fk_daily_tasks_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_daily_tasks_user_date ON daily_task_completions(user_id, task_date);
CREATE INDEX idx_daily_tasks_user_id ON daily_task_completions(user_id);
