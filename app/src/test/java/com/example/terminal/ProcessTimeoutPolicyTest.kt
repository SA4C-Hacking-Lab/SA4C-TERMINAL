package com.example.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessTimeoutPolicyTest {
  @Test
  fun timeoutIsNotReachedBeforeDeadline() {
    assertFalse(ProcessTimeoutPolicy.hasTimedOut(1_000L, 1_999L, 1_000L))
  }

  @Test
  fun timeoutIsReachedAtDeadline() {
    assertTrue(ProcessTimeoutPolicy.hasTimedOut(1_000L, 2_000L, 1_000L))
  }

  @Test
  fun timeoutIsReachedAfterDeadline() {
    assertTrue(ProcessTimeoutPolicy.hasTimedOut(1_000L, 2_500L, 1_000L))
  }

  @Test
  fun backwardsClockSampleDoesNotCreateNegativeElapsedDuration() {
    assertFalse(ProcessTimeoutPolicy.hasTimedOut(2_000L, 1_000L, 1_000L))
  }

  @Test
  fun nonPositiveTimeoutIsImmediatelyExpired() {
    assertTrue(ProcessTimeoutPolicy.hasTimedOut(1_000L, 1_000L, 0L))
    assertTrue(ProcessTimeoutPolicy.hasTimedOut(1_000L, 1_000L, -1L))
  }
  @Test
  fun deadlineNearLongMaximumDoesNotOverflow() {
    assertFalse(ProcessTimeoutPolicy.hasTimedOut(Long.MAX_VALUE - 5L, Long.MAX_VALUE, 10L))
    assertTrue(ProcessTimeoutPolicy.hasTimedOut(Long.MAX_VALUE - 5L, Long.MAX_VALUE, 5L))
  }

  @Test
  fun extremeElapsedIntervalIsComparedWithoutSubtractionOverflow() {
    assertTrue(ProcessTimeoutPolicy.hasTimedOut(Long.MIN_VALUE, Long.MAX_VALUE, Long.MAX_VALUE))
    assertFalse(ProcessTimeoutPolicy.hasTimedOut(Long.MIN_VALUE, Long.MIN_VALUE, Long.MAX_VALUE))
  }

}
