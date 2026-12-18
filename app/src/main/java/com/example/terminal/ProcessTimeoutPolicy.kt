package com.example.terminal

/** Monotonic timeout arithmetic shared by legacy process-wait fallbacks. */
internal object ProcessTimeoutPolicy {
  fun hasTimedOut(
    startElapsedRealtimeMs: Long,
    nowElapsedRealtimeMs: Long,
    timeoutMillis: Long,
  ): Boolean {
    if (timeoutMillis <= 0L) return true
    if (nowElapsedRealtimeMs < startElapsedRealtimeMs) return false
    // If the deadline cannot fit in Long, no representable clock sample can reach it.
    if (startElapsedRealtimeMs > Long.MAX_VALUE - timeoutMillis) return false
    return nowElapsedRealtimeMs >= startElapsedRealtimeMs + timeoutMillis
  }
}
