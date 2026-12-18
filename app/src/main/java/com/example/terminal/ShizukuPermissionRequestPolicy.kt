package com.example.terminal

/**
 * Decides whether the app may invoke Shizuku's permission request API.
 *
 * This is a UI/action guard only. It never grants permission and never replaces
 * the authorization result returned by Shizuku.
 */
internal enum class ShizukuPermissionRequestDecision {
  REQUEST_ALLOWED,
  EXPLAIN_RATIONALE_FIRST,
  ALREADY_AUTHORIZED,
  REQUEST_ALREADY_PENDING,
  SERVICE_UNAVAILABLE,
  UNSUPPORTED,
}

internal object ShizukuPermissionRequestPolicy {
  fun decide(
    serviceAvailable: Boolean,
    supported: Boolean,
    permissionGranted: Boolean,
    shouldShowRationale: Boolean,
    rationaleExplained: Boolean = false,
    requestPending: Boolean = false,
  ): ShizukuPermissionRequestDecision {
    if (!serviceAvailable) return ShizukuPermissionRequestDecision.SERVICE_UNAVAILABLE
    if (!supported) return ShizukuPermissionRequestDecision.UNSUPPORTED
    if (permissionGranted) return ShizukuPermissionRequestDecision.ALREADY_AUTHORIZED
    if (requestPending) return ShizukuPermissionRequestDecision.REQUEST_ALREADY_PENDING
    if (shouldShowRationale && !rationaleExplained) {
      return ShizukuPermissionRequestDecision.EXPLAIN_RATIONALE_FIRST
    }
    return ShizukuPermissionRequestDecision.REQUEST_ALLOWED
  }
}
