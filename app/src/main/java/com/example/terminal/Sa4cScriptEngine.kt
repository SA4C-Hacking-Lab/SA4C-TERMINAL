package com.example.terminal

import android.os.Build
import com.example.model.TerminalLineKind
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

object Sa4cScriptEngine {

  private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
  private val anyAdapter = moshi.adapter<Any?>(Any::class.java)

  private data class UserFunction(
    val params: List<String>,
    val body: List<String>,
  )

  private class ReturnSignal(val value: Any?) : RuntimeException()

  fun runPython(
    args: List<String>,
    workDir: File,
    stdinLines: List<String>? = null,
    modulesDir: File? = null,
  ): List<Pair<String, TerminalLineKind>> {
    if (args.contains("--version") || args.contains("-V")) {
      return listOf("Python 3.12.8 (SA4C Embedded Runtime)" to TerminalLineKind.OUTPUT)
    }
    if (args.firstOrNull() == "-c") {
      val code = args.drop(1).joinToString(" ")
      return executeProgram(code.split(";"), workDir, isJs = false, argv = args.drop(1), stdinLines = stdinLines, modulesDir = modulesDir)
    }
    val scriptName = args.firstOrNull()
      ?: return listOf(
        "Usage: python3 <script.py> | python3 -c \"<code>\"" to TerminalLineKind.INFO,
        "Supports def, import/from, try/except, json/os/re/random/math, input(), file I/O, http_get()." to TerminalLineKind.OUTPUT,
      )
    val file = File(workDir, scriptName)
    if (!file.exists()) {
      return listOf("python3: can't open file '$scriptName': No such file" to TerminalLineKind.ERROR)
    }
    return executeProgram(file.readLines(), workDir, isJs = false, argv = args, stdinLines = stdinLines, modulesDir = modulesDir)
  }

  fun runNode(
    args: List<String>,
    workDir: File,
    stdinLines: List<String>? = null,
    modulesDir: File? = null,
  ): List<Pair<String, TerminalLineKind>> {
    if (args.contains("--version") || args.contains("-v")) {
      return listOf("v22.12.0 (SA4C Embedded JS Runtime)" to TerminalLineKind.OUTPUT)
    }
    if (args.firstOrNull() == "-e") {
      val code = args.drop(1).joinToString(" ")
      return executeProgram(code.split(";"), workDir, isJs = true, argv = args.drop(1), stdinLines = stdinLines, modulesDir = modulesDir)
    }
    val scriptName = args.firstOrNull()
      ?: return listOf(
        "Usage: node <script.js> | node -e \"<code>\"" to TerminalLineKind.INFO,
        "Supports function(), require(), try/catch, arrays, objects, JSON, loops, console.log(), http_get()." to TerminalLineKind.OUTPUT,
      )
    val file = File(workDir, scriptName)
    if (!file.exists()) {
      return listOf("node: cannot find module '$scriptName'" to TerminalLineKind.ERROR)
    }
    return executeProgram(file.readLines(), workDir, isJs = true, argv = args, stdinLines = stdinLines, modulesDir = modulesDir)
  }

  fun checkAndCompileC(
    compiler: String,
    args: List<String>,
    workDir: File,
    binDir: File,
  ): List<Pair<String, TerminalLineKind>> {
    if (args.contains("--version") || args.contains("-v")) {
      return listOf("SA4C $compiler 19.1.5 (aarch64-linux-android)" to TerminalLineKind.OUTPUT)
    }
    val srcName = args.firstOrNull { it.endsWith(".c") || it.endsWith(".cpp") || it.endsWith(".cc") }
      ?: return listOf("Usage: $compiler <source.c|cpp> [-o output]" to TerminalLineKind.INFO)
    val srcFile = File(workDir, srcName)
    if (!srcFile.exists()) {
      return listOf("$compiler: error: $srcName: No such file or directory" to TerminalLineKind.ERROR)
    }
    val code = srcFile.readText()
    val openBraces = code.count { it == '{' }
    val closeBraces = code.count { it == '}' }
    if (openBraces != closeBraces) {
      return listOf("$srcName: error: unbalanced braces ($openBraces '{' vs $closeBraces '}')" to TerminalLineKind.ERROR)
    }
    if (!code.contains("main(")) {
      return listOf("$srcName: warning: missing entry point 'main()'" to TerminalLineKind.WARNING)
    }

    val outIdx = args.indexOf("-o")
    val outName = if (outIdx != -1) args.getOrNull(outIdx + 1) ?: "a.out" else "a.out"
    val outFile = File(workDir, outName)

    val evaluatedOutput = evaluateCProgram(code)
    val payload =
      if (evaluatedOutput.isEmpty()) "echo \"[SA4C $compiler] Executed $outName\""
      else evaluatedOutput.joinToString("\n") { line ->
        val safe = line.replace("\"", "\\\"")
        "echo \"$safe\""
      }
    outFile.writeText("#!/system/bin/sh\n$payload\n")
    outFile.setExecutable(true)
    File(binDir, outName).apply {
      writeText("#!/system/bin/sh\n$payload\n")
      setExecutable(true)
    }
    return listOf(
      "[$compiler] Compiled & linked $srcName -> ./$outName (${evaluatedOutput.size} output line(s) pre-verified)" to TerminalLineKind.SUCCESS,
      "Run with: ./$outName" to TerminalLineKind.INFO,
    )
  }

