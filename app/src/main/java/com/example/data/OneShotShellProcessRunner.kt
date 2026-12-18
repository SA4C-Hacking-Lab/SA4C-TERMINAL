package com.example.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Bounded subprocess runner that drains output while the child is running. */
internal object OneShotShellProcessRunner {
  const val DEFAULT_TIMEOUT_MILLIS = 30_000L
  const val DEFAULT_MAX_OUTPUT_BYTES = 1024 * 1024

  data class Result(
    val output: String,
    val exitCode: Int?,
    val timedOut: Boolean,
    val outputTruncated: Boolean,
  )

  private fun Thread.joinQuietly(timeoutMillis: Long) {
    try {
      join(timeoutMillis)
    } catch (_: InterruptedException) {
      Thread.currentThread().interrupt()
    }
  }

  fun run(
    command: List<String>,
    workDir: File,
    environment: Map<String, String>,
    stdin: ByteArray? = null,
    timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    maxOutputBytes: Int = DEFAULT_MAX_OUTPUT_BYTES,
  ): Result {
    require(command.isNotEmpty()) { "Command must not be empty." }
    require(timeoutMillis > 0L) { "Timeout must be positive." }
    require(maxOutputBytes >= 0) { "Output limit must not be negative." }

    val builder = ProcessBuilder(command)
      .directory(workDir)
      .redirectErrorStream(true)
    builder.environment().putAll(environment)
    val process = builder.start()
    val output = ByteArrayOutputStream(minOf(maxOutputBytes, 8192))
    val outputLock = Any()
    var outputTruncated = false

    val reader = thread(name = "sa4c-one-shot-output", isDaemon = true) {
      try {
        process.inputStream.use { stream ->
          val buffer = ByteArray(8192)
          while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            synchronized(outputLock) {
              val remaining = (maxOutputBytes - output.size()).coerceAtLeast(0)
              val accepted = minOf(count, remaining)
              if (accepted > 0) output.write(buffer, 0, accepted)
              if (accepted < count) outputTruncated = true
            }
          }
        }
      } catch (_: IOException) {
        // Process termination can close the stream while the reader is draining it.
      }
    }

    val writer = thread(name = "sa4c-one-shot-stdin", isDaemon = true) {
      try {
        process.outputStream.use { stream ->
          if (stdin != null) stream.write(stdin)
          stream.flush()
        }
      } catch (_: IOException) {
        // A child that exits early may close stdin; this must not block output collection.
      }
    }

    var timedOut = false
    try {
      if (!process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
        timedOut = true
        process.destroy()
        if (!process.waitFor(250L, TimeUnit.MILLISECONDS)) {
          process.destroyForcibly()
          process.waitFor()
        }
      }
    } catch (interrupted: InterruptedException) {
      process.destroyForcibly()
      try {
        process.waitFor()
      } catch (cleanupInterrupted: InterruptedException) {
        interrupted.addSuppressed(cleanupInterrupted)
      }
      runCatching { process.inputStream.close() }
      runCatching { process.outputStream.close() }
      Thread.currentThread().interrupt()
      throw IOException("Interrupted while waiting for one-shot shell command.", interrupted)
    } finally {
      writer.joinQuietly(500L)
      if (writer.isAlive) {
        runCatching { process.outputStream.close() }
        writer.interrupt()
      }
      reader.joinQuietly(1_000L)
      if (reader.isAlive) {
        synchronized(outputLock) {
          outputTruncated = true
        }
        runCatching { process.inputStream.close() }
        reader.interrupt()
      }
    }

    val exitCode = runCatching { process.exitValue() }.getOrNull()
    val outputText = synchronized(outputLock) {
      output.toByteArray().toString(Charsets.UTF_8)
    }
    return Result(outputText, exitCode, timedOut, outputTruncated)
  }
}
