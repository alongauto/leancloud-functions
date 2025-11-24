package com.example.sync

import groovy.transform.ToString

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

@ToString(includeNames = true)
class ApplicationConfig {
    final String appName
    final DatabaseConnectionConfig metadataConnection
    final int batchSize
    final int fetchSize
    final int maxRetries
    final long retryBackoffMillis
    final long progressUpdateIntervalRows
    final int schedulerPoolSize
    final Duration schedulerShutdownTimeout
    final String encryptionSecret
    final long taskPollIntervalSeconds

    ApplicationConfig(String appName,
                      DatabaseConnectionConfig metadataConnection,
                      int batchSize,
                      int fetchSize,
                      int maxRetries,
                      long retryBackoffMillis,
                      long progressUpdateIntervalRows,
                      int schedulerPoolSize,
                      Duration schedulerShutdownTimeout,
                      String encryptionSecret,
                      long taskPollIntervalSeconds) {
        this.appName = appName
        this.metadataConnection = metadataConnection
        this.batchSize = batchSize
        this.fetchSize = fetchSize
        this.maxRetries = maxRetries
        this.retryBackoffMillis = retryBackoffMillis
        this.progressUpdateIntervalRows = progressUpdateIntervalRows
        this.schedulerPoolSize = schedulerPoolSize
        this.schedulerShutdownTimeout = schedulerShutdownTimeout
        this.encryptionSecret = encryptionSecret
        this.taskPollIntervalSeconds = taskPollIntervalSeconds
    }

    static ApplicationConfig load(String overridePath = null) {
        Properties props = new Properties()
        if (overridePath) {
            Path path = Path.of(overridePath)
            if (!Files.exists(path)) {
                throw new IllegalArgumentException("Configuration file not found: ${overridePath}")
            }
            path.withInputStream { props.load(it) }
        } else {
            InputStream is = ApplicationConfig.class.classLoader.getResourceAsStream('application.properties')
            if (!is) {
                throw new IllegalStateException('application.properties not found on classpath')
            }
            is.withCloseable { props.load(it) }
        }

        props.putAll(System.getenv().findAll { k, v -> k?.startsWith('SYNC_') }
                .collectEntries { key, value -> [(key.replace('SYNC_', '').toLowerCase().replaceAll('_', '.')): value] })

        String appName = props.getProperty('app.name', 'Groovy Multi DB Table Sync')
        DatabaseConnectionConfig metadataConfig = buildMetadataConnection(props)
        int batchSize = props.getProperty('sync.default.batchSize', '1000') as int
        int fetchSize = props.getProperty('sync.default.fetchSize', '500') as int
        int maxRetries = props.getProperty('sync.default.maxRetries', '3') as int
        long retryBackoff = props.getProperty('sync.default.retryBackoffMillis', '2000') as long
        long progressInterval = props.getProperty('progress.update.interval.rows', '500') as long
        int schedulerPoolSize = props.getProperty('scheduler.poolSize', '4') as int
        Duration shutdownTimeout = Duration.ofSeconds(props.getProperty('scheduler.shutdown.timeout.seconds', '60') as long)
        String encryptionSecret = props.getProperty('security.encryption.secret', 'ChangeMe')
        long taskPollIntervalSeconds = props.getProperty('task.poll.interval.seconds', '60') as long

        new ApplicationConfig(appName, metadataConfig, batchSize, fetchSize, maxRetries, retryBackoff,
                progressInterval, schedulerPoolSize, shutdownTimeout, encryptionSecret, taskPollIntervalSeconds)
    }

    private static DatabaseConnectionConfig buildMetadataConnection(Properties props) {
        DatabaseType type = DatabaseType.from(props.getProperty('metadata.db.type', 'MYSQL'))
        String host = props.getProperty('metadata.db.host', '127.0.0.1')
        int port = props.getProperty('metadata.db.port', type.defaultPort.toString()) as int
        String database = props.getProperty('metadata.db.database', 'sync_control')
        String username = props.getProperty('metadata.db.username', 'sync_admin')
        String password = props.getProperty('metadata.db.password', 'sync_admin_password')
        String schema = props.getProperty('metadata.db.schema')
        new DatabaseConnectionConfig(type, host, port, database, username, password, schema)
    }
}
