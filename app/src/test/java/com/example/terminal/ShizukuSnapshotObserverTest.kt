package com.example.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuSnapshotObserverTest {
  @Test
  fun observerReceivesSnapshot() {
    val snapshot = ShizukuRuntimeSnapshot(state = ShizukuConnectionState.CONNECTED)
    var received: ShizukuRuntimeSnapshot? = null

    val delivered = notifyShizukuSnapshotObserver(snapshot) { received = it }

    assertTrue(delivered)
    assertTrue(received === snapshot)
  }

  @Test
  fun observerRuntimeFailureIsContained() {
    val snapshot = ShizukuRuntimeSnapshot(state = ShizukuConnectionState.AUTHORIZED)

    val delivered = notifyShizukuSnapshotObserver(snapshot) {
      throw IllegalStateException("observer failure")
    }

    assertFalse(delivered)
  }

  @Test
  fun fatalObserverErrorIsNotSwallowed() {
    val snapshot = ShizukuRuntimeSnapshot(state = ShizukuConnectionState.AUTHORIZED)
    val fatal = AssertionError("fatal observer error")
    var propagated = false

    try {
      notifyShizukuSnapshotObserver(snapshot) { throw fatal }
    } catch (error: AssertionError) {
      propagated = error === fatal
    }

    assertTrue(propagated)
  }
  @Test
  fun listenerCleanupContinuesAfterRuntimeFailure() {
    val attempts = mutableListOf<Int>()

    runShizukuListenerCleanups(
      listOf(
        { attempts += 1 },
        {
          attempts += 2
          throw IllegalStateException("cleanup failure")
        },
        { attempts += 3 },
      ),
    )

    assertTrue(attempts == listOf(1, 2, 3))
  }


  @Test
  fun unavailableServiceClearsPendingFlagAndPreservesUnavailableStatus() {
    val snapshot = ShizukuRuntimeSnapshot(
      state = ShizukuConnectionState.NOT_INSTALLED_OR_UNAVAILABLE,
      serviceAvailable = false,
      permissionGranted = false,
      binderAlive = false,
      permissionRequestPending = true,
    )

    val unavailable = snapshotAfterShizukuServiceUnavailable(snapshot)

    assertFalse(unavailable.permissionRequestPending)
    assertTrue(unavailable.state == ShizukuConnectionState.NOT_INSTALLED_OR_UNAVAILABLE)
    assertFalse(unavailable.serviceAvailable)
    assertFalse(unavailable.binderAlive)
  }

  @Test
  fun runtimeErrorClearsPendingFlagAndPreservesErrorStatus() {
    val snapshot = ShizukuRuntimeSnapshot(
      state = ShizukuConnectionState.ERROR,
      serviceAvailable = true,
      permissionGranted = false,
      binderAlive = true,
      permissionRequestPending = true,
      identity = ShizukuServiceIdentity.UNKNOWN,
    )

    val errored = snapshotAfterShizukuRuntimeError(snapshot)

    assertFalse(errored.permissionRequestPending)
    assertTrue(errored.state == ShizukuConnectionState.ERROR)
    assertTrue(errored.serviceAvailable)
    assertTrue(errored.binderAlive)
    assertTrue(errored.identity == snapshot.identity)
  }

  @Test
  fun stoppingRuntimeClearsPendingFlagAndPreservesObservedStatus() {
    val snapshot = ShizukuRuntimeSnapshot(
      state = ShizukuConnectionState.AUTHORIZED,
      serviceAvailable = true,
      permissionGranted = true,
      binderAlive = true,
      shouldShowPermissionRationale = false,
      permissionRequestPending = true,
      identity = ShizukuServiceIdentity.ADB_SHELL,
    )

    val stopped = snapshotAfterShizukuRuntimeStop(snapshot)

    assertFalse(stopped.permissionRequestPending)
    assertTrue(stopped.state == snapshot.state)
    assertTrue(stopped.serviceAvailable)
    assertTrue(stopped.permissionGranted)
    assertTrue(stopped.binderAlive)
    assertTrue(stopped.identity == snapshot.identity)
  }

  @Test
  fun fatalListenerCleanupErrorIsNotSwallowed() {
    val fatal = AssertionError("fatal cleanup error")
    var laterCleanupRan = false
    var propagated = false

    try {
      runShizukuListenerCleanups(
        listOf(
          { throw fatal },
          { laterCleanupRan = true },
        ),
      )
    } catch (error: AssertionError) {
      propagated = error === fatal
    }

    assertTrue(propagated)
    assertFalse(laterCleanupRan)
  }

  @Test
  fun authorizationObservationClearsAStalePendingRequest() {
    assertFalse(
      retainShizukuPermissionRequestPending(
        requestPending = true,
        supported = true,
        permissionGranted = true,
      ),
    )
  }

  @Test
  fun unsupportedServiceClearsAStalePendingRequest() {
    assertFalse(
      retainShizukuPermissionRequestPending(
        requestPending = true,
        supported = false,
        permissionGranted = false,
      ),
    )
  }

  @Test
  fun supportedServiceWithoutAuthorizationKeepsPendingRequest() {
    assertTrue(
      retainShizukuPermissionRequestPending(
        requestPending = true,
        supported = true,
        permissionGranted = false,
      ),
    )
  }

  @Test
  fun absentPendingRequestRemainsAbsent() {
    assertFalse(
      retainShizukuPermissionRequestPending(
        requestPending = false,
        supported = true,
        permissionGranted = false,
      ),
    )
  }

}
