# Tool Integration Interface

## Architectural boundary
The Android app remains the owner of terminal sessions, environment selection, user consent, and process lifecycle. Tools remain independent implementations under tools/. The app communicates with tools through a small adapter boundary; tools must not call Android UI, ViewModels, repositories, or services directly.

## Contract
A Tool Manager implementation should expose:
- listTools(): registry metadata and current readiness state.
- inspectTool(toolId): validate metadata, entrypoint, dependencies, and platform compatibility without executing the tool.
- runTool(toolId, arguments, workingDirectory, consent): validate the request, enforce permission policy, execute through the declared interface, and return a structured result.
- getToolEvents(limit): bounded diagnostic events with secrets and sensitive argument values redacted.

Structured result fields:
- toolId
- status: success, rejected, unavailable, failed, or cancelled
- exitCode (nullable)
- stdout and stderr (bounded)
- startedAt and durationMs
- errorCode (nullable, stable machine-readable code)

## Android adapter placement
The reviewed integration point is the existing command dispatch path in Sa4cEnvironmentRepository.executeCommand()/executeSingleSegment(). The adapter should be a separate Kotlin package under app/src/main/java/com/example/tools/; the command dispatcher should only delegate to it for the reserved sa4c-tools command.

Do not introduce a second shell parser. Reuse the existing argument tokenizer and current session working directory. Do not bypass existing environment boundaries or run commands with elevated privileges.

## Execution policy
1. Resolve the tool by exact registry ID; never execute a user-supplied entrypoint path.
2. Canonicalize the entrypoint and verify it remains under the configured tools root.
3. Check required commands and versions before execution.
4. Use argument arrays / ProcessBuilder, never shell string concatenation or eval.
5. Bound execution time and captured output; support cancellation.
6. Keep the default working directory inside the active user's workspace.
7. Require explicit confirmation for tools declaring writes, network access, external storage, or other sensitive capability.
8. Redact secrets from logs and surface structured errors rather than throwing through the UI boundary.

## Current integration status
This contract is documentation only at this stage. The existing Go runner is registered as standalone; the Android adapter, runtime registry loader, manager, and app-level integration tests are not yet implemented. This avoids modifying the app command dispatcher before its integration change can be isolated and reviewed against the other development workstream.
