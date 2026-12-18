package com.example.terminal

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/**
 * Main-process adapter for the documented Shizuku Binder and permission lifecycle.
 *
 * Call start/stop and requestPermission from the main thread. Permission is never
 * requested automatically: requestPermission() must be called from an explicit
 * user action. This adapter exposes status only; it does not execute remote commands.
 */
internal class ShizukuRuntimeAdapter(
  private val onSnapshotChanged: (ShizukuRuntimeSnapshot) -> Unit,
) {
  private var started = false
  private var wasConnected = false
  private var permissionRequestPending = false
  private var latestSnapshot = ShizukuRuntimeSnapshot()

  private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
    refresh()
  }

  private val binderDeadListener = Shizuku.OnBinderDeadListener {
    permissionRequestPending = false
    refresh()
  }

  private val permissionResultListener =
    Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
      if (requestCode == PERMISSION_REQUEST_CODE) {
        permissionRequestPending = false
        refresh()
      }
    }

  fun start() {
    if (started) return
    started = true
    permissionRequestPending = false
    try {
      Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
      Shizuku.addBinderDeadListener(binderDeadListener)
      Shizuku.addRequestPermissionResultListener(permissionResultListener)
      refresh()
    } catch (_: RuntimeException) {
      // Roll back any listeners registered before a later registration failed.
      stop()
      publishError()
    }
  }

  fun stop() {
    if (!started) return
    started = false
    permissionRequestPending = false

    // Attempt every removal independently for recoverable API failures.
    runShizukuListenerCleanups(
      listOf(
        { Shizuku.removeBinderReceivedListener(binderReceivedListener) },
        { Shizuku.removeBinderDeadListener(binderDeadListener) },
        { Shizuku.removeRequestPermissionResultListener(permissionResultListener) },
      ),
    )

    // Publish the cleared pending state so observers cannot retain a stale
    // "waiting for authorization" UI after the adapter stops.
    publish(snapshotAfterShizukuRuntimeStop(latestSnapshot))
  }

  /**
   * Requests Shizuku permission only when called explicitly by the UI.
   * Returns false when unavailable, unsupported, already granted, or when
   * the UI should first show the permission rationale.
   */
  fun requestPermission(rationaleExplained: Boolean = false): Boolean {
    if (!started) return false

    return try {
      val binderAlive = Shizuku.pingBinder()
      val supported = binderAlive && !Shizuku.isPreV11()
      val permissionGranted = supported &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
      val shouldShowRationale = supported &&
        !permissionGranted && Shizuku.shouldShowRequestPermissionRationale()
      when (
        ShizukuPermissionRequestPolicy.decide(
          serviceAvailable = binderAlive,
          supported = supported,
          permissionGranted = permissionGranted,
          shouldShowRationale = shouldShowRationale,
          rationaleExplained = rationaleExplained,
          requestPending = permissionRequestPending,
        )
      ) {
        ShizukuPermissionRequestDecision.REQUEST_ALLOWED -> {
          permissionRequestPending = true
          publish(latestSnapshot)
          Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
          true
        }
        ShizukuPermissionRequestDecision.EXPLAIN_RATIONALE_FIRST,
        ShizukuPermissionRequestDecision.ALREADY_AUTHORIZED,
        ShizukuPermissionRequestDecision.REQUEST_ALREADY_PENDING,
        ShizukuPermissionRequestDecision.SERVICE_UNAVAILABLE,
        ShizukuPermissionRequestDecision.UNSUPPORTED -> {
          refresh()
          false
        }
      }
    } catch (_: RuntimeException) {
      permissionRequestPending = false
      publishError()
      false
    }
  }

  fun currentSnapshot(): ShizukuRuntimeSnapshot = latestSnapshot

  private fun refresh() {
    if (!started) return

    try {
      val binderAlive = Shizuku.pingBinder()
      if (!binderAlive) {
        permissionRequestPending = false
        publish(
          snapshotAfterShizukuServiceUnavailable(
            ShizukuRuntimeSnapshot(
              state = ShizukuConnectionStatePolicy.resolve(
                serviceAvailable = false,
                wasConnected = wasConnected,
              ),
            ),
          ),
        )
        return
      }

      val supported = !Shizuku.isPreV11()
      if (!supported) {
        permissionRequestPending = retainShizukuPermissionRequestPending(
          requestPending = permissionRequestPending,
          supported = false,
          permissionGranted = false,
        )
        publish(
          ShizukuRuntimeSnapshot(
            state = ShizukuConnectionStatePolicy.resolve(
              serviceAvailable = true,
              supported = false,
              binderAlive = true,
              wasConnected = wasConnected,
            ),
            binderAlive = true,
          ),
        )
        return
      }

      val permissionGranted =
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
      permissionRequestPending = retainShizukuPermissionRequestPending(
        requestPending = permissionRequestPending,
        supported = true,
        permissionGranted = permissionGranted,
      )
      val shouldShowRationale =
        !permissionGranted && Shizuku.shouldShowRequestPermissionRationale()
      val identity = if (permissionGranted) {
        ShizukuServiceIdentityPolicy.classify(Shizuku.getUid())
      } else {
        ShizukuServiceIdentity.UNKNOWN
      }
      val state = ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = true,
        supported = true,
        permissionGranted = permissionGranted,
        binderAlive = true,
        wasConnected = wasConnected,
      )
      if (state == ShizukuConnectionState.CONNECTED) {
        wasConnected = true
      }

      publish(
        ShizukuRuntimeSnapshot(
          state = state,
          serviceAvailable = true,
          permissionGranted = permissionGranted,
          binderAlive = true,
          shouldShowPermissionRationale = shouldShowRationale,
          identity = identity,
        ),
      )
    } catch (_: RuntimeException) {
      publishError()
    }
  }

  private fun publishError() {
    // A runtime exception makes any outstanding permission request state
    // unreliable; do not leave the UI waiting on a result we can no longer track.
    permissionRequestPending = false
    publish(
      snapshotAfterShizukuRuntimeError(
        ShizukuRuntimeSnapshot(
          state = ShizukuConnectionStatePolicy.resolve(
            serviceAvailable = latestSnapshot.serviceAvailable,
            hasError = true,
            wasConnected = wasConnected,
          ),
        ),
      ),
    )
  }

  private fun publish(snapshot: ShizukuRuntimeSnapshot) {
    latestSnapshot = snapshot.copy(permissionRequestPending = permissionRequestPending)
    notifyShizukuSnapshotObserver(latestSnapshot, onSnapshotChanged)
  }

  private companion object {
    const val PERMISSION_REQUEST_CODE = 0x5341
  }
}

