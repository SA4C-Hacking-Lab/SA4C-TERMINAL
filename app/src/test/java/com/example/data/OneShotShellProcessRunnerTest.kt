package com.example.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OneShotShellProcessRunnerTest {
  private val shell = if (File("/bin/sh").canExecute()) "/bin/sh" else "/system/bin/sh"

  @Test
  fun capturesOutputAndExitCode() {
    val result = OneShotShellProcessRunner.run(
      command = listOf(shell, "-c", "printf 'hello'; exit 7"),
      workDir = File("."),
      environment = emptyMap(),
      timeoutMillis = 2_000L,
    )

    assertEquals("hello", result.output)
    assertEquals(7, result.exitCode)
    assertFalse(result.timedOut)
    assertFalse(result.outputTruncated)
  }

  @Test
  fun timesOutAndTerminatesAStalledChild() {
    val result = OneShotShellProcessRunner.run(
      command = listOf(shell, "-c", "exec sleep 5"),
      workDir = File("."),
      environment = emptyMap(),
      timeoutMillis = 100L,
    )

    assertTrue(result.timedOut)
    assertNotNull(result.exitCode)
  }

  @Test
  fun timeoutTerminatesDirectChildBeforeReturning() {
    val workDir = Files.createTempDirectory("sa4c-timeout-test").toFile()
    val pidFile = File(workDir, "child.pid")

    try {
      val result = OneShotShellProcessRunner.run(
        command = listOf(shell, "-c", """echo $$ > child.pid; exec sleep 5"""),
        workDir = workDir,
        environment = emptyMap(),
        timeoutMillis = 150L,
      )

      assertTrue("The command must time out.", result.timedOut)
      assertNotNull("The terminated child must have an exit status.", result.exitCode)
      assertTrue("Child must publish its PID before timeout cleanup is checked.", pidFile.isFile)
      val childPid = pidFile.readText().trim().toLong()
      assertFalse(
        "The direct child process must be terminated before the runner returns.",
        ProcessHandle.of(childPid).map { it.isAlive }.orElse(false),
      )
    } finally {
      workDir.deleteRecursively()
    }
  }

  @Test
  fun timeoutCleansUpBlockedStandardInputWriter() {
    val result = OneShotShellProcessRunner.run(
      command = listOf(shell, "-c", "exec sleep 5"),
      workDir = File("."),
      environment = emptyMap(),
      stdin = ByteArray(4 * 1024 * 1024),
      timeoutMillis = 150L,
    )

    assertTrue(result.timedOut)
    val deadline = System.nanoTime() + 1_000_000_000L
    while (
      Thread.getAllStackTraces().keys.any {
        it.name == "sa4c-one-shot-stdin" && it.isAlive
      } && System.nanoTime() < deadline
    ) {
      Thread.sleep(10L)
    }
    assertFalse(
      "The stdin writer must not remain alive after timeout cleanup.",
      Thread.getAllStackTraces().keys.any {
        it.name == "sa4c-one-shot-stdin" && it.isAlive
      },
    )
  }

  @Test
  fun reportsTruncatedOutputWhenInheritedPipeOutlivesDirectChild() {
    val result = OneShotShellProcessRunner.run(
      command = listOf(shell, "-c", "(sleep 3) & printf 'ready'"),
      workDir = File("."),
      environment = emptyMap(),
      timeoutMillis = 2_000L,
    )

    assertEquals("ready", result.output)
    assertFalse(result.timedOut)
    assertTrue("An output pipe that remains open past the bounded drain window must be reported as truncated.", result.outputTruncated)
  }

  @Test
  fun writesAndClosesChildStandardInput() {
    val result = OneShotShellProcessRunner.run(
      command = listOf(shell, "-c", "cat"),
      workDir = File("."),
      environment = emptyMap(),
      stdin = "input-data".toByteArray(),
      timeoutMillis = 2_000L,
    )

    assertEquals("input-data", result.output)
    assertEquals(0, result.exitCode)
    assertFalse(result.timedOut)
  }

  @Test
  fun drainsLargeOutputAndCapsCapturedBytes() {
    val result = OneShotShellProcessRunner.run(
      command = listOf(shell, "-c", "i=0; while [ \"\$i\" -lt 20000 ]; do printf '0123456789'; i=\$((i+1)); done"),
      workDir = File("."),
      environment = emptyMap(),
      timeoutMillis = 5_000L,
      maxOutputBytes = 1024,
    )

    assertEquals(1024, result.output.toByteArray(Charsets.UTF_8).size)
    assertTrue(result.outputTruncated)
    assertFalse(result.timedOut)
  }

  @Test
  fun interruptionForceStopsChildAndPreservesInterruptStatus() {
    val workDir = Files.createTempDirectory("sa4c-interrupt-test").toFile()
    val pidFile = File(workDir, "child.pid")
    val failure = AtomicReference<Throwable?>()
    val interruptPreserved = AtomicBoolean(false)
    val worker = Thread {
      try {
        OneShotShellProcessRunner.run(
          command = listOf(shell, "-c", """echo ${'$'}${'$'} > child.pid; exec sleep 5"""),
          workDir = workDir,
          environment = emptyMap(),
          timeoutMillis = 10_000L,
        )
      } catch (error: Throwable) {
        failure.set(error)
      } finally {
        interruptPreserved.set(Thread.currentThread().isInterrupted)
      }
    }

    try {
      worker.start()
      val startupDeadline = System.nanoTime() + 2_000_000_000L
      while (!pidFile.exists() && System.nanoTime() < startupDeadline) {
        Thread.sleep(10L)
      }
      assertTrue("Child must publish its PID before the runner is interrupted.", pidFile.isFile)
      val childPid = pidFile.readText().trim().toLong()

      worker.interrupt()
      worker.join(3_000L)

      assertFalse("Interrupted runner must finish after stopping its child.", worker.isAlive)
      assertTrue(failure.get() is IOException)
      assertTrue("Caller interrupt status must be restored.", interruptPreserved.get())
      assertFalse(
        "The direct child process must be terminated before the runner returns.",
        ProcessHandle.of(childPid).map { it.isAlive }.orElse(false),
      )
    } finally {
      if (worker.isAlive) {
        worker.interrupt()
        worker.join(3_000L)
      }
      workDir.deleteRecursively()
    }
  }

  @Test
  fun rejectsInvalidExecutionLimits() {
    val command = listOf(shell, "-c", "true")
    assertTrue(runCatching {
      OneShotShellProcessRunner.run(command, File("."), emptyMap(), timeoutMillis = 0L)
    }.isFailure)
    assertTrue(runCatching {
      OneShotShellProcessRunner.run(command, File("."), emptyMap(), maxOutputBytes = -1)
    }.isFailure)
  }
}
