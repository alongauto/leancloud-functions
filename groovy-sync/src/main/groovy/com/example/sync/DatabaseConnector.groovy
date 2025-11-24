package com.example.sync

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.slf4j.Logger
import org.slf4j.LoggerFactory

import javax.sql.DataSource
import java.io.Closeable
import java.io.IOException
import java.sql.Connection
import java.sql.SQLException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

class DatabaseConnector implements Closeable {
    private static final Logger log = LoggerFactory.getLogger(DatabaseConnector)

    private final RetryPolicy retryPolicy
    private final ConcurrentMap<String, HikariDataSource> dataSources = new ConcurrentHashMap<>()

    DatabaseConnector(RetryPolicy retryPolicy) {
        this.retryPolicy = retryPolicy
    }

    DataSource getDataSource(DatabaseConnectionConfig config) {
        dataSources.computeIfAbsent(config.cacheKey) {
            log.info('Creating connection pool for {}', config)
            HikariConfig hikariConfig = new HikariConfig()
            hikariConfig.jdbcUrl = config.jdbcUrl()
            hikariConfig.username = config.username
            hikariConfig.password = config.password
            hikariConfig.driverClassName = config.type.driverClassName
            hikariConfig.maximumPoolSize = 10
            hikariConfig.minimumIdle = 1
            hikariConfig.connectionTimeout = 30000
            hikariConfig.idleTimeout = 600000
            hikariConfig.maxLifetime = 1800000
            config.additionalProperties?.each { k, v -> hikariConfig.addDataSourceProperty(k.toString(), v.toString()) }
            new HikariDataSource(hikariConfig)
        }
    }

    def <T> T withConnection(DatabaseConnectionConfig config, Closure<T> callback) {
        Connection connection = null
        try {
            connection = retryPolicy.execute { getDataSource(config).connection }
            return callback.call(connection)
        } finally {
            connection?.close()
        }
    }

    void testConnection(DatabaseConnectionConfig config) {
        withConnection(config) { Connection connection ->
            connection.createStatement().withCloseable { it.execute('SELECT 1') }
        }
    }

    String applyLimit(DatabaseType type, String baseQuery, long limit) {
        switch (type) {
            case DatabaseType.MYSQL:
            case DatabaseType.POSTGRESQL:
                return "${baseQuery} LIMIT ${limit}"
            case DatabaseType.ORACLE:
                return "SELECT * FROM (${baseQuery}) WHERE ROWNUM <= ${limit}"
            default:
                baseQuery
        }
    }

    String applyPagination(DatabaseType type, String baseQuery, long offset, long limit) {
        switch (type) {
            case DatabaseType.MYSQL:
            case DatabaseType.POSTGRESQL:
                return "${baseQuery} LIMIT ${limit} OFFSET ${offset}"
            case DatabaseType.ORACLE:
                return "SELECT * FROM (SELECT t.*, ROWNUM rn FROM (${baseQuery}) t WHERE ROWNUM <= ${offset + limit}) WHERE rn > ${offset}"
            default:
                baseQuery
        }
    }

    String quoteIdentifier(DatabaseType type, String identifier) {
        switch (type) {
            case DatabaseType.MYSQL:
                return "`${identifier}`"
            case DatabaseType.POSTGRESQL:
            case DatabaseType.ORACLE:
                return '"' + identifier + '"'
            default:
                identifier
        }
    }

    @Override
    void close() throws IOException {
        dataSources.values().each { HikariDataSource ds ->
            try {
                ds.close()
            } catch (SQLException ignored) {
                log.warn('Unable to close datasource {}', ds)
            }
        }
    }
}
