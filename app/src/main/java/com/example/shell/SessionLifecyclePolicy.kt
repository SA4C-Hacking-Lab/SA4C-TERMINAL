package com.example.shell

/** Pure policy for deciding whether an empty session list should be restarted. */
internal object SessionLifecyclePolicy {
  const val CRASH_RETRY_WINDOW_MS = 2_000L

  fun shouldRestartAfterLastSession(isClearing: Boolean, elapsedSinceLastCreateMs: Long): Boolean =
    !isClearing && elapsedSinceLastCreateMs.coerceAtLeast(0L) >= CRASH_RETRY_WINDOW_MS

  fun didExitImmediately(isClearing: Boolean, elapsedSinceLastCreateMs: Long): Boolean =
    !isClearing && elapsedSinceLastCreateMs.coerceAtLeast(0L) < CRASH_RETRY_WINDOW_MS
}
