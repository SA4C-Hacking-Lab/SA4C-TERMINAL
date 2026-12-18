package com.example.tools

import android.content.Context
import java.io.File

data class InstalledToolBundle(
  val registryJson: String,
  val toolsRoot: File,
)

/**
 * Installs only the registry-declared entrypoints from the packaged tools asset tree.
 * The registry itself is parsed before any entrypoint is copied.
 */
class ToolAssetInstaller(
  private val context: Context,
  private val assetRoot: String = "",
  private val installDirectory: File = File(context.filesDir, "sa4c-tools"),
) {
  fun install(): InstalledToolBundle {
    val registryAsset = listOf(assetRoot, "registry/registry.json")
      .filter { it.isNotBlank() }.joinToString("/")
    val registryJson = context.assets.open(registryAsset).bufferedReader().use { it.readText() }
    val registry = ToolRegistryParser.parse(registryJson)

    val root = installDirectory.canonicalFile
    if (!root.exists() && !root.mkdirs()) {
      throw IllegalStateException("Unable to create tools directory")
    }
    val registryFile = File(root, "registry/registry.json").canonicalFile
    require(registryFile.path.startsWith(root.path + File.separator)) {
      "Registry destination escaped tools directory"
    }
    registryFile.parentFile?.mkdirs()
    registryFile.writeText(registryJson)

    registry.tools.forEach { tool ->
      val destination = File(root, tool.entrypoint).canonicalFile
      require(destination.path.startsWith(root.path + File.separator)) {
        "Tool entrypoint escaped tools directory: ${tool.id}"
      }
      destination.parentFile?.mkdirs()
      val assetPath = listOf(assetRoot, tool.entrypoint)
        .filter { it.isNotBlank() }.joinToString("/")
      context.assets.open(assetPath).use { input ->
        destination.outputStream().use { output -> input.copyTo(output) }
      }
    }
    return InstalledToolBundle(registryJson, root)
  }
}