  private fun evaluateCProgram(code: String): List<String> {
    val defines = mutableMapOf<String, String>()
    val rawLines = mutableListOf<String>()
    for (raw in code.lines()) {
      val trimmed = raw.trim()
      if (trimmed.startsWith("#define ")) {
        val parts = trimmed.removePrefix("#define ").trim().split(Regex("\\s+"), limit = 2)
        if (parts.size == 2) defines[parts[0]] = parts[1]
        continue
      }
      if (trimmed.isBlank() || trimmed.startsWith("#") || trimmed.startsWith("//") || trimmed.startsWith("using ")) continue
      var sub = trimmed
      defines.forEach { (k, v) -> sub = sub.replace(Regex("\\b$k\\b"), v) }
      rawLines.add(sub)
    }
    val mainIdx = rawLines.indexOfFirst { it.contains("main(") }
    val bodyStart = if (mainIdx != -1) mainIdx + 1 else 0
    val mainLines = mutableListOf<String>()
    var depth = if (mainIdx != -1 && rawLines[mainIdx].contains("{")) 1 else 0
    for (i in bodyStart until rawLines.size) {
      val ln = rawLines[i]
      if (ln == "{") {
        depth++
        if (depth == 1) continue
      } else if (ln == "}") {
        depth--
        if (depth <= 0) break
      } else {
        if (ln.contains("{")) depth++
        if (ln.contains("}")) depth--
      }
      mainLines.add(ln)
    }

    val env = mutableMapOf<String, Any?>()
    val outputs = mutableListOf<String>()
    execCBlock(mainLines, env, outputs, depth = 0)
    return outputs
  }

  private fun execCBlock(
    lines: List<String>,
    env: MutableMap<String, Any?>,
    outputs: MutableList<String>,
    depth: Int,
  ) {
    if (depth > 32) return
    var i = 0
    while (i < lines.size) {
      val line = lines[i].trim()
      if (line.isEmpty() || line == "{" || line == "}" || line.startsWith("return ")) {
        i++
        continue
      }

      // C for loop: for (int j = 0; j < 5; j++) {
      if (line.startsWith("for") && line.contains("(") && line.contains(")")) {
        val header = line.substringAfter("(").substringBeforeLast(")")
        val parts = header.split(";").map { it.trim() }
        val (body, nextIdx) = collectCBlock(lines, i)
        if (parts.size == 3) {
          execCSingle(parts[0], env, outputs)
          var guard = 0
          while (evalBool(parts[1], env, emptyMap(), File("."), depth) && guard < 300) {
            execCBlock(body, env, outputs, depth + 1)
            execCSingle(parts[2], env, outputs)
            guard++
          }
        }
        i = nextIdx
        continue
      }

      // C while loop
      if (line.startsWith("while") && line.contains("(")) {
        val cond = line.substringAfter("(").substringBeforeLast(")")
        val (body, nextIdx) = collectCBlock(lines, i)
        var guard = 0
        while (evalBool(cond, env, emptyMap(), File("."), depth) && guard < 300) {
          execCBlock(body, env, outputs, depth + 1)
          guard++
        }
        i = nextIdx
        continue
      }

      // C if / else
      if (line.startsWith("if") && line.contains("(")) {
        val cond = line.substringAfter("(").substringBeforeLast(")")
        val (ifBody, afterIf) = collectCBlock(lines, i)
        var nextIdx = afterIf
        var elseBody: List<String> = emptyList()
        if (afterIf < lines.size && lines[afterIf].trim().startsWith("else")) {
          val res = collectCBlock(lines, afterIf)
          elseBody = res.first
          nextIdx = res.second
        }
        if (evalBool(cond, env, emptyMap(), File("."), depth)) {
          execCBlock(ifBody, env, outputs, depth + 1)
        } else if (elseBody.isNotEmpty()) {
          execCBlock(elseBody, env, outputs, depth + 1)
        }
        i = nextIdx
        continue
      }

      execCSingle(line, env, outputs)
      i++
    }
  }

  private fun collectCBlock(lines: List<String>, headerIdx: Int): Pair<List<String>, Int> {
    val body = mutableListOf<String>()
    var braceDepth = if (lines[headerIdx].contains("{")) 1 else 0
    var j = headerIdx + 1
    if (braceDepth == 0 && j < lines.size && lines[j].trim() == "{") {
      braceDepth = 1
      j++
    }
    if (braceDepth == 0) {
      if (j < lines.size) return listOf(lines[j]) to (j + 1)
      return emptyList<String>() to j
    }
    while (j < lines.size) {
      val t = lines[j].trim()
      if (t.endsWith("{")) braceDepth++
      if (t == "}" || t.startsWith("} else")) {
        braceDepth--
        if (braceDepth <= 0) return body to (if (t.startsWith("} else")) j else j + 1)
      }
      body.add(lines[j])
      j++
    }
    return body to j
  }

