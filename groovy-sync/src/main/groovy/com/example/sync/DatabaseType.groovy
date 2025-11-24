package com.example.sync

enum DatabaseType {
    MYSQL('com.mysql.cj.jdbc.Driver', 3306),
    POSTGRESQL('org.postgresql.Driver', 5432),
    ORACLE('oracle.jdbc.OracleDriver', 1521)

    final String driverClassName
    final int defaultPort

    DatabaseType(String driverClassName, int defaultPort) {
        this.driverClassName = driverClassName
        this.defaultPort = defaultPort
    }

    static DatabaseType from(String text) {
        values().find { it.name().equalsIgnoreCase(text) } ?: {
            throw new IllegalArgumentException("Unsupported database type: ${text}")
        }()
    }
}
