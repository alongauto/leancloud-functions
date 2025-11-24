CREATE TABLE IF NOT EXISTS sync_tasks (
    task_id BIGSERIAL PRIMARY KEY,
    source_db_type VARCHAR(32) NOT NULL,
    source_host VARCHAR(128) NOT NULL,
    source_port INT NOT NULL DEFAULT 5432,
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
    last_sync_time TIMESTAMP NULL,
    sync_key_column VARCHAR(128) NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PAUSED',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sync_logs (
    log_id BIGSERIAL PRIMARY KEY,
    task_id BIGINT NOT NULL REFERENCES sync_tasks(task_id),
    sync_start_time TIMESTAMP NOT NULL,
    sync_end_time TIMESTAMP NOT NULL,
    sync_duration BIGINT NOT NULL,
    source_row_count BIGINT NOT NULL,
    target_row_count BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    error_message TEXT NULL,
    retry_count INT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS sync_progress (
    task_id BIGINT PRIMARY KEY REFERENCES sync_tasks(task_id),
    processed_rows BIGINT NOT NULL DEFAULT 0,
    total_rows BIGINT NULL,
    percentage NUMERIC(5,2) NULL,
    current_batch VARCHAR(64) NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_sync_tasks_status ON sync_tasks(status);
CREATE INDEX IF NOT EXISTS idx_sync_tasks_strategy ON sync_tasks(sync_strategy);
CREATE INDEX IF NOT EXISTS idx_sync_logs_task_time ON sync_logs(task_id, sync_start_time DESC);
