package com.example.sync

enum SyncStrategy {
    FULL,
    INCREMENTAL,
    SCHEDULED

    static SyncStrategy from(String text) {
        values().find { it.name().equalsIgnoreCase(text) } ?: {
            throw new IllegalArgumentException("Unsupported sync strategy: ${text}")
        }()
    }
}
