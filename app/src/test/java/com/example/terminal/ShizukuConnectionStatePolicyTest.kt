package com.example.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuConnectionStatePolicyTest {
  @Test
  fun unavailableServiceIsNotConfusedWithMissingAuthorization() {
    assertEquals(
      ShizukuConnectionState.NOT_INSTALLED_OR_UNAVAILABLE,
      ShizukuConnectionStatePolicy.resolve(serviceAvailable = false),
    )
  }

  @Test
  fun availableServiceWithoutPermissionRequiresUserAuthorization() {
    assertEquals(
      ShizukuConnectionState.AUTHORIZATION_REQUIRED,
      ShizukuConnectionStatePolicy.resolve(serviceAvailable = true),
    )
  }

  @Test
  fun grantedPermissionWithoutLiveBinderIsAuthorizedButNotConnected() {
    assertEquals(
      ShizukuConnectionState.AUTHORIZED,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = true,
        permissionGranted = true,
      ),
    )
  }

  @Test
  fun liveBinderAndGrantedPermissionAreConnected() {
    assertEquals(
      ShizukuConnectionState.CONNECTED,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = true,
        permissionGranted = true,
        binderAlive = true,
      ),
    )
  }

  @Test
  fun previouslyConnectedServiceBecomingUnavailableIsDisconnected() {
    assertEquals(
      ShizukuConnectionState.DISCONNECTED,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = false,
        wasConnected = true,
      ),
    )
  }

  @Test
  fun lostBinderAfterConnectionIsDisconnected() {
    assertEquals(
      ShizukuConnectionState.DISCONNECTED,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = true,
        permissionGranted = true,
        wasConnected = true,
      ),
    )
  }

  @Test
  fun unsupportedPlatformTakesPrecedence() {
    assertEquals(
      ShizukuConnectionState.UNSUPPORTED,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = true,
        supported = false,
        hasError = true,
      ),
    )
  }

  @Test
  fun runtimeErrorIsReportedWithoutClaimingConnection() {
    assertEquals(
      ShizukuConnectionState.ERROR,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = true,
        permissionGranted = true,
        binderAlive = true,
        hasError = true,
      ),
    )
  }
  @Test
  fun liveBinderWithoutPermissionDoesNotClaimConnected() {
    assertEquals(
      ShizukuConnectionState.AUTHORIZATION_REQUIRED,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = true,
        permissionGranted = false,
        binderAlive = true,
      ),
    )
  }

  @Test
  fun permissionAndBinderFlagsCannotOverrideUnavailableService() {
    assertEquals(
      ShizukuConnectionState.NOT_INSTALLED_OR_UNAVAILABLE,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = false,
        permissionGranted = true,
        binderAlive = true,
      ),
    )
  }

  @Test
  fun revokedAuthorizationTakesPrecedenceOverPreviousConnection() {
    assertEquals(
      ShizukuConnectionState.AUTHORIZATION_REQUIRED,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = true,
        permissionGranted = false,
        binderAlive = false,
        wasConnected = true,
      ),
    )
  }

  @Test
  fun runtimeErrorTakesPrecedenceOverUnavailableServiceAndStaleConnection() {
    assertEquals(
      ShizukuConnectionState.ERROR,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = false,
        supported = true,
        permissionGranted = false,
        binderAlive = false,
        wasConnected = true,
        hasError = true,
      ),
    )
  }

  @Test
  fun runtimeErrorTakesPrecedenceOverAuthorizationAndStaleConnection() {
    assertEquals(
      ShizukuConnectionState.ERROR,
      ShizukuConnectionStatePolicy.resolve(
        serviceAvailable = true,
        supported = true,
        permissionGranted = false,
        binderAlive = false,
        wasConnected = true,
        hasError = true,
      ),
    )
  }

}
