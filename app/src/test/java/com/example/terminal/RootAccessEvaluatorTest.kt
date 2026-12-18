package com.example.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class RootAccessEvaluatorTest {
  @Test
  fun missingSuBinaryTakesPrecedenceOverOtherProbeFlags() {
    assertEquals(
      RootAccessStatus.SU_NOT_FOUND,
      RootAccessEvaluator.evaluate(
        suFound = false,
        timedOut = true,
        exitCode = 0,
        output = "0",
      ).status,
    )
  }

  @Test
  fun timeoutIsReportedBeforeMissingExitStatus() {
    assertEquals(
      RootAccessStatus.TIMED_OUT,
      RootAccessEvaluator.evaluate(
        suFound = true,
        timedOut = true,
        exitCode = null,
        output = "",
      ).status,
    )
  }

  @Test
  fun zeroExitAndEffectiveUidZeroConfirmRoot() {
    assertEquals(
      RootAccessStatus.ROOT_CONFIRMED,
      RootAccessEvaluator.evaluate(
        suFound = true,
        timedOut = false,
        exitCode = 0,
        output = "0\n",
      ).status,
    )
  }

  @Test
  fun successfulNonRootUidDoesNotConfirmRoot() {
    assertEquals(
      RootAccessStatus.NOT_ROOT,
      RootAccessEvaluator.evaluate(
        suFound = true,
        timedOut = false,
        exitCode = 0,
        output = "2000",
      ).status,
    )
  }

  @Test
  fun permissionDenialIsNotReportedAsRoot() {
    assertEquals(
      RootAccessStatus.AUTHORIZATION_DENIED,
      RootAccessEvaluator.evaluate(
        suFound = true,
        timedOut = false,
        exitCode = 1,
        output = "Permission denied",
      ).status,
    )
  }

  @Test
  fun unexpectedSuccessfulResponseIsAnError() {
    assertEquals(
      RootAccessStatus.ERROR,
      RootAccessEvaluator.evaluate(
        suFound = true,
        timedOut = false,
        exitCode = 0,
        output = "uid=0(root)",
      ).status,
    )
  }

  @Test
  fun missingExitStatusIsAnErrorWhenNotTimedOut() {
    assertEquals(
      RootAccessStatus.ERROR,
      RootAccessEvaluator.evaluate(
        suFound = true,
        timedOut = false,
        exitCode = null,
        output = "",
      ).status,
    )
  }
}
