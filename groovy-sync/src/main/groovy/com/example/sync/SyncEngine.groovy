package com.example.sync

import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.Timestamp
import java.time.LocalDateTime
import java.util.ArrayList

class SyncEngine {
    private static final Logger log = LoggerFactory.getLogger(SyncEngine)

    private final ApplicationConfig config
    private final DatabaseConnector connector
    private final DataTransformer transformer
    private final SyncLogger syncLogger
    private final ProgressTracker progressTracker
    private final TaskRepository taskRepository

    SyncEngine(ApplicationConfig config,
               DatabaseConnector connector,
               DataTransformer transformer,
               SyncLogger syncLogger,
               ProgressTracker progressTracker,
               TaskRepository taskRepository) {
        this.config = config
        this.connector = connector
        this.transformer = transformer
        this.syncLogger = syncLogger
        this.progressTracker = progressTracker
        this.taskRepository = taskRepository
    }

    void execute(SyncTask task, TaskExecutionContext context) {
        context.totalRows.set(estimateTotalRows(task))
        SyncLogEntry logEntry = SyncLogEntry.start(task.taskId)
        long processedSource = 0
        long writtenRows = 0
        try {
            Map<String, Long> result
            switch (task.syncStrategy) {
                case SyncStrategy.FULL:
                    result = performFullSync(task, context)
                    taskRepository.updateLastSyncTime(task.taskId, LocalDateTime.now())
                    break
                case SyncStrategy.INCREMENTAL:
                    result = performIncrementalSync(task, context)
                    break
                case SyncStrategy.SCHEDULED:
                    result = performScheduledSync(task, context)
                    break
                default:
                    throw new IllegalStateException('Unsupported strategy: ' + task.syncStrategy)
            }
            processedSource = result.source ?: 0L
            writtenRows = result.target ?: 0L
            logEntry.finishSuccess(processedSource, writtenRows)
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt()
            logEntry.status = SyncStatus.PARTIAL
            logEntry.errorMessage = 'Task interrupted'
            logEntry.syncEndTime = java.time.Instant.now()
            logEntry.syncDuration = java.time.Duration.between(logEntry.syncStartTime, logEntry.syncEndTime).toMillis()
            logEntry.sourceRowCount = processedSource
            logEntry.targetRowCount = writtenRows
            log.error('Task {} interrupted', task.taskId)
            throw e
        } catch (Exception e) {
            logEntry.finishWithError(e, processedSource, writtenRows)
            throw e
        } finally {
            syncLogger.logExecution(logEntry)
        }
    }

    private Map<String, Long> performFullSync(SyncTask task, TaskExecutionContext context) {
        log.info('Starting full sync for task {}', task.taskId)
        long sourceCount = 0
        long targetCount = 0
        long lastProgressPublish = 0
        connector.withConnection(task.sourceConfig) { Connection sourceConnection ->
            connector.withConnection(task.targetConfig) { Connection targetConnection ->
                targetConnection.autoCommit = false
                clearTargetTable(task, targetConnection)
                sourceConnection.prepareStatement("SELECT * FROM ${task.sourceTable}", ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)
                        .withCloseable { PreparedStatement statement ->
                    statement.fetchSize = config.fetchSize
                    ResultSet rs = statement.executeQuery()
                    try {
                        ResultSetMetaData metaData = rs.metaData
                        List<String> columns = transformer.extractColumns(metaData)
                        List<Map<String, Object>> batch = []
                        while (rs.next()) {
                            context.waitIfPaused()
                            ensureActive(context)
                            Map<String, Object> row = transformer.transformRow(rs, metaData, task.targetDbType)
                            batch << row
                            sourceCount++
                            context.processedRows.incrementAndGet()
                            if (batch.size() >= config.batchSize) {
                                targetCount += writeBatch(targetConnection, task, columns, batch)
                                targetConnection.commit()
                                batch.clear()
                                context.currentBatch.incrementAndGet()
                                if (context.processedRows.get() - lastProgressPublish >= config.progressUpdateIntervalRows) {
                                    publishProgress(task, context)
                                    lastProgressPublish = context.processedRows.get()
                                }
                            }
                        }
                        if (!batch.isEmpty()) {
                            targetCount += writeBatch(targetConnection, task, columns, batch)
                            targetConnection.commit()
                            context.currentBatch.incrementAndGet()
                        }
                        publishProgress(task, context)
                    } finally {
                        rs.close()
                    }
                }
            }
        }
        [source: sourceCount, target: targetCount]
    }