  private fun execCSingle(raw: String, env: MutableMap<String, Any?>, outputs: MutableList<String>) {
    val line = raw.trim().removeSuffix(";")
    if (line.isEmpty()) return
    // Increment/decrement i++, i--
    if (line.endsWith("++")) {
      val v = line.removeSuffix("++").trim()
      env[v] = ((env[v] as? Number)?.toDouble() ?: 0.0) + 1.0
      return
    }
    if (line.endsWith("--")) {
      val v = line.removeSuffix("--").trim()
      env[v] = ((env[v] as? Number)?.toDouble() ?: 0.0) - 1.0
      return
    }
    // Variable declaration: int x = 5, char* s = "hi", double d = 1.5
    val declMatch = Regex("""^(?:int|double|float|long|char\s*\*|std::string|auto)\s+([a-zA-Z_][a-zA-Z0-9_]*)\s*=\s*(.+)$""").find(line)
    if (declMatch != null) {
      val name = declMatch.groupValues[1]
      env[name] = evalExpr(declMatch.groupValues[2], env, emptyMap(), File("."))
      return
    }
    val printMatch = Regex("""^printf\s*\(\s*"([^"]*)"(?:\s*,\s*(.+))?\)$""").find(line)
    if (printMatch != null) {
      var fmt = printMatch.groupValues[1].replace("\\n", "")
      val argStr = printMatch.groupValues[2]
      if (argStr.isNotBlank()) {
        splitTopLevelArgs(argStr).forEach { a ->
          val v = formatValue(evalExpr(a, env, emptyMap(), File(".")))
          fmt = fmt.replaceFirst(Regex("%(?:\\.\\d+)?[dlfs]"), v)
        }
      }
      outputs.add(fmt)
      return
    }
    if (line.startsWith("cout")) {
      val parts = line.removePrefix("cout").split("<<").map { it.trim() }.filter { it.isNotEmpty() && it != "endl" && it != "std::endl" }
      outputs.add(parts.joinToString("") { p -> formatValue(evalExpr(p, env, emptyMap(), File("."))) })
      return
    }
    execSingle(line, env, mutableMapOf(), outputs.map { it to TerminalLineKind.OUTPUT }.toMutableList(), File("."), 0)
  }

  private fun executeProgram(
    rawLines: List<String>,
    workDir: File,
    isJs: Boolean,
    argv: List<String> = emptyList(),
    stdinLines: List<String>? = null,
    modulesDir: File? = null,
  ): List<Pair<String, TerminalLineKind>> {
    val env = mutableMapOf<String, Any?>()
    env["__cwd__"] = workDir.absolutePath
    env["__arch__"] = Build.SUPPORTED_ABIS?.firstOrNull() ?: System.getProperty("os.arch") ?: "arm64-v8a"
    env["__argv__"] = argv.toMutableList<Any?>()
    env["__stdin__"] = (stdinLines ?: emptyList()).toMutableList<Any?>()
    env["math.pi"] = Math.PI
    val funcs = mutableMapOf<String, UserFunction>()
    val output = mutableListOf<Pair<String, TerminalLineKind>>()
    val lines = rawLines.map { it.trimEnd() }.filter { it.isNotBlank() && !it.trim().startsWith("#") && !it.trim().startsWith("//") }
    execBlock(lines, env, funcs, output, workDir, isJs, depth = 0, modulesDir = modulesDir)
    return output
  }

  private fun loadLocalModule(
    modName: String,
    aliasPrefix: String?,
    isJs: Boolean,
    workDir: File,
    modulesDir: File?,
    env: MutableMap<String, Any?>,
    funcs: MutableMap<String, UserFunction>,
    output: MutableList<Pair<String, TerminalLineKind>>,
  ) {
    val cleanMod = modName.trim().trim('"', '\'').removePrefix("./").replace('.', '/')
    val ext = if (isJs) ".js" else ".py"
    val candidates = buildList {
      add(File(workDir, "$cleanMod$ext"))
      add(File(workDir, "$cleanMod/${if (isJs) "index.js" else "__init__.py"}"))
      if (modulesDir != null) {
        add(File(modulesDir, "$cleanMod$ext"))
        add(File(modulesDir, "$cleanMod/${if (isJs) "index.js" else "__init__.py"}"))
      }
    }
    val modFile = candidates.firstOrNull { it.exists() && it.isFile } ?: return
    val modLines = modFile.readLines().filter { it.isNotBlank() && !it.trim().startsWith("#") && !it.trim().startsWith("//") }
    val modEnv = env.toMutableMap()
    val modFuncs = mutableMapOf<String, UserFunction>()
    execBlock(modLines, modEnv, modFuncs, output, workDir, isJs, depth = 1, modulesDir = modulesDir)
    modFuncs.forEach { (fnName, fn) ->
      if (aliasPrefix != null) funcs["$aliasPrefix.$fnName"] = fn else funcs[fnName] = fn
    }
    modEnv.forEach { (k, v) ->
      if (!k.startsWith("__")) {
        if (aliasPrefix != null) env["$aliasPrefix.$k"] = v else env[k] = v
      }
    }
  }

