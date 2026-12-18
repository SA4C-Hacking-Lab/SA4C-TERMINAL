package com.example

import com.example.shell.RunScriptReceiver
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RunScriptReceiverTest {
  @Test
  fun `needs the token and a plain file name`() {
    val dir = Files.createTempDirectory("t").toFile()
    File(dir, "job.sh").writeText("true")
    val token = "a".repeat(48)
    assertNull(RunScriptReceiver.permitted(dir, token, "job.sh")) // not enabled
    File(dir, "token").writeText(token)
    assertNotNull(RunScriptReceiver.permitted(dir, token, "job.sh"))
    assertNull(RunScriptReceiver.permitted(dir, "b".repeat(48), "job.sh"))
    assertNull(RunScriptReceiver.permitted(dir, token, "../job.sh"))
    assertNull(RunScriptReceiver.permitted(dir, token, "token"))
  }
}
