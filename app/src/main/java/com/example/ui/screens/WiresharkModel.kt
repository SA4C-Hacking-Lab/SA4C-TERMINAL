package com.example.ui.screens

/** One tshark option. kind: "" switch, t text, m one per line, f file, c choice from [choices]. */
internal class WsOption(val flag: String, val kind: String, val bn: String, val en: String, val choices: List<String>)

private fun wsGroup(lines: String) = lines.trimIndent().lines().map {
  val p = it.split(";")
  WsOption(p[0], p[1], p[2], p[3], p.getOrNull(4)?.split("|").orEmpty())
}

/** The options of tshark's own usage text (-r is the file button, -Y the filter box). */
internal val wsGroups: List<Pair<String, List<WsOption>>> = listOf(
  "Capture" to wsGroup("""
    -i;m;ইন্টারফেস (root লাগে);Interface (needs root)
    -f;t;ক্যাপচার ফিল্টার;Capture filter
    -s;t;প্যাকেটের কতটুকু নেবে;Snapshot length
    -p;;promiscuous মোড বন্ধ;No promiscuous mode
    -I;;মনিটর মোড;Monitor mode
    -B;t;বাফার সাইজ (MB);Buffer size
    -y;t;লিংক টাইপ;Link layer type
    --time-stamp-type;t;টাইমস্ট্যাম্প পদ্ধতি;Timestamp method
    -D;;ইন্টারফেসের তালিকা;List interfaces
    -L;;লিংক টাইপের তালিকা;List link types
    --list-time-stamp-types;;টাইমস্ট্যাম্প ধরনের তালিকা;List timestamp types
    --update-interval;t;আপডেটের বিরতি (ms);Update interval
    -A;t;RPCAP user:password;RPCAP authentication
  """),
  "Stop" to wsGroup("""
    -c;t;কত প্যাকেট পরে থামবে;Stop after n packets
    -a;m;থামার শর্ত (duration:, filesize:, files:, packets:);Autostop conditions
    -b;m;রিং বাফার (duration:, filesize:, files:, packets:, interval:, printname:);Ring buffer
  """),
  "Process" to wsGroup("""
    -2;;দুই দফায় বিশ্লেষণ;Two-pass analysis
    -M;t;কত প্যাকেট পরে সেশন রিসেট;Session auto reset
    -R;t;রিড ফিল্টার (-2 লাগে);Read filter (needs -2)
    -n;;নাম রিজলভ বন্ধ;No name resolution
    -N;t;কোন নাম রিজলভ হবে (mtndsNvg);Name resolve flags
    -d;m;Decode As (যেমন tcp.port==8888,http);Decode as
    -H;f;hosts ফাইল;Hosts file
    --enable-protocol;m;প্রোটোকল চালু;Enable protocol
    --disable-protocol;m;প্রোটোকল বন্ধ;Disable protocol
    --only-protocols;t;শুধু এই প্রোটোকল;Only protocols
    --disable-all-protocols;;সব প্রোটোকল বন্ধ;Disable all
    --enable-heuristic;m;হিউরিস্টিক চালু;Enable heuristic
    --disable-heuristic;m;হিউরিস্টিক বন্ধ;Disable heuristic
  """),
  "Output" to wsGroup("""
    -w;t;ফাইলে লেখো (যেমন /sdcard/out.pcapng);Write packets to file
    -F;c;ফাইলের ধরন;Output file type;pcapng|pcap|nsecpcap
    --capture-comment;t;ফাইলে মন্তব্য;Capture comment
    -C;t;কনফিগ প্রোফাইল;Config profile
    --global-profile;;গ্লোবাল প্রোফাইল;Global profile
    -V;;সম্পূর্ণ প্যাকেট ট্রি;Packet details
    -O;t;শুধু এই প্রোটোকলের বিস্তারিত;Details of protocols
    -P;;লেখার সময় সারাংশও দেখাও;Print summary
    -S;t;প্যাকেটের মাঝের বিভাজক;Packet separator
    -x;;Hex ও ASCII;Hex dump
    --hexdump;c;hexdump ধরন;Hexdump option;all|frames|ascii|delimit|noascii|help
    -T;c;আউটপুট ফরম্যাট;Output format;text|fields|json|jsonraw|ek|pdml|psml|ps|tabs
    -j;t;প্রোটোকল ফিল্টার;Layer filter
    -J;t;টপ লেভেল প্রোটোকল ফিল্টার;Top level filter
    -e;m;ফিল্ড (-T fields);Fields
    -E;m;ফিল্ড সেটিং (header=y, separator=, ...);Field options
    -t;c;সময়ের ফরম্যাট;Time format;a|ad|adoy|d|dd|e|r|u|ud|udoy
    -u;c;সেকেন্ডের ফরম্যাট;Seconds format;s|hms
    -l;;প্রতি প্যাকেটে flush;Flush each packet
    -q;;কম আউটপুট;Quiet
    -Q;;শুধু এরর;Only errors
    -g;;গ্রুপ রিড অনুমতি;Group read access
    -W;c;অতিরিক্ত তথ্য সেভ;Save extra info;n
    -X;m;এক্সটেনশন key:value;eXtension options
    -U;t;PDU এক্সপোর্ট;Export PDUs tap
    -z;m;পরিসংখ্যান;Statistics
    --export-objects;m;ফাইল বের করো (protocol,ফোল্ডার);Export objects
    --export-tls-session-keys;t;TLS সেশন কী ফাইল;Export TLS keys
    --color;;রঙিন আউটপুট;Color
    --no-duplicate-keys;;JSON-এ ডুপ্লিকেট কী একত্র;Merge JSON keys
    --elastic-mapping-filter;t;Elastic ম্যাপিং ফিল্টার;Elastic mapping filter
    --temp-dir;t;অস্থায়ী ফোল্ডার;Temp directory
    --compress;t;কমপ্রেস ধরন;Compression type
  """),
  "Other" to wsGroup("""
    -o;m;প্রেফারেন্স name:value;Preference override
    -K;f;Kerberos keytab;Keytab file
    -G;c;রিপোর্ট;Reports;fields|protocols|values|decodes|defaultprefs|currentprefs|folders|help
    --print-timers;;সময়ের হিসাব;Print timers
    --selected-frame;t;নির্বাচিত ফ্রেম (-2 সহ);Selected frame
    -h;;সাহায্য;Help
    -v;;ভার্সন;Version
  """),
)