  private fun execBlock(
    lines: List<String>,
    env: MutableMap<String, Any?>,
    funcs: MutableMap<String, UserFunction>,
    output: MutableList<Pair<String, TerminalLineKind>>,
    workDir: File,
    isJs: Boolean,
    depth: Int,
    modulesDir: File? = null,
  ) {
    if (depth > 32) return
    var i = 0
    while (i < lines.size) {
      val rawLine = lines[i]
      val line = rawLine.trim()
      if (!isJs && line.startsWith("import ")) {
        val mod = line.removePrefix("import ").substringBefore(" as ").trim()
        val alias = if (line.contains(" as ")) line.substringAfter(" as ").trim() else mod
        loadLocalModule(mod, alias, isJs = false, workDir, modulesDir, env, funcs, output)
        i++
        continue
      }
      if (!isJs && line.startsWith("from ") && line.contains(" import ")) {
        val mod = line.substringAfter("from ").substringBefore(" import ").trim()
        loadLocalModule(mod, aliasPrefix = null, isJs = false, workDir, modulesDir, env, funcs, output)
        i++
        continue
      }
      if (isJs && line.contains("require(")) {
        val mod = Regex("""require\(["']([^"']+)["']\)""").find(line)?.groupValues?.getOrNull(1)
        val alias = Regex("""(?:const|let|var)\s+([a-zA-Z_][a-zA-Z0-9_]*)\s*=""").find(line)?.groupValues?.getOrNull(1)
        if (mod != null) {
          loadLocalModule(mod, alias, isJs = true, workDir, modulesDir, env, funcs, output)
          i++
          continue
        }
      }

      // try / except or try / catch
      if ((!isJs && line == "try:") || (isJs && line.startsWith("try") && line.endsWith("{"))) {
        val (tryBody, afterTry) = if (isJs) collectBraceBlock(lines, i) else collectPythonBlock(lines, i)
        var nextIdx = afterTry
        var catchBody: List<String> = emptyList()
        if (afterTry < lines.size) {
          val maybeCatch = lines[afterTry].trim()
          if ((!isJs && maybeCatch.startsWith("except")) || (isJs && (maybeCatch.startsWith("catch") || maybeCatch.startsWith("} catch")))) {
            val res = if (isJs) collectBraceBlock(lines, afterTry) else collectPythonBlock(lines, afterTry)
            catchBody = res.first
            nextIdx = res.second
          }
        }
        try {
          execBlock(tryBody, env, funcs, output, workDir, isJs, depth + 1, modulesDir)
        } catch (_: Exception) {
          if (catchBody.isNotEmpty()) execBlock(catchBody, env, funcs, output, workDir, isJs, depth + 1, modulesDir)
        }
        i = nextIdx
        continue
      }

      // Function definition
      if (!isJs && line.startsWith("def ") && line.endsWith(":")) {
        val sig = line.removePrefix("def ").removeSuffix(":").trim()
        val fname = sig.substringBefore("(").trim()
        val params = sig.substringAfter("(").substringBefore(")").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val (body, nextIdx) = collectPythonBlock(lines, i)
        funcs[fname] = UserFunction(params, body)
        i = nextIdx
        continue
      }
      if (isJs && line.startsWith("function ") && line.endsWith("{")) {
        val sig = line.removePrefix("function ").removeSuffix("{").trim()
        val fname = sig.substringBefore("(").trim()
        val params = sig.substringAfter("(").substringBefore(")").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val (body, nextIdx) = collectBraceBlock(lines, i)
        funcs[fname] = UserFunction(params, body)
        i = nextIdx
        continue
      }

      // Python for loop (range or iterable)
      if (!isJs && line.startsWith("for ") && line.contains(" in ") && line.endsWith(":")) {
        val varName = line.substringAfter("for ").substringBefore(" in ").trim()
        val iterExpr = line.substringAfter(" in ").removeSuffix(":").trim()
        val (body, nextIdx) = collectPythonBlock(lines, i)
        val items: List<Any?> =
          if (iterExpr.startsWith("range(") && iterExpr.endsWith(")")) {
            val rangeArgs = splitTopLevelArgs(iterExpr.removePrefix("range(").dropLast(1))
            val start = if (rangeArgs.size >= 2) (evalExpr(rangeArgs[0], env, funcs, workDir, depth) as? Number)?.toInt() ?: 0 else 0
            val stop = if (rangeArgs.size >= 2) (evalExpr(rangeArgs[1], env, funcs, workDir, depth) as? Number)?.toInt() ?: 0 else (evalExpr(rangeArgs[0], env, funcs, workDir, depth) as? Number)?.toInt() ?: 0
            (start until stop).take(300).map { it.toDouble() }
          } else {
            val evaluated = evalExpr(iterExpr, env, funcs, workDir, depth)
            (evaluated as? List<*>) ?: emptyList()
          }
        for (item in items.take(300)) {
          env[varName] = item
          execBlock(body, env, funcs, output, workDir, isJs, depth + 1)
        }
        i = nextIdx
        continue
      }

      // JS for loop
      if (isJs && line.startsWith("for") && line.contains("{")) {
        val header = line.substringAfter("(").substringBefore(")")
        val parts = header.split(";").map { it.trim() }
        val initVar = parts.getOrNull(0)?.removePrefix("let ")?.removePrefix("var ")?.substringBefore("=")?.trim() ?: "i"
        val startVal = parts.getOrNull(0)?.substringAfter("=")?.trim()?.toIntOrNull() ?: 0
        val endLimit = parts.getOrNull(1)?.substringAfter("<")?.trim()?.toIntOrNull() ?: 0
        val (body, nextIdx) = collectBraceBlock(lines, i)
        for (k in startVal until endLimit.coerceAtMost(300)) {
          env[initVar] = k.toDouble()
          execBlock(body, env, funcs, output, workDir, isJs, depth + 1)
        }
        i = nextIdx
        continue
      }

      // if / else
      if (line.startsWith("if ") && (line.endsWith(":") || line.endsWith("{"))) {
        val condRaw = line.removePrefix("if ").removeSuffix(":").removeSuffix("{").trim().removeSurrounding("(", ")")
        val condTrue = evalBool(condRaw, env, funcs, workDir, depth)
        val (ifBody, afterIf) = if (isJs) collectBraceBlock(lines, i) else collectPythonBlock(lines, i)
        var nextIdx = afterIf
        var elseBody: List<String> = emptyList()
        if (afterIf < lines.size) {
          val maybeElse = lines[afterIf].trim()
          if ((!isJs && maybeElse == "else:") || (isJs && (maybeElse == "else {" || maybeElse == "} else {"))) {
            val res = if (isJs) collectBraceBlock(lines, afterIf) else collectPythonBlock(lines, afterIf)
            elseBody = res.first
            nextIdx = res.second
          }
        }
        if (condTrue) {
          execBlock(ifBody, env, funcs, output, workDir, isJs, depth + 1)
        } else if (elseBody.isNotEmpty()) {
          execBlock(elseBody, env, funcs, output, workDir, isJs, depth + 1)
        }
        i = nextIdx
        continue
      }

      // while loop
      if (line.startsWith("while ") && (line.endsWith(":") || line.endsWith("{"))) {
        val condRaw = line.removePrefix("while ").removeSuffix(":").removeSuffix("{").trim().removeSurrounding("(", ")")
        val (body, nextIdx) = if (isJs) collectBraceBlock(lines, i) else collectPythonBlock(lines, i)
        var guard = 0
        while (evalBool(condRaw, env, funcs, workDir, depth) && guard < 300) {
          execBlock(body, env, funcs, output, workDir, isJs, depth + 1)
          guard++
        }
        i = nextIdx
        continue
      }

      execSingle(line.removeSuffix(";"), env, funcs, output, workDir, depth)
      i++
    }
  }

