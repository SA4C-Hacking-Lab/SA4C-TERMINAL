package com.example.data

import com.example.model.OsEnvironmentType
import com.example.model.PackageManagerType
import com.example.model.TerminalLineKind
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.File
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

object Sa4cRegistryAndRootfs {

  private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
  private val mapAdapter =
    moshi.adapter<Map<String, Any?>>(
      Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

  private val httpClient =
    OkHttpClient.Builder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .build()

  fun environmentHomeDir(filesDir: File, defaultHomeDir: File, env: OsEnvironmentType): File {
    if (env == OsEnvironmentType.SA4C_NATIVE) return defaultHomeDir
    return provisionEnvironmentRootfs(filesDir, env)
  }

  fun provisionEnvironmentRootfs(filesDir: File, env: OsEnvironmentType): File {
    if (env == OsEnvironmentType.SA4C_NATIVE) return File(filesDir, "home")
    val rootfs = File(filesDir, "rootfs/${env.id}")
    if (env.id.startsWith("win") || env == OsEnvironmentType.WINE_BOX64) {
      val userHome = File(rootfs, "C/Users/${env.promptUser}")
      File(userHome, "Desktop").mkdirs()
      File(userHome, "Documents").mkdirs()
      File(rootfs, "C/Windows/System32").mkdirs()
      val info = File(rootfs, "C/Windows/win.ini")
      if (!info.exists()) info.writeText("[SA4C]\nenvironment=${env.shortName}\narch=x86_64\n")
      return userHome
    }
    File(rootfs, "etc").mkdirs()
    File(rootfs, "usr/bin").mkdirs()
    File(rootfs, "tmp").mkdirs()
    File(rootfs, "var/log").mkdirs()
    val userHome = File(rootfs, "home/${env.promptUser}")
    File(userHome, "projects").mkdirs()
    val osRel = File(rootfs, "etc/os-release")
    if (!osRel.exists()) {
      osRel.writeText("NAME=\"${env.shortName}\"\nID=${env.id}\nHOME=${userHome.absolutePath}\n")
    }
    return userHome
  }

  fun fetchLivePackageMetadata(
    manager: PackageManagerType,
    pkgName: String,
    pkgDbDir: File,
    binDir: File,
  ): List<Pair<String, TerminalLineKind>>? {
    val (url, ecoName) =
      when (manager) {
        PackageManagerType.PIP -> "https://pypi.org/pypi/$pkgName/json" to "PyPI"
        PackageManagerType.NPM, PackageManagerType.BUN_YARN_PNPM ->
          "https://registry.npmjs.org/$pkgName/latest" to "npm Registry"
        PackageManagerType.CARGO -> "https://crates.io/api/v1/crates/$pkgName" to "crates.io"
        else -> return null
      }

    return try {
      val req = Request.Builder().url(url).header("User-Agent", "SA4C-TERMINAL/1.0").build()
      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) {
          return listOf("${manager.cliCommand}: package '$pkgName' not found on $ecoName (HTTP ${resp.code})" to TerminalLineKind.WARNING)
        }
        val body = resp.body?.string().orEmpty()
        val json = runCatching { mapAdapter.fromJson(body) }.getOrNull() ?: emptyMap()
        val (version, summary) =
          when (manager) {
            PackageManagerType.PIP -> {
              val info = json["info"] as? Map<*, *>
              (info?.get("version")?.toString() ?: "latest") to (info?.get("summary")?.toString() ?: "Python package")
            }
            PackageManagerType.NPM, PackageManagerType.BUN_YARN_PNPM -> {
              (json["version"]?.toString() ?: "latest") to (json["description"]?.toString() ?: "Node.js package")
            }
            PackageManagerType.CARGO -> {
              val crate = json["crate"] as? Map<*, *>
              (crate?.get("max_version")?.toString() ?: "latest") to (crate?.get("description")?.toString() ?: "Rust crate")
            }
            else -> "latest" to ""
          }

        pkgDbDir.mkdirs()
        File(pkgDbDir, "${manager.id}_$pkgName.pkg").writeText(
          "name=$pkgName\nversion=$version\nmanager=${manager.id}\nsource=$ecoName\nsummary=$summary\n"
        )
        binDir.mkdirs()
        File(binDir, pkgName).apply {
          writeText("#!/system/bin/sh\necho \"[SA4C $ecoName] $pkgName v$version — $summary\"\n")
          setExecutable(true)
        }

        listOf(
          "Fetched $pkgName ($version) from $ecoName" to TerminalLineKind.INFO,
          "  $summary" to TerminalLineKind.OUTPUT,
          "Registered $pkgName@$version in \$PREFIX/var/lib/pkg." to TerminalLineKind.SUCCESS,
        )
      }
    } catch (e: Exception) {
      listOf("${manager.cliCommand}: $ecoName lookup failed (${e.message})" to TerminalLineKind.WARNING)
    }
  }
}
