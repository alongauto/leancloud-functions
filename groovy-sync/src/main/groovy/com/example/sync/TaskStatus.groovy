package com.example.sync

enum TaskStatus {
    ACTIVE,
    PAUSED,
    STOPPED

    static TaskStatus from(String text) {
        values().find { it.name().equalsIgnoreCase(text) } ?: ACTIVE
    }
}
