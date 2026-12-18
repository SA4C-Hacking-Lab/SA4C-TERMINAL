package com.example.shell

import com.example.data.OneShotShellProcessRunner
import org.junit.Assert.assertEquals
import org.junit.Test

class LinuxBackupProcessPolicyTest {
  @Test
  fun timeoutProducesAnActionableBackupError() {
    val result = OneShotShellProcessRunner.Result(
      output = "still working",
      exitCode = null,
      timedOut = true,
      outputTruncated = false,
    )

    assertEquals(
      "Backup creation timed out after 30 minutes.",
      LinuxBackupProcessPolicy.timeoutMessage(),
    )
    assertEquals(
      LinuxBackupProcessPolicy.timeoutMessage(),
      LinuxBackupProcessPolicy.errorMessage(result),
    )
  }

  @Test
  fun failureUsesLastNonBlankDiagnosticLine() {
    val result = OneShotShellProcessRunner.Result(
      output = "starting backup\n\narchive write failed\n",
      exitCode = 1,
      timedOut = false,
      outputTruncated = false,
    )

    assertEquals("archive write failed", LinuxBackupProcessPolicy.failureMessage(result))
  }

  @Test
  fun emptyTruncatedDiagnosticUsesBoundedFallbackMessage() {
    val result = OneShotShellProcessRunner.Result(
      output = "",
      exitCode = 1,
      timedOut = false,
      outputTruncated = true,
    )

    assertEquals(
      "Backup creation failed; diagnostic output was truncated.",
      LinuxBackupProcessPolicy.failureMessage(result),
    )
  }
}
