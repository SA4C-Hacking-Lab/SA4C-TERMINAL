package com.example.ui.screens

/** One amass flag. kind: "" switch, t text, n number, m one per line, f file, fm files (flag repeated), d folder. */
internal class AmassOption(val flag: String, val kind: String, val bn: String, val en: String)

private fun amassGroup(lines: String) = lines.trimIndent().lines().map {
  val p = it.split(";")
  AmassOption(p[0], p[1], p[2], p[3])
}

/** Every flag of `amass enum` v4.2.0 (-d is the domain field). */
internal val amassEnumGroups: List<Pair<String, List<AmassOption>>> = listOf(
  "Mode" to amassGroup("""
    -active;;জোন ট্রান্সফার ও সার্টিফিকেট থেকে নাম নাও (টার্গেটে সরাসরি যোগাযোগ);Zone transfers and certificate grabs
    -passive;;প্যাসিভ (পুরোনো ফ্ল্যাগ, এটাই ডিফল্ট);Passive (deprecated, default)
    -brute;;ব্রুট ফোর্স;Brute forcing
    -alts;;নামের রূপভেদ বানাও;Name alterations
    -norecursive;;রিকার্সিভ ব্রুট ফোর্স বন্ধ;No recursive brute forcing
    -list;;সব ডেটা সোর্সের তালিকা দেখাও;List data sources
  """),
  "Scope" to amassGroup("""
    -df;fm;রুট ডোমেইনের ফাইল;Root domain files
    -nf;fm;আগে জানা সাবডোমেইনের ফাইল;Known names files
    -bl;m;বাদ দেওয়ার সাবডোমেইন;Blacklisted names
    -blf;f;বাদ দেওয়ার তালিকার ফাইল;Blacklist file
    -addr;m;IP বা রেঞ্জ;IPs and ranges
    -asn;m;ASN নম্বর;ASNs
    -cidr;m;CIDR;CIDRs
    -p;m;পোর্ট (ডিফল্ট 80, 443);Ports
    -iface;t;নেটওয়ার্ক ইন্টারফেস;Network interface
  """),
  "Brute" to amassGroup("""
    -w;fm;ব্রুট ফোর্স শব্দতালিকা;Brute wordlists
    -wm;m;hashcat ধরনের মাস্ক;Brute masks
    -aw;fm;রূপভেদের শব্দতালিকা;Alteration wordlists
    -awm;m;রূপভেদের মাস্ক;Alteration masks
    -max-depth;n;সাবডোমেইনের সর্বোচ্চ স্তর;Max label depth
    -min-for-recursive;n;কতটা পেলে রিকার্সিভ শুরু;Min for recursive
  """),
  "Sources" to amassGroup("""
    -include;m;শুধু এই সোর্সগুলো;Include sources
    -exclude;m;এই সোর্স বাদ;Exclude sources
    -if;f;নেওয়ার সোর্সের ফাইল;Include file
    -ef;f;বাদের সোর্সের ফাইল;Exclude file
    -scripts;d;ADS স্ক্রিপ্টের ফোল্ডার;Scripts folder
  """),
  "DNS" to amassGroup("""
    -r;m;সাধারণ রিজলভার IP;Untrusted resolvers
    -rf;fm;সাধারণ রিজলভারের ফাইল;Resolver files
    -tr;m;বিশ্বস্ত রিজলভার IP (v4.2.0 এটাকে -r এর মতোই ধরে);Trusted resolvers (v4.2.0 treats as -r)
    -trf;fm;বিশ্বস্ত রিজলভারের ফাইল;Trusted resolver files
    -dns-qps;n;সেকেন্ডে মোট DNS কোয়েরি;Total DNS queries per second
    -max-dns-queries;n;পুরোনো ফ্ল্যাগ, -dns-qps এর মতো;Deprecated, same as -dns-qps
    -rqps;n;প্রতি সাধারণ রিজলভারে কোয়েরি;QPS per untrusted resolver
    -trqps;n;প্রতি বিশ্বস্ত রিজলভারে কোয়েরি;QPS per trusted resolver
    -timeout;n;কত মিনিট পরে থামবে;Timeout in minutes
  """),
  "Output" to amassGroup("""
    -o;t;আউটপুট টেক্সট ফাইল;Text output file
    -oA;t;সব আউটপুট ফাইলের নামের শুরু;Output path prefix
    -dir;d;ডেটা ও আউটপুট ফোল্ডার;Output folder
    -log;t;এররের লগ ফাইল;Error log file
    -config;f;YAML কনফিগ (API key এখানে);YAML config file
    -v;;বিস্তারিত তথ্য;Verbose
    -demo;;আউটপুট আড়াল করে দেখাও;Censor output
    -silent;;কোনো আউটপুট দেখাবে না;No output
    -nocolor;;রং বন্ধ (অ্যাপ নিজেই দেয়);No color (added by the app)
    -h;;সাহায্য;Help
  """),
)

