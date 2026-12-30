package com.example.shell

import android.content.Context
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Progress of the Linux (Alpine + proot) installation. */
sealed interface InstallState {
  data object Idle : InstallState

  data class Running(val step: String, val fraction: Float?) : InstallState

  data object Done : InstallState

  data class Failed(val message: String) : InstallState
}

/**
 * Installs a real Linux userland: a static `proot` binary (checksum-pinned) and the Alpine Linux
 * mini root filesystem (checksum from Alpine's release index). After that `pkg`/`apk` use Alpine's
 * own package manager against the full Alpine repositories.
 */
class LinuxInstaller(private val context: Context) {

  private val filesDir: File = context.filesDir
  val prefixDir = File(filesDir, "sa4c") // SA4C app helpers
  val binDir = File(prefixDir, "bin")
  private val apiDir = File(prefixDir, "api") // first in PATH: these talk to this app
  val homeDir = File(filesDir, "home")
  fun rootfsDir(d: Distro) = File(filesDir, "distro/${d.id}")

  private val releasePrefs = context.getSharedPreferences("sa4c_linux", Context.MODE_PRIVATE)

  /** The version the user picked for [d] (Kali uses its variant instead). */
  fun chosenRelease(d: Distro): String = releasePrefs.getString(d.id, null) ?: d.releases.first().id

  fun chooseRelease(d: Distro, id: String) {
    releasePrefs.edit().putString(d.id, id).apply()
  }

  /** The version that is installed now, or null. */
  fun installedRelease(d: Distro): String? {
    val marker = File(rootfsDir(d), ".sa4c-installed")
    if (!marker.exists()) return null
    val text = marker.readText().trim()
    return if (text == "default") d.releases.first().id else text
  }

  private enum class Arch(val abi: String, val prootFile: String, val prootSha: String, val alpine: String, val debian: String) {
    AARCH64("arm64-v8a", "proot-v5.3.0-aarch64-static", "fa10b1a7818c2f5b1dcb5834450570c368c9ecf66d31521509621b95c4538a45", "aarch64", "arm64"),
    ARM("armeabi-v7a", "proot-v5.3.0-arm-static", "bf186a37c7a19621e5bf3cfdf6bce54bfa2e220f91eb7196318e699ac174cc69", "armv7", "armhf"),
    X86_64("x86_64", "proot-v5.3.0-x86_64-static", "d1eb20cb201e6df08d707023efb000623ff7c10d6574839d7bb42d0adba6b4da", "x86_64", "amd64"),
  }

  private val SCRIPTS = listOf(
    "sa4c-distro", "alpine", "ubuntu", "debian", "kali", "fedora", "parrot", "archlinux", "ns", "apk", "pkg", "sa", "SA", "apt", "apt-get", "sa4c-api",
    "sa4c-torch", "sa4c-share", "sa4c-tasker", "sa4c-html", "sa4c-pkg", "sa-apps", "sa-shizuku", "sa-admin", "sa4c-vm", "sa4c-vm-guest", "sa4c-backup", "sa4c-restore", "sa4c-help",
    "sa4c-clipboard-get", "sa4c-clipboard-set", "sa4c-toast", "sa4c-vibrate", "sa4c-battery-status", "sa4c-notification",
    "sa4c-open", "sa4c-open-url", "sa4c-wake-lock", "sa4c-wake-unlock", "sa4c-setup-storage", "sa4c-info",
  )

  private val API_SCRIPT_ASSETS = mapOf(
    "sa4c-torch" to "sa4c-torch",
    "sa4c-share" to "sa4c-share",
    "sa4c-clipboard-get" to "sa4c-clipboard-get",
    "sa4c-clipboard-set" to "sa4c-clipboard-set",
    "sa4c-toast" to "sa4c-toast",
    "sa4c-vibrate" to "sa4c-vibrate",
    "sa4c-battery-status" to "sa4c-battery-status",
    "sa4c-notification" to "sa4c-notification",
    "sa4c-open" to "sa4c-open",
    "sa4c-open-url" to "sa4c-open-url",
    "sa4c-wake-lock" to "sa4c-wake-lock",
    "sa4c-wake-unlock" to "sa4c-wake-unlock",
    "sa4c-setup-storage" to "sa4c-setup-storage",
    "sa4c-info" to "sa4c-info",
  )

