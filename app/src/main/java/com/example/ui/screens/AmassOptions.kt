package com.example.ui.screens

/** One amass option. "§" is the typed value; [many] repeats the flag for every line typed. */
internal class AmassOption(val flag: String, val bn: String, val en: String, val many: Boolean) {
  val needsValue = "§" in flag
}

private fun amassGroup(lines: String) = lines.trimIndent().lines().map {
  val p = it.split(";")
  AmassOption(p[0], p[1], p[2], p.getOrNull(3) == "many")
}

/** Every flag of amass enum v4.2.0 (-d is the domain field). */
internal val amassGroups: List<Pair<String, List<AmassOption>>> = listOf(
  "Mode" to amassGroup("""
    -passive;শুধু ডেটা সোর্স থেকে তথ্য নাও, DNS যাচাই নেই (দ্রুত ও নিরাপদ);Passive: data sources only, no DNS validation
    -active;সক্রিয় রিকন: TLS সার্টিফিকেট, zone transfer, ক্রলিং;Active recon: TLS certs, zone transfers, crawling
    -brute;ব্রুট-ফোর্স সাবডোমেইন খোঁজো;Brute-force subdomain enumeration
    -norecursive;ব্রুট-ফোর্সে রিকার্সন বন্ধ;Turn off recursive brute forcing
    -min-for-recursive §;রিকার্সনের আগে কতগুলো লেবেল লাগবে;Labels seen before recursive brute forcing
    -max-depth §;ব্রুট-ফোর্সে সর্বোচ্চ সাবডোমেইন লেবেল;Maximum subdomain labels for brute forcing
    -alts;পরিবর্তিত নাম তৈরি করো (dev1, dev-new ইত্যাদি);Generate altered names (dev1, dev-new, etc.)
    -noalts;পরিবর্তিত নাম বন্ধ;Disable name alterations
    -w §;ব্রুট-ফোর্সের শব্দতালিকা (পথ);Brute-force word list (path)
    -aw §;পরিবর্তনের শব্দতালিকা (পথ);Alteration word list (path)
  """),
  "Input" to amassGroup("""
    -d §;ডোমেইন (কমা দিয়ে একাধিক);Domains, comma-separated;many
    -df §;ডোমেইন তালিকার ফাইল;File of domain names
    -nf §;আগে থেকে জানা সাবডোমেইনের ফাইল;File of already-known subdomains
    -exclude §;বাদ দেওয়া ডেটা সোর্স (কমা দিয়ে);Data sources to exclude, comma-separated
    -include §;শুধু এই ডেটা সোর্স ব্যবহার করো (কমা দিয়ে);Use only these data sources, comma-separated
    -config §;কনফিগ ফাইল (INI);Configuration file (INI)
  """),
  "Network" to amassGroup("""
    -p §;পোর্ট (কমা দিয়ে, ডিফল্ট 443);Ports, comma-separated (default 443)
    -r §;পছন্দের DNS রিসলভার (কমা দিয়ে);Preferred DNS resolvers, comma-separated
    -rf §;রিসলভারের তালিকার ফাইল;File of preferred resolvers
    -timeout §;সর্বোচ্চ সময় (মিনিট);Maximum time to run (minutes)
    -dns-qps §;সেকেন্ডে সর্বোচ্চ DNS কোয়েরি;Maximum DNS queries per second
  """),
  "Show" to amassGroup("""
    -ip;আবিষ্কৃত নামের IP দেখাও;Show IPs of discovered names
    -ipv4;শুধু IPv4 দেখাও;Show only IPv4
    -ipv6;শুধু IPv6 দেখাও;Show only IPv6
    -src;কোন সোর্স থেকে এলো তা দেখাও;Show which data source found each name
    -include-unresolvable;রিসলভ না হওয়া নামও দেখাও;Also show unresolvable names
    -v;ডিবাগ তথ্যসহ;Verbose status/debug info
  """),
  "Output" to amassGroup("""
    -o §;টেক্সট ফাইলে ফলাফল;Save results to a text file
    -oA §;সব ফরম্যাটে সেভের জন্য প্রিফিক্স;Prefix to save all output formats
    -log §;এরর লগ ফাইল;Error log file
    -nocolor;রঙ বন্ধ;Disable colorized output
    -silent;চলাকালীন কিছু দেখাবে না;Show nothing while running
  """),
)

/** Name, Bangla label, suggested options. */
internal class AmassProfile(val name: String, val options: Map<String, String>)

internal val amassProfiles = listOf(
  AmassProfile("পাসিভ (দ্রুত, নিরাপদ)", mapOf("-passive" to "", "-src" to "")),
  AmassProfile("সাধারণ (DNS যাচাইসহ)", mapOf("-ip" to "", "-src" to "")),
  AmassProfile("ব্রুট-ফোর্স", mapOf("-brute" to "", "-min-for-recursive §" to "2", "-ip" to "")),
  AmassProfile("সক্রিয় + ব্রুট-ফোর্স (জোরালো)", mapOf("-active" to "", "-brute" to "", "-ip" to "", "-src" to "", "-p §" to "80,443,8080")),
  AmassProfile("ধীর ও ভদ্র", mapOf("-passive" to "", "-dns-qps §" to "20")),
)
