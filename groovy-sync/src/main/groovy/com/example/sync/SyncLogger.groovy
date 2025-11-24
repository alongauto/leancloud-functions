package com.example.sync

import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Timestamp

class SyncLogger {
    private static final Logger log = LoggerFactory.getLogger(SyncLogger)

    private final DatabaseConnector connector
    private final DatabaseConnectionConfig metadataConfig

    SyncLogger(DatabaseConnector connector, DatabaseConnectionConfig metadataConfig) {
        this.connector = connector
        this.metadataConfig = metadataConfig
    }

    void logExecution(SyncLogEntry entry) {
        connector.withConnection(metadataConfig) { Connection connection ->
            connection.prepareStatement('''
                INSERT INTO sync_logs (task_id, sync_start_time, sync_end_time, sync_duration, source_row_count, target_row_count, status, error_message, retry_count)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            '''.stripIndent()).withCloseable { ps ->
                ps.setLong(1, entry.taskId)
                ps.setTimestamp(2, Timestamp.from(entry.syncStartTime))
                ps.setTimestamp(3, Timestamp.from(entry.syncEndTime))
                ps.setLong(4, entry.syncDuration)
                ps.setLong(5, entry.sourceRowCount)
                ps.setLong(6, entry.targetRowCount)
                ps.setString(7, entry.status.name())
                ps.setString(8, entry.errorMessage)
                ps.setInt(9, entry.retryCount)
                ps.executeUpdate()
            }
        }
    }

    List<SyncLogEntry> fetchLogs(long taskId, int limit = 10) {
        connector.withConnection(metadataConfig) { Connection connection ->
            String query
            switch (metadataConfig.type) {
                case DatabaseType.ORACLE:
                    query = '''
                        SELECT * FROM (
                            SELECT task_id, sync_start_time, sync_end_time, sync_duration, source_row_count, target_row_count, status, error_message, retry_count
                            FROM sync_logs WHERE task_id = ? ORDER BY sync_start_time DESC
                        ) WHERE ROWNUM <= ?
                    '''.stripIndent()
                    break
                default:
                    query = '''
                        SELECT task_id, sync_start_time, sync_end_time, sync_duration, source_row_count, target_row_count, status, error_message, retry_count
                        FROM sync_logs WHERE task_id = ? ORDER BY sync_start_time DESC LIMIT ?
                    '''.stripIndent()
            }
            connection.prepareStatement(query).withCloseable { ps ->
                ps.setLong(1, taskId)
                ps.setInt(2, limit)
                ResultSet rs = ps.executeQuery()
                try {
                    List<SyncLogEntry> entries = []
                    while (rs.next()) {
                        entries << new SyncLogEntry(
                                taskId: rs.getLong('task_id'),
                                syncStartTime: rs.getTimestamp('sync_start_time').toInstant(),
                                syncEndTime: rs.getTimestamp('sync_end_time').toInstant(),
                                syncDuration: rs.getLong('sync_duration'),
                                sourceRowCount: rs.getLong('source_row_count'),
                                targetRowCount: rs.getLong('target_row_count'),
                                status: SyncStatus.valueOf(rs.getString('status')),
                                errorMessage: rs.getString('error_message'),
                                retryCount: rs.getInt('retry_count'))
                    }
                    entries
                } finally {
                    rs.close()
                }
            }
        }
    }
}