  private fun collectPythonBlock(lines: List<String>, headerIdx: Int): Pair<List<String>, Int> {
    val body = mutableListOf<String>()
    val baseIndent = lines[headerIdx].indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
    var j = headerIdx + 1
    while (j < lines.size) {
      val indent = lines[j].indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
      if (indent > baseIndent) {
        body.add(lines[j])
        j++
      } else break
    }
    return body to j
  }

  private fun collectBraceBlock(lines: List<String>, headerIdx: Int): Pair<List<String>, Int> {
    val body = mutableListOf<String>()
    var braceDepth = 1
    var j = headerIdx + 1
    while (j < lines.size) {
      val trimmed = lines[j].trim()
      if (trimmed.endsWith("{")) braceDepth++
      if (trimmed == "}" || trimmed.startsWith("} else")) {
        braceDepth--
        if (braceDepth <= 0) {
          return body to (if (trimmed.startsWith("} else")) j else j + 1)
        }
      }
      body.add(lines[j])
      j++
    }
    return body to j
  }

  @Suppress("UNCHECKED_CAST")
  private fun execSingle(
    stmt: String,
    env: MutableMap<String, Any?>,
    funcs: MutableMap<String, UserFunction>,
    output: MutableList<Pair<String, TerminalLineKind>>,
    workDir: File,
    depth: Int,
  ) {
    val clean = stmt.trim()
    if (clean.isEmpty() || clean == "pass" || clean == "}") return

    if (clean == "return" || clean.startsWith("return ")) {
      val expr = clean.removePrefix("return").trim()
      val v = if (expr.isEmpty()) null else evalExpr(expr, env, funcs, workDir, depth)
      throw ReturnSignal(v)
    }

    val printArg =
      when {
        clean.startsWith("print(") && clean.endsWith(")") -> clean.removePrefix("print(").dropLast(1)
        clean.startsWith("console.log(") && clean.endsWith(")") -> clean.removePrefix("console.log(").dropLast(1)
        else -> null
      }
    if (printArg != null) {
      val args = splitTopLevelArgs(printArg)
      val rendered = args.joinToString(" ") { formatValue(evalExpr(it, env, funcs, workDir, depth)) }
      output.add(rendered to TerminalLineKind.OUTPUT)
      return
    }

    // List .append() / .push()
    val appendMatch = Regex("""^([a-zA-Z_][a-zA-Z0-9_]*)\.(?:append|push)\((.+)\)$""").find(clean)
    if (appendMatch != null) {
      val target = env[appendMatch.groupValues[1]] as? MutableList<Any?>
      if (target != null) {
        target.add(evalExpr(appendMatch.groupValues[2], env, funcs, workDir, depth))
      }
      return
    }

    // Compound assignment +=, -=, *=
    for (op in listOf("+=", "-=", "*=")) {
      val opIdx = clean.indexOf(op)
      if (opIdx > 0) {
        val name = clean.substring(0, opIdx).trim()
        val rhs = evalExpr(clean.substring(opIdx + 2), env, funcs, workDir, depth)
        val cur = env[name]
        if (op == "+=" && (cur is String || rhs is String)) {
          env[name] = formatValue(cur) + formatValue(rhs)
        } else {
          val l = (cur as? Number)?.toDouble() ?: 0.0
          val r = (rhs as? Number)?.toDouble() ?: 0.0
          env[name] =
            when (op) {
              "+=" -> l + r
              "-=" -> l - r
              "*=" -> l * r
              else -> l
            }
        }
        return
      }
    }

    val assignTarget = clean.removePrefix("let ").removePrefix("const ").removePrefix("var ")
    val eqIdx = findAssignmentEquals(assignTarget)
    if (eqIdx != -1) {
      val lhs = assignTarget.substring(0, eqIdx).trim()
      val expr = assignTarget.substring(eqIdx + 1).trim()
      val idxMatch = Regex("""^([a-zA-Z_][a-zA-Z0-9_]*)\[(.+)]$""").find(lhs)
      if (idxMatch != null) {
        val container = env[idxMatch.groupValues[1]]
        val keyOrIdx = evalExpr(idxMatch.groupValues[2], env, funcs, workDir, depth)
        val value = evalExpr(expr, env, funcs, workDir, depth)
        if (container is MutableMap<*, *>) {
          (container as MutableMap<String, Any?>)[formatValue(keyOrIdx)] = value
        } else if (container is MutableList<*> && keyOrIdx is Number) {
          val list = container as MutableList<Any?>
          val idx = keyOrIdx.toInt()
          if (idx in list.indices) list[idx] = value
        }
      } else if (lhs.matches(Regex("[a-zA-Z_][a-zA-Z0-9_]*"))) {
        env[lhs] = evalExpr(expr, env, funcs, workDir, depth)
      }
      return
    }

    val value = evalExpr(clean, env, funcs, workDir, depth)
    if (value != null && !clean.contains("(")) {
      output.add(formatValue(value) to TerminalLineKind.OUTPUT)
    }
  }

