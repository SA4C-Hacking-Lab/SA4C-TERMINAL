package com.example.ui.screens

/** Wordlists that ship with Kali, worth offering as one-tap picks if present. Checked against the rootfs before showing. */
internal val aircrackWordlists = listOf(
  "/usr/share/wordlists/rockyou.txt",
  "/usr/share/wordlists/fasttrack.txt",
  "/usr/share/wordlists/nmap.lst",
)

/** Why cracking should not be sent yet, as Bangla/English; null when it looks fine. */
internal fun aircrackProblem(capturePath: String?, bssid: String, wordlist: String): Pair<String, String>? = when {
  capturePath == null -> "আগে একটা .cap/.pcap ফাইল বেছে নিন।" to "Pick a .cap/.pcap file first."
  bssid.isBlank() -> "আগে উপরের তালিকা থেকে একটা নেটওয়ার্ক বেছে নিন (BSSID)।" to "Pick a network from the list above first (BSSID)."
  wordlist.isBlank() -> "ওয়ার্ডলিস্টের পাথ দিন।" to "Enter a wordlist path."
  else -> null
}
