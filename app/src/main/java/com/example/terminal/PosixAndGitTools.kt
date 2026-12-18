package com.example.terminal

import com.example.model.TerminalLineKind
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object PosixAndGitTools {

  private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
  private val stringListAdapter =
    moshi.adapter<List<String>>(Types.newParameterizedType(List::class.java, String::class.java))
  private val stringMapAdapter =
    moshi.adapter<Map<String, String>>(
      Types.newParameterizedType(Map::class.java, String::class.java, String::class.java)
    )
  private val commitListAdapter =
    moshi.adapter<List<Map<String, String>>>(
      Types.newParameterizedType(
        List::class.java,
        Types.newParameterizedType(Map::class.java, String::class.java, String::class.java),
      )
    )
  private val anyMapAdapter =
    moshi.adapter<Map<String, Any?>>(
      Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

  private fun readList(file: File): MutableList<String> =
    if (!file.exists()) mutableListOf()
    else (runCatching { stringListAdapter.fromJson(file.readText().ifBlank { "[]" }) }.getOrNull() ?: emptyList()).toMutableList()

  private fun writeList(file: File, list: List<String>) {
    file.writeText(stringListAdapter.toJson(list))
  }

  private fun readMap(file: File): MutableMap<String, String> =
    if (!file.exists()) mutableMapOf()
    else (runCatching { stringMapAdapter.fromJson(file.readText().ifBlank { "{}" }) }.getOrNull() ?: emptyMap()).toMutableMap()

  private fun writeMap(file: File, map: Map<String, String>) {
    file.writeText(stringMapAdapter.toJson(map))
  }

  private fun readCommits(file: File): MutableList<Map<String, String>> =
    if (!file.exists()) mutableListOf()
    else (runCatching { commitListAdapter.fromJson(file.readText().ifBlank { "[]" }) }.getOrNull() ?: emptyList()).toMutableList()

  private fun writeCommits(file: File, commits: List<Map<String, String>>) {
    file.writeText(commitListAdapter.toJson(commits))
  }

  private fun b64NoWrap(bytes: ByteArray): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
    var i = 0
    while (i < bytes.size) {
      val b0 = bytes[i].toInt() and 0xFF
      val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else -1
      val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else -1
      sb.append(alphabet[b0 ushr 2])
      sb.append(alphabet[((b0 and 0x03) shl 4) or (if (b1 >= 0) b1 ushr 4 else 0)])
      sb.append(if (b1 >= 0) alphabet[((b1 and 0x0F) shl 2) or (if (b2 >= 0) b2 ushr 6 else 0)] else '=')
      sb.append(if (b2 >= 0) alphabet[b2 and 0x3F] else '=')
      i += 3
    }
    return sb.toString()
  }

  private val httpClient =
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(25, TimeUnit.SECONDS)
      .followRedirects(true)
      .build()

  suspend fun runGit(args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> =
    withContext(Dispatchers.IO) {
      val sub = args.firstOrNull()?.lowercase()
        ?: return@withContext listOf(
          "Usage: git <init|status|add|commit|diff|log|branch|checkout|merge|stash|reset|show|clone|pull|push>" to TerminalLineKind.INFO,
          "Full local commit trees, branch switching/merging, stash, plus GitHub pull & push." to TerminalLineKind.OUTPUT,
        )
      when (sub) {
        "init" -> {
          val gitDir = File(workDir, ".sa4cgit")
          gitDir.mkdirs()
          File(gitDir, "trees").mkdirs()
          val commitsFile = File(gitDir, "commits.json")
          if (!commitsFile.exists()) commitsFile.writeText("[]")
          val stageFile = File(gitDir, "index.json")
          if (!stageFile.exists()) stageFile.writeText("[]")
          val headFile = File(gitDir, "HEAD")
          if (!headFile.exists()) headFile.writeText("main")
          val branchesFile = File(gitDir, "branches.json")
          if (!branchesFile.exists()) writeMap(branchesFile, mapOf("main" to ""))
          listOf("Initialized empty SA4C Git repository in ${gitDir.absolutePath}" to TerminalLineKind.SUCCESS)
        }
        "branch" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val headFile = File(gitDir, "HEAD")
          val branchesFile = File(gitDir, "branches.json")
          val branches = readMap(branchesFile)
          val cur = headFile.readText().trim().ifEmpty { "main" }
          if (cur !in branches) branches[cur] = readCommits(File(gitDir, "commits.json")).lastOrNull()?.get("sha").orEmpty()
          val target = args.getOrNull(1)
          if (target != null) {
            if (target !in branches) branches[target] = branches[cur].orEmpty()
            writeMap(branchesFile, branches)
            headFile.writeText(target)
            listOf("Switched to branch '$target'" to TerminalLineKind.SUCCESS)
          } else {
            branches.keys.sorted().map { b ->
              val prefix = if (b == cur) "* " else "  "
              (prefix + b) to if (b == cur) TerminalLineKind.SUCCESS else TerminalLineKind.OUTPUT
            }
          }
        }
        "add" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository (run 'git init')" to TerminalLineKind.ERROR)
          val target = args.getOrNull(1) ?: "."
          val filesToStage =
            if (target == "." || target == "-A" || target == "--all") {
              workDir.walkTopDown()
                .filter { it.isFile && !it.absolutePath.contains(".sa4cgit") }
                .map { it.relativeTo(workDir).path }
                .toList()
            } else {
              val f = File(workDir, target)
              if (!f.exists()) return@withContext listOf("pathspec '$target' did not match any files" to TerminalLineKind.ERROR)
              listOf(f.relativeTo(workDir).path)
            }
          val stageFile = File(gitDir, "index.json")
          val existing = readList(stageFile).toMutableSet()
          existing.addAll(filesToStage)
          writeList(stageFile, existing.toList())
          listOf("Staged ${filesToStage.size} file(s) for commit." to TerminalLineKind.SUCCESS)
        }
        "status" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val branch = File(gitDir, "HEAD").readText().trim().ifEmpty { "main" }
          val staged = readList(File(gitDir, "index.json"))
          val snap = readMap(File(gitDir, "snapshot.json"))
          val modified = mutableListOf<String>()
          val untracked = mutableListOf<String>()
          workDir.walkTopDown()
            .filter { it.isFile && !it.absolutePath.contains(".sa4cgit") }
            .map { it.relativeTo(workDir).path }
            .forEach { rel ->
              when {
                rel in staged -> Unit
                rel in snap && File(workDir, rel).length() < 256 * 1024 && snap[rel] != File(workDir, rel).readText() ->
                  modified.add(rel)
                rel !in snap -> untracked.add(rel)
              }
            }
          buildList {
            add("On branch $branch" to TerminalLineKind.INFO)
            if (staged.isNotEmpty()) {
              add("Changes to be committed:" to TerminalLineKind.SUCCESS)
              staged.forEach { add("  staged: $it" to TerminalLineKind.SUCCESS) }
            }
            if (modified.isNotEmpty()) {
              add("Changes not staged for commit:" to TerminalLineKind.WARNING)
              modified.take(25).forEach { add("  modified: $it" to TerminalLineKind.WARNING) }
            }
            if (untracked.isNotEmpty()) {
              add("Untracked files:" to TerminalLineKind.WARNING)
              untracked.take(25).forEach { add("  $it" to TerminalLineKind.WARNING) }
            }
            if (staged.isEmpty() && modified.isEmpty() && untracked.isEmpty()) {
              add("nothing to commit, working tree clean" to TerminalLineKind.OUTPUT)
            }
          }
        }
        "commit" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val mIdx = args.indexOf("-m")
          val message =
            if (mIdx != -1) args.drop(mIdx + 1).joinToString(" ").trim()
            else args.drop(1).joinToString(" ").trim()
          if (message.isEmpty()) {
            return@withContext listOf("Aborting commit due to empty commit message. Use: git commit -m \"msg\"" to TerminalLineKind.ERROR)
          }
          val stageFile = File(gitDir, "index.json")
          val staged = readList(stageFile)
          if (staged.isEmpty()) {
            return@withContext listOf("nothing staged to commit (run 'git add .')" to TerminalLineKind.WARNING)
          }
          val branch = File(gitDir, "HEAD").readText().trim().ifEmpty { "main" }
          val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
          val sha =
            MessageDigest.getInstance("SHA-1")
              .digest("$message:$ts:${staged.size}:${System.nanoTime()}".toByteArray())
              .joinToString("") { "%02x".format(it) }
              .take(7)

          val snapFile = File(gitDir, "snapshot.json")
          val snapObj = readMap(snapFile)
          for (rel in staged) {
            val f = File(workDir, rel)
            if (f.exists() && f.isFile && f.length() < 256 * 1024) {
              snapObj[rel] = f.readText()
            }
          }
          writeMap(snapFile, snapObj)
          val treesDir = File(gitDir, "trees").apply { mkdirs() }
          writeMap(File(treesDir, "$sha.json"), snapObj)

          val branchesFile = File(gitDir, "branches.json")
          val branches = readMap(branchesFile)
          branches[branch] = sha
          writeMap(branchesFile, branches)

          val commitsFile = File(gitDir, "commits.json")
          val commits = readCommits(commitsFile)
          commits.add(
            mapOf(
              "sha" to sha,
              "branch" to branch,
              "message" to message,
              "date" to ts,
              "files" to staged.size.toString(),
            )
          )
          writeCommits(commitsFile, commits)
          writeList(stageFile, emptyList())
          listOf("[$branch $sha] $message (${staged.size} files)" to TerminalLineKind.SUCCESS)
        }
        "checkout" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val createNew = args.getOrNull(1) == "-b"
          val target = if (createNew) args.getOrNull(2) else args.getOrNull(1)
          if (target.isNullOrBlank()) {
            return@withContext listOf("Usage: git checkout [-b] <branch|commit-sha>" to TerminalLineKind.INFO)
          }
          val headFile = File(gitDir, "HEAD")
          val branchesFile = File(gitDir, "branches.json")
          val branches = readMap(branchesFile)
          val curBranch = headFile.readText().trim().ifEmpty { "main" }

          if (createNew) {
            branches[target] = branches[curBranch].orEmpty()
            writeMap(branchesFile, branches)
            headFile.writeText(target)
            return@withContext listOf("Switched to a new branch '$target'" to TerminalLineKind.SUCCESS)
          }

          val targetSha =
            when {
              target in branches -> branches[target].orEmpty()
              File(gitDir, "trees/$target.json").exists() -> target
              else -> return@withContext listOf("error: pathspec '$target' did not match any branch or commit" to TerminalLineKind.ERROR)
            }

          if (target in branches) {
            headFile.writeText(target)
          }
          if (targetSha.isNotBlank()) {
            val treeFile = File(gitDir, "trees/$targetSha.json")
            if (treeFile.exists()) {
              val treeMap = readMap(treeFile)
              restoreWorkTree(workDir, treeMap)
              writeMap(File(gitDir, "snapshot.json"), treeMap)
            }
          }
          listOf("Checked out '$target'${if (targetSha.isNotBlank()) " ($targetSha)" else ""}" to TerminalLineKind.SUCCESS)
        }
        "merge" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val srcBranch = args.getOrNull(1)
            ?: return@withContext listOf("Usage: git merge <branch>" to TerminalLineKind.INFO)
          val curBranch = File(gitDir, "HEAD").readText().trim().ifEmpty { "main" }
          val branchesFile = File(gitDir, "branches.json")
          val branches = readMap(branchesFile)
          val srcSha = branches[srcBranch]
            ?: return@withContext listOf("merge: $srcBranch - not something we can merge" to TerminalLineKind.ERROR)
          if (srcSha.isBlank()) return@withContext listOf("Nothing to merge from '$srcBranch'." to TerminalLineKind.WARNING)
          val srcTree = readMap(File(gitDir, "trees/$srcSha.json"))
          val snapFile = File(gitDir, "snapshot.json")
          val curSnap = readMap(snapFile)
          curSnap.putAll(srcTree)
          restoreWorkTree(workDir, curSnap)
          writeMap(snapFile, curSnap)
          branches[curBranch] = srcSha
          writeMap(branchesFile, branches)
          listOf("Merged branch '$srcBranch' ($srcSha) into '$curBranch' (${srcTree.size} file(s))." to TerminalLineKind.SUCCESS)
        }
        "stash" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val stashFile = File(gitDir, "stash.json")
          val snap = readMap(File(gitDir, "snapshot.json"))
          if (args.getOrNull(1) == "pop") {
            val stashed = readMap(stashFile)
            if (stashed.isEmpty()) return@withContext listOf("No stash entries found." to TerminalLineKind.WARNING)
            stashed.forEach { (rel, content) ->
              File(workDir, rel).apply {
                parentFile?.mkdirs()
                writeText(content)
              }
            }
            stashFile.delete()
            listOf("Dropped stash and restored ${stashed.size} modified file(s)." to TerminalLineKind.SUCCESS)
          } else {
            val dirty = mutableMapOf<String, String>()
            workDir.walkTopDown()
              .filter { it.isFile && !it.absolutePath.contains(".sa4cgit") && it.length() < 256 * 1024 }
              .forEach { f ->
                val rel = f.relativeTo(workDir).path
                val txt = f.readText()
                if (snap[rel] != txt) dirty[rel] = txt
              }
            if (dirty.isEmpty()) return@withContext listOf("No local changes to save" to TerminalLineKind.OUTPUT)
            writeMap(stashFile, dirty)
            restoreWorkTree(workDir, snap)
            listOf("Saved working directory state (${dirty.size} file(s)) to stash." to TerminalLineKind.SUCCESS)
          }
        }
        "reset" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          writeList(File(gitDir, "index.json"), emptyList())
          if (args.contains("--hard")) {
            val snap = readMap(File(gitDir, "snapshot.json"))
            restoreWorkTree(workDir, snap)
            listOf("HEAD reset --hard (${snap.size} file(s) restored)" to TerminalLineKind.SUCCESS)
          } else {
            listOf("Unstaged all indexed changes." to TerminalLineKind.INFO)
          }
        }
        "show" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val commits = readCommits(File(gitDir, "commits.json"))
          val targetSha = args.getOrNull(1) ?: commits.lastOrNull()?.get("sha")
            ?: return@withContext listOf("No commits yet." to TerminalLineKind.WARNING)
          val meta = commits.find { it["sha"] == targetSha }
          val tree = readMap(File(gitDir, "trees/$targetSha.json"))
          buildList {
            if (meta != null) {
              add("commit ${meta["sha"]} (${meta["branch"]}) — ${meta["date"]}" to TerminalLineKind.WARNING)
              add("    ${meta["message"]}" to TerminalLineKind.INFO)
            }
            if (tree.isEmpty()) add("(empty snapshot)" to TerminalLineKind.OUTPUT)
            tree.keys.sorted().forEach { rel ->
              add("  file: $rel (${tree[rel]?.lines()?.size ?: 0} lines)" to TerminalLineKind.SUCCESS)
            }
          }
        }
        "diff" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val targetSha = args.getOrNull(1)
          val snap =
            if (targetSha != null && File(gitDir, "trees/$targetSha.json").exists()) {
              readMap(File(gitDir, "trees/$targetSha.json"))
            } else {
              readMap(File(gitDir, "snapshot.json"))
            }
          val out = mutableListOf<Pair<String, TerminalLineKind>>()
          workDir.walkTopDown()
            .filter { it.isFile && !it.absolutePath.contains(".sa4cgit") && it.length() < 256 * 1024 }
            .forEach { file ->
              val rel = file.relativeTo(workDir).path
              val prevLines = snap[rel]?.lines() ?: emptyList()
              val curLines = file.readLines()
              if (prevLines != curLines) {
                out.add("diff --git a/$rel b/$rel" to TerminalLineKind.INFO)
                val removed = prevLines.filter { it !in curLines }
                val added = curLines.filter { it !in prevLines }
                removed.take(25).forEach { out.add("- $it" to TerminalLineKind.ERROR) }
                added.take(25).forEach { out.add("+ $it" to TerminalLineKind.SUCCESS) }
              }
            }
          if (out.isEmpty()) listOf("No changes since last commit." to TerminalLineKind.OUTPUT) else out
        }
        "remote" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val cfgFile = File(gitDir, "config.json")
          val cfg = readMap(cfgFile)
          val op = args.getOrNull(1)
          if (op == "add" && args.size >= 4) {
            cfg["remote_${args[2]}"] = args[3]
            writeMap(cfgFile, cfg)
            listOf("Remote '${args[2]}' -> ${args[3]}" to TerminalLineKind.SUCCESS)
          } else {
            val origin = cfg["remote_origin"] ?: "(none)"
            listOf("origin\t$origin" to TerminalLineKind.INFO)
          }
        }
        "config" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val cfgFile = File(gitDir, "config.json")
          val cfg = readMap(cfgFile)
          val k = args.getOrNull(1)
          val v = args.getOrNull(2)
          if (k != null && v != null) {
            cfg[k] = v
            writeMap(cfgFile, cfg)
            listOf("Configured git.$k" to TerminalLineKind.SUCCESS)
          } else {
            listOf("Usage: git config <token|user.name> <value>" to TerminalLineKind.INFO)
          }
        }
        "log" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val commits = readCommits(File(gitDir, "commits.json"))
          if (commits.isEmpty()) return@withContext listOf("No commits yet." to TerminalLineKind.WARNING)
          buildList {
            for (obj in commits.reversed()) {
              add("commit ${obj["sha"].orEmpty()} (${obj["branch"].orEmpty()})" to TerminalLineKind.WARNING)
              add("Date:   ${obj["date"].orEmpty()} • ${obj["files"].orEmpty()} file(s)" to TerminalLineKind.INFO)
              add("    ${obj["message"].orEmpty()}" to TerminalLineKind.OUTPUT)
            }
          }
        }
        "pull" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val cfg = readMap(File(gitDir, "config.json"))
          val remoteUrl = cfg["remote_origin"].orEmpty()
          if (remoteUrl.isBlank()) {
            return@withContext listOf("No 'origin' remote configured. Run: git remote add origin <url>" to TerminalLineKind.ERROR)
          }
          val extracted = pullZipFromGithubOrUrl(remoteUrl, workDir)
          if (extracted.first > 0) {
            listOf("Pulled ${extracted.first} file(s) from $remoteUrl" to TerminalLineKind.SUCCESS)
          } else {
            listOf("git pull failed: ${extracted.second}" to TerminalLineKind.ERROR)
          }
        }
        "push" -> {
          val gitDir = File(workDir, ".sa4cgit")
          if (!gitDir.exists()) return@withContext listOf("fatal: not a git repository" to TerminalLineKind.ERROR)
          val cfg = readMap(File(gitDir, "config.json"))
          val remoteUrl = cfg["remote_origin"].orEmpty()
          val token = cfg["token"].orEmpty()
          if (!remoteUrl.contains("github.com/") || token.isBlank()) {
            return@withContext listOf(
              "Configure remote & GitHub token first:" to TerminalLineKind.INFO,
              "  git remote add origin https://github.com/user/repo" to TerminalLineKind.OUTPUT,
              "  git config token <GITHUB_PAT>" to TerminalLineKind.OUTPUT,
            )
          }
          val slug = remoteUrl.removeSuffix(".git").substringAfter("github.com/").trim('/')
          val branch = File(gitDir, "HEAD").readText().trim().ifEmpty { "main" }
          pushFilesToGithub(slug, branch, token, workDir)
        }
        "clone" -> {
          val url = args.getOrNull(1)
            ?: return@withContext listOf("Usage: git clone <https://github.com/user/repo>" to TerminalLineKind.INFO)
          val cleanUrl = url.removeSuffix(".git").trimEnd('/')
          val repoName = args.getOrNull(2) ?: cleanUrl.substringAfterLast('/').ifBlank { "repo" }
          val destDir = File(workDir, repoName)
          destDir.mkdirs()

          val (extracted, lastErr) = pullZipFromGithubOrUrl(url, destDir)

          if (extracted > 0) {
            File(destDir, ".sa4cgit").apply {
              mkdirs()
              File(this, "trees").mkdirs()
              File(this, "HEAD").writeText("main")
              File(this, "index.json").writeText("[]")
              File(this, "commits.json").writeText("[]")
              writeMap(File(this, "branches.json"), mapOf("main" to ""))
              writeMap(File(this, "config.json"), mapOf("remote_origin" to cleanUrl))
            }
            listOf(
              "Cloning into '$repoName'..." to TerminalLineKind.INFO,
              "Cloned $extracted files into ${destDir.absolutePath}" to TerminalLineKind.SUCCESS,
            )
          } else {
            listOf("git clone failed: $lastErr" to TerminalLineKind.ERROR)
          }
        }
        else -> listOf("git: '$sub' is not a recognized subcommand. Run 'git' for help." to TerminalLineKind.ERROR)
      }
    }

  private fun restoreWorkTree(workDir: File, tree: Map<String, String>) {
    workDir.walkTopDown()
      .filter { it.isFile && !it.absolutePath.contains(".sa4cgit") }
      .forEach { f ->
        val rel = f.relativeTo(workDir).path
        if (rel !in tree) f.delete()
      }
    tree.forEach { (rel, content) ->
      File(workDir, rel).apply {
        parentFile?.mkdirs()
        writeText(content)
      }
    }
  }

  private fun pullZipFromGithubOrUrl(url: String, destDir: File): Pair<Int, String> {
    val cleanUrl = url.removeSuffix(".git").trimEnd('/')
    val candidateZips =
      if (cleanUrl.contains("github.com/")) {
        val slug = cleanUrl.substringAfter("github.com/").trim('/')
        listOf(
          "https://codeload.github.com/$slug/zip/refs/heads/main",
          "https://codeload.github.com/$slug/zip/refs/heads/master",
        )
      } else {
        listOf(url)
      }

    var extracted = 0
    var lastErr = "Unable to fetch archive"
    for (zipUrl in candidateZips) {
      try {
        val req = Request.Builder().url(zipUrl).header("User-Agent", "SA4C-Git/2.47").build()
        httpClient.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) {
            lastErr = "HTTP ${resp.code}"
            return@use
          }
          val stream = resp.body?.byteStream() ?: return@use
          ZipInputStream(stream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
              val stripped = entry.name.substringAfter('/')
              if (stripped.isNotBlank()) {
                val outFile = File(destDir, stripped).canonicalFile
                if (outFile.canonicalPath.startsWith(destDir.canonicalPath)) {
                  if (entry.isDirectory) outFile.mkdirs()
                  else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { zis.copyTo(it) }
                    extracted++
                  }
                }
              }
              zis.closeEntry()
              entry = zis.nextEntry
            }
          }
        }
        if (extracted > 0) break
      } catch (e: Exception) {
        lastErr = e.message ?: e.javaClass.simpleName
      }
    }
    return extracted to lastErr
  }

  private fun pushFilesToGithub(
    repoSlug: String,
    branch: String,
    token: String,
    workDir: File,
  ): List<Pair<String, TerminalLineKind>> {
    val files =
      workDir.walkTopDown()
        .filter { it.isFile && !it.absolutePath.contains(".sa4cgit") && it.length() < 512 * 1024 }
        .take(25)
        .toList()
    if (files.isEmpty()) return listOf("No files to push." to TerminalLineKind.WARNING)

    var pushed = 0
    val out = mutableListOf<Pair<String, TerminalLineKind>>()
    for (f in files) {
      val rel = f.relativeTo(workDir).path.replace('\\', '/')
      val apiUrl = "https://api.github.com/repos/$repoSlug/contents/$rel"
      try {
        var existingSha: String? = null
        val getReq =
          Request.Builder()
            .url("$apiUrl?ref=$branch")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .build()
        httpClient.newCall(getReq).execute().use { r ->
          if (r.isSuccessful) {
            val parsed = runCatching { anyMapAdapter.fromJson(r.body?.string() ?: "{}") }.getOrNull()
            existingSha = (parsed?.get("sha") as? String)?.takeIf { it.isNotBlank() }
          }
        }

        val b64 = b64NoWrap(f.readBytes())
        val payloadMap =
          buildMap<String, String> {
            put("message", "SA4C-TERMINAL push: $rel")
            put("content", b64)
            put("branch", branch)
            existingSha?.let { put("sha", it) }
          }

        val mediaType = "application/json; charset=utf-8".toMediaType()
        val putReq =
          Request.Builder()
            .url(apiUrl)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .put(stringMapAdapter.toJson(payloadMap).toRequestBody(mediaType))
            .build()
        httpClient.newCall(putReq).execute().use { r ->
          if (r.isSuccessful) {
            pushed++
            out.add("  pushed $rel" to TerminalLineKind.SUCCESS)
          } else {
            out.add("  failed $rel (HTTP ${r.code})" to TerminalLineKind.WARNING)
          }
        }
      } catch (e: Exception) {
        out.add("  error $rel: ${e.message}" to TerminalLineKind.ERROR)
      }
    }
    out.add("Pushed $pushed/${files.size} file(s) to github.com/$repoSlug ($branch)" to TerminalLineKind.INFO)
    return out
  }

  fun runTar(args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> {
    if (args.size < 2) {
      return listOf("Usage: tar -czf out.tar.gz <file1> ... | tar -xzf archive.tar.gz" to TerminalLineKind.INFO)
    }
    val flags = args.firstOrNull { it.startsWith("-") } ?: ""
    val useGzip = flags.contains('z')
    val create = flags.contains('c')
    val extract = flags.contains('x')
    val nonFlags = args.filter { !it.startsWith("-") }
    val archiveName = nonFlags.firstOrNull()
      ?: return listOf("tar: missing archive filename" to TerminalLineKind.ERROR)
    val archiveFile = File(workDir, archiveName)

    return try {
      if (create) {
        val inputs = nonFlags.drop(1).map { File(workDir, it) }.filter { it.exists() }
        if (inputs.isEmpty()) return listOf("tar: no valid files specified" to TerminalLineKind.ERROR)
        val rawOut: OutputStream = BufferedOutputStream(FileOutputStream(archiveFile))
        val out: OutputStream = if (useGzip) GZIPOutputStream(rawOut) else rawOut
        var count = 0
        out.use { stream ->
          inputs.forEach { file ->
            file.walkTopDown().filter { it.isFile }.forEach { f ->
              val rel = f.relativeTo(workDir).path.replace('\\', '/')
              writeTarEntry(stream, rel, f)
              count++
            }
          }
          stream.write(ByteArray(1024)) // Two EOF 512-byte zero blocks
        }
        listOf("Created $archiveName ($count file(s))" to TerminalLineKind.SUCCESS)
      } else if (extract) {
        if (!archiveFile.exists()) return listOf("tar: $archiveName: No such file" to TerminalLineKind.ERROR)
        val isGz = useGzip || archiveName.endsWith(".gz", ignoreCase = true) || archiveName.endsWith(".tgz", ignoreCase = true)
        val rawIn: InputStream = BufferedInputStream(FileInputStream(archiveFile))
        val inp: InputStream = if (isGz) GZIPInputStream(rawIn) else rawIn
        var count = 0
        inp.use { stream ->
          val header = ByteArray(512)
          while (readFullyOrEof(stream, header)) {
            if (header.all { it == 0.toByte() }) break
            val name = extractNullString(header, 0, 100)
            val sizeStr = extractNullString(header, 124, 12).trim()
            val size = sizeStr.toLongOrNull(8) ?: 0L
            val typeFlag = header[156].toInt().toChar()
            val outFile = File(workDir, name).canonicalFile
            if (outFile.canonicalPath.startsWith(workDir.canonicalPath)) {
              if (typeFlag == '5') {
                outFile.mkdirs()
              } else if (typeFlag == '0' || typeFlag == '\u0000') {
                outFile.parentFile?.mkdirs()
                FileOutputStream(outFile).use { fos ->
                  val buf = ByteArray(4096)
                  var rem = size
                  while (rem > 0) {
                    val toRead = minOf(rem, buf.size.toLong()).toInt()
                    val r = stream.read(buf, 0, toRead)
                    if (r <= 0) break
                    fos.write(buf, 0, r)
                    rem -= r
                  }
                }
                count++
              }
            } else {
              skipFully(stream, size)
            }
            val pad = ((512 - (size % 512)) % 512)
            if (pad > 0) skipFully(stream, pad)
          }
        }
        listOf("Extracted $count file(s) from $archiveName" to TerminalLineKind.SUCCESS)
      } else {
        listOf("Specify -c (create) or -x (extract) in tar flags." to TerminalLineKind.INFO)
      }
    } catch (e: Exception) {
      listOf("tar error: ${e.message}" to TerminalLineKind.ERROR)
    }
  }

  private fun writeTarEntry(out: OutputStream, name: String, file: File) {
    val header = ByteArray(512)
    val nameBytes = name.toByteArray(Charsets.UTF_8)
    System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 99))
    System.arraycopy("0000644\u0000".toByteArray(Charsets.US_ASCII), 0, header, 100, 8)
    System.arraycopy("0000000\u0000".toByteArray(Charsets.US_ASCII), 0, header, 108, 8)
    System.arraycopy("0000000\u0000".toByteArray(Charsets.US_ASCII), 0, header, 116, 8)
    val sizeOctal = String.format(Locale.US, "%011o\u0000", file.length())
    System.arraycopy(sizeOctal.toByteArray(Charsets.US_ASCII), 0, header, 124, 12)
    val mtimeOctal = String.format(Locale.US, "%011o\u0000", file.lastModified() / 1000L)
    System.arraycopy(mtimeOctal.toByteArray(Charsets.US_ASCII), 0, header, 136, 12)
    for (i in 148 until 156) header[i] = ' '.code.toByte()
    header[156] = '0'.code.toByte()
    System.arraycopy("ustar\u0000".toByteArray(Charsets.US_ASCII), 0, header, 257, 6)
    System.arraycopy("00".toByteArray(Charsets.US_ASCII), 0, header, 263, 2)

    val sum = header.sumOf { it.toInt() and 0xFF }
    val cksum = String.format(Locale.US, "%06o\u0000 ", sum)
    System.arraycopy(cksum.toByteArray(Charsets.US_ASCII), 0, header, 148, 8)
    out.write(header)

    FileInputStream(file).use { it.copyTo(out) }
    val rem = (file.length() % 512).toInt()
    if (rem != 0) {
      out.write(ByteArray(512 - rem))
    }
  }

  private fun readFullyOrEof(inp: InputStream, buf: ByteArray): Boolean {
    var off = 0
    while (off < buf.size) {
      val r = inp.read(buf, off, buf.size - off)
      if (r == -1) return off > 0
      off += r
    }
    return true
  }

  private fun skipFully(inp: InputStream, bytes: Long) {
    var rem = bytes
    val skipBuf = ByteArray(1024)
    while (rem > 0) {
      val r = inp.read(skipBuf, 0, minOf(rem, skipBuf.size.toLong()).toInt())
      if (r <= 0) break
      rem -= r
    }
  }

  private fun extractNullString(buf: ByteArray, offset: Int, maxLen: Int): String {
    val end = (offset until (offset + maxLen)).firstOrNull { buf[it] == 0.toByte() } ?: (offset + maxLen)
    return String(buf, offset, end - offset, Charsets.UTF_8)
  }

  fun runGrep(args: List<String>, workDir: File, stdinLines: List<String>?): List<Pair<String, TerminalLineKind>> {
    val ignoreCase = args.contains("-i")
    val lineNumbers = args.contains("-n")
    val clean = args.filter { !it.startsWith("-") }
    val patternStr = clean.firstOrNull()
      ?: return listOf("Usage: grep [-i] [-n] <pattern> [file...]" to TerminalLineKind.INFO)
    val regex = Regex(patternStr, if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())

    if (clean.size == 1 && stdinLines != null) {
      return stdinLines.mapIndexedNotNull { idx, line ->
        if (regex.containsMatchIn(line)) {
          val out = if (lineNumbers) "${idx + 1}:$line" else line
          out to TerminalLineKind.SUCCESS
        } else null
      }
    }

    val targets = clean.drop(1).map { File(workDir, it) }
    if (targets.isEmpty()) return listOf("grep: missing input file or pipe" to TerminalLineKind.ERROR)
    val results = mutableListOf<Pair<String, TerminalLineKind>>()
    targets.forEach { file ->
      if (!file.exists()) {
        results.add("grep: ${file.name}: No such file" to TerminalLineKind.ERROR)
      } else {
        file.readLines().forEachIndexed { idx, line ->
          if (regex.containsMatchIn(line)) {
            val prefix = buildString {
              if (targets.size > 1) append("${file.name}:")
              if (lineNumbers) append("${idx + 1}:")
            }
            results.add("$prefix$line" to TerminalLineKind.OUTPUT)
          }
        }
      }
    }
    return results
  }

  fun runHeadOrTail(isHead: Boolean, args: List<String>, workDir: File, stdinLines: List<String>?): List<Pair<String, TerminalLineKind>> {
    val nIdx = args.indexOf("-n")
    val count = if (nIdx != -1) args.getOrNull(nIdx + 1)?.toIntOrNull() ?: 10 else 10
    val fileArg = args.firstOrNull { !it.startsWith("-") && (nIdx == -1 || it != args.getOrNull(nIdx + 1)) }
    val lines =
      when {
        fileArg != null -> {
          val f = File(workDir, fileArg)
          if (!f.exists()) return listOf("${if (isHead) "head" else "tail"}: $fileArg: No such file" to TerminalLineKind.ERROR)
          f.readLines()
        }
        stdinLines != null -> stdinLines
        else -> return listOf("Usage: ${if (isHead) "head" else "tail"} [-n 10] <file>" to TerminalLineKind.INFO)
      }
    val slice = if (isHead) lines.take(count) else lines.takeLast(count)
    return slice.map { it to TerminalLineKind.OUTPUT }
  }

  fun runWc(args: List<String>, workDir: File, stdinLines: List<String>?): List<Pair<String, TerminalLineKind>> {
    val fileArg = args.firstOrNull { !it.startsWith("-") }
    val lines =
      when {
        fileArg != null -> {
          val f = File(workDir, fileArg)
          if (!f.exists()) return listOf("wc: $fileArg: No such file" to TerminalLineKind.ERROR)
          f.readLines()
        }
        stdinLines != null -> stdinLines
        else -> return listOf("Usage: wc <file>" to TerminalLineKind.INFO)
      }
    val words = lines.sumOf { it.trim().split(Regex("\\s+")).count { w -> w.isNotEmpty() } }
    val bytes = lines.sumOf { it.toByteArray().size + 1 }
    val label = fileArg ?: ""
    return listOf("  ${lines.size}  $words  $bytes $label".trimEnd() to TerminalLineKind.OUTPUT)
  }

  fun runFind(args: List<String>, workDir: File): List<Pair<String, TerminalLineKind>> {
    val nameIdx = args.indexOf("-name")
    val pattern = if (nameIdx != -1) args.getOrNull(nameIdx + 1) else null
    val rootArg = args.firstOrNull { !it.startsWith("-") && it != pattern } ?: "."
    val root = File(workDir, rootArg)
    if (!root.exists()) return listOf("find: '$rootArg': No such file or directory" to TerminalLineKind.ERROR)
    val regex = pattern?.let {
      Regex(
        "^" + Regex.escape(it).replace("\\*", ".*").replace("\\?", ".") + "$",
        RegexOption.IGNORE_CASE,
      )
    }
    return root.walkTopDown()
      .take(120)
      .filter { f -> regex == null || regex.matches(f.name) }
      .map { f ->
        val rel = f.relativeToOrSelf(workDir).path.ifBlank { "." }
        rel to if (f.isDirectory) TerminalLineKind.INFO else TerminalLineKind.OUTPUT
      }
      .toList()
  }

  fun runSed(args: List<String>, workDir: File, stdinLines: List<String>?): List<Pair<String, TerminalLineKind>> {
    val expr = args.firstOrNull()
      ?: return listOf("Usage: sed 's/old/new/g' [file]" to TerminalLineKind.INFO)
    val cleanExpr = expr.trim('\'', '"')
    if (!cleanExpr.startsWith("s/")) {
      return listOf("sed: supports substitution 's/pattern/replacement/[g]'" to TerminalLineKind.WARNING)
    }
    val parts = cleanExpr.split('/')
    val oldText = parts.getOrNull(1) ?: ""
    val newText = parts.getOrNull(2) ?: ""
    val global = parts.getOrNull(3)?.contains('g') == true
    val fileArg = args.getOrNull(1)
    val source =
      when {
        fileArg != null -> {
          val f = File(workDir, fileArg)
          if (!f.exists()) return listOf("sed: $fileArg: No such file" to TerminalLineKind.ERROR)
          f.readLines()
        }
        stdinLines != null -> stdinLines
        else -> return listOf("sed: missing file or piped stdin" to TerminalLineKind.ERROR)
      }
    return source.map { line ->
      val replaced = if (global) line.replace(oldText, newText) else line.replaceFirst(oldText, newText)
      replaced to TerminalLineKind.OUTPUT
    }
  }

  suspend fun runPing(args: List<String>): List<Pair<String, TerminalLineKind>> =
    withContext(Dispatchers.IO) {
      val host = args.firstOrNull { !it.startsWith("-") }
        ?: return@withContext listOf("Usage: ping [-c count] <host>" to TerminalLineKind.INFO)
      val cIdx = args.indexOf("-c")
      val count = if (cIdx != -1) args.getOrNull(cIdx + 1)?.toIntOrNull()?.coerceIn(1, 8) ?: 4 else 4
      try {
        val addr = InetAddress.getByName(host)
        val ip = addr.hostAddress ?: host
        val out = mutableListOf<Pair<String, TerminalLineKind>>()
        out.add("PING $host ($ip) via SA4C Network Probe:" to TerminalLineKind.BANNER)
        var ok = 0
        for (seq in 1..count) {
          val t0 = System.nanoTime()
          val reachable =
            try {
              addr.isReachable(1500) || run {
                Socket().use { s ->
                  s.connect(InetSocketAddress(addr, 443), 1200)
                }
                true
              }
            } catch (_: Exception) {
              false
            }
          val ms = (System.nanoTime() - t0) / 1_000_000.0
          if (reachable) {
            ok++
            out.add(String.format(Locale.US, "64 bytes from %s: icmp_seq=%d time=%.1f ms", ip, seq, ms) to TerminalLineKind.SUCCESS)
          } else {
            out.add("Request timeout for icmp_seq=$seq" to TerminalLineKind.WARNING)
          }
        }
        out.add("--- $host ping statistics: $count transmitted, $ok received ---" to TerminalLineKind.INFO)
        out
      } catch (e: Exception) {
        listOf("ping: cannot resolve $host: ${e.message}" to TerminalLineKind.ERROR)
      }
    }
}
