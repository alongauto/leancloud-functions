package com.example.sync

import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.time.LocalDateTime

class DataTransformer {
    private static final Logger log = LoggerFactory.getLogger(DataTransformer)

    Map<String, Object> transformRow(ResultSet resultSet, ResultSetMetaData metaData, DatabaseType targetType) {
        Map<String, Object> row = new LinkedHashMap<>()
        for (int i = 1; i <= metaData.columnCount; i++) {
            String columnLabel = metaData.getColumnLabel(i) ?: metaData.getColumnName(i)
            Object value = adaptValue(resultSet.getObject(i))
            row[columnLabel] = convertValueForTarget(value, targetType)
        }
        validateRow(row)
        row
    }

    private static Object adaptValue(Object value) {
        if (value instanceof java.sql.Timestamp) {
            return ((java.sql.Timestamp) value).toLocalDateTime()
        }
        if (value instanceof java.sql.Date) {
            return ((java.sql.Date) value).toLocalDate()
        }
        if (value instanceof java.sql.Time) {
            return ((java.sql.Time) value).toLocalTime()
        }
        value
    }

    private static Object convertValueForTarget(Object value, DatabaseType targetType) {
        if (value == null) {
            return null
        }
        switch (targetType) {
            case DatabaseType.ORACLE:
                if (value instanceof LocalDateTime) {
                    return java.sql.Timestamp.valueOf(value as LocalDateTime)
                }
                break
            default:
                if (value instanceof LocalDateTime) {
                    return java.sql.Timestamp.valueOf(value as LocalDateTime)
                }
        }
        value
    }

    void validateRow(Map<String, Object> row) {
        row.each { String key, Object value ->
            if (value instanceof CharSequence && value.toString().length() > 65535) {
                log.warn('Column {} contains large text ({} chars). Consider enabling streaming columns.', key, value.toString().length())
            }
        }
    }

    List<String> extractColumns(ResultSetMetaData metaData) {
        (1..metaData.columnCount).collect { idx -> metaData.getColumnLabel(idx) ?: metaData.getColumnName(idx) }
    }
}
