package com.example.ui.screens

internal data class FfufHit(val input: String, val status: Int, val length: Long, val words: Long, val lines: Long, val ms: Long, val url: String, val redirect: String, val type: String, val scraper: String = "", val resultFile: String = "")

private val ansi = Regex("\u001B\\[[0-9;]*[A-Za-z]")
internal fun ffufClean(line: String) = line.replace(ansi, "")

private fun jsonText(json: String, key: String): String =
  Regex("\"$key\":\"((?:\\\\.|[^\"\\\\])*)\"").find(json)?.groupValues?.get(1).orEmpty()
    .replace("\\u0026", "&").replace("\\u003c", "<").replace("\\u003e", ">").replace("\\/", "/").replace("\\\"", "\"").replace("\\\\", "\\")

private fun jsonNumber(json: String, key: String): Long =
  Regex("\"$key\":(\\d+)").find(json)?.groupValues?.get(1)?.toLongOrNull() ?: 0

/** One line of `ffuf -json`; [decode] turns the base64 words back into text. */
internal fun parseFfufHit(line: String, decode: (String) -> String): FfufHit? {
  val start = line.indexOf("{\"input\":{")
  if (start < 0) return null
  val json = line.substring(start)
  val inputs = json.substringAfter("{\"input\":{").substringBefore('}')
  val words = Regex("\"([^\"]+)\":\"([^\"]*)\"").findAll(inputs).filter { it.groupValues[1] != "FFUFHASH" }
    .joinToString("  ") { runCatching { decode(it.groupValues[2]) }.getOrDefault(it.groupValues[2]) }
  return FfufHit(words, jsonNumber(json, "status").toInt(), jsonNumber(json, "length"), jsonNumber(json, "words"),
    jsonNumber(json, "lines"), jsonNumber(json, "duration") / 1_000_000, jsonText(json, "url"), jsonText(json, "redirectlocation"), jsonText(json, "content-type"),
    Regex("\"scraper\":\\{(.*?)\\},\"resultfile\"").find(json)?.groupValues?.get(1).orEmpty(), jsonText(json, "resultfile"))
}

internal fun ffufCsv(hits: List<FfufHit>): String {
  fun cell(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
  return "input,status,size,words,lines,ms,url,redirect,type,scraper,resultfile\n" + hits.joinToString("\n") {
    listOf(cell(it.input), it.status, it.length, it.words, it.lines, it.ms, cell(it.url), cell(it.redirect), cell(it.type), cell(it.scraper), cell(it.resultFile)).joinToString(",")
  }
}

/** Splits "-w path:KEY" into the keyword, FUZZ when none is given. */
private fun keywordOf(list: String) = list.substringAfterLast(':', "").takeIf { ':' in list && it.isNotEmpty() && '/' !in it } ?: "FUZZ"

/** Why ffuf would refuse these arguments, as Bangla to English; null when they look fine. */
internal fun ffufProblem(args: List<String>): Pair<String, String>? {
  if ("-V" in args || "-search" in args || "-config" in args) return null
  val lists = args.indices.filter { args[it] == "-w" && it + 1 < args.size }.map { args[it + 1] }
  if ("-u" !in args && "-request" !in args) return "টার্গেট URL লিখুন।" to "Enter a target URL."
  if (lists.isEmpty() && "-input-cmd" !in args) return "অন্তত একটা শব্দতালিকা বাছুন।" to "Choose at least one word list."
  if ("-request" in args || "sniper" in args || "-input-cmd" in args) return null
  val rest = args.filterIndexed { i, _ -> i == 0 || args[i - 1] != "-w" }
  lists.map { keywordOf(it) }.forEach { key ->
    if (rest.none { key in it }) return "$key লেখাটা URL, হেডার বা ডেটার কোথাও দিন।" to "Put $key in the URL, a header or the data."
  }
  val url = args.getOrNull(args.indexOf("-u") + 1).orEmpty()
  if ("-recursion" in args && !url.endsWith("FUZZ")) return "রিকার্সনের জন্য URL-এর শেষে FUZZ থাকতে হবে।" to "Recursion needs a URL ending in FUZZ."
  args.indices.filter { args[it] == "-X" && it + 1 < args.size }.map { args[it + 1] }.forEach {
    if (!Regex("^[A-Za-z]+$").matches(it)) return "-X একটা HTTP মেথড (GET, POST...) হতে হবে, \"$it\" না।" to "-X must be an HTTP method (GET, POST...), not \"$it\"."
  }
  args.indices.filter { args[it] == "-H" && it + 1 < args.size }.map { args[it + 1] }.forEach {
    if (':' !in it) return "-H এর ফরম্যাট \"Header: value\", \"$it\" না।" to "-H must be \"Header: value\", not \"$it\"."
  }
  return null
}
