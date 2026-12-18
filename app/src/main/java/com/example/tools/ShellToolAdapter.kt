package com.example.tools

import java.io.File

/**
 * Narrow bridge to the app's existing command/session implementation.
 * Supply a callback backed by the current terminal dispatcher; this class does not create
 * another shell process, parser, session, or dispatcher.
 */
class ShellToolAdapter(
  private val existingShellRunner: (command: String, workingDirectory: File) -> ToolExecutionResult,
) : ToolCommandRunner {
  override fun run(command: String, workingDirectory: File): ToolExecutionResult =
    existingShellRunner(command, workingDirectory)
}
