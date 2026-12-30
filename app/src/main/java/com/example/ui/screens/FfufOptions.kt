package com.example.ui.screens

/** One ffuf option. "§" is the typed value; [many] repeats the flag for every line typed. */
internal class FfufOption(val flag: String, val bn: String, val en: String, val many: Boolean) {
  val needsValue = "§" in flag
}

private fun ffufGroup(lines: String) = lines.trimIndent().lines().map {
  val p = it.split(";")
  FfufOption(p[0], p[1], p[2], p.getOrNull(3) == "many")
}

/** Every flag of ffuf v2.1.0 (-u is the target field, -w the word list box). */
internal val ffufGroups: List<Pair<String, List<FfufOption>>> = listOf(
  "HTTP" to ffufGroup("""
    -H §;হেডার (প্রতি লাইনে একটা);Headers, one per line;many
    -X §;HTTP মেথড;HTTP method
    -b §;কুকি (প্রতি লাইনে একটা);Cookies, one per line;many
    -d §;POST ডেটা;POST data
    -r;রিডাইরেক্ট অনুসরণ করো;Follow redirects
    -http2;HTTP/2 ব্যবহার করো;Use HTTP/2
    -raw;URI এনকোড কোরো না;Do not encode the URI
    -ignore-body;রেসপন্সের বডি এনো না;Do not fetch the body
    -recursion;ফোল্ডারের ভেতরেও খোঁজো;Recursive scan
    -recursion-depth §;কত ধাপ ভেতরে যাবে;Maximum recursion depth
    -recursion-strategy §;রিকার্সন কৌশল (default / greedy);Recursion strategy
    -timeout §;রিকোয়েস্ট টাইমআউট (সেকেন্ড);Request timeout (s)
    -x §;প্রক্সি (http:// বা socks5://);Proxy URL
    -replay-proxy §;মিলে যাওয়া রিকোয়েস্ট এই প্রক্সিতে আবার পাঠাও;Replay matches through proxy
    -sni §;TLS SNI;Target TLS SNI
    -cc §;ক্লায়েন্ট সার্টিফিকেট ফাইল;Client certificate
    -ck §;ক্লায়েন্ট কী ফাইল;Client key
  """),
  "General" to ffufGroup("""
    -ac;স্বয়ংক্রিয় ক্যালিব্রেশন;Auto-calibrate filters
    -ach;প্রতি হোস্টে ক্যালিব্রেশন;Per-host calibration
    -acc §;নিজের ক্যালিব্রেশন লেখা (প্রতি লাইনে);Custom calibration strings;many
    -acs §;ক্যালিব্রেশন কৌশল (basic / advanced);Calibration strategies;many
    -ack §;ক্যালিব্রেশন কীওয়ার্ড;Calibration keyword
    -c;রঙিন আউটপুট;Colorize output
    -config §;কনফিগ ফাইল;Configuration file
    -json;JSON আউটপুট (অ্যাপ নিজেই দেয়);JSON output (added by the app)
    -maxtime §;মোট সর্বোচ্চ সময় (সেকেন্ড);Maximum total time (s)
    -maxtime-job §;প্রতি কাজের সর্বোচ্চ সময়;Maximum time per job (s)
    -noninteractive;ইন্টারঅ্যাক্টিভ কনসোল বন্ধ (অ্যাপ নিজেই দেয়);No interactive console (added by the app)
    -p §;রিকোয়েস্টের মাঝে বিরতি (0.1 বা 0.1-2.0);Delay between requests
    -rate §;সেকেন্ডে রিকোয়েস্ট;Requests per second
    -s;নীরব মোড;Silent mode
    -sa;যেকোনো এররে থামো;Stop on all errors
    -se;ভুয়া এররে থামো;Stop on spurious errors
    -sf;৯৫% এর বেশি 403 হলে থামো;Stop when over 95% are 403
    -scraperfile §;কাস্টম স্ক্র্যাপার ফাইল;Custom scraper file
    -scrapers §;চালু স্ক্র্যাপার গ্রুপ;Active scraper groups
    -search §;আগের FFUFHASH খোঁজো;Search a FFUFHASH in history
    -t §;থ্রেড সংখ্যা;Concurrent threads
    -v;বিস্তারিত আউটপুট;Verbose output
    -V;ভার্সন দেখাও;Show version
  """),
  "Matcher" to ffufGroup("""
    -mc §;স্ট্যাটাস কোড মিললে দেখাও (বা all);Match status codes
    -ml §;লাইন সংখ্যা মিললে;Match line count
    -mmode §;ম্যাচার যুক্তি (and / or);Matcher operator
    -mr §;Regex মিললে;Match regexp
    -ms §;সাইজ মিললে;Match size
    -mt §;সময় মিললে (>100 বা <100 ms);Match time
    -mw §;শব্দ সংখ্যা মিললে;Match word count
  """),
  "Filter" to ffufGroup("""
    -fc §;এই স্ট্যাটাস কোড বাদ দাও;Filter status codes
    -fl §;এই লাইন সংখ্যা বাদ;Filter line count
    -fmode §;ফিল্টার যুক্তি (and / or);Filter operator
    -fr §;Regex বাদ;Filter regexp
    -fs §;এই সাইজ বাদ;Filter size
    -ft §;সময় অনুযায়ী বাদ (>100 বা <100);Filter time
    -fw §;এই শব্দ সংখ্যা বাদ;Filter word count
  """),
  "Input" to ffufGroup("""
    -D;DirSearch তালিকার নিয়ম (-e সহ);DirSearch compatibility
    -e §;এক্সটেনশন (.php,.html,.txt);Extensions
    -enc §;এনকোডার (FUZZ:urlencode b64encode);Keyword encoders;many
    -ic;তালিকার কমেন্ট বাদ দাও;Ignore wordlist comments
    -input-cmd §;কমান্ড থেকে শব্দ নাও;Command producing input;many
    -input-num §;কমান্ডের ইনপুট সংখ্যা;Number of command inputs
    -input-shell §;কমান্ড চালানোর শেল;Shell for input command
    -mode §;একাধিক তালিকা (clusterbomb / pitchfork / sniper);Multi-wordlist mode
    -request §;কাঁচা HTTP রিকোয়েস্ট ফাইল;Raw request file
    -request-proto §;কাঁচা রিকোয়েস্টের প্রোটোকল;Raw request protocol
  """),
  "Output" to ffufGroup("""
    -debug-log §;ডিবাগ লগ ফাইল;Debug log file
    -o §;ফলাফল ফাইল;Output file
    -od §;মিলে যাওয়া রেসপন্স রাখার ফোল্ডার;Directory for matched responses
    -of §;ফরম্যাট (json,ejson,html,md,csv,ecsv,all);Output format
    -or;ফলাফল না থাকলে ফাইল বানিও না;No file without results
  """),
  "Compat" to ffufGroup("""
    -compressed;curl কমান্ড কপি করার জন্য (উপেক্ষিত);Ignored, curl copy
    -i;উপেক্ষিত;Ignored, curl copy
    -k;উপেক্ষিত;Ignored, backwards compatibility
    -cookie §;কুকি (-b এর মতো);Cookie (same as -b);many
    -data §;POST ডেটা (-d এর মতো);Same as -d
    -data-ascii §;POST ডেটা (-d এর মতো);Same as -d
    -data-binary §;POST ডেটা (-d এর মতো);Same as -d
  """),
)

