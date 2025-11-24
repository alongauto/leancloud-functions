package com.example.sync

import groovy.transform.ToString

import java.time.Duration
import java.time.Instant

@ToString(includeNames = true)
class SyncLogEntry {
    long taskId
    Instant syncStartTime
    Instant syncEndTime
    long syncDuration
    long sourceRowCount
    long targetRowCount
    SyncStatus status
    String errorMessage
    int retryCount

    static SyncLogEntry start(long taskId) {
        new SyncLogEntry(taskId: taskId, syncStartTime: Instant.now(), status: SyncStatus.SUCCESS)
    }

    void finishSuccess(long sourceCount, long targetCount) {
        syncEndTime = Instant.now()
        syncDuration = Duration.between(syncStartTime, syncEndTime).toMillis()
        sourceRowCount = sourceCount
        targetRowCount = targetCount
        status = SyncStatus.SUCCESS
    }

    void finishWithError(Throwable t, long sourceCount, long targetCount) {
        syncEndTime = Instant.now()
        syncDuration = Duration.between(syncStartTime, syncEndTime).toMillis()
        status = SyncStatus.FAILED
        errorMessage = t.message
        sourceRowCount = sourceCount
        targetRowCount = targetCount
    }
}
