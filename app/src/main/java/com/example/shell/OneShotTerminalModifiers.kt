package com.example.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Holds Ctrl/Alt state for one virtual text-entry operation.
 * Modifier state is consumed by the first Unicode code point only.
 */
internal class OneShotTerminalModifiers(ctrl: Boolean, alt: Boolean) {
  private var ctrlPending = ctrl
  private var altPending = alt

  fun take(): Pair<Boolean, Boolean> {
    val result = ctrlPending to altPending
    ctrlPending = false
    altPending = false
    return result
  }
}

/**
 * Observable Ctrl/Alt toggle state for the terminal extra-key row.
 * The toggles belong to the currently selected PTY session and are cleared
 * whenever that session is replaced or the user switches tabs.
 */
internal class TerminalModifierState {
  var ctrlOn by mutableStateOf(false)
  var altOn by mutableStateOf(false)
  var shiftOn by mutableStateOf(false)

  fun clear() {
    ctrlOn = false
    altOn = false
    shiftOn = false
  }
}
