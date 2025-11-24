package com.example.sync

import groovy.transform.ToString

import java.time.Instant
import java.math.RoundingMode

@ToString(includeNames = true)
class SyncProgress {
    long taskId
    long processedRows
    Long totalRows
    BigDecimal percentage
    String currentBatch
    Instant updatedAt = Instant.now()

    static SyncProgress of(long taskId, long processedRows, Long totalRows, long batchNumber) {
        BigDecimal pct = totalRows ? (processedRows * 100G / totalRows).setScale(2, RoundingMode.HALF_UP) : null
        new SyncProgress(taskId: taskId,
                processedRows: processedRows,
                totalRows: totalRows,
                percentage: pct,
                currentBatch: "batch-${batchNumber}")
    }
}
