package com.example.ui.screens

/** The module tree msfconsole organizes modules under; `use <kind>/<module>`. */
internal val msfModuleKinds = listOf("exploit", "auxiliary", "post", "payload")

/** A few ready-made search terms, Bangla label to the term msfconsole's `search` takes. */
internal val msfSearchPresets = listOf(
  "SMB" to "smb",
  "ওয়েব (HTTP)" to "http",
  "FTP" to "ftp",
  "SSH" to "ssh",
  "স্ক্যানার (auxiliary)" to "type:auxiliary scanner",
  "Windows" to "platform:windows",
  "Linux" to "platform:linux",
)

/** Common extra SET values someone running a module from the phone will usually want. */
internal val msfQuickSets = listOf(
  "RHOSTS" to "টার্গেট হোস্ট/আইপি",
  "RPORT" to "টার্গেট পোর্ট",
  "LHOST" to "নিজের (লিসেনার) আইপি",
  "LPORT" to "নিজের (লিসেনার) পোর্ট",
  "TARGETURI" to "ওয়েব পাথ",
  "PAYLOAD" to "পেলোড (Payloads ট্যাব থেকে বেছে নিন)",
  "TARGET" to "টার্গেট ইনডেক্স (Targets ট্যাব থেকে বেছে নিন)",
)

/** Why this run should not be sent yet, as Bangla/English; null when it looks fine. */
internal fun msfProblem(moduleKind: String, module: String, options: List<MsfOption>, sets: Map<String, String>, action: String): Pair<String, String>? {
  if (module.isBlank()) return "আগে সার্চ করে একটা মডিউল বেছে নিন।" to "Search and pick a module first."
  if (action == "options") return null
  val missing = options.filter { it.required && it.current.isBlank() && sets[it.name].isNullOrBlank() }
  if (missing.isNotEmpty()) return "আগে লিখুন: " + missing.joinToString(", ") { it.name } to "Set these first: " + missing.joinToString(", ") { it.name }
  if (moduleKind == "exploit" && action == "run" && (sets["LHOST"].isNullOrBlank() && options.none { it.name == "LHOST" && it.current.isNotBlank() }))
    return "LHOST (নিজের আইপি) দরকার হতে পারে — রিভার্স পেলোডে অবশ্যই লাগবে।" to "LHOST (your own IP) may be needed — required for reverse payloads."
  return null
}
