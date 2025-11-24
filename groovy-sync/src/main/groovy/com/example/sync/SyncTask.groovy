package com.example.sync

import groovy.transform.ToString

import java.sql.ResultSet
import java.time.LocalDateTime

@ToString(includeNames = true)
class SyncTask {
    final long taskId
    final DatabaseType sourceDbType
    final DatabaseType targetDbType
    final DatabaseConnectionConfig sourceConfig
    final DatabaseConnectionConfig targetConfig
    final String sourceTable
    final String targetTable
    final SyncStrategy syncStrategy
    final Integer syncIntervalMinutes
    LocalDateTime lastSyncTime
    final String syncKeyColumn
    TaskStatus status
    final LocalDateTime createdAt
    LocalDateTime updatedAt

    SyncTask(long taskId,
             DatabaseConnectionConfig sourceConfig,
             DatabaseConnectionConfig targetConfig,
             String sourceTable,
             String targetTable,
             SyncStrategy syncStrategy,
             Integer syncIntervalMinutes,
             LocalDateTime lastSyncTime,
             String syncKeyColumn,
             TaskStatus status,
             LocalDateTime createdAt,
             LocalDateTime updatedAt) {
        this.taskId = taskId
        this.sourceConfig = sourceConfig
        this.sourceDbType = sourceConfig.type
        this.targetConfig = targetConfig
        this.targetDbType = targetConfig.type
        this.sourceTable = sourceTable
        this.targetTable = targetTable
        this.syncStrategy = syncStrategy
        this.syncIntervalMinutes = syncIntervalMinutes
        this.lastSyncTime = lastSyncTime
        this.syncKeyColumn = syncKeyColumn
        this.status = status
        this.createdAt = createdAt
        this.updatedAt = updatedAt
    }

    boolean isScheduled() {
        syncStrategy == SyncStrategy.SCHEDULED
    }

    static SyncTask fromResultSet(ResultSet rs) {
        long taskId = rs.getLong('task_id')
        DatabaseConnectionConfig source = new DatabaseConnectionConfig(
                DatabaseType.from(rs.getString('source_db_type')),
                rs.getString('source_host'),
                rs.getInt('source_port'),
                rs.getString('source_database'),
                rs.getString('source_username'),
                rs.getString('source_password'),
                null)
        DatabaseConnectionConfig target = new DatabaseConnectionConfig(
                DatabaseType.from(rs.getString('target_db_type')),
                rs.getString('target_host'),
                rs.getInt('target_port'),
                rs.getString('target_database'),
                rs.getString('target_username'),
                rs.getString('target_password'),
                null)
        String sourceTable = rs.getString('source_table')
        String targetTable = rs.getString('target_table')
        SyncStrategy strategy = SyncStrategy.from(rs.getString('sync_strategy'))
        Integer interval = rs.getObject('sync_interval')?.toString()?.toInteger()
        LocalDateTime lastSync = rs.getTimestamp('last_sync_time')?.toLocalDateTime()
        String syncKey = rs.getString('sync_key_column')
        TaskStatus status = TaskStatus.from(rs.getString('status'))
        LocalDateTime createdAt = rs.getTimestamp('created_at')?.toLocalDateTime()
        LocalDateTime updatedAt = rs.getTimestamp('updated_at')?.toLocalDateTime()

        new SyncTask(taskId, source, target, sourceTable, targetTable, strategy, interval,
                lastSync, syncKey, status, createdAt, updatedAt)
    }
}
