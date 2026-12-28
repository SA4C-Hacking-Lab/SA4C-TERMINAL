package com.example.ui.screens

/** One sqlmap option. "§" in the flag is the typed value; "?" after it makes the value optional. */
internal class SqlmapOption(val flag: String, val mark: String, val bn: String, val en: String) {
  val needsValue = "§" in flag
  val optional = "?" in mark
}

private fun group(lines: String) =
  lines.trimIndent().lines().map { it.split(";").let { p -> SqlmapOption(p[0], p[1], p[2], p[3]) } }

internal val sqlmapGroups: List<Pair<String, List<SqlmapOption>>> =
  listOf(
    "Target / Request" to group("""
      -u §;;টার্গেট URL (প্যারামিটারসহ);Target URL (with a parameter)
      --data §;;POST ডেটা;POST data
      --cookie §;;কুকি;Cookie header
      -H §;;অতিরিক্ত হেডার;Extra header
      --random-agent;;এলোমেলো User-Agent;Random User-Agent
      --proxy §;;প্রক্সি (http://host:port);Proxy (http://host:port)
      --tor;;Tor দিয়ে পাঠাও;Route through Tor
      --check-tor;;Tor ঠিকমতো কাজ করছে কিনা দেখো;Verify Tor is working
      --delay §;;অনুরোধের মধ্যে বিরতি (সেকেন্ড);Delay between requests (s)
      --timeout §;;টাইমআউট (সেকেন্ড);Timeout (s)
      --retries §;;ব্যর্থ হলে পুনঃচেষ্টা;Retries on failure
    """),
    "Injection" to group("""
      -p §;;শুধু এই প্যারামিটার টেস্ট করো;Test only this parameter
      --dbms §;;ডাটাবেস টাইপ ধরে নাও (mysql, mssql...);Assume this DBMS
      --os §;;অপারেটিং সিস্টেম ধরে নাও;Assume this OS
      --technique §;;ইনজেকশন পদ্ধতি (B E U S T Q);Injection technique(s) (B E U S T Q)
      --level §;;পরীক্ষার মাত্রা ১-৫;Test level 1-5
      --risk §;;ঝুঁকির মাত্রা ১-৩;Risk level 1-3
      --string §;;সত্য-উত্তরে এই লেখা থাকে;String present on TRUE response
      --not-string §;;মিথ্যা-উত্তরে এই লেখা থাকে;String present on FALSE response
      --regexp §;;সত্য-উত্তরের regexp;Regexp matching TRUE response
      --code §;;সত্য-উত্তরের HTTP কোড;HTTP code matching TRUE response
    """),
    "Enumeration" to group("""
      --dbs;;সব ডাটাবেসের তালিকা;List databases
      --tables;;টেবিলের তালিকা;List tables
      --columns;;কলামের তালিকা;List columns
      --dump;;টেবিলের ডেটা বের করো;Dump table data
      --dump-all;;সব ডাটাবেসের ডেটা বের করো;Dump all databases
      --count;;সারির সংখ্যা;Row count
      --schema;;পুরো স্কিমা;Full schema
      -D §;;নির্দিষ্ট ডাটাবেস;Specific database
      -T §;;নির্দিষ্ট টেবিল;Specific table
      -C §;;নির্দিষ্ট কলাম;Specific column(s)
      --current-user;;বর্তমান DB ব্যবহারকারী;Current DB user
      --current-db;;বর্তমান ডাটাবেস;Current database
      --passwords;;ব্যবহারকারীর পাসওয়ার্ড হ্যাশ;User password hashes
      --privileges;;ব্যবহারকারীর অনুমতি;User privileges
      --roles;;ব্যবহারকারীর রোল;Database user roles
      --is-dba;;DBA কিনা দেখো;Check if current user is DBA
    """),
    "General" to group("""
      --batch;;সব প্রশ্নে ডিফল্ট উত্তর (ইন্টারঅ্যাকশন ছাড়া চলবে);Never ask, use defaults (non-interactive)
      --threads §;;সমান্তরাল থ্রেড (সর্বোচ্চ ১০);Parallel threads (max 10)
      --tamper §;;Tamper script(s), কমা দিয়ে;Tamper script(s), comma-separated
      --skip-waf;;WAF/IPS শনাক্তকরণ বাদ দাও;Skip WAF/IPS detection heuristics
      --flush-session;;পুরোনো সেশন মুছে নতুন করে শুরু করো;Ignore saved session, start fresh
      --fresh-queries;;সংরক্ষিত প্রশ্নের উত্তর ব্যবহার কোরো না;Ignore cached query results
      --forms;;পেজের ফর্মও পরীক্ষা করো;Parse and test forms on the page
      --crawl §;;এই গভীরতা পর্যন্ত সাইট ঘুরে দেখো;Crawl the site to this depth
    """),
    "Output" to group("""
      -v§;?;বিস্তারিত লগ (মান 0-6);Verbosity level (0-6)
      --output-dir §;;ফলাফলের ফোল্ডার;Output directory
    """),
  )

/** A few ready-made starting points; "" keeps --batch off so sqlmap can still ask questions. */
internal val sqlmapProfiles: List<Pair<String, String>> =
  listOf(
    "Quick test" to "--batch",
    "Fingerprint only" to "--batch --banner --current-user --current-db",
    "Enumerate databases" to "--batch --dbs",
    "Enumerate everything (no dump)" to "--batch --dbs --tables --columns",
    "Dump current database" to "--batch --current-db --dump",
    "Thorough (risk 3, level 5)" to "--batch --risk 3 --level 5",
    "Forms crawl" to "--batch --forms --crawl 2",
  )

/** Why sqlmap would refuse to run with no target, as Bangla/English; null when fine. */
internal fun sqlmapProblem(args: List<String>, hasTarget: Boolean): Pair<String, String>? {
  val noTargetNeeded = listOf("-h", "-hh", "--version", "--wizard", "--update", "--list-tampers")
  return when {
    !hasTarget && args.none { a -> noTargetNeeded.any { a == it } } ->
      "উপরে টার্গেট URL লিখুন (-u), বা POST ডেটা/রিকোয়েস্ট ফাইল দিন।" to
        "Enter a target URL (-u) above, or provide POST data / a request file."
    else -> null
  }
}
