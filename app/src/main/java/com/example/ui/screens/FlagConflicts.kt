package com.example.ui.screens

/**
 * Generic mutually-exclusive-flag support for any tool's checkbox/chip list: group flags that
 * cannot be sent together under the same group name, and this tells the UI which flags to gray out
 * once another member of the group is already chosen. Selecting a flag never disables itself —
 * only the *other* flags in its group — so it can always be unchecked again.
 *
 * Usage in a screen: `isFlagBlocked(o.flag, chosen.keys, toolConflictGroups)` for the `enabled`
 * state of that flag's Checkbox/FilterChip, alongside whatever other reason (root, etc.) already
 * disables it.
 */
internal fun isFlagBlocked(flag: String, chosen: Set<String>, groups: Map<String, String>): Boolean {
  val group = groups[flag] ?: return false
  return chosen.any { it != flag && groups[it] == group }
}

/**
 * Nmap only really allows one scan *technique* per run (SYN/connect/ACK/Window/Maimon/Null/FIN/
 * Xmas/custom-flags/Idle/SCTP-INIT/SCTP-COOKIE-ECHO/IP-protocol) — nmap itself refuses the command
 * if you combine two of these. -sU (UDP) is left out of the group since it's commonly combined
 * with one TCP technique (e.g. "-sS -sU", as the app's own "Intense + UDP" profile does).
 */
internal val nmapConflictGroups: Map<String, String> = mapOf(
  "-sS" to "scantype", "-sT" to "scantype", "-sA" to "scantype", "-sW" to "scantype",
  "-sM" to "scantype", "-sN" to "scantype", "-sF" to "scantype", "-sX" to "scantype",
  "--scanflags §" to "scantype", "-sI §" to "scantype", "-sY" to "scantype", "-sZ" to "scantype",
  "-sO" to "scantype",
)
