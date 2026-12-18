package com.example.terminal

/** Result of a fresh, non-destructive Root authorization probe. */
enum class RootAccessStatus {
  SU_NOT_FOUND,
  AUTHORIZATION_DENIED,
  ROOT_CONFIRMED,
  NOT_ROOT,
  TIMED_OUT,
  ERROR,
}

data class RootAccessResult(
  val status: RootAccessStatus,
  val detail: String,
)

/**
 * Pure result classifier so privilege decisions can be unit-tested without invoking su,
 * changing device state, or displaying a real superuser authorization prompt.
 */
object RootAccessEvaluator {
  fun evaluate(
    suFound: Boolean,
    timedOut: Boolean,
    exitCode: Int?,
    output: String,
  ): RootAccessResult {
    if (!suFound) {
      return RootAccessResult(RootAccessStatus.SU_NOT_FOUND, "No su executable was detected.")
    }
    if (timedOut) {
      return RootAccessResult(RootAccessStatus.TIMED_OUT, "Root authorization probe timed out.")
    }
    if (exitCode == null) {
      return RootAccessResult(RootAccessStatus.ERROR, "The su process returned no exit status.")
    }

    val lines = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    if (exitCode == 0) {
      val uid = lines.lastOrNull()
      return if (uid == "0") {
        RootAccessResult(RootAccessStatus.ROOT_CONFIRMED, "Superuser authorization confirmed (effective UID 0).")
      } else if (uid?.toIntOrNull() != null) {
        RootAccessResult(RootAccessStatus.NOT_ROOT, "su did not provide effective UID 0.")
      } else {
        RootAccessResult(RootAccessStatus.ERROR, "The su probe returned an unexpected response.")
      }
    }

    val lower = output.lowercase()
    return if (
      lower.contains("denied") ||
      lower.contains("not allowed") ||
      lower.contains("permission") ||
      lower.contains("unauthorized")
    ) {
      RootAccessResult(RootAccessStatus.AUTHORIZATION_DENIED, "The superuser manager denied or did not grant access.")
    } else {
      RootAccessResult(RootAccessStatus.ERROR, "The su probe failed (exit code $exitCode).")
    }
  }
}


/** Execution contexts are explicit; ADB is unavailable until a real authorized bridge is added. */
enum class ExecutionMode {
  STANDARD,
  ADB,
  ROOT,
}

/** Central availability policy prevents PRoot or a visible su file from masquerading as Root. */
data class ExecutionModeAvailability(
  val rootAccess: RootAccessResult,
  val adbAuthorized: Boolean = false,
) {
  fun isAvailable(mode: ExecutionMode): Boolean =
    when (mode) {
      ExecutionMode.STANDARD -> true
      ExecutionMode.ADB -> adbAuthorized
      ExecutionMode.ROOT -> rootAccess.status == RootAccessStatus.ROOT_CONFIRMED
    }
}
