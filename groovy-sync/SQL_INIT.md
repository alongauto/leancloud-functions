# Database Initialization Guide

The synchronization service relies on three control tables stored inside a metadata database. This document summarizes the schema, constraints, and how to apply the vendor-specific SQL scripts in `sql/`.

## Tables

### `sync_tasks`
| Column | Description |
| --- | --- |
| `task_id` | Primary key / identifier for the task (auto-increment or identity depending on DB). |
| `source_db_type` / `target_db_type` | One of `MYSQL`, `POSTGRESQL`, `ORACLE`. Used to pick the proper JDBC driver. |
| `source_host`, `source_port`, `source_database`, `source_username`, `source_password` | Connection info for the source database. Passwords can be encrypted externally and decrypted before insert. |
| `target_host`, `target_port`, `target_database`, `target_username`, `target_password` | Connection info for the target database. |
| `source_table`, `target_table` | Table (or materialized view) names to read from and write to. |
| `sync_strategy` | `FULL`, `INCREMENTAL`, or `SCHEDULED`. Scheduled tasks reuse either full or incremental logic depending on watermark availability. |
| `sync_interval` | Minutes between scheduled executions; only used when `sync_strategy = 'SCHEDULED'`. |
| `last_sync_time` | Latest watermark captured after incremental runs. Ignored for full syncs. |
| `sync_key_column` | Column used to detect changes for incremental runs (typically an `update_time` field). |
| `status` | Current lifecycle state (`ACTIVE`, `PAUSED`, `STOPPED`). Maintained by `TaskController`. |
| `created_at`, `updated_at` | Audit timestamps maintained by the database or application logic.

### `sync_logs`
| Column | Description |
| --- | --- |
| `log_id` | Primary key / surrogate identifier. |
| `task_id` | Foreign key to `sync_tasks`. |
| `sync_start_time`, `sync_end_time` | UTC timestamps for each run. |
| `sync_duration` | Milliseconds between start and end. |
| `source_row_count`, `target_row_count` | Number of rows read/written. |
| `status` | `SUCCESS`, `FAILED`, or `PARTIAL`. |
| `error_message` | Full stack trace or error summary if the run failed. |
| `retry_count` | Number of retry attempts for the run.

### `sync_progress`
| Column | Description |
| --- | --- |
| `task_id` | Primary key / foreign key to `sync_tasks`. |
| `processed_rows` | Running row count processed by the current execution. |
| `total_rows` | Estimated total rows for the run (0/NULL if unknown). |
| `percentage` | Completion percentage derived from processed vs. total. |
| `current_batch` | Friendly label referencing the last batch processed. |
| `updated_at` | Timestamp of the last progress update.

## Scripts

| File | Target DB | Notes |
| --- | --- | --- |
| `sql/init-mysql.sql` | MySQL 8+ | Uses `TRUNCATE TABLE` for resets, `AUTO_INCREMENT` PKs, UTF-8 character set. |
| `sql/init-postgresql.sql` | PostgreSQL 13+ | Uses `BIGSERIAL` identities and `IF NOT EXISTS` clauses. |
| `sql/init-oracle.sql` | Oracle 12c+ | Leverages identity columns and `NUMBER` types for portability. |

### Applying Scripts

1. Connect to your metadata database using an account with `CREATE TABLE` privileges.
2. Run the appropriate script in `sql/`. For Oracle, ensure the schema owner has quota on the target tablespace.
3. Seed initial task rows with the required connection details and strategy configuration.
4. Verify connectivity via the CLI: `./gradlew run --args='list-tasks'`.

### Security Considerations

- Store credentials encrypted in `sync_tasks` if possible and decrypt them inside the application before constructing JDBC URLs.
- Restrict metadata database access to the synchronization service and privileged operators.
- Consider masking the `sync_logs.error_message` column when exporting logs outside the operations perimeter.
