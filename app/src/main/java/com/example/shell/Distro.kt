package com.example.shell

/** Available Kali rootfs sizes. Full images require substantially more storage. */
enum class KaliRootfsVariant(val id: String, val title: String, val minFreeMb: Long) {
  MINIMAL("minimal", "Minimal", 2500),
  NANO("nano", "Nano", 4000),
  FULL("full", "Full", 12000),
}

/** Linux distributions that can be installed into proot. */
enum class Distro(val id: String, val title: String, val minFreeMb: Long, val loginShell: String) {
  ALPINE("alpine", "Alpine", 200, "/bin/sh"),
  UBUNTU("ubuntu", "Ubuntu", 700, "/bin/bash"),
  DEBIAN("debian", "Debian", 600, "/bin/bash"),
  KALI("kali", "Kali Linux", 2500, "/bin/bash"),
  FEDORA("fedora", "Fedora", 900, "/bin/bash"),
  PARROT("parrot", "Parrot OS", 1500, "/bin/bash"),
}

/** One installable version of a distribution. */
data class LinuxRelease(val id: String, val title: String)

/** Versions offered to the user. The first one is the default (and what older installs contain). */
val Distro.releases: List<LinuxRelease>
  get() =
    when (this) {
      Distro.ALPINE -> listOf(LinuxRelease("latest-stable", "Latest stable"), LinuxRelease("v3.21", "3.21"))
      Distro.UBUNTU -> listOf(LinuxRelease("24.04", "24.04 LTS"), LinuxRelease("26.04", "26.04 LTS"), LinuxRelease("22.04", "22.04 LTS"))
      Distro.DEBIAN -> listOf(LinuxRelease("trixie", "13 Trixie"), LinuxRelease("bookworm", "12 Bookworm"))
      Distro.FEDORA -> listOf(LinuxRelease("latest", "Latest"))
      Distro.PARROT -> listOf(LinuxRelease("latest", "Latest (core)"))
      Distro.KALI -> KaliRootfsVariant.values().map { LinuxRelease(it.id, "${it.title} (~${it.minFreeMb / 1000} GB free)") }
    }

/** A resolved rootfs download. */
data class RootfsSource(
  val url: String,
  val fileName: String,
  val sha256: String?,
  val xz: Boolean,
  val stripComponents: Int,
)

object RootfsResolver {

  /** Picks the newest `ubuntu-base-*-base-<arch>.tar.gz` entry out of a SHA256SUMS file. */
  fun ubuntuFromSums(sums: String, baseUrl: String, arch: String): RootfsSource? {
    val re = Regex("""^([0-9a-fA-F]{64})\s+\*?(ubuntu-base-([0-9.]+)-base-${Regex.escape(arch)}\.tar\.gz)\s*$""")
    val best =
      sums.lineSequence().mapNotNull { re.matchEntire(it.trim()) }.maxWithOrNull(
        compareBy({ versionKey(it.groupValues[3]) })
      ) ?: return null
    val name = best.groupValues[2]
    return RootfsSource(baseUrl + name, name, best.groupValues[1].lowercase(), xz = false, stripComponents = 0)
  }

  /** Picks the minimal NetHunter rootfs for [arch] out of Kali's SHA256SUMS; null when not listed. */
  fun kaliFromSums(sums: String, arch: String, variant: KaliRootfsVariant = KaliRootfsVariant.MINIMAL): RootfsSource? {
    val name = "kali-nethunter-rootfs-${variant.id}-$arch.tar.xz"
    val re = Regex("""^([0-9a-fA-F]{64})\s+\*?${Regex.escape(name)}$""")
    val hash = sums.lineSequence().firstNotNullOfOrNull { re.matchEntire(it.trim()) }?.groupValues?.get(1) ?: return null
    return RootfsSource(KALI_BASE + name, name, hash.lowercase(), xz = true, stripComponents = 1)
  }

  const val KALI_BASE = "https://kali.download/nethunter-images/current/rootfs/"

  /** Debian slim rootfs published by the Debian docker-artifacts project (Git LFS), hash from raw. */
  fun debian(arch: String, sha256: String, suite: String = "trixie"): RootfsSource {
    val branch = mapOf("arm64" to "dist-arm64v8", "armhf" to "dist-arm32v7", "amd64" to "dist-amd64")[arch] ?: "dist-$arch"
    val url = "https://media.githubusercontent.com/media/debuerreotype/docker-debian-artifacts/$branch/$suite/slim/rootfs.tar.xz"
    return RootfsSource(url, "debian-$suite-$arch-rootfs.tar.xz", sha256, xz = true, stripComponents = 0)
  }

  fun debianHashUrl(arch: String, suite: String = "trixie"): String {
    val branch = mapOf("arm64" to "dist-arm64v8", "armhf" to "dist-arm32v7", "amd64" to "dist-amd64")[arch] ?: "dist-$arch"
    return "https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/$branch/$suite/slim/rootfs.tar.xz.sha256"
  }

  /** First 64/128-hex token of a checksum file, or null. */
  fun firstHash(text: String, length: Int): String? =
    Regex("(?i)\\b[0-9a-f]{$length}\\b").find(text)?.value?.lowercase()

  private fun versionKey(v: String): Long =
    v.split('.').fold(0L) { acc, p -> acc * 1000 + (p.toLongOrNull() ?: 0) }
}
