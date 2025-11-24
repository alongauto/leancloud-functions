package com.example.sync

import groovy.cli.picocli.CliBuilder
import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.util.concurrent.Future

class SyncManager {
    private static final Logger log = LoggerFactory.getLogger(SyncManager)

    static void main(String[] args) {
        new SyncManager().run(args)
    }

    void run(String[] args) {
        CliBuilder cli = new CliBuilder(usage: 'sync-manager [options] <command>')
        cli.with {
            h longOpt: 'help', 'Show usage'
            c longOpt: 'config', args: 1, argName: 'file', 'Path to custom application.properties'
        }
        def options = cli.parse(args)
        if (!options) {
            return
        }
        if (options.h) {
            cli.usage()
            return
        }
        List<String> commands = options.arguments()
        if (!commands) {
            cli.usage()
            return
        }
        String command = commands.remove(0)

        ApplicationConfig config = ApplicationConfig.load(options.c)
        RetryPolicy retryPolicy = new RetryPolicy(config.maxRetries, config.retryBackoffMillis)
        DatabaseConnector connector = new DatabaseConnector(retryPolicy)
        TaskRepository repository = new TaskRepository(connector, config.metadataConnection)
        DataTransformer transformer = new DataTransformer()
        SyncLogger syncLogger = new SyncLogger(connector, config.metadataConnection)
        ProgressTracker progressTracker = new ProgressTracker(connector, config.metadataConnection)
        SyncEngine syncEngine = new SyncEngine(config, connector, transformer, syncLogger, progressTracker, repository)
        TaskController controller = new TaskController(config, repository, syncEngine)

        Runtime.runtime.addShutdownHook(new Thread({
            try {
                controller.close()
                connector.close()
            } catch (Exception ignored) {
            }
        }))

        try {
            switch (command) {
                case 'start-sync':
                    requireTaskId(commands)
                    long taskId = commands[0] as long
                    SyncTask task = repository.findById(taskId).orElseThrow { new IllegalArgumentException("Task ${taskId} not found") }
                    Future<?> future = controller.startTask(task)
                    if (task.syncStrategy == SyncStrategy.SCHEDULED) {
                        println "Task ${taskId} scheduled every ${task.syncIntervalMinutes ?: 5} minutes. Press Ctrl+C to exit."
                        keepServiceAlive()
                    } else {
                        future?.get()
                        println "Task ${taskId} completed."
                        controller.stopTask(taskId)
                    }
                    break
                case 'pause-sync':
                    requireTaskId(commands)
                    controller.pauseTask(commands[0] as long)
                    println "Task ${commands[0]} paused"
                    break
                case 'resume-sync':
                    requireTaskId(commands)
                    controller.resumeTask(commands[0] as long)
                    println "Task ${commands[0]} resumed"
                    break
                case 'stop-sync':
                    requireTaskId(commands)
                    controller.stopTask(commands[0] as long)
                    println "Task ${commands[0]} stopped"
                    break
                case 'list-tasks':
                    controller.listTasks().each { SyncTask task ->
                        println "${task.taskId}\t${task.syncStrategy}\t${task.status}\t${task.sourceTable} -> ${task.targetTable}"
                    }
                    break
                case 'status':
                    requireTaskId(commands)
                    long taskId = commands[0] as long
                    Map<String, Object> state = controller.status(taskId)
                    progressTracker.getProgress(taskId).ifPresent { SyncProgress p ->
                        state.progress = p.percentage ?: 'N/A'
                        state.processedRows = p.processedRows
                    }
                    println state.collect { k, v -> "${k}=${v}" }.join(', ')
                    break
                case 'view-logs':
                    requireTaskId(commands)
                    long taskId = commands[0] as long
                    syncLogger.fetchLogs(taskId, 20).each { SyncLogEntry entry ->
                        println "[${entry.status}] task=${entry.taskId} start=${entry.syncStartTime} duration=${entry.syncDuration}ms rows=${entry.sourceRowCount}/${entry.targetRowCount} error=${entry.errorMessage ?: '-'}"
                    }
                    break
                default:
                    println "Unknown command: ${command}"
                    cli.usage()
            }
        } catch (Exception ex) {
            log.error('Command execution failed', ex)
            System.err.println("Command failed: ${ex.message}")
        } finally {
            try {
                controller.close()
            } catch (Exception ignored) {
            }
            try {
                connector.close()
            } catch (Exception ignored) {
            }
        }
    }

    private static void requireTaskId(List<String> args) {
        if (!args) {
            throw new IllegalArgumentException('task_id is required')
        }
    }

    private static void keepServiceAlive() {
        while (true) {
            try {
                Thread.sleep(60_000)
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }
}
