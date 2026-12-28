package com.example.ui.screens

// Plain Kotlin only. Unlike nmap, sqlmap has no machine-readable (XML) report format, so
// results come from scanning its human-readable log for the lines it always prints in the
// same shape. This is necessarily lighter than NmapModel's XML parse: it surfaces the facts
// sqlmap states plainly (DBMS, current user/db, database and table names, dumped blocks) and
// leaves the full detail in the Output tab, rather than trying to reconstruct a structured
// table of dumped rows.

internal data class SqlmapTableDump(val database: String, val table: String, val block: String)

internal data class SqlmapScan(
  val command: String,
  val dbms: String,
  val currentUser: String,
  val currentDb: String,
  val isDba: Boolean?,
  val databases: List<String>,
  val tables: Map<String, List<String>>, // database -> table names
  val dumps: List<SqlmapTableDump>,
)

private val reDbms = Regex("""the back-end DBMS is (.+)""")
private val reUser = Regex("""current user:\s*'([^']*)'""")
private val reDb = Regex("""current database:\s*'([^']*)'""")
private val reDba = Regex("""current user is DBA:\s*(True|False)""", RegexOption.IGNORE_CASE)
private val reBullet = Regex("""^\[\*]\s*(.+)$""")

/** Parses one completed (or partial, stopped-early) sqlmap run's combined stdout/stderr log. */
internal fun parseSqlmap(command: String, log: String): SqlmapScan {
  val dbms = reDbms.find(log)?.groupValues?.get(1)?.trim().orEmpty()
  val user = reUser.find(log)?.groupValues?.get(1).orEmpty()
  val db = reDb.find(log)?.groupValues?.get(1).orEmpty()
  val dba = reDba.find(log)?.groupValues?.get(1)?.equals("true", ignoreCase = true)

  // "available databases [N]:" is followed by "[*] name" bullet lines.
  val databases = mutableListOf<String>()
  var inDbList = false
  log.lineSequence().forEach { line ->
    when {
      "available databases" in line.lowercase() -> inDbList = true
      inDbList && reBullet.matches(line.trim()) -> databases.add(reBullet.find(line.trim())!!.groupValues[1].trim())
      inDbList && line.isBlank() -> inDbList = false
    }
  }

  // "Database: x\n[N tables]\n+---+\n| name |\n+---+" blocks (from --tables).
  val tables = mutableMapOf<String, MutableList<String>>()
  val tableBlocks = Regex("""Database:\s*(.+)\n\[\d+ tables?]\n((?:\|.*\n)+)""").findAll(log)
  tableBlocks.forEach { m ->
    val dbName = m.groupValues[1].trim()
    val rows = m.groupValues[2].lineSequence()
      .filter { it.startsWith("|") }
      .map { it.trim('|', ' ') }
      .filter { it.isNotBlank() && it != dbName }
    tables.getOrPut(dbName) { mutableListOf() }.addAll(rows)
  }

  // "Database: x\nTable: y\n[N entries]\n+---...---+\n| col | col |\n..." (from --dump).
  val dumps = Regex("""Database:\s*(.*)\nTable:\s*(.+?)\n(\[\d+ entries?].*?)(?=\n\n|\nDatabase:|\z)""", RegexOption.DOT_MATCHES_ALL)
    .findAll(log).map { m -> SqlmapTableDump(m.groupValues[1].trim(), m.groupValues[2].trim(), m.groupValues[3].trim()) }
    .toList()

  return SqlmapScan(command, dbms, user, db, dba, databases.distinct(), tables, dumps)
}

/** True once the log shows sqlmap has finished one way or another. */
internal fun sqlmapFinished(log: String): Boolean =
  "[*] ending @" in log || "all tested parameters do not appear to be injectable" in log.lowercase()
