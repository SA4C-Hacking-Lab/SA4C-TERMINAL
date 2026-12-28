package com.example.update

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray

/** Apps from SA4C_RELEASE. Tag V_<app>.<version>.<sub>. */
object AppStore {
  const val WEBSITE = "https://sa4cwebview.pages.dev"
  const val TELEGRAM = "https://t.me/SA4C_PUBLIC"
  private const val API = "https://api.github.com/repos/SA4C2589/SA4C_RELEASE/releases?per_page=100"

  data class Release(val app: Int, val version: Int, val sub: Int, val title: String, val file: String, val url: String, val size: Long) {
    val label get() = "$app.$version.$sub"
    val fileName get() = "${label}_$file"
  }

  data class Item(val app: Int, val name: String, val versions: List<Release>)

  fun dir(context: Context) = File(context.filesDir, "home/apps").apply { mkdirs() }

  fun downloaded(context: Context): List<File> =
    dir(context).listFiles { f -> f.name.endsWith(".apk") }?.sortedBy { it.name }.orEmpty()

  private const val WEB = "https://github.com/SA4C2589/SA4C_RELEASE"

  /** Why the last catalog call found nothing. */
  @Volatile var error = ""

  private fun text(url: String) = open(url).let { c ->
    check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
    c.inputStream.bufferedReader().use { it.readText() }
  }

  /**
   * The same list read from github.com itself, for when the API refuses (it allows only 60
   * requests an hour per address, and mobile networks share addresses). Sizes are unknown here.
   */
  private fun webCatalog(): List<Item> {
    val tags = Regex("refs/tags/(V_(\\d+)\\.(\\d+)\\.(\\d+))(?![\\d.^])").findAll(text("$WEB.git/info/refs?service=git-upload-pack"))
      .map { it.destructured }.toList()
    val releases = tags.groupBy { it.component2().toInt() }.flatMap { (_, list) ->
      list.sortedWith(compareByDescending<MatchResult.Destructured> { it.component3().toInt() }.thenByDescending { it.component4().toInt() })
        .asSequence().mapNotNull { (tag, app, version, sub) ->
          val page = runCatching { text("$WEB/releases/expanded_assets/$tag") }.getOrNull() ?: return@mapNotNull null
          val path = Regex("href=\"(/[^\"]+/releases/download/[^\"]+\\.apk)\"").find(page)?.groupValues?.get(1) ?: return@mapNotNull null
          Release(app.toInt(), version.toInt(), sub.toInt(), "", path.substringAfterLast('/'), "https://github.com$path", 0)
        }.take(3).toList()
    }
    return group(releases)
  }

  /** Blocking. API first, then the last saved list, then the web pages. */
  fun catalog(context: Context): List<Item> {
    val cache = File(context.cacheDir, "apps.json")
    error = ""
    runCatching { cache.writeText(text(API)) }.onFailure { error = it.message ?: it.javaClass.simpleName }
    val saved = if (cache.exists()) runCatching { parse(cache.readText()) }.getOrDefault(emptyList()) else emptyList()
    if (saved.isNotEmpty()) return saved
    return runCatching { webCatalog() }.onFailure { error = it.message ?: it.javaClass.simpleName }.getOrDefault(emptyList())
  }

  fun parse(json: String): List<Item> {
    val array = JSONArray(json)
    val releases = (0 until array.length()).mapNotNull { i ->
      val r = array.getJSONObject(i)
      val tag = Regex("V_(\\d+)\\.(\\d+)\\.(\\d+)").matchEntire(r.getString("tag_name")) ?: return@mapNotNull null
      val assets = r.getJSONArray("assets")
      val asset = (0 until assets.length()).map { assets.getJSONObject(it) }
        .firstOrNull { it.getString("name").endsWith(".apk") } ?: return@mapNotNull null
      val (app, version, sub) = tag.destructured
      val title = r.optString("name").replace(Regex("V_[\\d.]+"), "").trim()
      Release(app.toInt(), version.toInt(), sub.toInt(), title, asset.getString("name"),
        asset.getString("browser_download_url"), asset.getLong("size"))
    }
    return group(releases)
  }

  private fun group(releases: List<Release>): List<Item> {
    return releases.groupBy { it.app }.toSortedMap().map { (app, list) ->
      val sorted = list.sortedWith(compareByDescending<Release> { it.version }.thenByDescending { it.sub })
      val name = sorted.firstOrNull { it.title.isNotEmpty() && it.title != "null" }?.title
        ?: sorted.first().file.removeSuffix(".apk")
      Item(app, name, sorted)
    }
  }

  /** Blocking. */
  fun download(context: Context, release: Release): File? = runCatching {
    val target = File(dir(context), release.fileName)
    if (!target.exists() || (release.size > 0 && target.length() != release.size)) {
      val part = File(dir(context), release.fileName + ".part")
      val connection = open(release.url)
      val expected = if (release.size > 0) release.size else connection.contentLengthLong
      connection.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
      check(part.length() > 0 && (expected <= 0 || part.length() == expected) && part.renameTo(target))
    }
    target
  }.getOrNull()

  fun install(context: Context, apk: File) {
    if (!AppUpdater.canInstall(context)) AppUpdater.openInstallPermission(context)
    else runCatching { AppUpdater.install(context, apk, ownPackage = false) }
  }

  /** Opens the app if it is installed on the phone. */
  fun launch(context: Context, apk: File): Boolean {
    val name = context.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName ?: return false
    val intent = context.packageManager.getLaunchIntentForPackage(name) ?: return false
    context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    return true
  }

  /** The `sa-apps` command. Long work runs in the background: the bridge waits only 10 s. */
  fun command(context: Context, args: String): String {
    val parts = args.trim().split(" ")
    val number = parts.getOrNull(1)?.toIntOrNull()
    return when (parts[0]) {
      "list" -> catalog(context).joinToString("") { "${it.app}) ${it.name}  ${it.versions.first().label}\n" }
        .ifEmpty { "Get the apps here:\n$WEBSITE\n$TELEGRAM\n" }
      "downloaded" -> downloaded(context).joinToString("") { "${it.name}\n" }.ifEmpty { "Nothing downloaded.\n" }
      "download", "install", "open" -> {
        if (number == null) return "error: give the app number, see sa-apps list\n"
        val local = downloaded(context).filter { it.name.startsWith("$number.") }
        if (parts[0] == "open") {
          return if (local.any { Space.open(context, it) || launch(context, it) }) "" else "error: not installed. Run sa-apps install $number\n"
        }
        Thread {
          val release = catalog(context).firstOrNull { it.app == number }?.versions?.first()
          val apk = release?.let { download(context, it) }
          if (apk != null && parts[0] == "install") install(context, apk)
        }.start()
        "Started. Check with: sa-apps downloaded\n"
      }
      else -> "usage: sa-apps list | downloaded | download N | install N | open N\n"
    }
  }

  private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
    connectTimeout = 7_000
    readTimeout = 30_000
    // Android's default HttpURLConnection User-Agent ("Dalvik/...") is blocked by GitHub's edge
    // with a silent 403; a browser-like one is accepted. This is why the catalog used to never load.
    setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; SA4C-Terminal)")
    setRequestProperty("Accept", "application/vnd.github+json")
  }
}