/**
 * Flags that genuinely contradict each other — matching and filtering the same criterion, aliases of the
 * same thing (-b/-cookie, -d/-data…), or opposite verbosity (-s/-v). Picking one disables (greys out) the
 * other so the run can't quietly ignore one of them.
 */
internal val ffufConflicts: Map<String, Set<String>> = buildMap {
  fun pair(vararg flags: String) {
    flags.forEach { f -> this[f] = (this[f].orEmpty() + flags.filter { it != f }).toSet() }
  }
  pair("-mc", "-fc")
  pair("-ml", "-fl")
  pair("-mr", "-fr")
  pair("-ms", "-fs")
  pair("-mt", "-ft")
  pair("-mw", "-fw")
  pair("-s", "-v")
  pair("-b", "-cookie")
  pair("-d", "-data", "-data-ascii", "-data-binary")
}

/** Name, Bangla label, suggested target ending, options. */
internal class FfufProfile(val name: String, val path: String, val options: Map<String, String>)

internal val ffufProfiles = listOf(
  FfufProfile("ফোল্ডার খোঁজা", "/FUZZ", mapOf("-ac" to "", "-t §" to "20")),
  FfufProfile("ফাইল + এক্সটেনশন", "/FUZZ", mapOf("-e §" to ".php,.html,.txt,.bak", "-ac" to "")),
  FfufProfile("রিকার্সিভ", "/FUZZ", mapOf("-recursion" to "", "-recursion-depth §" to "2")),
  FfufProfile("সাবডোমেইন / VHost", "/", mapOf("-H §" to "Host: FUZZ.example.com", "-ac" to "")),
  FfufProfile("GET প্যারামিটার", "/page?FUZZ=1", mapOf("-ac" to "")),
  FfufProfile("POST ডেটা", "/login", mapOf("-X §" to "POST", "-d §" to "user=admin&pass=FUZZ", "-H §" to "Content-Type: application/x-www-form-urlencoded", "-fc §" to "401")),
  FfufProfile("ধীর ও ভদ্র", "/FUZZ", mapOf("-t §" to "5", "-rate §" to "10", "-sa" to "")),
)
