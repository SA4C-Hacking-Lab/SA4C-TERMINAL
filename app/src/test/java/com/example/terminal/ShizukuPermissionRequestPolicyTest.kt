package com.example.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuPermissionRequestPolicyTest {
  @Test
  fun unavailableServiceBlocksRequest() {
    assertEquals(
      ShizukuPermissionRequestDecision.SERVICE_UNAVAILABLE,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = false,
        supported = false,
        permissionGranted = false,
        shouldShowRationale = false,
      ),
    )
  }

  @Test
  fun unsupportedServiceBlocksRequest() {
    assertEquals(
      ShizukuPermissionRequestDecision.UNSUPPORTED,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = true,
        supported = false,
        permissionGranted = false,
        shouldShowRationale = false,
      ),
    )
  }

  @Test
  fun alreadyGrantedPermissionDoesNotRequestAgain() {
    assertEquals(
      ShizukuPermissionRequestDecision.ALREADY_AUTHORIZED,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = true,
        supported = true,
        permissionGranted = true,
        shouldShowRationale = false,
      ),
    )
  }

  @Test
  fun rationaleMustBeExplainedBeforeRequest() {
    assertEquals(
      ShizukuPermissionRequestDecision.EXPLAIN_RATIONALE_FIRST,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = true,
        supported = true,
        permissionGranted = false,
        shouldShowRationale = true,
      ),
    )
  }

  @Test
  fun explicitRequestIsAllowedWhenAvailableAndNotYetDenied() {
    assertEquals(
      ShizukuPermissionRequestDecision.REQUEST_ALLOWED,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = true,
        supported = true,
        permissionGranted = false,
        shouldShowRationale = false,
      ),
    )
  }

  @Test
  fun explainedRationaleAllowsExplicitRequest() {
    assertEquals(
      ShizukuPermissionRequestDecision.REQUEST_ALLOWED,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = true,
        supported = true,
        permissionGranted = false,
        shouldShowRationale = true,
        rationaleExplained = true,
      ),
    )
  }

  @Test
  fun unexplainedRationaleStillBlocksRequest() {
    assertEquals(
      ShizukuPermissionRequestDecision.EXPLAIN_RATIONALE_FIRST,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = true,
        supported = true,
        permissionGranted = false,
        shouldShowRationale = true,
        rationaleExplained = false,
      ),
    )
  }

  @Test
  fun pendingRequestBlocksDuplicatePermissionRequest() {
    assertEquals(
      ShizukuPermissionRequestDecision.REQUEST_ALREADY_PENDING,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = true,
        supported = true,
        permissionGranted = false,
        shouldShowRationale = false,
        requestPending = true,
      ),
    )
  }

  @Test
  fun pendingRequestTakesPrecedenceOverRationalePrompt() {
    assertEquals(
      ShizukuPermissionRequestDecision.REQUEST_ALREADY_PENDING,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = true,
        supported = true,
        permissionGranted = false,
        shouldShowRationale = true,
        rationaleExplained = false,
        requestPending = true,
      ),
    )
  }

  @Test
  fun grantedPermissionTakesPrecedenceOverStaleRationaleFlag() {
    assertEquals(
      ShizukuPermissionRequestDecision.ALREADY_AUTHORIZED,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = true,
        supported = true,
        permissionGranted = true,
        shouldShowRationale = true,
      ),
    )
  }

  @Test
  fun unsupportedServiceTakesPrecedenceOverGrantedPermission() {
    assertEquals(
      ShizukuPermissionRequestDecision.UNSUPPORTED,
      ShizukuPermissionRequestPolicy.decide(
        serviceAvailable = true,
        supported = false,
        permissionGranted = true,
        shouldShowRationale = true,
      ),
    )
  }
}