internal val wsFilters = listOf("", "http", "http.request", "dns", "tls", "tls.handshake", "tcp", "udp", "icmp", "arp", "tcp.analysis.flags", "ftp")

internal val wsStats = listOf(
  "প্রোটোকল স্তর" to "io,phs", "IP কথোপকথন" to "conv,ip", "TCP কথোপকথন" to "conv,tcp", "UDP কথোপকথন" to "conv,udp",
  "IP ঠিকানা" to "endpoints,ip", "HTTP" to "http,tree", "HTTP রিকোয়েস্ট" to "http_req,tree", "DNS" to "dns,tree",
  "প্যাকেট সাইজ" to "plen,tree", "সময় গ্রাফ" to "io,stat,1", "সতর্কতা" to "expert",
)

internal data class WsPacket(val no: Int, val time: String, val source: String, val destination: String, val protocol: String, val length: String, val info: String)

/** Columns are set by hand so that the output does not change between tshark versions. */
internal const val WS_COLUMNS = "gui.column.format:\"No.\",\"%m\",\"Time\",\"%t\",\"Source\",\"%s\",\"Destination\",\"%d\",\"Protocol\",\"%p\",\"Length\",\"%L\",\"Info\",\"%i\""

internal fun parseWsPacket(line: String): WsPacket? {
  val p = line.split('\t').map { it.trim() }.filter { it != "→" && it != "←" && it.isNotEmpty() }
  val no = p.firstOrNull()?.toIntOrNull() ?: return null
  return if (p.size >= 7) WsPacket(no, p[1], p[2], p[3], p[4], p[5], p.drop(6).joinToString(" "))
  else WsPacket(no, p.getOrElse(1) { "" }, "", "", "", "", p.drop(2).joinToString("  "))
}
