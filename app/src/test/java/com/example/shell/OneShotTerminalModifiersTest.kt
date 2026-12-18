package com.example.shell

import org.junit.Assert.assertEquals
import org.junit.Test

class OneShotTerminalModifiersTest {
  @Test
  fun `modifiers apply to first character only`() {
    val modifiers = OneShotTerminalModifiers(ctrl = true, alt = true)

    assertEquals(true to true, modifiers.take())
    assertEquals(false to false, modifiers.take())
    assertEquals(false to false, modifiers.take())
  }

  @Test
  fun `disabled modifiers remain disabled`() {
    val modifiers = OneShotTerminalModifiers(ctrl = false, alt = true)

    assertEquals(false to true, modifiers.take())
    assertEquals(false to false, modifiers.take())
  }

  @Test
  fun `clearing session state resets both modifier toggles`() {
    val state = TerminalModifierState()
    state.ctrlOn = true
    state.altOn = true

    state.clear()

    assertEquals(false, state.ctrlOn)
    assertEquals(false, state.altOn)
  }

  @Test
  fun `clearing session state leaves later toggles independent`() {
    val state = TerminalModifierState()
    state.ctrlOn = true
    state.altOn = true
    state.clear()
    state.altOn = true

    assertEquals(false, state.ctrlOn)
    assertEquals(true, state.altOn)
  }


  @Test
  fun `removing a tab before the active tab preserves the active selection`() {
    assertEquals(1, SessionSelection.afterRemoval(activeIndex = 2, removedIndex = 0, remainingCount = 3))
  }

  @Test
  fun `removing the active tab selects the next tab at the same index`() {
    assertEquals(1, SessionSelection.afterRemoval(activeIndex = 1, removedIndex = 1, remainingCount = 2))
  }

  @Test
  fun `removing the last active tab selects the previous tab`() {
    assertEquals(1, SessionSelection.afterRemoval(activeIndex = 2, removedIndex = 2, remainingCount = 2))
  }

  @Test
  fun `removing a tab after the active tab keeps its index`() {
    assertEquals(0, SessionSelection.afterRemoval(activeIndex = 0, removedIndex = 2, remainingCount = 2))
  }

  @Test
  fun `empty session list resets selection to zero`() {
    assertEquals(0, SessionSelection.afterRemoval(activeIndex = 3, removedIndex = 3, remainingCount = 0))
  }
}

class SessionLifecyclePolicyTest {
  @Test
  fun `last session exits immediately outside shutdown and exposes retry state`() {
    assertEquals(true, SessionLifecyclePolicy.didExitImmediately(isClearing = false, elapsedSinceLastCreateMs = 1_999))
    assertEquals(false, SessionLifecyclePolicy.shouldRestartAfterLastSession(isClearing = false, elapsedSinceLastCreateMs = 1_999))
  }

  @Test
  fun `last session exits after retry window and requests a replacement`() {
    assertEquals(false, SessionLifecyclePolicy.didExitImmediately(isClearing = false, elapsedSinceLastCreateMs = 2_000))
    assertEquals(true, SessionLifecyclePolicy.shouldRestartAfterLastSession(isClearing = false, elapsedSinceLastCreateMs = 2_000))
  }

  @Test
  fun `viewmodel shutdown never reports crash or respawns a session`() {
    assertEquals(false, SessionLifecyclePolicy.didExitImmediately(isClearing = true, elapsedSinceLastCreateMs = 10_000))
    assertEquals(false, SessionLifecyclePolicy.shouldRestartAfterLastSession(isClearing = true, elapsedSinceLastCreateMs = 10_000))
  }

  @Test
  fun `negative elapsed duration is treated as zero`() {
    assertEquals(true, SessionLifecyclePolicy.didExitImmediately(isClearing = false, elapsedSinceLastCreateMs = -1))
    assertEquals(false, SessionLifecyclePolicy.shouldRestartAfterLastSession(isClearing = false, elapsedSinceLastCreateMs = -1))
  }
}