  // Remove helper files left by older app versions.
  private val LEGACY_API_SCRIPT_ASSETS = listOf(
    "termux-torch", "termux-share", "termux-clipboard-get", "termux-clipboard-set",
    "termux-toast", "termux-vibrate", "termux-battery-status", "termux-notification",
    "termux-open", "termux-open-url", "termux-wake-lock", "termux-wake-unlock",
    "termux-setup-storage", "termux-info",
  )

  private val API_SCRIPT_NAMES = API_SCRIPT_ASSETS.keys + "sa4c-api"

  fun isInstalled(d: Distro): Boolean = File(binDir, "proot").canExecute() && File(rootfsDir(d), ".sa4c-installed").exists()

  fun isInstalled(d: Distro, variant: KaliRootfsVariant): Boolean {
    val marker = File(rootfsDir(d), ".sa4c-installed")
    return File(binDir, "proot").canExecute() && marker.exists() &&
      (d != Distro.KALI || marker.readText().trim() == variant.id)
  }

  /** Writes the SA4C command helpers (sa, distro launchers, package adapters). Safe on every start. */
  fun installScripts() {
    installBundledProot()
    binDir.mkdirs()
    apiDir.mkdirs()
    File(prefixDir, "tmp").mkdirs()
    File(prefixDir, "var/api").mkdirs()
    File(prefixDir, "etc").mkdirs()
    File(homeDir, ".sa4c/boot").parentFile?.mkdirs()
    homeDir.mkdirs()
    for (legacy in API_SCRIPT_ASSETS.values + LEGACY_API_SCRIPT_ASSETS) {
      File(apiDir, legacy).delete()
      File(binDir, legacy).delete()
    }
    for (name in SCRIPTS) {
      val api = name in API_SCRIPT_NAMES
      val out = File(if (api) apiDir else binDir, name)
      val assetName = API_SCRIPT_ASSETS[name] ?: when (name) { "sa4c-pkg", "sa", "SA" -> "sa"; else -> name }
      context.assets.open("shell/$assetName").use { src -> out.outputStream().use { src.copyTo(it) } }
      out.setExecutable(true, false)
    }
    val rc = File(homeDir, ".mkshrc")
    context.assets.open("shell/mkshrc").use { src -> rc.outputStream().use { src.copyTo(it) } }
  }

  /** Bundled proot runtime from the APK assets (64-bit ARM). */
  private fun installBundledProot(): Boolean {
    if ("arm64-v8a" !in Build.SUPPORTED_ABIS || "proot" !in context.assets.list("proot").orEmpty()) return false
    fun copy(asset: String, out: File) {
      out.parentFile?.mkdirs()
      out.delete() // a running binary cannot be opened for writing
      context.assets.open("proot/$asset").use { src -> out.outputStream().use { src.copyTo(it) } }
      out.setExecutable(true, false)
    }
    copy("proot", File(binDir, "proot"))
    copy("loader", File(prefixDir, "libexec/proot/loader"))
    if ("loader32" in context.assets.list("proot").orEmpty()) copy("loader32", File(prefixDir, "libexec/proot/loader32"))
    context.assets.list("proot/lib").orEmpty().forEach { copy("lib/$it", File(prefixDir, "lib/$it")) }
    return true
  }

