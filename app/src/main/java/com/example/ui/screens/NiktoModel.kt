package com.example.ui.screens

/** One nikto option: "§" is a typed value; [picks] are one-letter codes chosen as chips. */
internal class NiktoOption(val flag: String, val bn: String, val en: String, val picks: String = "", val file: Boolean = false) {
  val needsValue = "§" in flag
}

private fun niktoGroup(lines: String) = lines.trimIndent().lines().map {
  val p = it.split(";")
  val kind = p.getOrNull(3).orEmpty()
  NiktoOption(p[0], p[1], p[2], if (kind == "file") "" else kind, kind == "file")
}

/** Every option nikto's own command line accepts (-host and -url are the target field). */
internal val niktoGroups: List<Pair<String, List<NiktoOption>>> = listOf(
  "Target" to niktoGroup("""
    -port §;পোর্ট (80,443);Ports
    -ssl;SSL/HTTPS জোর করো;Force SSL
    -nossl;SSL বন্ধ;Disable SSL
    -vhost §;ভার্চুয়াল হোস্ট;Virtual host
    -root §;সব রিকোয়েস্টের আগে এই ফোল্ডার;Prepend root directory
    -Cgidirs §;CGI ফোল্ডার (none, all, /cgi/);CGI directories
    -id §;লগইন (id:pass বা id:pass:realm);Host authentication
    -ipv4;শুধু IPv4;IPv4 only
    -ipv6;শুধু IPv6;IPv6 only
    -nolookup;DNS খোঁজ বন্ধ;No DNS lookups
  """),
  "Tuning" to niktoGroup("""
    -Tuning §;কোন ধরনের পরীক্ষা (x = বাছাইগুলো বাদে সব);Scan tuning (x reverses);1234567890abcdex
    -mutate §;বাড়তি ফাইল অনুমান;Guess more file names;123456
    -mutate-options §;mutate-এর তথ্য;Mutate information
    -evasion §;IDS এড়ানোর কৌশল;Evasion technique;12345678ABR
    -Plugins §;কোন প্লাগইন চলবে;Plugins to run
    -Platform §;টার্গেট প্ল্যাটফর্ম (nix, win, all);Target platform
    -404code §;এই কোডগুলোকে নেগেটিভ ধরো;Negative HTTP codes
    -404string §;এই লেখা থাকলে নেগেটিভ;Negative response string
    -noslash;URL-এর শেষের / বাদ;Strip trailing slash
  """),
  "Request" to niktoGroup("""
    -Add-header §;বাড়তি হেডার (প্রতি লাইনে একটা);Extra headers, one per line
    -useragent §;User-Agent;User-Agent
    -useproxy §;প্রক্সি (খালি রাখলে কনফিগেরটা);Proxy (empty = from config)
    -followredirects;রিডাইরেক্ট অনুসরণ;Follow redirects
    -nocookies;কুকি ব্যবহার কোরো না;No cookies
    -nosslkeepalive;TLS সংযোগ পুনর্ব্যবহার বন্ধ;No TLS keep-alive
    -key §;ক্লায়েন্ট কী ফাইল;Client key file;file
    -RSAcert §;ক্লায়েন্ট সার্টিফিকেট;Client certificate;file
    -timeout §;টাইমআউট (সেকেন্ড);Timeout (s)
    -Pause §;পরীক্ষার মাঝে বিরতি;Pause between tests (s)
    -maxtime §;সর্বোচ্চ সময় (1h, 60m, 3600s);Maximum time per host
  """),
  "Output" to niktoGroup("""
    -Display §;কী কী দেখাবে;Display options;1234DEPSV
    -output §;রিপোর্ট ফাইল;Report file
    -Format §;রিপোর্টের ধরন (csv,json,htm,sql,sqld,txt,xml);Report format
    -Save §;পজিটিভ রেসপন্স রাখার ফোল্ডার ( . = অটো);Save positive responses
  """),
  "Other" to niktoGroup("""
    -ask §;আপডেট পাঠানো (yes, no, auto);Submit updates
    -check6;IPv6 পরীক্ষা;Check IPv6
    -config §;কনফিগ ফাইল;Config file;file
    -dbcheck;ডেটাবেসে ভুল আছে কিনা;Check databases
    -Help;সাহায্য;Help
    -list-plugins;সব প্লাগইনের তালিকা;List plugins
    -nocheck;শুরুতে আপডেট পরীক্ষা বন্ধ;No update check
    -nointeractive;ইন্টারঅ্যাক্টিভ বন্ধ (অ্যাপ নিজেই দেয়);Non-interactive (added by the app)
    -Option §;nikto.conf-এর মান বদলাও (প্রতি লাইনে);Override config, one per line
    -Userdbs §;শুধু নিজের ডেটাবেস (all, tests);User databases
    -Version;ভার্সন;Version
  """),
)

/** Why the run cannot work, as Bangla to English; null when fine. */
internal fun niktoProblem(args: List<String>): Pair<String, String>? {
  if (listOf("-Help", "-Version", "-dbcheck", "-list-plugins", "-check6").any { it in args }) return null
  if ("-host" !in args && "-url" !in args && "-h" !in args) return "টার্গেট লিখুন।" to "Enter a target."
  if ("-host" in args && "-url" in args) return "-host আর -url একসাথে চলবে না।" to "-host and -url cannot be combined."
  if ("-ipv4" in args && "-ipv6" in args) return "-ipv4 আর -ipv6 একসাথে চলবে না।" to "-ipv4 and -ipv6 cannot be combined."
  if ("-ssl" in args && "-nossl" in args) return "-ssl আর -nossl একসাথে চলবে না।" to "-ssl and -nossl cannot be combined."
  return null
}

/** The report lines nikto marks with "+ ". */
internal fun niktoFindings(log: String) = log.lines().filter { it.startsWith("+ ") }.map { it.drop(2) }
