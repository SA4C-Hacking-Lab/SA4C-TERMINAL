package com.example.ui.screens

/** One nmap option. "§" in the flag is the typed value; "?" after it makes the value optional. */
internal class NmapOption(val flag: String, val mark: String, val bn: String, val en: String) {
  val needsValue = "§" in flag
  val optional = "?" in mark
  val root = "R" in mark
}

private fun group(lines: String) =
  lines.trimIndent().lines().map { it.split(";").let { p -> NmapOption(p[0], p[1], p[2], p[3]) } }

internal val nmapGroups: List<Pair<String, List<NmapOption>>> =
  listOf(
    "Scan" to group("""
      -sS;R;SYN স্ক্যান;TCP SYN scan
      -sT;;TCP কানেক্ট স্ক্যান;TCP connect scan
      -sU;R;UDP স্ক্যান;UDP scan
      -sA;R;ACK স্ক্যান;ACK scan
      -sW;R;Window স্ক্যান;Window scan
      -sM;R;Maimon স্ক্যান;Maimon scan
      -sN;R;Null স্ক্যান;Null scan
      -sF;R;FIN স্ক্যান;FIN scan
      -sX;R;Xmas স্ক্যান;Xmas scan
      --scanflags §;R;নিজের TCP ফ্ল্যাগ;Custom TCP flags
      -sI §;R;Idle স্ক্যান (zombie হোস্ট);Idle scan (zombie host)
      -sY;R;SCTP INIT স্ক্যান;SCTP INIT scan
      -sZ;R;SCTP COOKIE-ECHO;SCTP COOKIE-ECHO scan
      -sO;R;IP প্রোটোকল স্ক্যান;IP protocol scan
      -b §;;FTP bounce (relay);FTP bounce (relay)
      -A;;আক্রমণাত্মক: সব শনাক্তকরণ;Aggressive: all detection
    """),
    "Ping" to group("""
      -sL;;শুধু তালিকা;List only
      -sn;;পোর্ট স্ক্যান ছাড়া ডিভাইস খোঁজা;Host discovery only
      -Pn;;Ping না করে স্ক্যান;Skip discovery
      -PS§;R?;TCP SYN ping (পোর্ট);TCP SYN ping
      -PA§;R?;TCP ACK ping;TCP ACK ping
      -PU§;R?;UDP ping;UDP ping
      -PY§;R?;SCTP ping;SCTP ping
      -PE;R;ICMP echo;ICMP echo
      -PP;R;ICMP timestamp;ICMP timestamp
      -PM;R;ICMP netmask;ICMP netmask
      -PO§;R?;IP প্রোটোকল ping;IP protocol ping
      -PR;R;ARP ping;ARP ping
      --disable-arp-ping;;ARP ping বন্ধ;No ARP ping
      --discovery-ignore-rst;;RST উপেক্ষা;Ignore RST in discovery
      --traceroute;R;রুট ট্রেস;Traceroute
    """),
    "Ports" to group("""
      -p §;;পোর্ট (22,80 বা 1-65535);Ports
      --exclude-ports §;;বাদ দেওয়া পোর্ট;Exclude ports
      -F;;দ্রুত (কম পোর্ট);Fast, fewer ports
      -r;;ক্রমানুসারে;Scan ports in order
      --top-ports §;;প্রচলিত N টি পোর্ট;Top N ports
      --port-ratio §;;প্রচলনের অনুপাত;Port ratio
    """),
    "Service / OS" to group("""
      -sV;;সার্ভিস ভার্সন;Service versions
      --version-intensity §;;ভার্সন পরীক্ষার মাত্রা 0-9;Version intensity 0-9
      --version-light;;হালকা পরীক্ষা;Light version probes
      --version-all;;সব পরীক্ষা;All version probes
      --version-trace;;ভার্সন ডিবাগ;Version trace
      --allports;;কোনো পোর্ট বাদ নয়;Version-probe all ports
      -O;R;OS শনাক্ত;OS detection
      --osscan-limit;R;সম্ভাব্য হোস্টে সীমিত;Limit OS detection
      --osscan-guess;R;অনুমান করো;Guess OS aggressively
      --max-os-tries §;R;OS চেষ্টার সংখ্যা;Max OS tries
    """),
    "Scripting" to group("""
      -sC;;ডিফল্ট স্ক্রিপ্ট;Default scripts
      --script §;;স্ক্রিপ্ট / বিভাগ;Scripts or categories
      --script-args §;;স্ক্রিপ্টের মান;Script arguments
      --script-args-file §;;মানের ফাইল;Arguments file
      --script-trace;;স্ক্রিপ্টের ডেটা দেখাও;Script trace
      --script-updatedb;;স্ক্রিপ্ট তালিকা হালনাগাদ;Update script database
      --script-help §;;স্ক্রিপ্টের সাহায্য;Script help
      --script-timeout §;;স্ক্রিপ্টের সময়সীমা;Script timeout
    """),
    "Target" to group("""
      -iL §;;টার্গেট তালিকার ফাইল;Targets from file
      -iR §;;এলোমেলো টার্গেট (সংখ্যা);Random targets
      --exclude §;;বাদ দেওয়া হোস্ট;Exclude hosts
      --excludefile §;;বাদের ফাইল;Exclude file
      -6;;IPv6;IPv6
      -n;;DNS খোঁজ বন্ধ;No DNS resolution
      -R;;সবসময় DNS;Always resolve
      --resolve-all;;সব IP স্ক্যান;Scan all resolved IPs
      --unique;;একই IP একবার;Each IP once
      --dns-servers §;;DNS সার্ভার;DNS servers
      --system-dns;;সিস্টেম DNS;System DNS
    """),
    "Timing" to group("""
      -T§;;গতি 0-5;Timing template 0-5
      --min-hostgroup §;;ন্যূনতম হোস্ট গ্রুপ;Min host group
      --max-hostgroup §;;সর্বোচ্চ হোস্ট গ্রুপ;Max host group
      --min-parallelism §;;ন্যূনতম সমান্তরাল;Min parallelism
      --max-parallelism §;;সর্বোচ্চ সমান্তরাল;Max parallelism
      --min-rtt-timeout §;;ন্যূনতম RTT;Min RTT timeout
      --max-rtt-timeout §;;সর্বোচ্চ RTT;Max RTT timeout
      --initial-rtt-timeout §;;প্রাথমিক RTT;Initial RTT timeout
      --max-retries §;;পুনঃচেষ্টা;Max retries
      --host-timeout §;;হোস্ট সময়সীমা;Host timeout
      --scan-delay §;;প্রোবের বিরতি;Scan delay
      --max-scan-delay §;;সর্বোচ্চ বিরতি;Max scan delay
      --min-rate §;;সেকেন্ডে ন্যূনতম প্যাকেট;Min packet rate
      --max-rate §;;সেকেন্ডে সর্বোচ্চ প্যাকেট;Max packet rate
      --defeat-rst-ratelimit;R;RST সীমা উপেক্ষা;Ignore RST rate limit
      --defeat-icmp-ratelimit;R;ICMP সীমা উপেক্ষা;Ignore ICMP rate limit
      --nsock-engine §;;nsock ইঞ্জিন;Nsock engine
    """),
    "Evasion / Source" to group("""
      -f;R;প্যাকেট খণ্ড করা;Fragment packets
      --mtu §;R;MTU;MTU
      -D §;R;ডিকয় ঠিকানা;Decoys
      -S §;R;উৎস ঠিকানা বদল;Spoof source address
      -e §;R;নেটওয়ার্ক ইন্টারফেস;Interface
      -g §;R;উৎস পোর্ট;Source port
      --proxies §;;প্রক্সি;Proxies
      --data §;R;নিজের hex ডেটা;Hex payload
      --data-string §;R;নিজের লেখা ডেটা;String payload
      --data-length §;R;অতিরিক্ত ডেটার দৈর্ঘ্য;Random payload length
      --ip-options §;R;IP অপশন;IP options
      --ttl §;R;TTL;TTL
      --spoof-mac §;R;MAC বদল;Spoof MAC
      --badsum;R;ভুল checksum;Bad checksum
      --adler32;R;SCTP Adler32;SCTP Adler32
    """),
    "Output / Other" to group("""
      -oN §;;সাধারণ ফাইলে সেভ;Save normal output
      -oS §;;script kiddie ফরম্যাট;Script kiddie output
      -oG §;;grep ফরম্যাট;Grepable output
      -oN §.nmap -oG §.gnmap;;সাধারণ ও grep দুই ফাইলে সেভ (নাম দিন);Save normal and grepable (basename)
      -oX §;;XML ফাইলে সেভ;Save XML output
      -v§;?;বিস্তারিত (মান: v বা vv);Verbose
      -d§;?;ডিবাগ (মান 1-9);Debug level
      --reason;;অবস্থার কারণ;Show reasons
      --open;;শুধু খোলা পোর্ট;Open ports only
      --packet-trace;;প্যাকেট ট্রেস;Packet trace
      --iflist;;ইন্টারফেস ও রুট;Interfaces and routes
      --append-output;;ফাইলে যোগ করো;Append to files
      --resume §;;থেমে যাওয়া স্ক্যান চালু;Resume scan
      --noninteractive;;কিবোর্ড ইনপুট বন্ধ;No runtime interaction
      --stylesheet §;;XSL স্টাইলশিট;XSL stylesheet
      --webxml;;Nmap.org স্টাইলশিট;Web stylesheet
      --no-stylesheet;;স্টাইলশিট ছাড়া;No stylesheet
      --send-eth;R;ইথারনেট ফ্রেমে পাঠাও;Send raw Ethernet
      --send-ip;R;IP প্যাকেটে পাঠাও;Send raw IP
      --datadir §;;ডেটা ফোল্ডার;Data directory
      --servicedb §;;সার্ভিস ডেটাবেস;Service database
      --versiondb §;;ভার্সন ডেটাবেস;Version database
      --release-memory;;শেষে মেমরি ছাড়ো;Release memory
      -V;;ভার্সন নম্বর;Nmap version
      -h;;সাহায্য;Help
    """),
  )

/** Zenmap's built-in profiles; "true" means root is needed. */
internal val nmapProfiles: List<Triple<String, String, Boolean>> =
  listOf(
    Triple("Intense scan", "-T4 -A -v", false),
    Triple("Intense + UDP", "-sS -sU -T4 -A -v", true),
    Triple("Intense, all TCP ports", "-p 1-65535 -T4 -A -v", false),
    Triple("Intense, no ping", "-T4 -A -v -Pn", false),
    Triple("Ping scan", "-sn", false),
    Triple("Quick scan", "-T4 -F", false),
    Triple("Quick scan plus", "-sV -T4 -O -F --version-light", true),
    Triple("Quick traceroute", "-sn --traceroute", true),
    Triple("Regular scan", "", false),
    Triple("Slow comprehensive", "-sS -sU -T4 -A -v -PE -PP -PS80,443 -PA3389 -PU40125 -PY -g 53 --script \"default or (discovery and safe)\"", true),
  )