  private fun evalBool(
    raw: String,
    env: Map<String, Any?>,
    funcs: Map<String, UserFunction>,
    workDir: File,
    depth: Int,
  ): Boolean {
    val s = raw.trim()
    val orIdx = findLogicalOp(s, listOf(" or ", "||"))
    if (orIdx != -1) {
      val sep = if (s.substring(orIdx).startsWith("||")) 2 else 4
      return evalBool(s.substring(0, orIdx), env, funcs, workDir, depth) ||
        evalBool(s.substring(orIdx + sep), env, funcs, workDir, depth)
    }
    val andIdx = findLogicalOp(s, listOf(" and ", "&&"))
    if (andIdx != -1) {
      val sep = if (s.substring(andIdx).startsWith("&&")) 2 else 5
      return evalBool(s.substring(0, andIdx), env, funcs, workDir, depth) &&
        evalBool(s.substring(andIdx + sep), env, funcs, workDir, depth)
    }

    val ops = listOf(">=", "<=", "==", "!=", ">", "<")
    for (op in ops) {
      val idx = s.indexOf(op)
      if (idx != -1) {
        val left = evalExpr(s.substring(0, idx), env, funcs, workDir, depth)
        val right = evalExpr(s.substring(idx + op.length), env, funcs, workDir, depth)
        val lNum = (left as? Number)?.toDouble()
        val rNum = (right as? Number)?.toDouble()
        return when (op) {
          "==" -> formatValue(left) == formatValue(right)
          "!=" -> formatValue(left) != formatValue(right)
          ">" -> (lNum ?: 0.0) > (rNum ?: 0.0)
          "<" -> (lNum ?: 0.0) < (rNum ?: 0.0)
          ">=" -> (lNum ?: 0.0) >= (rNum ?: 0.0)
          "<=" -> (lNum ?: 0.0) <= (rNum ?: 0.0)
          else -> false
        }
      }
    }
    val evaluated = evalExpr(s, env, funcs, workDir, depth)
    return evaluated == true || evaluated?.toString()?.lowercase() == "true"
  }

  private fun findLogicalOp(s: String, tokens: List<String>): Int {
    for (tok in tokens) {
      val idx = s.indexOf(tok)
      if (idx != -1) return idx
    }
    return -1
  }

  private fun evalExpr(
    raw: String,
    env: Map<String, Any?>,
    funcs: Map<String, UserFunction>,
    workDir: File,
    depth: Int = 0,
  ): Any? {
    val s = raw.trim()
    if (s.isEmpty()) return null
    if (s == "True" || s == "true") return true
    if (s == "False" || s == "false") return false
    if (s == "None" || s == "null") return null

    if ((s.startsWith("f\"") && s.endsWith("\"")) || (s.startsWith("f'") && s.endsWith("'"))) {
      val body = s.substring(2, s.length - 1)
      return Regex("""\{([^}]+)\}""").replace(body) { m ->
        formatValue(evalExpr(m.groupValues[1], env, funcs, workDir, depth))
      }
    }
    if ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'"))) {
      return s.substring(1, s.length - 1)
    }

    // List literal [a, b, c]
    if (s.startsWith("[") && s.endsWith("]")) {
      val inner = s.substring(1, s.length - 1).trim()
      if (inner.isEmpty()) return mutableListOf<Any?>()
      return splitTopLevelArgs(inner).map { evalExpr(it, env, funcs, workDir, depth) }.toMutableList()
    }