  /** Blocking. Call from a background thread. [shouldContinue] lets the caller cancel. */
  fun install(distro: Distro, variant: KaliRootfsVariant = KaliRootfsVariant.MINIMAL, onState: (InstallState) -> Unit, shouldContinue: () -> Boolean = { true }) {
    try {
      val arch =
        Arch.values().firstOrNull { a -> Build.SUPPORTED_ABIS.any { it == a.abi } }
          ?: throw IOException("Unsupported CPU: ${Build.SUPPORTED_ABIS.joinToString()}")
      val requiredMb = if (distro == Distro.KALI) variant.minFreeMb else distro.minFreeMb
      InstallSafety.storageError(filesDir.usableSpace, requiredMb)?.let { throw IOException(it) }

      installScripts()

      // 1) proot ------------------------------------------------------------------------------
      val proot = File(binDir, "proot")
      if (!installBundledProot() && !(proot.canExecute() && sha256(proot) == arch.prootSha)) {
        onState(InstallState.Running("Downloading proot", 0f))
        val tmp = File(prefixDir, "tmp/proot.download")
        download("https://github.com/proot-me/proot/releases/download/v5.3.0/${arch.prootFile}", tmp, shouldContinue) {
          onState(InstallState.Running("Downloading proot", it))
        }
        if (sha256(tmp) != arch.prootSha) {
          tmp.delete()
          throw IOException("proot checksum mismatch - download rejected.")
        }
        proot.delete()
        if (!tmp.renameTo(proot)) throw IOException("Could not place proot binary.")
        proot.setExecutable(true, false)
      }

      // 2) root filesystem ----------------------------------------------------------------------
      val root = rootfsDir(distro)
      val marker = File(root, ".sa4c-installed")
      val staging = File(root.parentFile, "${distro.id}.staging")
      val backup = File(root.parentFile, "${distro.id}.backup")
      InstallSafety.restoreBackupIfNeeded(root, backup)
      val wanted = if (distro == Distro.KALI) variant.id else chosenRelease(distro)
      val alreadyCorrect = installedRelease(distro) == wanted
      if (!alreadyCorrect && (distro == Distro.FEDORA || distro == Distro.PARROT)) {
        installImage(distro, arch.debian, wanted, onState, shouldContinue)
      } else if (!alreadyCorrect) {
        onState(InstallState.Running("Finding latest ${distro.title} release", null))
        val source = resolveSource(distro, arch, variant)

        val tarball = File(context.cacheDir, source.fileName)
        onState(InstallState.Running("Downloading ${distro.title}", 0f))
        download(source.url, tarball, shouldContinue) { onState(InstallState.Running("Downloading ${distro.title}", it)) }
        val expected = source.sha256
        if (!InstallSafety.isValidSha256(expected)) {
          tarball.delete()
          throw IOException("${distro.title} release did not provide a valid SHA-256 checksum; install stopped.")
        }
        if (sha256(tarball) != expected!!.lowercase()) {
          tarball.delete()
          throw IOException("${distro.title} checksum mismatch - download rejected.")
        }

        onState(InstallState.Running("Unpacking ${distro.title} (this can take a few minutes)", null))
        staging.deleteRecursively()
        staging.mkdirs()
        val decompress: (java.io.InputStream) -> java.io.InputStream =
          if (source.xz) { { org.tukaani.xz.XZInputStream(it) } } else { { java.util.zip.GZIPInputStream(it, 64 * 1024) } }
        try {
          tarball.inputStream().use { TarGz.extract(it, staging, AndroidFs, source.stripComponents, decompress, shouldContinue) }
          if (!shouldContinue()) throw IOException("Cancelled.")
          configureRootfs(distro, staging)
          File(staging, ".sa4c-installed").writeText("$wanted\n")
          if (!shouldContinue()) throw IOException("Cancelled.")
          InstallSafety.replaceDirectoryAtomically(staging, root, backup)
        } finally {
          tarball.delete()
          staging.deleteRecursively()
          InstallSafety.restoreBackupIfNeeded(root, backup)
        }
      }
      onState(InstallState.Done)
    } catch (e: Exception) {
      val logPath = logFailure(distro, e)
      val base = e.message ?: e.javaClass.simpleName
      onState(InstallState.Failed(if (logPath != null) "$base\nLog: $logPath" else base))
    } catch (e: OutOfMemoryError) {
      logFailure(distro, e)
      onState(InstallState.Failed("Out of memory while unpacking. Close other apps and retry."))
    }
  }

