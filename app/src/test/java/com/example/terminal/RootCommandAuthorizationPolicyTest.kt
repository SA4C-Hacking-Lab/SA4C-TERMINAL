package com.example.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootCommandAuthorizationPolicyTest {
  @Test
  fun onlyFreshlyConfirmedRootStatusAllowsRootCommand() {
    val deniedStatuses = listOf(
      RootAccessStatus.SU_NOT_FOUND,
      RootAccessStatus.AUTHORIZATION_DENIED,
      RootAccessStatus.NOT_ROOT,
      RootAccessStatus.TIMED_OUT,
      RootAccessStatus.ERROR,
    )

    deniedStatuses.forEach { status ->
      assertFalse(
        "Root command must be denied for $status",
        RootCommandAuthorizationPolicy.isAuthorized(
          RootAccessResult(status, "Test status.")
        ),
      )
    }

    assertTrue(
      RootCommandAuthorizationPolicy.isAuthorized(
        RootAccessResult(RootAccessStatus.ROOT_CONFIRMED, "Effective UID 0 confirmed.")
      )
    )
  }
}
