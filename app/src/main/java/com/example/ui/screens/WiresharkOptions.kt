package com.example.ui.screens

/** Bangla label to a tshark display filter (-Y), for one-tap filtering of the packet list. */
internal val tsharkFilters = listOf(
  "সব" to "",
  "HTTP" to "http",
  "DNS" to "dns",
  "TLS/HTTPS" to "tls",
  "ARP" to "arp",
  "ICMP" to "icmp",
  "শুধু TCP" to "tcp",
  "শুধু UDP" to "udp",
  "এরর/রিট্রান্সমিশন" to "tcp.analysis.flags",
)

/** Bangla label to a tshark -z statistics report; each runs as its own job (-q -z <value>, no packet list). */
internal val tsharkReports = listOf(
  "প্রোটোকল পরিসংখ্যান (io,phs)" to "io,phs",
  "আইপি কথোপকথন (conv,ip)" to "conv,ip",
  "TCP কথোপকথন (conv,tcp)" to "conv,tcp",
  "হোস্ট/এন্ডপয়েন্ট (endpoints,ip)" to "endpoints,ip",
  "HTTP অনুরোধ (http,tree)" to "http,tree",
  "DNS পরিসংখ্যান (dns,tree)" to "dns,tree",
)
