package com.example.shell

import android.content.Context
import java.io.File

/** Environment shared by terminal tabs, boot scripts and the native runtime. */
object ShellEnv {
  private val PASSTHROUGH = listOf(
    "ANDROID_ROOT", "ANDROID_DATA", "ANDROID_RUNTIME_ROOT", "ANDROID_ART_ROOT",
    "ANDROID_I18N_ROOT", "ANDROID_TZDATA_ROOT", "BOOTCLASSPATH", "DEX2OATBOOTCLASSPATH",
    "EXTERNAL_STORAGE",
  )

  fun filesDir(ctx: Context) = ctx.filesDir.canonicalFile

  fun build(ctx: Context, native: Boolean = NativeBootstrap.isInstalled(filesDir(ctx))): Array<String> {
    val files = filesDir(ctx)
    val sa4c = File(files, "sa4c").canonicalPath
    val prefix = if (native) NativeBootstrap.prefix(files).canonicalPath else sa4c
    val home = File(files, "home").canonicalPath
    val tmp = "$prefix/tmp"
    val system = "/system/bin:/system/xbin:/vendor/bin"
    val nativeBin = if (native) "$prefix/bin:" else ""
    val env = mutableListOf(
      "HOME=$home", "PREFIX=$prefix", "SA4C_PREFIX=$sa4c", "TMPDIR=$tmp",
      "PROOT_TMP_DIR=$tmp", "PROOT_NO_SECCOMP=1",
      "PATH=$sa4c/api:$sa4c/bin:$nativeBin$system",
      "TERM=xterm-256color", "COLORTERM=truecolor",
      // C.UTF-8 needs no locale-gen and is always present on modern glibc, unlike en_US.UTF-8
      // which was unset here before: without it generated, wcwidth() misjudges Bangla combining
      // marks (vowel signs, hasanta) and ZWJ emoji as unprintable and the shell echoes them as <hex>.
      "LANG=C.UTF-8", "LC_ALL=C.UTF-8",
      "SHELL=" + if (native) "$prefix/bin/bash" else "/system/bin/sh",
      "ENV=$home/.mkshrc", "USER=sa4c",
    )
    if (native) {
      env += "TERMUX_PKG_NO_MIRROR_SELECT=true"
      listOf("libtermux-exec-ld-preload.so", "libtermux-exec.so")
        .map { File("$prefix/lib/$it") }.firstOrNull { it.exists() }
        ?.let { env += "LD_PRELOAD=${it.path}" }
    }
    for (name in PASSTHROUGH) System.getenv(name)?.let { env += "$name=$it" }
    return env.toTypedArray()
  }
}