  /** Fedora and Parrot ship official container images; each layer is checked against its SHA-256 digest. */
  private fun installImage(distro: Distro, arch: String, wanted: String, onState: (InstallState) -> Unit, shouldContinue: () -> Boolean) {
    val repo = if (distro == Distro.FEDORA) "library/fedora" else "parrotsec/core"
    val api = "https://registry-1.docker.io/v2/$repo"
    val token = org.json.JSONObject(fetchText("https://auth.docker.io/token?service=registry.docker.io&scope=repository:$repo:pull")).getString("token")
    val accept =
      "application/vnd.oci.image.index.v1+json,application/vnd.docker.distribution.manifest.list.v2+json," +
        "application/vnd.oci.image.manifest.v1+json,application/vnd.docker.distribution.manifest.v2+json"

    fun registry(url: String): HttpURLConnection {
      var c = URL(url).openConnection() as HttpURLConnection
      c.connectTimeout = 15_000
      c.readTimeout = 60_000
      c.instanceFollowRedirects = false
      c.setRequestProperty("Authorization", "Bearer $token")
      c.setRequestProperty("Accept", accept)
      if (c.responseCode in 300..399) {
        val next = c.getHeaderField("Location")
        c.disconnect()
        c = open(next) // the download server must not receive the registry token
      }
      if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode} for $url")
      return c
    }
    fun json(ref: String) = org.json.JSONObject(registry("$api/manifests/$ref").inputStream.bufferedReader().readText())

    var manifest = json("latest")
    manifest.optJSONArray("manifests")?.let { list ->
      val platform = if (arch == "armhf") "arm" else arch
      val entry =
        (0 until list.length()).map { list.getJSONObject(it) }
          .firstOrNull { it.optJSONObject("platform")?.optString("architecture") == platform }
          ?: throw IOException("${distro.title} has no image for $arch.")
      manifest = json(entry.getString("digest"))
    }

