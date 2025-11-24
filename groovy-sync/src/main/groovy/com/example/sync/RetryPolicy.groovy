package com.example.sync

import org.slf4j.Logger
import org.slf4j.LoggerFactory

class RetryPolicy {
    private static final Logger log = LoggerFactory.getLogger(RetryPolicy)

    final int maxAttempts
    final long backoffMillis

    RetryPolicy(int maxAttempts, long backoffMillis) {
        this.maxAttempts = Math.max(1, maxAttempts)
        this.backoffMillis = Math.max(0, backoffMillis)
    }

    def <T> T execute(Closure<T> action) {
        int attempt = 0
        Throwable lastError = null
        while (attempt < maxAttempts) {
            try {
                attempt++
                return action.call()
            } catch (Throwable t) {
                lastError = t
                if (attempt >= maxAttempts) {
                    break
                }
                log.warn("Attempt {} failed - retrying in {} ms", attempt, backoffMillis, t)
                sleep(backoffMillis)
            }
        }
        if (lastError instanceof Exception) {
            throw lastError
        }
        throw new RuntimeException('Operation failed after retries', lastError)
    }
}