    private Map<String, Long> performIncrementalSync(SyncTask task, TaskExecutionContext context) {
        log.info('Starting incremental sync for task {}', task.taskId)
        if (!task.syncKeyColumn) {
            throw new IllegalStateException('Incremental sync requires sync_key_column')
        }
        long sourceCount = 0
        long targetCount = 0
        LocalDateTime latestSyncValue = task.lastSyncTime
        String baseSql = "SELECT * FROM ${task.sourceTable} WHERE ${task.syncKeyColumn} > ? ORDER BY ${task.syncKeyColumn}"
        connector.withConnection(task.sourceConfig) { Connection sourceConnection ->
            sourceConnection.prepareStatement(baseSql).withCloseable { PreparedStatement ps ->
                ps.setObject(1, task.lastSyncTime ? Timestamp.valueOf(task.lastSyncTime) : Timestamp.valueOf(LocalDateTime.of(1970, 1, 1, 0, 0)))
                ResultSet rs = ps.executeQuery()
                try {
                    ResultSetMetaData metaData = rs.metaData
                    List<String> columns = transformer.extractColumns(metaData)
                    columns = columns.findAll { !isOperationalColumn(it) }
                    connector.withConnection(task.targetConfig) { Connection targetConnection ->
                        targetConnection.autoCommit = false
                        long rowsSinceLastBatch = 0
                        while (rs.next()) {
                            context.waitIfPaused()
                            ensureActive(context)
                            Map<String, Object> row = transformer.transformRow(rs, metaData, task.targetDbType)
                            Object keyValue = valueForColumn(row, task.syncKeyColumn)
                            latestSyncValue = maxSyncValue(latestSyncValue, keyValue)
                            if (isDeleteOperation(row)) {
                                deleteRow(targetConnection, task, keyValue)
                            } else {
                                upsertRow(targetConnection, task, columns, row)
                                targetCount++
                            }
                            sourceCount++
                            rowsSinceLastBatch++
                            context.processedRows.incrementAndGet()
                            if (rowsSinceLastBatch >= config.batchSize) {
                                targetConnection.commit()
                                context.currentBatch.incrementAndGet()
                                publishProgress(task, context)
                                rowsSinceLastBatch = 0
                            }
                        }
                        targetConnection.commit()
                        if (rowsSinceLastBatch > 0) {
                            context.currentBatch.incrementAndGet()
                            publishProgress(task, context)
                        }
                    }
                } finally {
                    rs.close()
                }
            }
        }
        if (latestSyncValue) {
            taskRepository.updateLastSyncTime(task.taskId, latestSyncValue)
        }
        publishProgress(task, context)
        [source: sourceCount, target: targetCount]
    }

    private Map<String, Long> performScheduledSync(SyncTask task, TaskExecutionContext context) {
        if (task.syncKeyColumn && task.lastSyncTime) {
            performIncrementalSync(task, context)
        } else {
            performFullSync(task, context)
        }
    }

    private void publishProgress(SyncTask task, TaskExecutionContext context) {
        long processed = context.processedRows.get()
        long totalValue = context.totalRows.get()
        Long total = totalValue > 0 ? totalValue : null
        long batchNumber = context.currentBatch.get()
        SyncProgress progress = SyncProgress.of(task.taskId, processed, total, batchNumber)
        progressTracker.recordProgress(progress)
    }

    private void clearTargetTable(SyncTask task, Connection targetConnection) {
        String sql
        switch (task.targetDbType) {
            case DatabaseType.MYSQL:
            case DatabaseType.POSTGRESQL:
                sql = "TRUNCATE TABLE ${task.targetTable}"
                break
            case DatabaseType.ORACLE:
                sql = "TRUNCATE TABLE ${task.targetTable}"
                break
            default:
                sql = "DELETE FROM ${task.targetTable}"
        }
        targetConnection.createStatement().withCloseable { it.execute(sql) }
    }

    private long writeBatch(Connection connection, SyncTask task, List<String> columns, List<Map<String, Object>> batch) {
        if (!batch) {
            return 0
        }
        List<String> filteredColumns = columns.findAll { !isOperationalColumn(it) }
        String columnList = filteredColumns.collect { connector.quoteIdentifier(task.targetDbType, it) }.join(', ')
        String placeholders = filteredColumns.collect { '?' }.join(', ')
        String sql = "INSERT INTO ${task.targetTable} (${columnList}) VALUES (${placeholders})"
        PreparedStatement ps = connection.prepareStatement(sql)
        try {
            batch.each { Map<String, Object> row ->
                bindColumns(ps, filteredColumns, row)
                ps.addBatch()
            }
            int[] counts = ps.executeBatch()
            return counts.collect { it >= 0 ? it : 1 }.sum()
        } finally {
            ps.close()
        }
    }

