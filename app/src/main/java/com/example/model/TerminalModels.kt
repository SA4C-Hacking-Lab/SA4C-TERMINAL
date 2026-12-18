package com.example.model

enum class PackageManagerType(
  val id: String,
  val displayName: String,
  val cliCommand: String,
  val installPrefix: String,
  val ecosystem: String,
) {
  SA4C_PKG("pkg", "SA4C pkg / apt", "pkg", "pkg install", "Core Termux & Debian/Kali ABI"),
  PIP("pip", "pip / pip3", "pip", "pip install", "Python PyPI"),
  NPM("npm", "npm", "npm", "npm install -g", "Node.js Registry"),
  BUN_YARN_PNPM("bun", "bun / yarn / pnpm", "bun", "bun add -g", "Modern JS/TS Runtimes"),
  CARGO("cargo", "cargo", "cargo", "cargo install", "Rust Crates.io"),
  GO("go", "go", "go", "go install", "Go Modules"),
  GEM("gem", "gem", "gem", "gem install", "RubyGems"),
  COMPOSER("composer", "composer", "composer", "composer global require", "PHP Packagist"),
  PACMAN("pacman", "pacman", "pacman", "pacman -S", "Arch / BlackArch"),
  APK("apk", "apk", "apk", "apk add", "Alpine Linux"),
  DNF("dnf", "dnf", "dnf", "dnf install", "Fedora / RPM"),
  NIX_BREW("brew", "nix / brew", "brew", "brew install", "Universal Nix & Homebrew"),
}

enum class PackageCategory(val label: String) {
  ALL("All"),
  CORE_SHELL("Shells & Core"),
  SECURITY_PENTEST("Kali & Security"),
  LANGUAGES_COMPILERS("Languages & SDKs"),
  EMULATION_WINDOWS("Linux PRoot & Windows"),
  DEVOPS_CONTAINERS("Git & DevOps"),
  EDITORS_UTILS("Editors & Monitoring"),
}

data class PackageItem(
  val id: String,
  val name: String,
  val manager: PackageManagerType,
  val category: PackageCategory,
  val version: String,
  val sizeLabel: String,
  val description: String,
  val binaryName: String,
  val isPreinstalled: Boolean = false,
)

enum class SystemFamily(val label: String) {
  LINUX_DISTRO("Linux PRoot Distros"),
  WINDOWS_SYSTEM("Windows & x86/x64 VMs"),
}

enum class OsEnvironmentType(
  val id: String,
  val shortName: String,
  val promptUser: String,
  val promptHost: String,
  val defaultShell: String,
  val pkgTool: String,
) {
  SA4C_NATIVE("sa4c", "SA4C", "u0_sa4c", "sa4c-term", "zsh", "pkg"),
  KALI_LINUX("kali", "Kali", "kali", "nethunter", "zsh", "apt"),
  PARROT_OS("parrot", "Parrot", "parrot", "parrotsec", "bash", "apt"),
  BLACKARCH("blackarch", "BlackArch", "root", "blackarch", "zsh", "pacman"),
  UBUNTU("ubuntu", "Ubuntu", "ubuntu", "jammy", "bash", "apt"),
  DEBIAN("debian", "Debian", "debian", "bookworm", "bash", "apt"),
  ARCH_LINUX("archlinux", "Arch", "arch", "archlinux", "zsh", "pacman"),
  ALPINE("alpine", "Alpine", "alpine", "alpine3.21", "ash", "apk"),
  FEDORA("fedora", "Fedora", "fedora", "fedora41", "bash", "dnf"),
  WINDOWS_11("win11", "Win11", "SA4C", "WIN11-PRO", "pwsh", "winget"),
  WINDOWS_10("win10", "Win10", "SA4C", "WIN10-LTSC", "cmd", "choco"),
  WINDOWS_7("win7", "Win7", "Admin", "WIN7-TINY", "cmd", "choco"),
  WINE_BOX64("wine", "Wine64", "wine", "box64-host", "wineconsole", "winetricks"),
}

data class SystemProfile(
  val id: String,
  val name: String,
  val envType: OsEnvironmentType,
  val family: SystemFamily,
  val architecture: String,
  val kernelOrBuild: String,
  val packageManagerHint: String,
  val diskSizeGb: Int,
  val ramMb: Int,
  val cpuCores: Int,
  val displayBackend: String,
  val description: String,
  val launchCommand: String,
  val isInstalled: Boolean = false,
  val isRunning: Boolean = false,
)

enum class TerminalLineKind {
  COMMAND,
  OUTPUT,
  SUCCESS,
  INFO,
  WARNING,
  ERROR,
  BANNER,
}

data class TerminalLine(
  val id: Long,
  val text: String,
  val kind: TerminalLineKind = TerminalLineKind.OUTPUT,
)

data class TerminalSession(
  val id: String,
  val title: String,
  val environment: OsEnvironmentType,
  val workingDir: String,
  val lines: List<TerminalLine>,
  val commandHistory: List<String> = emptyList(),
  val isExecuting: Boolean = false,
)

data class WorkspaceFile(
  val name: String,
  val relativePath: String,
  val isDirectory: Boolean,
  val sizeBytes: Long,
  val lastModified: Long,
)

data class DeviceTelemetry(
  val cpuArch: String,
  val cores: Int,
  val totalRamMb: Long,
  val availRamMb: Long,
  val freeStorageGb: Double,
  val totalStorageGb: Double,
  val androidVersion: String,
  val apiLevel: Int,
  val kernelVersion: String,
  val isRooted: Boolean = false,
)