/** Every flag of `amass intel` v4.2.0 (-d is the domain field). */
internal val amassIntelGroups: List<Pair<String, List<AmassOption>>> = listOf(
  "Search" to amassGroup("""
    -org;t;প্রতিষ্ঠানের নাম দিয়ে ASN খোঁজো;Search AS descriptions
    -whois;;ডোমেইনগুলো রিভার্স whois করো;Reverse whois
    -active;;সার্টিফিকেট থেকে নাম নাও;Certificate grabs
    -list;;সোর্সের তালিকা;List sources
    -addr;m;IP বা রেঞ্জ;IPs and ranges
    -asn;m;ASN নম্বর;ASNs
    -cidr;m;CIDR;CIDRs
    -p;m;পোর্ট;Ports
    -df;fm;রুট ডোমেইনের ফাইল;Root domain files
  """),
  "Sources" to amassGroup("""
    -include;m;শুধু এই সোর্সগুলো;Include sources
    -exclude;m;এই সোর্স বাদ;Exclude sources
    -if;f;নেওয়ার সোর্সের ফাইল;Include file
    -ef;f;বাদের সোর্সের ফাইল;Exclude file
  """),
  "DNS" to amassGroup("""
    -r;m;পছন্দের রিজলভার IP;Preferred resolvers
    -rf;fm;রিজলভারের ফাইল;Resolver files
    -max-dns-queries;n;একসাথে সর্বোচ্চ DNS কোয়েরি;Max concurrent queries
    -timeout;n;কত মিনিট পরে থামবে;Timeout in minutes
  """),
  "Output" to amassGroup("""
    -ip;;IP ঠিকানা দেখাও;Show IPs
    -ipv4;;শুধু IPv4;Show IPv4
    -ipv6;;শুধু IPv6;Show IPv6
    -demo;;আউটপুট আড়াল করে দেখাও;Censor output
    -o;t;আউটপুট টেক্সট ফাইল;Text output file
    -dir;d;আউটপুট ফোল্ডার;Output folder
    -log;t;লগ ফাইল;Log file
    -config;f;YAML কনফিগ;YAML config file
    -v;;বিস্তারিত তথ্য;Verbose
    -h;;সাহায্য (-help একই);Help (same as -help)
  """),
)

internal class AmassProfile(val name: String, val options: Map<String, String>)

internal val amassProfiles = listOf(
  AmassProfile("প্যাসিভ", mapOf("-timeout" to "10")),
  AmassProfile("অ্যাক্টিভ", mapOf("-active" to "", "-timeout" to "20")),
  AmassProfile("ব্রুট + রূপভেদ", mapOf("-brute" to "", "-alts" to "", "-timeout" to "30")),
  AmassProfile("ধীর ও ভদ্র", mapOf("-dns-qps" to "20", "-timeout" to "30")),
)

internal fun amassWords(text: String) = Regex("\"([^\"]*)\"|'([^']*)'|(\\S+)").findAll(text)
  .map { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty() }.toList()

internal fun amassQuoted(a: String) =
  if (a.isNotEmpty() && a.none { it.isWhitespace() || it == '&' || it == '?' }) a else if ('"' in a) "'$a'" else "\"$a\""

/** One line of amass output. Relations look like "a (FQDN) --> a_record --> 1.2.3.4 (IPAddress)". */
internal data class AmassRow(val name: String, val type: String, val relation: String, val target: String, val targetType: String) {
  fun text() = if (relation.isEmpty()) name else "$name ($type) --> $relation --> $target ($targetType)"
}

private val amassAnsi = Regex("\u001B\\[[0-9;]*[A-Za-z]")
private val amassRelation = Regex("^(.+?) \\((\\w+)\\) --> (\\w+) --> (.+?) \\((\\w+)\\)$")
private val amassName = Regex("^([A-Za-z0-9_*-]+\\.)+[A-Za-z-]{2,}( [0-9a-fA-F.:,]+)?$")

internal fun amassClean(line: String) = line.replace(amassAnsi, "").trim()

internal fun parseAmassRow(line: String): AmassRow? {
  amassRelation.find(line)?.let { m ->
    val g = m.groupValues
    return AmassRow(g[1], g[2], g[3], g[4], g[5])
  }
  if (!amassName.matches(line) && !line.startsWith("ASN:")) return null
  return AmassRow(line, if (line.startsWith("ASN:")) "ASN" else "Name", "", "", "")
}

internal fun amassCsv(rows: List<AmassRow>): String {
  fun cell(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
  return "name,type,relation,target,target_type\n" + rows.joinToString("\n") {
    listOf(it.name, it.type, it.relation, it.target, it.targetType).joinToString(",") { v -> cell(v) }
  }
}

/** Why amass would refuse these arguments, as Bangla to English; null when they look fine. */
internal fun amassProblem(args: List<String>): Pair<String, String>? {
  if (listOf("-h", "-help", "-version", "-list").any { it in args }) return null
  if (args.firstOrNull() == "enum") {
    if ("-d" !in args && "-df" !in args && "-config" !in args) return "ডোমেইন লিখুন।" to "Enter a domain."
    if ("-brute" !in args && ("-w" in args || "-wm" in args)) return "শব্দতালিকা ব্যবহার করতে -brute চালু করুন।" to "Turn on -brute to use wordlists."
    if ("-alts" !in args && ("-aw" in args || "-awm" in args)) return "রূপভেদের জন্য -alts চালু করুন।" to "Turn on -alts."
  }
  if (args.firstOrNull() == "intel") {
    if (listOf("-d", "-df", "-org", "-addr", "-asn", "-cidr", "-config").none { it in args })
      return "ডোমেইন, প্রতিষ্ঠান, ASN, IP বা CIDR দিন।" to "Give a domain, organisation, ASN, IP or CIDR."
    if ("-whois" in args && "-d" !in args && "-df" !in args) return "-whois এর জন্য ডোমেইন দিন।" to "-whois needs a domain."
  }
  return null
}
