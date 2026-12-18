package com.example.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionModeAvailabilityTest {
  @Test
  fun standardModeIsAlwaysAvailable() {
    val availability = ExecutionModeAvailability(
      rootAccess = RootAccessResult(RootAccessStatus.SU_NOT_FOUND, "No su executable."),
      adbAuthorized = false,
    )

    assertTrue(availability.isAvailable(ExecutionMode.STANDARD))
  }

  @Test
  fun adbModeRequiresExplicitAuthorization() {
    val unauthorized = ExecutionModeAvailability(
      rootAccess = RootAccessResult(RootAccessStatus.SU_NOT_FOUND, "No su executable."),
      adbAuthorized = false,
    )
    val authorized = unauthorized.copy(adbAuthorized = true)

    assertFalse(unauthorized.isAvailable(ExecutionMode.ADB))
    assertTrue(authorized.isAvailable(ExecutionMode.ADB))
  }

  @Test
  fun rootModeRequiresConfirmedEffectiveRootStatus() {
    val statusesWithoutRoot = listOf(
      RootAccessStatus.SU_NOT_FOUND,
      RootAccessStatus.AUTHORIZATION_DENIED,
      RootAccessStatus.NOT_ROOT,
      RootAccessStatus.TIMED_OUT,
      RootAccessStatus.ERROR,
    )

    statusesWithoutRoot.forEach { status ->
      val availability = ExecutionModeAvailability(
        rootAccess = RootAccessResult(status, "Test status."),
        adbAuthorized = true,
      )

      assertFalse("Unexpected Root availability for $status", availability.isAvailable(ExecutionMode.ROOT))
    }

    val confirmed = ExecutionModeAvailability(
      rootAccess = RootAccessResult(RootAccessStatus.ROOT_CONFIRMED, "UID 0 confirmed."),
      adbAuthorized = false,
    )
    assertTrue(confirmed.isAvailable(ExecutionMode.ROOT))
  }

  @Test
  fun adbAuthorizationDoesNotImplyRootAvailability() {
    val availability = ExecutionModeAvailability(
      rootAccess = RootAccessResult(RootAccessStatus.NOT_ROOT, "ADB shell is not root."),
      adbAuthorized = true,
    )

    assertTrue(availability.isAvailable(ExecutionMode.ADB))
    assertFalse(availability.isAvailable(ExecutionMode.ROOT))
  }
}