    private void upsertRow(Connection connection, SyncTask task, List<String> columns, Map<String, Object> row) {
        String keyColumn = task.syncKeyColumn
        Object keyValue = valueForColumn(row, keyColumn)
        if (keyValue == null) {
            throw new IllegalStateException("Row missing sync key ${keyColumn}")
        }
        List<String> sanitizedColumns = columns.findAll { !isOperationalColumn(it) }
        List<String> filteredColumns = sanitizedColumns.findAll { !columnEquals(it, keyColumn) }
        if (filteredColumns.isEmpty()) {
            insertRow(connection, task, includeKeyColumn(sanitizedColumns, keyColumn), row)
            return
        }
        String setClause = filteredColumns.collect { "${connector.quoteIdentifier(task.targetDbType, it)} = ?" }.join(', ')
        String updateSql = "UPDATE ${task.targetTable} SET ${setClause} WHERE ${connector.quoteIdentifier(task.targetDbType, keyColumn)} = ?"
        PreparedStatement updateStatement = connection.prepareStatement(updateSql)
        try {
            bindColumns(updateStatement, filteredColumns, row)
            updateStatement.setObject(filteredColumns.size() + 1, keyValue)
            int updated = updateStatement.executeUpdate()
            if (updated == 0) {
                insertRow(connection, task, includeKeyColumn(sanitizedColumns, keyColumn), row)
            }
        } finally {
            updateStatement.close()
        }
    }

    private void deleteRow(Connection connection, SyncTask task, Object keyValue) {
        String sql = "DELETE FROM ${task.targetTable} WHERE ${connector.quoteIdentifier(task.targetDbType, task.syncKeyColumn)} = ?"
        PreparedStatement ps = connection.prepareStatement(sql)
        try {
            ps.setObject(1, keyValue)
            ps.executeUpdate()
        } finally {
            ps.close()
        }
    }

    private static boolean isOperationalColumn(String column) {
        column?.equalsIgnoreCase('__op') || column?.equalsIgnoreCase('operation_type') || column?.equalsIgnoreCase('op_type')
    }

    private static boolean isDeleteOperation(Map<String, Object> row) {
        String op = row.find { k, v -> isOperationalColumn(k) }?.value?.toString()?.toUpperCase()
        op in ['DELETE', 'D']
    }

    private static Object valueForColumn(Map<String, Object> row, String column) {
        if (!column) {
            return null
        }
        if (row.containsKey(column)) {
            return row[column]
        }
        row.find { columnEquals(it.key, column) }?.value
    }

    private static boolean columnEquals(String a, String b) {
        a && b && a.equalsIgnoreCase(b)
    }

    private static List<String> includeKeyColumn(List<String> columns, String keyColumn) {
        List<String> copy = new ArrayList<>(columns)
        if (!copy.any { columnEquals(it, keyColumn) }) {
            copy << keyColumn
        }
        copy
    }

    private static LocalDateTime maxSyncValue(LocalDateTime current, Object candidate) {
        LocalDateTime candidateTime = toLocalDateTime(candidate)
        if (!candidateTime) {
            return current
        }
        (!current || candidateTime.isAfter(current)) ? candidateTime : current
    }

    private static LocalDateTime toLocalDateTime(Object value) {
        if (value == null) {
            return null
        }
        if (value instanceof LocalDateTime) {
            return value as LocalDateTime
        }
        if (value instanceof Timestamp) {
            return (value as Timestamp).toLocalDateTime()
        }
        if (value instanceof java.sql.Date) {
            return (value as java.sql.Date).toLocalDate().atStartOfDay()
        }
        if (value instanceof CharSequence) {
            try {
                return LocalDateTime.parse(value.toString())
            } catch (Exception ignored) {
                return null
            }
        }
        null
    }

    private static void ensureActive(TaskExecutionContext context) throws InterruptedException {
        if (Thread.currentThread().isInterrupted() || context?.stopped?.get()) {
            throw new InterruptedException('Task was stopped')
        }
    }

    private void insertRow(Connection connection, SyncTask task, List<String> columns, Map<String, Object> row) {
        List<String> insertColumns = columns.findAll { !isOperationalColumn(it) }
        String insertColumnList = insertColumns.collect { connector.quoteIdentifier(task.targetDbType, it) }.join(', ')
        String placeholders = insertColumns.collect { '?' }.join(', ')
        String insertSql = "INSERT INTO ${task.targetTable} (${insertColumnList}) VALUES (${placeholders})"
        connection.prepareStatement(insertSql).withCloseable { PreparedStatement insertStatement ->
            bindColumns(insertStatement, insertColumns, row)
            insertStatement.executeUpdate()
        }
    }

    private void bindColumns(PreparedStatement ps, List<String> columns, Map<String, Object> row) {
        columns.eachWithIndex { String column, int index ->
            Object value = valueForColumn(row, column)
            if (value instanceof LocalDateTime) {
                ps.setTimestamp(index + 1, Timestamp.valueOf(value as LocalDateTime))
            } else {
                ps.setObject(index + 1, value)
            }
        }
    }

    private long estimateTotalRows(SyncTask task) {
        try {
            connector.withConnection(task.sourceConfig) { Connection connection ->
                connection.createStatement().withCloseable { stmt ->
                    ResultSet rs = stmt.executeQuery("SELECT COUNT(1) AS total FROM ${task.sourceTable}")
                    try {
                        if (rs.next()) {
                            return rs.getLong('total')
                        }
                        0L
                    } finally {
                        rs.close()
                    }
                }
            }
        } catch (Exception e) {
            log.debug('Unable to estimate total rows for task {}: {}', task.taskId, e.message)
            return 0L
        }
    }
}
