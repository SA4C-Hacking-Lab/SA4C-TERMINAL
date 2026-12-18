package com.example.tools

import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ToolAssetInstallerTest {
  @Test fun installsOnlyDeclaredToolEntrypoints() {
    val context = RuntimeEnvironment.getApplication()
    val destination = File(context.cacheDir, "tool-installer-test-${System.nanoTime()}")
    try {
      val installed = ToolAssetInstaller(context, installDirectory = destination).install()
      val registry = ToolRegistryParser.parse(installed.registryJson)
      assertTrue(registry.tools.isNotEmpty())
      registry.tools.forEach { tool ->
        val entry = File(installed.toolsRoot, tool.entrypoint).canonicalFile
        assertTrue(entry.path.startsWith(installed.toolsRoot.canonicalPath + File.separator))
        assertTrue(entry.isFile)
      }
      assertTrue(File(installed.toolsRoot, "registry/registry.json").isFile)
    } finally {
      destination.deleteRecursively()
    }
  }
}