    val root = rootfsDir(distro)
    val staging = File(root.parentFile, "${distro.id}.staging")
    val backup = File(root.parentFile, "${distro.id}.backup")
    val tarball = File(context.cacheDir, "${distro.id}-layer.tar.gz")
    staging.deleteRecursively()
    staging.mkdirs()
    try {
      val layers = manifest.getJSONArray("layers")
      for (n in 0 until layers.length()) {
        if (!shouldContinue()) throw IOException("Cancelled.")
        val digest = layers.getJSONObject(n).getString("digest")
        onState(InstallState.Running("Downloading ${distro.title} (${n + 1}/${layers.length()})", null))
        registry("$api/blobs/$digest").inputStream.use { input -> tarball.outputStream().use { input.copyTo(it) } }
        if ("sha256:" + sha256(tarball) != digest) throw IOException("${distro.title} checksum mismatch - download rejected.")
        onState(InstallState.Running("Unpacking ${distro.title} (${n + 1}/${layers.length()})", null))
        tarball.inputStream().use {
          TarGz.extract(it, staging, AndroidFs, 0, { s -> java.util.zip.GZIPInputStream(s, 64 * 1024) }, shouldContinue)
        }
      }
      if (!shouldContinue()) throw IOException("Cancelled.")
      configureRootfs(distro, staging)
      File(staging, ".sa4c-installed").writeText("$wanted\n")
      InstallSafety.replaceDirectoryAtomically(staging, root, backup)
    } finally {
      tarball.delete()
      staging.deleteRecursively()
      InstallSafety.restoreBackupIfNeeded(root, backup)
    }
  }

  /** Appends the full stack trace to <prefix>/var/install.log so failures can be diagnosed later. */
  private fun logFailure(distro: Distro, t: Throwable): String? =
    try {
      val log = File(prefixDir, "var/install.log")
      log.parentFile?.mkdirs()
      if (log.length() > 256 * 1024) log.delete()
      val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
      log.appendText("[$stamp] install ${distro.id} failed (abi=${Build.SUPPORTED_ABIS.joinToString()})\n${t.stackTraceToString()}\n")
      log.path
    } catch (_: Exception) {
      null
    }

  private fun resolveSource(distro: Distro, arch: Arch, variant: KaliRootfsVariant): RootfsSource =
    when (distro) {
      Distro.ALPINE -> {
        val base = "https://dl-cdn.alpinelinux.org/alpine/${chosenRelease(distro)}/releases/${arch.alpine}/"
        val release =
          ReleaseIndex.findMiniRootfs(fetchText(base + "latest-releases.yaml"))
            ?: throw IOException("Alpine release index not understood.")
        RootfsSource(base + release.fileName, release.fileName, release.sha256, xz = false, stripComponents = 0)
      }
      Distro.UBUNTU -> {
        val base = "https://cdimage.ubuntu.com/ubuntu-base/releases/${chosenRelease(distro)}/release/"
        RootfsResolver.ubuntuFromSums(fetchText(base + "SHA256SUMS"), base, arch.debian)
          ?: throw IOException("No Ubuntu base image found for ${arch.debian}.")
      }
      Distro.DEBIAN -> {
        val suite = chosenRelease(distro)
        val hash = RootfsResolver.debianLayerDigest(fetchText(RootfsResolver.debianHashUrl(arch.debian, suite)))
          ?: throw IOException("Debian checksum not available.")
        RootfsResolver.debian(arch.debian, hash, suite)
      }
      Distro.FEDORA, Distro.PARROT -> throw IOException("${distro.title} is installed from its container image.")
      Distro.ARCH -> RootfsResolver.arch(arch.debian) ?: throw IOException("No Arch Linux image for ${arch.debian}.")
      Distro.KALI ->
        RootfsResolver.kaliFromSums(fetchText(RootfsResolver.KALI_BASE + "SHA256SUMS"), arch.debian, variant)
          ?: throw IOException("Kali checksum not found - install stopped.")
    }

  private fun configureRootfs(distro: Distro, root: File) {
    fun write(rel: String, text: String) {
      val f = File(root, rel)
      f.parentFile?.mkdirs()
      f.delete() // may be a dangling symlink (resolv.conf -> /run/...)
      f.writeText(text)
    }
    write("etc/resolv.conf", "nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
    write("etc/hosts", "127.0.0.1 localhost\n::1 localhost\n")
    if (distro != Distro.ALPINE) {
      // Belt-and-suspenders: force the same locale even if a distro's own profile scripts set LANG.
      write("etc/environment", "LANG=C.UTF-8\nLC_ALL=C.UTF-8\n")
      write("etc/default/locale", "LANG=\"C.UTF-8\"\nLC_ALL=\"C.UTF-8\"\n")
    }
    if (distro == Distro.KALI || distro == Distro.PARROT) {
      // Stock minimal Kali/Parrot images ship zsh with no completion system initialized and no
      // LS_COLORS, so `ls`/`cd` show no folder-vs-file colors and Tab does not complete names.
      val zshSnippet = """

        # --- SA4C: enable tab-completion and colored ls/completion menus ---
        autoload -Uz compinit && compinit -u
        zstyle ':completion:*' menu select
        zstyle ':completion:*' list-colors "${'$'}{(s.:.)LS_COLORS}"
        eval "${'$'}(dircolors -b 2>/dev/null)"
        alias ls='ls --color=auto'
        # ---------------------------------------------------------------
      """.trimIndent() + "\n"
      val skel = File(root, "etc/skel/.zshrc")
      skel.parentFile?.mkdirs()
      if (!skel.exists() || "SA4C: enable tab-completion" !in skel.readText()) skel.appendText("\n$zshSnippet")
    }
    File(root, "root").mkdirs()
    File(root, "sa4c-home").mkdirs()
    File(root, "tmp").mkdirs()
    try {
      val dst = File(root, "usr/local/bin/sa4c-desktop")
      dst.parentFile?.mkdirs()
      dst.delete()
      context.assets.open("shell/sa4c-desktop").use { src -> dst.outputStream().use { src.copyTo(it) } }
      dst.setExecutable(true, false)
    } catch (_: Exception) {
      // optional helper
    }
    if (distro == Distro.ARCH) {
      // pacman's download user, sandbox and free-space check all fail under proot.
      val conf = File(root, "etc/pacman.conf")
      if (conf.isFile) {
        val text =
          conf.readText()
            .replace(Regex("(?m)^(DownloadUser|CheckSpace|DisableSandbox).*\\n"), "")
            .replace("[options]", "[options]\nDisableSandbox")
        conf.writeText(text)
      }
    }
    if (distro != Distro.ALPINE && distro != Distro.FEDORA && distro != Distro.ARCH) {
      // apt drops privileges to the _apt user, which proot cannot emulate; run it as root instead.
      write("etc/apt/apt.conf.d/99-sa4c-proot", "APT::Sandbox::User \"root\";\nAcquire::Retries \"3\";\n")
    }
  }

  private fun fetchText(url: String): String {
    val c = open(url)
    return try {
      c.inputStream.bufferedReader().readText()
    } finally {
      c.disconnect()
    }
  }

  private fun open(url: String): HttpURLConnection {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 15_000
    c.readTimeout = 30_000
    c.instanceFollowRedirects = true
    c.setRequestProperty("User-Agent", "SA4C-TERMINAL")
    if (c.responseCode !in 200..299) {
      val code = c.responseCode
      c.disconnect()
      throw IOException("HTTP $code for $url")
    }
    return c
  }

  private fun download(url: String, dest: File, shouldContinue: () -> Boolean, onProgress: (Float?) -> Unit) {
    dest.parentFile?.mkdirs()
    dest.delete()
    val c = open(url)
    var completed = false
    try {
      val total = c.contentLengthLong
      var done = 0L
      var lastReport = 0L
      c.inputStream.use { input ->
        FileOutputStream(dest).use { out ->
          val buf = ByteArray(64 * 1024)
          while (true) {
            if (!shouldContinue()) throw IOException("Cancelled.")
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            done += n
            if (done - lastReport > 128 * 1024) {
              lastReport = done
              onProgress(if (total > 0) done.toFloat() / total else null)
            }
          }
        }
      }
      completed = true
      onProgress(1f)
    } finally {
      c.disconnect()
      if (!completed) dest.delete()
    }
  }

  private fun sha256(f: File): String = digest("SHA-256", f)

  private fun digest(algorithm: String, f: File): String {
    val md = MessageDigest.getInstance(algorithm)
    f.inputStream().use { input ->
      val buf = ByteArray(64 * 1024)
      while (true) {
        val n = input.read(buf)
        if (n < 0) break
        md.update(buf, 0, n)
      }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
  }
}

/** FsOps backed by android.system.Os (available since API 21). */
object AndroidFs : FsOps {
  override fun symlink(target: String, link: File) {
    android.system.Os.symlink(target, link.path)
  }

  override fun chmod(file: File, mode: Int) {
    try {
      android.system.Os.chmod(file.path, mode and 0xFFF)
    } catch (_: Exception) {
      // best effort
    }
  }

  override fun readlink(file: File): String? =
    try {
      android.system.Os.readlink(file.path)
    } catch (_: Exception) {
      null
    }
}
