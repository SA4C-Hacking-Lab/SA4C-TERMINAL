package com.example.tools

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ToolManagerTest {
  private val registry = """
    {"schema_version":1,"registry_version":"1.0.0","tools":[{
      "id":"sa4c.test.echo","name":"Echo","description":"test tool","version":"1.0.0",
      "category":"utilities","entrypoint":"utilities/echo.sh",
      "execution":{"interface":"posix-shell","command":"sh"},
      "requirements":[{"type":"command","name":"sh","minimum_version":null}],
      "permissions":{"network":"none","filesystem":"read-only","elevation":"never"},
      "status":{"distribution":"repository","integration":"standalone","test_status":"not-run"}
    }]}
  """.trimIndent()

  private fun manager(root: File, available: (String) -> Boolean = { true },
    allowed: Boolean = true, runner: ToolCommandRunner = ToolCommandRunner { _, _ ->
      ToolExecutionResult(true, 0, "ok")
    }) = ToolManager(registry, root, available, ToolPermissionGate { allowed }, runner)

  private fun createEntrypoint(root: File) {
    File(root, "utilities").mkdirs()
    File(root, "utilities/echo.sh").writeText("echo ok")
  }

  @Test fun parsesAndListsRegistry() {
    val parsed = ToolRegistryParser.parse(registry)
    assertEquals(1, parsed.tools.size)
    assertEquals("sa4c.test.echo", parsed.tools.single().id)
  }

  @Test fun rejectsEmptyRegistryDuplicateIdsAndDuplicateEntrypoints() {
    try {
      ToolRegistryParser.parse("""{"schema_version":1,"registry_version":"1.0.0","tools":[]}""")
      fail("empty registry should fail")
    } catch (_: RegistryException) { }

    val item = registry.substringAfter("\"tools\":[", "").substringBeforeLast("]}")
    val duplicateId = registry.replace("\"tools\":[", "\"tools\":[$item, ")
    try { ToolRegistryParser.parse(duplicateId); fail("duplicate id should fail") }
    catch (_: RegistryException) { }

    val duplicateEntry = registry.replace(item, item + "," + item.replace("sa4c.test.echo", "sa4c.test.other"))
    try { ToolRegistryParser.parse(duplicateEntry); fail("duplicate entrypoint should fail") }
    catch (_: RegistryException) { }
  }

  @Test fun rejectsInvalidCategoryAndExecutionPair() {
    try {
      ToolRegistryParser.parse(registry.replace("\"category\":\"utilities\"", "\"category\":\"invalid\""))
      fail("invalid category should fail")
    } catch (_: RegistryException) { }
    try {
      ToolRegistryParser.parse(registry.replace("\"command\":\"sh\"", "\"command\":\"python\""))
      fail("invalid execution pair should fail")
    } catch (_: RegistryException) { }
  }

  @Test fun rejectsTraversalEntrypointAndNonStringMetadata() {
    try {
      ToolRegistryParser.parse(registry.replace("utilities/echo.sh", "../outside.sh"))
      fail("traversal should fail")
    } catch (_: RegistryException) { }
    try {
      ToolRegistryParser.parse(registry.replace("\"name\":\"Echo\"", "\"name\":42"))
      fail("numeric name should fail")
    } catch (_: RegistryException) { }
  }

  @Test fun reportsMissingDependency() {
    val root = Files.createTempDirectory("sa4c-tool-test").toFile()
    createEntrypoint(root)
    val result = manager(root, available = { false }).runTool("sa4c.test.echo")
    assertEquals(ToolErrorCode.DEPENDENCY_MISSING, result.errorCode)
  }

  @Test fun enforcesMinimumDependencyVersion() {
    val versioned = registry.replace(""" "minimum_version":null """.trim(), """ "minimum_version":"3.8" """.trim())
    val root = Files.createTempDirectory("sa4c-tool-test").toFile()
    createEntrypoint(root)
    val blocked = ToolManager(versioned, root, { true }, ToolPermissionGate { true },
      ToolCommandRunner { _, _ -> ToolExecutionResult(true, 0) },
      commandVersionAvailable = { _, _ -> false })
    assertEquals(ToolErrorCode.DEPENDENCY_MISSING, blocked.runTool("sa4c.test.echo").errorCode)
    val allowed = ToolManager(versioned, root, { true }, ToolPermissionGate { true },
      ToolCommandRunner { _, _ -> ToolExecutionResult(true, 0) },
      commandVersionAvailable = { _, required -> required == "3.8" })
    assertTrue(allowed.runTool("sa4c.test.echo").success)
  }

  @Test fun enforcesPermissionGate() {
    val root = Files.createTempDirectory("sa4c-tool-test").toFile()
    createEntrypoint(root)
    val result = manager(root, allowed = false).runTool("sa4c.test.echo")
    assertEquals(ToolErrorCode.PERMISSION_DENIED, result.errorCode)
  }

  @Test fun failsClosedWhenDependencyProbeThrows() {
    val root = Files.createTempDirectory("sa4c-tool-test").toFile()
    createEntrypoint(root)
    val manager = ToolManager(registry, root, { throw IllegalStateException("probe failed") },
      ToolPermissionGate { true }, ToolCommandRunner { _, _ ->
        fail("runner must not be invoked after dependency probe failure")
        ToolExecutionResult(true, 0)
      })
    val result = manager.runTool("sa4c.test.echo")
    assertEquals(ToolErrorCode.DEPENDENCY_MISSING, result.errorCode)
  }

  @Test fun failsClosedWhenVersionProbeThrows() {
    val versioned = registry.replace(""" "minimum_version":null """.trim(), """ "minimum_version":"3.8" """.trim())
    val root = Files.createTempDirectory("sa4c-tool-test").toFile()
    createEntrypoint(root)
    val manager = ToolManager(versioned, root, { true }, ToolPermissionGate { true },
      ToolCommandRunner { _, _ ->
        fail("runner must not be invoked after version probe failure")
        ToolExecutionResult(true, 0)
      }, commandVersionAvailable = { _, _ -> throw IllegalStateException("version probe failed") })
    val result = manager.runTool("sa4c.test.echo")
    assertEquals(ToolErrorCode.DEPENDENCY_MISSING, result.errorCode)
  }

  @Test fun failsClosedWhenPermissionGateThrows() {
    val root = Files.createTempDirectory("sa4c-tool-test").toFile()
    createEntrypoint(root)
    val manager = ToolManager(registry, root, { true },
      ToolPermissionGate { throw IllegalStateException("permission provider failed") },
      ToolCommandRunner { _, _ ->
        fail("runner must not be invoked after permission check failure")
        ToolExecutionResult(true, 0)
      })
    val result = manager.runTool("sa4c.test.echo")
    assertEquals(ToolErrorCode.PERMISSION_DENIED, result.errorCode)
  }

  @Test fun convertsRunnerExceptionToExecutionFailure() {
    val root = Files.createTempDirectory("sa4c-tool-test").toFile()
    createEntrypoint(root)
    val manager = ToolManager(registry, root, { true }, ToolPermissionGate { true },
      ToolCommandRunner { _, _ -> throw IllegalStateException("host runner failed") })
    val result = manager.runTool("sa4c.test.echo")
    assertEquals(ToolErrorCode.EXECUTION_FAILED, result.errorCode)
    assertFalse(result.success)
  }

  @Test fun rejectsSymlinkedEntrypointOutsideToolsRoot() {
    val root = Files.createTempDirectory("sa4c-tool-test").toFile()
    val outside = Files.createTempFile("sa4c-outside", ".sh")
    File(root, "utilities").mkdirs()
    Files.createSymbolicLink(File(root, "utilities/echo.sh").toPath(), outside)
    val result = manager(root).runTool("sa4c.test.echo")
    assertEquals(ToolErrorCode.ENTRYPOINT_MISSING, result.errorCode)
    outside.toFile().delete()
  }

  @Test fun rejectsMissingEntrypointAndUnknownTool() {
    val root = Files.createTempDirectory("sa4c-tool-test").toFile()
    assertEquals(ToolErrorCode.ENTRYPOINT_MISSING, manager(root).runTool("sa4c.test.echo").errorCode)
    assertEquals(ToolErrorCode.TOOL_NOT_FOUND, manager(root).runTool("missing").errorCode)
  }

  @Test fun rejectsNegativeOutputLimit() {
    try {
      ToolManager(registry, File("."), { true }, ToolPermissionGate { true },
        ToolCommandRunner { _, _ -> ToolExecutionResult(true, 0) }, outputLimitChars = -1)
      fail("negative output limit should fail")
    } catch (_: IllegalArgumentException) { }
  }

  @Test fun runsThroughInjectedHostAndBoundsOutput() {
    val root = Files.createTempDirectory("sa4c-tool-test").toFile()
    createEntrypoint(root)
    var seen = ""
    val manager = ToolManager(registry, root, { true }, ToolPermissionGate { true },
      ToolCommandRunner { command, cwd ->
        seen = command
        assertEquals(root.canonicalFile, cwd.canonicalFile)
        ToolExecutionResult(true, 0, "0123456789")
      }, outputLimitChars = 5)
    val result = manager.runTool("sa4c.test.echo")
    assertTrue(seen.startsWith("sh '"))
    assertEquals("01234", result.stdout)
    assertTrue(result.truncated)
  }
}
