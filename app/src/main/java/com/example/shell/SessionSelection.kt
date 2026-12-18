package com.example.shell

/**
 * Computes the selected tab index after a session is removed.
 * Removing an earlier tab shifts the active tab left; removing the active tab
 * keeps the same index when a following tab exists, otherwise selects the last tab.
 */
internal object SessionSelection {
  fun afterRemoval(activeIndex: Int, removedIndex: Int, remainingCount: Int): Int {
    if (remainingCount <= 0) return 0
    val adjusted = if (removedIndex < activeIndex) activeIndex - 1 else activeIndex
    return adjusted.coerceIn(0, remainingCount - 1)
  }
}
