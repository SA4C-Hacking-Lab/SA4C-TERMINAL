package com.example.terminal

/** A root command is permitted only after a fresh probe confirms effective UID 0. */
internal object RootCommandAuthorizationPolicy {
  fun isAuthorized(result: RootAccessResult): Boolean =
    result.status == RootAccessStatus.ROOT_CONFIRMED
}
