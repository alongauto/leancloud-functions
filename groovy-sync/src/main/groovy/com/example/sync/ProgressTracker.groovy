package com.example.sync

import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.util.Optional

class ProgressTracker {
    private static final Logger log = LoggerFactory.getLogger(ProgressTracker)

    private final DatabaseConnector connector
    private final DatabaseConnectionConfig metadataConfig

    ProgressTracker(DatabaseConnector connector, DatabaseConnectionConfig metadataConfig) {
        this.connector = connector
        this.metadataConfig = metadataConfig
    }

    void recordProgress(SyncProgress progress) {
        connector.withConnection(metadataConfig) { Connection connection ->
            String updateSql = '''
                UPDATE sync_progress
                SET processed_rows = ?, total_rows = ?, percentage = ?, current_batch = ?, updated_at = ?
                WHERE task_id = ?
            '''.stripIndent()
            PreparedStatement updateStmt = connection.prepareStatement(updateSql)
            try {
                bindProgress(updateStmt, progress)
                updateStmt.setLong(6, progress.taskId)
                int updated = updateStmt.executeUpdate()
                if (updated == 0) {
                    String insertSql = '''
                        INSERT INTO sync_progress (task_id, processed_rows, total_rows, percentage, current_batch, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                    '''.stripIndent()
                    PreparedStatement insertStmt = connection.prepareStatement(insertSql)
                    try {
                        insertStmt.setLong(1, progress.taskId)
                        bindProgress(insertStmt, progress, 2)
                        insertStmt.executeUpdate()
                    } finally {
                        insertStmt.close()
                    }
                }
            } catch (Exception e) {
                log.warn('Unable to persist progress for task {}', progress.taskId, e)
            } finally {
                updateStmt.close()
            }
        }
    }

    Optional<SyncProgress> getProgress(long taskId) {
        connector.withConnection(metadataConfig) { Connection connection ->
            connection.prepareStatement('SELECT task_id, processed_rows, total_rows, percentage, current_batch, updated_at FROM sync_progress WHERE task_id = ?').withCloseable { ps ->
                ps.setLong(1, taskId)
                ResultSet rs = ps.executeQuery()
                try {
                    if (rs.next()) {
                        SyncProgress progress = new SyncProgress(
                                taskId: rs.getLong('task_id'),
                                processedRows: rs.getLong('processed_rows'),
                                totalRows: rs.getLong('total_rows'),
                                percentage: rs.getBigDecimal('percentage'),
                                currentBatch: rs.getString('current_batch'),
                                updatedAt: rs.getTimestamp('updated_at')?.toInstant())
                        return Optional.of(progress)
                    }
                    Optional.empty()
                } finally {
                    rs.close()
                }
            }
        }
    }

    private static void bindProgress(PreparedStatement ps, SyncProgress progress, int startIndex = 1) {
        ps.setLong(startIndex, progress.processedRows)
        if (progress.totalRows != null) {
            ps.setLong(startIndex + 1, progress.totalRows)
        } else {
            ps.setNull(startIndex + 1, java.sql.Types.BIGINT)
        }
        if (progress.percentage != null) {
            ps.setBigDecimal(startIndex + 2, progress.percentage)
        } else {
            ps.setNull(startIndex + 2, java.sql.Types.DECIMAL)
        }
        ps.setString(startIndex + 3, progress.currentBatch)
        ps.setTimestamp(startIndex + 4, java.sql.Timestamp.from(progress.updatedAt))
    }
}
