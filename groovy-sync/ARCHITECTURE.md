# Architecture Overview

This project implements a layered synchronization service that reads task metadata from a relational control database and orchestrates data flow across heterogeneous relational engines.

## High-level Flow

1. **Configuration Loading** – `ApplicationConfig` reads `application.properties` (or an override file) and builds a `DatabaseConnectionConfig` for the metadata repository. Global execution settings such as batch sizes, retry policy, and scheduler pool size are also captured here.
2. **Service Bootstrapping** – `SyncManager` wires together the runtime components: `DatabaseConnector`, `TaskRepository`, `SyncLogger`, `ProgressTracker`, `DataTransformer`, `SyncEngine`, and `TaskController`.
3. **Task Lifecycle**
   - Operators invoke commands (start, pause, resume, stop, list) through the CLI.
   - `TaskController` coordinates execution contexts, manages the scheduler, and updates task statuses within the metadata database.
   - `TaskExecutionContext` maintains per-task runtime state (pause flags, processed row counts, batch counters) and exposes cooperative cancellation hooks used by the engine.
4. **Synchronization Engine**
   - `SyncEngine` opens source/target JDBC connections via `DatabaseConnector` and streams data in configurable batches.
   - `DataTransformer` normalizes row-level values (temporal conversions, charset normalization, field validation) to keep target inserts consistent across vendors.
   - Strategy-specific methods (`performFullSync`, `performIncrementalSync`, `performScheduledSync`) dictate how data is read, transformed, and persisted.
   - Incremental mode uses the configured `sync_key_column` and `last_sync_time` to query delta rows, handles optional delete detection columns, and persists the new watermark back into `sync_tasks`.
5. **Observability**
   - `SyncLogger` writes durable entries into `sync_logs` after each attempt, capturing timing metrics, row counts, status, and errors.
   - `ProgressTracker` continually updates `sync_progress` to expose processed row counts, total estimates, and batch identifiers.
   - SLF4J/Logback provides live console + rolling file logs.

## Component Responsibilities

| Component | Responsibility |
| --- | --- |
| `DatabaseType` / `DatabaseConnectionConfig` | Capture vendor-specific metadata (driver class, default ports, JDBC URLs) and provide pool cache keys. |
| `DatabaseConnector` | Lazily creates and caches HikariCP pools, exposes retry-wrapped `withConnection` helpers, and exposes dialect utilities (quoting, pagination). |
| `TaskRepository` | CRUD operations on `sync_tasks`, including status updates and watermark persistence. |
| `TaskController` | Manages scheduler threads, execution contexts, pause/resume/stop signaling, and ensures statuses mirror runtime state. |
| `TaskExecutionContext` | Holds per-execution telemetry and synchronization primitives for cooperative pausing. |
| `DataTransformer` | Row-level transformation, validation, and cross-DB type normalization. |
| `SyncEngine` | Core orchestration: batching, truncate/insert logic, incremental UPSERT execution, delete propagation, and progress publication. |
| `SyncLogger` / `ProgressTracker` | Durable logging and progress metrics stored in metadata tables. |
| `SyncManager` | CLI entrypoint that boots the service, wires dependencies, and exposes human-friendly commands. |

## Concurrency Model

- A `ScheduledExecutorService` (size configurable) executes all tasks.
- Each task has an associated `TaskExecutionContext` with atomic flags to coordinate pause/resume/stop.
- Scheduled tasks receive a fixed-rate trigger; the underlying execution checks `context.running` to avoid overlapping runs and `context.waitIfPaused()` to support cooperative pause.

## Error Handling & Retries

- `RetryPolicy` wraps connection acquisition and can be applied to other transient operations.
- `SyncEngine` scopes try/catch around each run, tagging `SyncLogEntry` objects with success/failure status and bubbling exceptions back to the scheduler.
- For incremental operations, upsert logic uses an update-then-insert pattern to remain portable across vendors.

## Extending the Design

- **Additional Sources** – Add entries to `DatabaseType` plus JDBC driver dependencies, then update `DatabaseConnector` to emit dialect-specific SQL snippets.
- **Custom Metrics** – Hook into `ProgressTracker` or emit to external systems (Prometheus, OpenTelemetry) by adding observers in `SyncEngine`.
- **CDC Integrations** – Implement specialised incremental strategies (e.g., log-based) by extending `SyncEngine` or introducing strategy-specific subclasses.
- **Security** – Replace plaintext passwords with KMS-backed tokens by integrating a vault client inside `ApplicationConfig` before constructing `DatabaseConnectionConfig` objects.
