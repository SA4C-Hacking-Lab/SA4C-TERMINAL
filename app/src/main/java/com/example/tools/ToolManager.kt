package com.example.tools

import java.io.File

enum class ToolErrorCode { REGISTRY_INVALID, TOOL_NOT_FOUND, UNSUPPORTED_INTERFACE, ENTRYPOINT_MISSING, DEPENDENCY_MISSING, PERMISSION_DENIED, EXECUTION_FAILED, EXECUTION_TIMEOUT }

data class ToolExecutionResult(
  val success: Boolean,
  val exitCode: Int,
  val stdout: String = "",
  val stderr: String = "",
  val errorCode: ToolErrorCode? = null,
  val errorMessage: String? = null,
  val truncated: Boolean = false,
)

fun interface ToolCommandRunner {
  /** Must execute through the host's existing shell/session and enforce its own timeout. */
  fun run(command: String, workingDirectory: File): ToolExecutionResult
}

fun interface ToolPermissionGate {
  fun isAllowed(tool: ToolDefinition): Boolean
}

class ToolManager(
  registryJson: String,
  private val toolsRoot: File,
  private val commandAvailable: (String) -> Boolean,
  private val permissionGate: ToolPermissionGate,
  private val runner: ToolCommandRunner,
  private val commandVersionAvailable: (String, String) -> Boolean = { _, _ -> false },
  private val outputLimitChars: Int = 64 * 1024,
) {
  private val registry: ToolRegistry = try {
    ToolRegistryParser.parse(registryJson)
  } catch (e: Exception) {
    throw RegistryException(e.message ?: "Registry invalid")
  }

  init {
    require(outputLimitChars >= 0) { "outputLimitChars must not be negative" }
  }

  fun listTools(): List<ToolDefinition> = registry.tools

  fun inspectTool(toolId: String): ToolDefinition? = registry.tools.firstOrNull { it.id == toolId }

  fun runTool(toolId: String): ToolExecutionResult {
    val tool = inspectTool(toolId)
      ?: return failure(ToolErrorCode.TOOL_NOT_FOUND, "Tool not found: $toolId")
    if (tool.executionInterface != "posix-shell" || tool.command != "sh") {
      return failure(ToolErrorCode.UNSUPPORTED_INTERFACE, "Unsupported execution interface for ${tool.id}")
    }

    val root: File
    val entry: File
    try {
      root = toolsRoot.canonicalFile
      entry = File(root, tool.entrypoint).canonicalFile
    } catch (_: Exception) {
      return failure(ToolErrorCode.ENTRYPOINT_MISSING, "Unable to resolve tool entrypoint safely")
    }
    if (!entry.path.startsWith(root.path.trimEnd(File.separatorChar) + File.separator) || !entry.isFile) {
      return failure(ToolErrorCode.ENTRYPOINT_MISSING, "Tool entrypoint is missing or outside tools root")
    }
    if (tool.requirements.any { it.type != "command" }) {
      return failure(ToolErrorCode.DEPENDENCY_MISSING, "Unsupported dependency requirement type")
    }

    val missing = try {
      tool.requirements.filter { requirement ->
        !commandAvailable(requirement.name) ||
          (requirement.minimumVersion != null &&
            !commandVersionAvailable(requirement.name, requirement.minimumVersion))
      }
    } catch (_: Exception) {
      // Host dependency probes are external callbacks. Any uncertainty must block execution.
      return failure(ToolErrorCode.DEPENDENCY_MISSING, "Dependency verification failed")
    }
    if (missing.isNotEmpty()) {
      return failure(ToolErrorCode.DEPENDENCY_MISSING,
        "Missing or insufficient command: ${missing.joinToString { it.name }}")
    }

    val permitted = try {
      permissionGate.isAllowed(tool)
    } catch (_: Exception) {
      // A broken permission provider is not an implicit grant.
      return failure(ToolErrorCode.PERMISSION_DENIED, "Permission verification failed")
    }
    if (!permitted) {
      return failure(ToolErrorCode.PERMISSION_DENIED, "Permission not granted for ${tool.id}")
    }

    val command = "sh '${entry.path.replace("'", "'\\''")}'"
    return try {
      val result = runner.run(command, root)
      val stdout = result.stdout.take(outputLimitChars)
      val remaining = (outputLimitChars - stdout.length).coerceAtLeast(0)
      val stderr = result.stderr.take(remaining)
      result.copy(stdout = stdout, stderr = stderr,
        truncated = result.truncated || stdout.length < result.stdout.length || stderr.length < result.stderr.length)
    } catch (e: Exception) {
      failure(ToolErrorCode.EXECUTION_FAILED, e.message ?: "Tool execution failed")
    }
  }

  private fun failure(code: ToolErrorCode, message: String) =
    ToolExecutionResult(false, -1, errorCode = code, errorMessage = message)
}
