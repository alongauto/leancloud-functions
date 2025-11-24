package com.example.sync

import java.util.Properties

class DatabaseConnectionConfig {
    final DatabaseType type
    final String host
    final int port
    final String database
    final String username
    final String password
    final String schema
    final Properties additionalProperties

    final String cacheKey

    DatabaseConnectionConfig(DatabaseType type,
                             String host,
                             int port,
                             String database,
                             String username,
                             String password,
                             String schema = null,
                             Properties additionalProperties = new Properties()) {
        this.type = type
        this.host = host
        this.port = port ?: type.defaultPort
        this.database = database
        this.username = username
        this.password = password
        this.schema = schema
        this.additionalProperties = additionalProperties ?: new Properties()
        this.cacheKey = "${type.name()}://${host}:${port}/${database}:${schema ?: ''}:${username}"
    }

    String jdbcUrl() {
        switch (type) {
            case DatabaseType.MYSQL:
                return "jdbc:mysql://${host}:${port}/${database}?useSSL=false&characterEncoding=UTF-8&serverTimezone=UTC"
            case DatabaseType.POSTGRESQL:
                return "jdbc:postgresql://${host}:${port}/${database}"
            case DatabaseType.ORACLE:
                return "jdbc:oracle:thin:@${host}:${port}:${database}"
            default:
                throw new IllegalStateException("Unsupported database type: ${type}")
        }
    }

    @Override
    String toString() {
        "${type}@${host}:${port}/${database}"
    }
}
