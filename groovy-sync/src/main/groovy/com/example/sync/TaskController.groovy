package com.example.sync

import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.io.Closeable
import java.io.IOException
import java.time.LocalDateTime
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class TaskController implements Closeable {
    private static final Logger log = LoggerFactory.getLogger(TaskController)

    private final TaskRepository repository
    private final SyncEngine engine
    private final ScheduledExecutorService scheduler
    private final ConcurrentMap<Long, TaskExecutionContext> contexts = new ConcurrentHashMap<>()
    private final ConcurrentMap<Long, ScheduledFuture<?>> schedules = new ConcurrentHashMap<>()

    TaskController(ApplicationConfig config, TaskRepository repository, SyncEngine engine) {
        this.repository = repository
        this.engine = engine
        this.scheduler = Executors.newScheduledThreadPool(config.schedulerPoolSize)
    }

    Future<?> startTask(long taskId) {
        SyncTask task = repository.findById(taskId).orElseThrow { new IllegalArgumentException("Task ${taskId} not found") }
        return startTask(task)
    }

    Future<?> startTask(SyncTask task) {
        TaskExecutionContext context = contexts.computeIfAbsent(task.taskId) { new TaskExecutionContext(task.taskId) }
        Runnable job = {
            if (context.running.get()) {
                log.info('Task {} is already running, skipping this trigger', task.taskId)
                return
            }
            context.resetCounters()
            context.markRunning()
            SyncTask latestTask = task
            try {
                latestTask = repository.findById(task.taskId).orElse(task)
                repository.updateStatus(latestTask.taskId, TaskStatus.ACTIVE)
                engine.execute(latestTask, context)
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt()
                log.warn('Task {} interrupted', task.taskId)
            } catch (Exception e) {
                log.error('Task {} execution failed', task.taskId, e)
            } finally {
                context.running.set(false)
                if (latestTask.syncStrategy != SyncStrategy.SCHEDULED && !context.paused.get() && !context.stopped.get()) {
                    repository.updateStatus(latestTask.taskId, TaskStatus.STOPPED)
                }
            }
        }

        if (task.syncStrategy == SyncStrategy.SCHEDULED) {
            ScheduledFuture<?> existing = schedules.get(task.taskId)
            if (existing && !existing.isCancelled()) {
                log.info('Task {} already scheduled', task.taskId)
                return existing
            }
            long interval = (task.syncIntervalMinutes ?: 5)
            ScheduledFuture<?> scheduledFuture = scheduler.scheduleAtFixedRate(job, 0, interval, TimeUnit.MINUTES)
            schedules.put(task.taskId, scheduledFuture)
            return scheduledFuture
        } else {
            Future<?> future = scheduler.submit(job)
            context.attachFuture(future)
            return future
        }
    }

    void pauseTask(long taskId) {
        TaskExecutionContext context = contexts.get(taskId)
        if (!context) {
            log.warn('Task {} has no active context to pause', taskId)
            return
        }
        context.pause()
        repository.updateStatus(taskId, TaskStatus.PAUSED)
    }

    void resumeTask(long taskId) {
        TaskExecutionContext context = contexts.computeIfAbsent(taskId) { new TaskExecutionContext(taskId) }
        context.resume()
        SyncTask task = repository.findById(taskId).orElseThrow { new IllegalArgumentException("Task ${taskId} not found") }
        if (task.syncStrategy != SyncStrategy.SCHEDULED && !context.running.get()) {
            startTask(task)
        }
        repository.updateStatus(taskId, TaskStatus.ACTIVE)
    }

    void stopTask(long taskId) {
        TaskExecutionContext context = contexts.remove(taskId)
        context?.markStopped()
        Future<?> future = context?.future
        future?.cancel(true)
        ScheduledFuture<?> scheduledFuture = schedules.remove(taskId)
        scheduledFuture?.cancel(true)
        repository.updateStatus(taskId, TaskStatus.STOPPED)
    }

    List<SyncTask> listTasks() {
        repository.findAll()
    }

    Map<String, Object> status(long taskId) {
        TaskExecutionContext context = contexts.get(taskId)
        Optional<SyncTask> task = repository.findById(taskId)
        [
                taskId       : taskId,
                status       : task.map { it.status }.orElse(TaskStatus.STOPPED),
                processedRows: context?.processedRows?.get() ?: 0,
                totalRows    : context?.totalRows?.get(),
                lastUpdated  : task.map { it.updatedAt }.orElse(LocalDateTime.MIN)
        ]
    }

    @Override
    void close() throws IOException {
        scheduler.shutdown()
        try {
            if (!scheduler.awaitTermination(30, TimeUnit.SECONDS)) {
                scheduler.shutdownNow()
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt()
            scheduler.shutdownNow()
        }
    }
}
