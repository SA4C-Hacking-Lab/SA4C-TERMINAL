package com.example.tools

import org.json.JSONObject

data class ToolRequirement(val type: String, val name: String, val minimumVersion: String? = null)
data class ToolPermissions(val network: String, val filesystem: String, val elevation: String)
data class ToolStatus(val distribution: String, val integration: String, val testStatus: String)
data class ToolDefinition(
  val id: String, val name: String, val description: String, val version: String,
  val category: String, val entrypoint: String, val executionInterface: String,
  val command: String, val requirements: List<ToolRequirement>,
  val permissions: ToolPermissions, val status: ToolStatus,
)
data class ToolRegistry(val schemaVersion: Int, val registryVersion: String, val tools: List<ToolDefinition>)
class RegistryException(message: String) : IllegalArgumentException(message)

object ToolRegistryParser {
  private val idPattern = Regex("^[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+$")
  private val safePathPattern = Regex("^[A-Za-z0-9._/-]+$")
  private val semverPattern = Regex("^\\d+\\.\\d+\\.\\d+$")
  private val commandPattern = Regex("^[A-Za-z0-9_.+-]+$")
  private val categories = setOf("system", "files", "network", "developer", "packages", "environment", "utilities")
  private val integrationStates = setOf("standalone", "adapter-ready", "integrated", "unavailable", "failed")

  fun parse(json: String): ToolRegistry {
    val root = try { JSONObject(json) } catch (e: Exception) {
      throw RegistryException("Registry JSON is invalid: ${e.message ?: "parse error"}")
    }
    val schemaValue = root.opt("schema_version")
    val schema = when (schemaValue) {
      is Int -> schemaValue
      is Long -> if (schemaValue == 1L) 1 else null
      else -> null
    }
    if (schema != 1) throw RegistryException("Unsupported registry schema_version")
    val version = required(root, "registry_version")
    if (!semverPattern.matches(version)) throw RegistryException("Invalid registry_version: $version")
    val array = root.optJSONArray("tools") ?: throw RegistryException("tools array is required")
    if (array.length() == 0) throw RegistryException("tools array must not be empty")
    val ids = HashSet<String>()
    val entrypoints = HashSet<String>()
    val tools = (0 until array.length()).map { index ->
      val item = array.optJSONObject(index) ?: throw RegistryException("tools[$index] must be an object")
      val id = required(item, "id")
      if (!idPattern.matches(id) || !ids.add(id)) throw RegistryException("Invalid or duplicate tool id: $id")
      val name = required(item, "name")
      val description = required(item, "description")
      val toolVersion = required(item, "version")
      if (!semverPattern.matches(toolVersion)) throw RegistryException("Invalid version for $id")
      val category = required(item, "category")
      if (category !in categories) throw RegistryException("Unsupported category for $id: $category")
      val entrypoint = required(item, "entrypoint")
      if (!safePathPattern.matches(entrypoint) || entrypoint.startsWith("/") ||
        entrypoint.split('/').any { it == ".." || it.isBlank() } || !entrypoint.startsWith("$category/")) {
        throw RegistryException("Unsafe or misplaced entrypoint for $id")
      }
      if (!entrypoints.add(entrypoint)) throw RegistryException("Duplicate entrypoint: $entrypoint")
      val execution = item.optJSONObject("execution") ?: throw RegistryException("execution is required for $id")
      val executionInterface = required(execution, "interface")
      val command = required(execution, "command")
      val compatibleExecution = (executionInterface == "posix-shell" && command in setOf("sh", "python3")) ||
        (executionInterface == "android-process" && command == "android-process")
      if (!compatibleExecution) throw RegistryException("Unsupported execution interface/command for $id")
      val reqArray = item.optJSONArray("requirements") ?: throw RegistryException("requirements are required for $id")
      val requirements = (0 until reqArray.length()).map { reqIndex ->
        val req = reqArray.optJSONObject(reqIndex) ?: throw RegistryException("Invalid requirement in $id")
        val type = required(req, "type")
        val requirementName = required(req, "name")
        if (type != "command" || !commandPattern.matches(requirementName)) {
          throw RegistryException("Unsupported or invalid requirement in $id")
        }
        val minimumRaw = req.opt("minimum_version")
        val minimumVersion = when (minimumRaw) {
          null, JSONObject.NULL -> null
          is String -> minimumRaw.takeIf { it.isNotBlank() }
            ?: throw RegistryException("Invalid minimum_version in $id")
          else -> throw RegistryException("Invalid minimum_version in $id")
        }
        ToolRequirement(type, requirementName, minimumVersion)
      }
      val p = item.optJSONObject("permissions") ?: throw RegistryException("permissions are required for $id")
      val permissions = ToolPermissions(required(p, "network"), required(p, "filesystem"), required(p, "elevation"))
      if (permissions.elevation != "never") throw RegistryException("Elevated tools are not supported: $id")
      val s = item.optJSONObject("status") ?: throw RegistryException("status is required for $id")
      val integration = required(s, "integration")
      if (integration !in integrationStates) throw RegistryException("Invalid integration state for $id")
      val status = ToolStatus(required(s, "distribution"), integration, required(s, "test_status"))
      ToolDefinition(id, name, description, toolVersion, category, entrypoint,
        executionInterface, command, requirements, permissions, status)
    }
    return ToolRegistry(schema, version, tools)
  }

  private fun required(obj: JSONObject, key: String): String {
    val value = obj.opt(key) as? String
    return value?.takeIf { it.isNotBlank() }
      ?: throw RegistryException("Required string field '$key' is missing")
  }
}
