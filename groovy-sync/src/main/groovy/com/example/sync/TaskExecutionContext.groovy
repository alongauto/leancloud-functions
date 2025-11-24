package com.example.sync

import java.time.Instant
import java.util.concurrent.Future
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class TaskExecutionContext {
    final long taskId
    final AtomicBoolean paused = new AtomicBoolean(false)
    final AtomicBoolean stopped = new AtomicBoolean(false)
    final AtomicBoolean running = new AtomicBoolean(false)
    final AtomicLong processedRows = new AtomicLong(0)
    final AtomicLong totalRows = new AtomicLong(0)
    final AtomicLong currentBatch = new AtomicLong(0)
    final Object pauseMonitor = new Object()
    volatile Instant lastProgressUpdate = Instant.now()
    volatile Future<?> future

    TaskExecutionContext(long taskId) {
        this.taskId = taskId
    }

    void attachFuture(Future<?> future) {
        this.future = future
    }

    void markRunning() {
        running.set(true)
    }

    void markStopped() {
        running.set(false)
        stopped.set(true)
        resume()
    }

    void pause() {
        paused.set(true)
    }

    void resume() {
        paused.set(false)
        synchronized (pauseMonitor) {
            pauseMonitor.notifyAll()
        }
    }

    void waitIfPaused() throws InterruptedException {
        while (paused.get() && !stopped.get()) {
            synchronized (pauseMonitor) {
                pauseMonitor.wait(500)
            }
        }
        if (stopped.get()) {
            throw new InterruptedException('Task was stopped')
        }
    }

    void resetCounters() {
        processedRows.set(0)
        totalRows.set(0)
        currentBatch.set(0)
        stopped.set(false)
        paused.set(false)
    }
}
