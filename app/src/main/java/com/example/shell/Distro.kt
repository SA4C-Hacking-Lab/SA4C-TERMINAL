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
  ARCH("archlinux", "Arch Linux", 2000, "/bin/bash"),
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
      Distro.ARCH -> listOf(LinuxRelease("rolling", "Rolling (latest after update)"))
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

  private fun debianBranch(arch: String) =
    mapOf("arm64" to "dist-arm64v8", "armhf" to "dist-arm32v7", "amd64" to "dist-amd64")[arch] ?: "dist-$arch"

  /**
   * Debian slim rootfs published by the debuerreotype/docker-debian-artifacts project. As of
   * late 2026 that repo moved from a flat `<suite>/slim/rootfs.tar.xz` file to an OCI blob layout
   * (verified live against the repo): the archive is now `<suite>/slim/oci/blobs/rootfs.tar.gz`
   * (gzip, not xz) and there is no more `.sha256` sidecar -- [debianHashUrl]/[debianLayerDigest]
   * below read the real checksum out of the matching image-manifest.json instead.
   */
  fun debian(arch: String, sha256: String, suite: String = "trixie"): RootfsSource {
    val branch = debianBranch(arch)
    val url = "https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/$branch/$suite/slim/oci/blobs/rootfs.tar.gz"
    return RootfsSource(url, "debian-$suite-$arch-rootfs.tar.gz", sha256, xz = false, stripComponents = 0)
  }

  fun debianHashUrl(arch: String, suite: String = "trixie"): String {
    val branch = debianBranch(arch)
    return "https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/$branch/$suite/slim/oci/blobs/image-manifest.json"
  }

  /**
   * image-manifest.json's one layer is the rootfs blob itself; its "digest" is the blob's own
   * sha256, so this is exactly the checksum rootfs.tar.gz must match -- no separate trust needed.
   */
  fun debianLayerDigest(manifestJson: String): String? =
    Regex(""""layers"\s*:\s*\[\s*\{[^}]*"digest"\s*:\s*"sha256:([0-9a-fA-F]{64})"""").find(manifestJson)?.groupValues?.get(1)?.lowercase()

  /**
   * Arch rootfs tarballs published for Termux's proot-distro (Arch Linux ARM on ARM, Arch on x86_64).
   * Checksums are pinned from its archlinux plug-in (v4.38.0). `pacman -Syu` brings it up to date.
   */
  fun arch(debianArch: String): RootfsSource? {
    val (name, sha) =
      when (debianArch) {
        "arm64" -> "aarch64" to "718151cc4adad701223c689a7e4690cb7710b7b16e9b23617b671856ff04d563"
        "armhf" -> "arm" to "abc5d7d135db40a9e27a724553101b6ea13341e084cbb8b1d38befd9088f88bc"
        "amd64" -> "x86_64" to "ebff09d2603f25205f1d8a2bd05b132fde571dd32f2ee58638f3a8dd8735282d"
        else -> return null
      }
    val file = "archlinux-$name-pd-v4.37.0.tar.xz"
    return RootfsSource("https://easycli.sh/proot-distro/$file", file, sha, xz = true, stripComponents = 1)
  }

  /** First 64/128-hex token of a checksum file, or null. */
  fun firstHash(text: String, length: Int): String? =
    Regex("(?i)\\b[0-9a-f]{$length}\\b").find(text)?.value?.lowercase()

  private fun versionKey(v: String): Long =
    v.split('.').fold(0L) { acc, p -> acc * 1000 + (p.toLongOrNull() ?: 0) }
}