/**
 * Delivers a status snapshot while containing recoverable observer failures.
 * Fatal JVM errors are deliberately allowed to propagate.
 */
internal fun notifyShizukuSnapshotObserver(
  snapshot: ShizukuRuntimeSnapshot,
  observer: (ShizukuRuntimeSnapshot) -> Unit,
): Boolean = try {
  observer(snapshot)
  true
} catch (_: RuntimeException) {
  false
}



/** Keeps a pending Shizuku request only while authorization is still unresolved. */
internal fun retainShizukuPermissionRequestPending(
  requestPending: Boolean,
  supported: Boolean,
  permissionGranted: Boolean,
): Boolean = requestPending && supported && !permissionGranted

/** Clears transient permission-request state when Shizuku Binder is unavailable. */
internal fun snapshotAfterShizukuServiceUnavailable(
  snapshot: ShizukuRuntimeSnapshot,
): ShizukuRuntimeSnapshot = snapshot.copy(permissionRequestPending = false)

/** Clears transient permission-request state after an adapter runtime error. */
internal fun snapshotAfterShizukuRuntimeError(
  snapshot: ShizukuRuntimeSnapshot,
): ShizukuRuntimeSnapshot = snapshot.copy(permissionRequestPending = false)

/** Clears transient permission-request state when the runtime adapter stops. */
internal fun snapshotAfterShizukuRuntimeStop(
  snapshot: ShizukuRuntimeSnapshot,
): ShizukuRuntimeSnapshot = snapshot.copy(permissionRequestPending = false)

internal data class ShizukuRuntimeSnapshot(
  val state: ShizukuConnectionState = ShizukuConnectionState.NOT_INSTALLED_OR_UNAVAILABLE,
  val serviceAvailable: Boolean = false,
  val permissionGranted: Boolean = false,
  val binderAlive: Boolean = false,
  val shouldShowPermissionRationale: Boolean = false,
  val permissionRequestPending: Boolean = false,
  val identity: ShizukuServiceIdentity = ShizukuServiceIdentity.UNKNOWN,
)


/**
 * Runs every listener cleanup despite recoverable API failures.
 * Fatal JVM errors are not swallowed.
 */
internal fun runShizukuListenerCleanups(cleanups: List<() -> Unit>) {
  cleanups.forEach { cleanup ->
    try {
      cleanup()
    } catch (_: RuntimeException) {
      // Continue so one failed removal does not block the others.
    }
  }
}
