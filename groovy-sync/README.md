# Groovy Multi Database Table Sync

Groovy Multi Database Table Sync is a reference implementation of an enterprise-grade table synchronization service capable of moving data across MySQL, PostgreSQL, and Oracle deployments. Synchronization jobs are defined in relational control tables and executed by a pluggable engine that supports full, incremental, and scheduled strategies with logging, retry, and pause/resume controls.

## Features

- **Multi-database connectivity** via HikariCP-managed pools and vendor-specific SQL dialect helpers
- **Config-driven sync tasks** stored in the `sync_tasks` table with per-task status tracking
- **Full, incremental, and scheduled** synchronization workflows with batching and streaming reads
- **Incremental CDC support** using configurable key columns and optional delete tracking flags
- **Pause / resume / stop** controls backed by an in-memory execution context
- **Structured logging and progress tracking** persisted to `sync_logs` and `sync_progress`
- **Command-line interface** for day-to-day operations (`start-sync`, `pause-sync`, `resume-sync`, `status`, etc.)

## Project Structure

```
groovy-sync/
├── build.gradle
├── settings.gradle
├── gradle.properties
├── src/main/groovy/com/example/sync
│   ├── ApplicationConfig.groovy
│   ├── DatabaseConnector.groovy
│   ├── DataTransformer.groovy
│   ├── ProgressTracker.groovy
│   ├── SyncEngine.groovy
│   ├── SyncLogger.groovy
│   ├── SyncManager.groovy
│   ├── TaskController.groovy
│   └── ...
├── src/main/resources
│   ├── application.properties
│   └── logback.xml
├── sql/
│   ├── init-mysql.sql
│   ├── init-postgresql.sql
│   └── init-oracle.sql
├── ARCHITECTURE.md
├── README.md
└── SQL_INIT.md
```

## Getting Started

### Prerequisites

- JDK 11+
- Gradle 8+ (optional; the project can be built with the Gradle wrapper if added)
- Access to MySQL, PostgreSQL, or Oracle instances for both source/target data and the metadata repository

### Build & Run

```bash
cd groovy-sync
./gradlew clean build
./gradlew run --args='list-tasks'
```

To point to a custom configuration file:

```bash
./gradlew run --args='--config=/path/to/application.properties list-tasks'
```

### Command-line Interface

| Command | Description |
| --- | --- |
| `start-sync <task_id>` | Executes a task once (FULL/INCREMENTAL) or schedules it if strategy is `SCHEDULED`. Blocks until completion for non-scheduled tasks. |
| `pause-sync <task_id>` | Signals a running task to pause after the current batch. |
| `resume-sync <task_id>` | Resumes a paused task. For manual tasks this restarts execution; for scheduled tasks it simply clears the pause flag. |
| `stop-sync <task_id>` | Stops the task, cancels scheduled triggers, and releases resources. |
| `list-tasks` | Displays all configured tasks from the metadata database. |
| `status <task_id>` | Prints in-memory status along with the latest persisted progress. |
| `view-logs <task_id>` | Dumps recent log entries stored in `sync_logs`. |

### Configuration

All core settings live in `src/main/resources/application.properties`. Key entries include:

- `metadata.db.*` – JDBC connection info for the control database storing task and log tables.
- `sync.default.batchSize`, `sync.default.fetchSize` – Batch tuning knobs.
- `scheduler.poolSize` – Number of scheduler threads for concurrent tasks.
- `security.encryption.secret` – Placeholder for plugging in a secrets/encryption module.

Override values via `--config` CLI flag or environment variables (prefix `SYNC_`, e.g., `SYNC_METADATA_DB_PASSWORD`).

## Database Schema

Use the SQL scripts in `sql/` to bootstrap the metadata schema on the database type of your choice. See [SQL_INIT.md](SQL_INIT.md) for details on each column and index.

## Logging

Logback is configured via `src/main/resources/logback.xml` to stream to both STDOUT and rolling files under `logs/`. Change the log level or destinations as required.

## Extensibility

- Add new database dialects by extending `DatabaseType` and updating `DatabaseConnector` helpers.
- Plug in custom change-data-capture pipelines by enhancing `DataTransformer` or adding new incremental strategies inside `SyncEngine`.
- Integrate with secret managers or KMS by replacing plaintext credential handling in `ApplicationConfig` and `DatabaseConnectionConfig`.

## Testing

The project is wired for Spock-based tests. Add new specs under `src/test/groovy` to cover your custom business logic.