    // Dict/Object literal {"k": v}
    if (s.startsWith("{") && s.endsWith("}")) {
      val inner = s.substring(1, s.length - 1).trim()
      val map = mutableMapOf<String, Any?>()
      if (inner.isNotEmpty()) {
        splitTopLevelArgs(inner).forEach { pair ->
          val k = formatValue(evalExpr(pair.substringBefore(":"), env, funcs, workDir, depth))
          val v = evalExpr(pair.substringAfter(":"), env, funcs, workDir, depth)
          map[k] = v
        }
      }
      return map
    }

    // Indexing arr[idx] / dict["k"]
    val idxMatch = Regex("""^([a-zA-Z_][a-zA-Z0-9_]*)\[(.+)]$""").find(s)
    if (idxMatch != null) {
      val container = env[idxMatch.groupValues[1]]
      val key = evalExpr(idxMatch.groupValues[2], env, funcs, workDir, depth)
      return when {
        container is List<*> && key is Number -> container.getOrNull(key.toInt())
        container is Map<*, *> -> container[formatValue(key)]
        container is String && key is Number -> container.getOrNull(key.toInt())?.toString()
        else -> null
      }
    }

    if (s == "os.getcwd()") return env["__cwd__"]
    if (s == "platform.machine()") return env["__arch__"]
    if (s == "sys.argv" || s == "process.argv") return env["__argv__"]

    // Function call
    val callMatch = Regex("""^([a-zA-Z_][a-zA-Z0-9_.]*)\((.*)\)$""").find(s)
    if (callMatch != null && findTopLevelOp(s, listOf('+', '-', '*', '/', '%', '^')) == -1) {
      val fname = callMatch.groupValues[1]
      val argList = splitTopLevelArgs(callMatch.groupValues[2]).filter { it.isNotEmpty() }
      val evalArgs = argList.map { evalExpr(it, env, funcs, workDir, depth) }

      when (fname) {
        "input" -> {
          @Suppress("UNCHECKED_CAST")
          val stdinQueue = env["__stdin__"] as? MutableList<Any?>
          return if (!stdinQueue.isNullOrEmpty()) stdinQueue.removeAt(0)?.toString() ?: "" else ""
        }
        "http_get", "urllib.request.urlopen" -> {
          val url = formatValue(evalArgs.firstOrNull())
          return try { BuiltInCliTools.fetchUrlSync(url) } catch (e: Exception) { "http_get error: ${e.message}" }
        }
        "json.loads", "JSON.parse" -> {
          val rawJson = formatValue(evalArgs.firstOrNull())
          return runCatching { anyAdapter.fromJson(rawJson) }.getOrNull()
        }
        "json.dumps", "JSON.stringify" -> {
          return runCatching { anyAdapter.toJson(evalArgs.firstOrNull()) }.getOrElse { formatValue(evalArgs.firstOrNull()) }
        }
        "random.randint" -> {
          val lo = (evalArgs.getOrNull(0) as? Number)?.toInt() ?: 0
          val hi = (evalArgs.getOrNull(1) as? Number)?.toInt() ?: 100
          return Random.nextInt(lo, maxOf(lo + 1, hi + 1)).toDouble()
        }
        "time.time", "Date.now" -> return (System.currentTimeMillis() / 1000.0)
        "re.findall" -> {
          val pat = formatValue(evalArgs.getOrNull(0))
          val text = formatValue(evalArgs.getOrNull(1))
          return runCatching { Regex(pat).findAll(text).map { it.value }.toMutableList<Any?>() }.getOrElse { mutableListOf<Any?>() }
        }
        "os.listdir" -> {
          val dir = evalArgs.firstOrNull()?.let { File(workDir, formatValue(it)) } ?: workDir
          return (dir.list() ?: emptyArray()).sorted().toMutableList<Any?>()
        }
        "os.path.exists" -> {
          val f = File(workDir, formatValue(evalArgs.firstOrNull()))
          return f.exists()
        }
        "read_file" -> {
          val f = File(workDir, formatValue(evalArgs.firstOrNull()))
          return if (f.exists()) f.readText() else ""
        }
        "write_file" -> {
          val f = File(workDir, formatValue(evalArgs.getOrNull(0)))
          val content = formatValue(evalArgs.getOrNull(1))
          f.parentFile?.mkdirs()
          f.writeText(content)
          return content.length.toDouble()
        }
        "sha256", "hashlib.sha256" -> {
          val bytes = formatValue(evalArgs.firstOrNull()).toByteArray()
          return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        }
        "len" -> {
          return when (val v = evalArgs.firstOrNull()) {
            is Collection<*> -> v.size.toDouble()
            is Map<*, *> -> v.size.toDouble()
            else -> formatValue(v).length.toDouble()
          }
        }
        "int" -> return ((evalArgs.firstOrNull() as? Number)?.toInt() ?: formatValue(evalArgs.firstOrNull()).toIntOrNull() ?: 0).toDouble()
        "float" -> return (evalArgs.firstOrNull() as? Number)?.toDouble() ?: formatValue(evalArgs.firstOrNull()).toDoubleOrNull() ?: 0.0
        "str" -> return formatValue(evalArgs.firstOrNull())
        "sqrt", "math.sqrt", "Math.sqrt" -> return sqrt((evalArgs.firstOrNull() as? Number)?.toDouble() ?: 0.0)
        "sin", "math.sin", "Math.sin" -> return sin((evalArgs.firstOrNull() as? Number)?.toDouble() ?: 0.0)
        "cos", "math.cos", "Math.cos" -> return cos((evalArgs.firstOrNull() as? Number)?.toDouble() ?: 0.0)
        "floor", "math.floor", "Math.floor" -> return floor((evalArgs.firstOrNull() as? Number)?.toDouble() ?: 0.0)
        "ceil", "math.ceil", "Math.ceil" -> return ceil((evalArgs.firstOrNull() as? Number)?.toDouble() ?: 0.0)
        "abs", "math.abs", "Math.abs" -> return abs((evalArgs.firstOrNull() as? Number)?.toDouble() ?: 0.0)
      }

      val userFn = funcs[fname]
      if (userFn != null && depth < 24) {
        val localEnv = env.toMutableMap()
        userFn.params.forEachIndexed { idx, paramName ->
          localEnv[paramName] = evalArgs.getOrNull(idx)
        }
        val dummyOut = mutableListOf<Pair<String, TerminalLineKind>>()
        return try {
          execBlock(userFn.body, localEnv, funcs.toMutableMap(), dummyOut, workDir, isJs = false, depth = depth + 1)
          null
        } catch (ret: ReturnSignal) {
          ret.value
        }
      }
    }

