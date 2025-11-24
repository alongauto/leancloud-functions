package com.example.sync

import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.LocalDateTime
import java.util.Optional

class TaskRepository {
    private static final Logger log = LoggerFactory.getLogger(TaskRepository)

    private final DatabaseConnector connector
    private final DatabaseConnectionConfig metadataConfig

    TaskRepository(DatabaseConnector connector, DatabaseConnectionConfig metadataConfig) {
        this.connector = connector
        this.metadataConfig = metadataConfig
    }

    List<SyncTask> findAll() {
        connector.withConnection(metadataConfig) { Connection connection ->
            connection.createStatement().withCloseable { stmt ->
                ResultSet rs = stmt.executeQuery(baseSelect())
                try {
                    List<SyncTask> tasks = []
                    while (rs.next()) {
                        tasks << SyncTask.fromResultSet(rs)
                    }
                    tasks
                } finally {
                    rs.close()
                }
            }
        }
    }

    Optional<SyncTask> findById(long taskId) {
        connector.withConnection(metadataConfig) { Connection connection ->
            connection.prepareStatement(baseSelect() + ' WHERE task_id = ?').withCloseable { ps ->
                ps.setLong(1, taskId)
                ResultSet rs = ps.executeQuery()
                try {
                    Optional<SyncTask> result = rs.next() ? Optional.of(SyncTask.fromResultSet(rs)) : Optional.empty()
                    result
                } finally {
                    rs.close()
                }
            }
        }
    }

    void updateStatus(long taskId, TaskStatus status) {
        connector.withConnection(metadataConfig) { Connection connection ->
            connection.prepareStatement('UPDATE sync_tasks SET status = ?, updated_at = ? WHERE task_id = ?').withCloseable { ps ->
                ps.setString(1, status.name())
                ps.setTimestamp(2, Timestamp.valueOf(LocalDateTime.now()))
                ps.setLong(3, taskId)
                ps.executeUpdate()
            }
        }
    }

    void updateLastSyncTime(long taskId, LocalDateTime lastSyncTime) {
        connector.withConnection(metadataConfig) { Connection connection ->
            connection.prepareStatement('UPDATE sync_tasks SET last_sync_time = ?, updated_at = ? WHERE task_id = ?').withCloseable { ps ->
                if (lastSyncTime) {
                    ps.setTimestamp(1, Timestamp.valueOf(lastSyncTime))
                } else {
                    ps.setNull(1, java.sql.Types.TIMESTAMP)
                }
                ps.setTimestamp(2, Timestamp.valueOf(LocalDateTime.now()))
                ps.setLong(3, taskId)
                ps.executeUpdate()
            }
        }
    }

    private static String baseSelect() {
        '''
        SELECT task_id, source_db_type, source_host, source_port, source_database, source_username, source_password,
               target_db_type, target_host, target_port, target_database, target_username, target_password,
               source_table, target_table, sync_strategy, sync_interval, last_sync_time, sync_key_column,
               status, created_at, updated_at
        FROM sync_tasks
        '''.stripIndent()
    }
}
