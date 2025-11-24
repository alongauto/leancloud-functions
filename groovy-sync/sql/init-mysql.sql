CREATE TABLE IF NOT EXISTS sync_tasks (
    task_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    source_db_type VARCHAR(32) NOT NULL,
    source_host VARCHAR(128) NOT NULL,
    source_port INT NOT NULL DEFAULT 3306,
    source_database VARCHAR(128) NOT NULL,
    source_username VARCHAR(64) NOT NULL,
    source_password VARCHAR(256) NOT NULL,
    target_db_type VARCHAR(32) NOT NULL,
    target_host VARCHAR(128) NOT NULL,
    target_port INT NOT NULL,
    target_database VARCHAR(128) NOT NULL,
    target_username VARCHAR(64) NOT NULL,
    target_password VARCHAR(256) NOT NULL,
    source_table VARCHAR(128) NOT NULL,
    target_table VARCHAR(128) NOT NULL,
    sync_strategy VARCHAR(32) NOT NULL,
    sync_interval INT NULL,
    last_sync_time DATETIME NULL,
    sync_key_column VARCHAR(128) NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PAUSED',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sync_logs (
    log_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT UNSIGNED NOT NULL,
    sync_start_time DATETIME NOT NULL,
    sync_end_time DATETIME NOT NULL,
    sync_duration BIGINT NOT NULL,
    source_row_count BIGINT NOT NULL,
    target_row_count BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    error_message TEXT NULL,
    retry_count INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_sync_logs_task FOREIGN KEY (task_id) REFERENCES sync_tasks(task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sync_progress (
    task_id BIGINT UNSIGNED PRIMARY KEY,
    processed_rows BIGINT NOT NULL DEFAULT 0,
    total_rows BIGINT NULL,
    percentage DECIMAL(5,2) NULL,
    current_batch VARCHAR(64) NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_sync_progress_task FOREIGN KEY (task_id) REFERENCES sync_tasks(task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_sync_tasks_status ON sync_tasks(status);
CREATE INDEX idx_sync_tasks_strategy ON sync_tasks(sync_strategy);
CREATE INDEX idx_sync_logs_task_time ON sync_logs(task_id, sync_start_time);