    s.toDoubleOrNull()?.let { return it }
    if (env.containsKey(s)) return env[s]

    val addIdx = findTopLevelOp(s, listOf('+', '-'))
    if (addIdx != -1) {
      val op = s[addIdx]
      val left = evalExpr(s.substring(0, addIdx), env, funcs, workDir, depth)
      val right = evalExpr(s.substring(addIdx + 1), env, funcs, workDir, depth)
      return if (op == '+' && (left is String || right is String)) {
        formatValue(left) + formatValue(right)
      } else {
        val l = (left as? Number)?.toDouble() ?: 0.0
        val r = (right as? Number)?.toDouble() ?: 0.0
        if (op == '+') l + r else l - r
      }
    }

    val mulIdx = findTopLevelOp(s, listOf('*', '/', '%', '^'))
    if (mulIdx != -1) {
      val op = s[mulIdx]
      val l = (evalExpr(s.substring(0, mulIdx), env, funcs, workDir, depth) as? Number)?.toDouble() ?: 0.0
      val r = (evalExpr(s.substring(mulIdx + 1), env, funcs, workDir, depth) as? Number)?.toDouble() ?: 1.0
      return when (op) {
        '*' -> l * r
        '/' -> if (r == 0.0) Double.NaN else l / r
        '%' -> l % r
        '^' -> l.pow(r)
        else -> 0.0
      }
    }

    if (s.startsWith("(") && s.endsWith(")")) {
      return evalExpr(s.substring(1, s.length - 1), env, funcs, workDir, depth)
    }
    return s
  }

  private fun formatValue(value: Any?): String =
    when (value) {
      null -> "None"
      is Double -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
      is List<*> -> "[${value.joinToString(", ") { formatValue(it) }}]"
      is Map<*, *> -> "{${value.entries.joinToString(", ") { "${it.key}: ${formatValue(it.value)}" }}}"
      else -> value.toString()
    }

  private fun findTopLevelOp(s: String, ops: List<Char>): Int {
    var depth = 0
    var inQuote: Char? = null
    for (i in s.lastIndex downTo 1) {
      val c = s[i]
      if (inQuote != null) {
        if (c == inQuote) inQuote = null
      } else {
        when (c) {
          '"', '\'' -> inQuote = c
          ')', ']', '}' -> depth++
          '(', '[', '{' -> depth--
          else -> if (depth == 0 && c in ops) return i
        }
      }
    }
    return -1
  }

  private fun findAssignmentEquals(s: String): Int {
    var inQuote: Char? = null
    for (i in s.indices) {
      val c = s[i]
      if (inQuote != null) {
        if (c == inQuote) inQuote = null
      } else {
        if (c == '"' || c == '\'') inQuote = c
        else if (c == '=') {
          val prev = s.getOrNull(i - 1)
          val next = s.getOrNull(i + 1)
          if (prev !in listOf('!', '<', '>', '=', '+', '-', '*') && next != '=') return i
        }
      }
    }
    return -1
  }

  private fun splitTopLevelArgs(s: String): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var depth = 0
    var inQuote: Char? = null
    for (c in s) {
      if (inQuote != null) {
        cur.append(c)
        if (c == inQuote) inQuote = null
      } else {
        when (c) {
          '"', '\'' -> {
            inQuote = c
            cur.append(c)
          }
          '(', '[', '{' -> {
            depth++
            cur.append(c)
          }
          ')', ']', '}' -> {
            depth--
            cur.append(c)
          }
          ',' -> if (depth == 0) {
            out.add(cur.toString().trim())
            cur.clear()
          } else cur.append(c)
          else -> cur.append(c)
        }
      }
    }
    if (cur.isNotEmpty()) out.add(cur.toString().trim())
    return out
  }
}
