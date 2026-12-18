package com.example

import androidx.compose.ui.graphics.Color
import com.example.data.Sa4cCatalog
import com.example.model.OsEnvironmentType
import com.example.model.PackageManagerType
import com.example.terminal.AnsiTextParser
import com.example.terminal.BuiltInCliTools
import com.example.terminal.Sa4cScriptEngine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
  @Test
  fun catalog_covers_all_12_package_managers_and_systems() {
    val coveredManagers = Sa4cCatalog.packages.map { it.manager }.toSet()
    assertEquals(PackageManagerType.entries.toSet(), coveredManagers)
    assertTrue(Sa4cCatalog.systems.any { it.envType == OsEnvironmentType.KALI_LINUX })
    assertTrue(Sa4cCatalog.systems.any { it.envType == OsEnvironmentType.WINDOWS_11 })
    assertTrue(Sa4cCatalog.systems.any { it.envType == OsEnvironmentType.WINE_BOX64 })
  }

  @Test
  fun ansi_parser_strips_escape_codes_and_applies_styles() {
    val parsed = AnsiTextParser.parse("\u001B[32mSA4C\u001B[0m ready", Color.White)
    assertEquals("SA4C ready", parsed.text)
    assertTrue(parsed.spanStyles.isNotEmpty())
  }

  @Test
  fun script_engine_executes_python_and_node() {
    val tempDir = File(System.getProperty("java.io.tmpdir"), "sa4c_script_${System.nanoTime()}")
    tempDir.mkdirs()
    try {
      val pyOut = Sa4cScriptEngine.runPython(listOf("-c", "x = 6 * 7; print(x)"), tempDir)
      assertEquals("42", pyOut.first().first)

      val jsOut = Sa4cScriptEngine.runNode(listOf("-e", "let a = 10; console.log(a + 5)"), tempDir)
      assertEquals("15", jsOut.first().first)
    } finally {
      tempDir.deleteRecursively()
    }
  }

  @Test
  fun zip_and_hash_tools_work_on_jvm() {
    val tempDir = File(System.getProperty("java.io.tmpdir"), "sa4c_test_${System.nanoTime()}")
    tempDir.mkdirs()
    try {
      val sample = File(tempDir, "hello.txt").apply { writeText("SA4C-TERMINAL") }
      val hashOut = BuiltInCliTools.runHash("SHA-256", listOf(sample.name), tempDir)
      assertTrue(hashOut.first().first.contains("hello.txt"))

      val zipOut = BuiltInCliTools.runZip(listOf("bundle.zip", sample.name), tempDir)
      assertTrue(zipOut.first().first.contains("Created bundle.zip"))

      sample.delete()
      val unzipOut = BuiltInCliTools.runUnzip(listOf("bundle.zip"), tempDir)
      assertTrue(unzipOut.first().first.contains("Extracted 1 file"))
      assertEquals("SA4C-TERMINAL", File(tempDir, "hello.txt").readText())
    } finally {
      tempDir.deleteRecursively()
    }
  }

  @Test
  fun script_engine_handles_while_loops_and_john_cracks_hashes() {
    val tempDir = File(System.getProperty("java.io.tmpdir"), "sa4c_adv_${System.nanoTime()}")
    tempDir.mkdirs()
    try {
      val pyScript =
        """
        i = 0
        total = 0
        while i < 4:
            total = total + i
            i = i + 1
        print(total)
        """.trimIndent()
      val scriptFile = File(tempDir, "loop.py").apply { writeText(pyScript) }
      val pyOut = Sa4cScriptEngine.runPython(listOf(scriptFile.name), tempDir)
      assertEquals("6", pyOut.first().first)

      // 5f4dcc3b5aa765d61d8327deb882cf99 is MD5("password")
      val hashFile = File(tempDir, "hashes.txt").apply { writeText("admin:5f4dcc3b5aa765d61d8327deb882cf99\n") }
      val johnOut = BuiltInCliTools.runJohnCracker(listOf(hashFile.name), tempDir)
      assertTrue(johnOut.any { (line, _) -> line.contains("password") && line.contains("admin") })
    } finally {
      tempDir.deleteRecursively()
    }
  }

  @Test
  fun ssh2_framing_key_derivation_and_posix_tar_git_work() {
    // Verify SSH-2 RFC 4253 packet alignment & key derivation
    val pkt = com.example.terminal.Ssh2Client.buildPlainPacket(byteArrayOf(5, 0, 0, 0, 12), blockSize = 16)
    assertEquals(0, pkt.size % 16)
    val k1 = com.example.terminal.Ssh2Client.deriveKey("SHA-256", byteArrayOf(1, 2, 3), byteArrayOf(4, 5, 6), 'A', byteArrayOf(4, 5, 6), 32)
    val k2 = com.example.terminal.Ssh2Client.deriveKey("SHA-256", byteArrayOf(1, 2, 3), byteArrayOf(4, 5, 6), 'B', byteArrayOf(4, 5, 6), 32)
    assertEquals(32, k1.size)
    assertTrue(!k1.contentEquals(k2))

    // Verify POSIX tar.gz, grep, wc, sed, and local git
    val tempDir = File(System.getProperty("java.io.tmpdir"), "sa4c_posix_${System.nanoTime()}")
    tempDir.mkdirs()
    try {
      val logFile = File(tempDir, "app.log").apply { writeText("INFO ok\nERROR failed login\nINFO done\n") }
      val grepOut = com.example.terminal.PosixAndGitTools.runGrep(listOf("ERROR", "app.log"), tempDir, null)
      assertEquals(1, grepOut.size)
      assertTrue(grepOut.first().first.contains("failed login"))

      val sedOut = com.example.terminal.PosixAndGitTools.runSed(listOf("s/ERROR/WARN/g"), tempDir, listOf("ERROR one"))
      assertEquals("WARN one", sedOut.first().first)

      val wcOut = com.example.terminal.PosixAndGitTools.runWc(listOf("app.log"), tempDir, null)
      assertTrue(wcOut.first().first.trim().startsWith("3"))

      val tarCreate = com.example.terminal.PosixAndGitTools.runTar(listOf("-czf", "arc.tar.gz", "app.log"), tempDir)
      assertTrue(tarCreate.first().first.contains("Created arc.tar.gz"))
      logFile.delete()
      val tarExtract = com.example.terminal.PosixAndGitTools.runTar(listOf("-xzf", "arc.tar.gz"), tempDir)
      assertTrue(tarExtract.first().first.contains("Extracted 1 file"))
      assertTrue(File(tempDir, "app.log").readText().contains("failed login"))

      val pyFn =
        """
        def add(a, b):
            return a + b
        nums = [10, 20, 30]
        print(add(nums[0], nums[2]))
        """.trimIndent()
      File(tempDir, "fn.py").writeText(pyFn)
      val fnOut = Sa4cScriptEngine.runPython(listOf("fn.py"), tempDir)
      assertEquals("40", fnOut.first().first)

      val cSrc =
        """
        #include <stdio.h>
        int main() {
            int x = 21 * 2;
            printf("Answer=%d\n", x);
            return 0;
        }
        """.trimIndent()
      File(tempDir, "calc.c").writeText(cSrc)
      Sa4cScriptEngine.checkAndCompileC("gcc", listOf("calc.c", "-o", "calc"), tempDir, tempDir)
      assertTrue(File(tempDir, "calc").readText().contains("Answer=42"))
    } finally {
      tempDir.deleteRecursively()
    }
  }

  @Test
  fun ssh_keygen_git_diff_vt100_stdin_and_root_bridge_work() {
    val tempDir = File(System.getProperty("java.io.tmpdir"), "sa4c_new_${System.nanoTime()}")
    tempDir.mkdirs()
    try {
      // 1. SSH RSA-2048 keypair generation & reload
      val sshDir = File(tempDir, ".ssh")
      val (privFile, pubFile) = com.example.terminal.Ssh2Client.generateRsaKeyPair(sshDir, "sa4c@test")
      assertTrue(privFile.exists() && privFile.readText().contains("BEGIN PRIVATE KEY"))
      assertTrue(pubFile.exists() && pubFile.readText().startsWith("ssh-rsa "))
      val (_, pubBlob) = com.example.terminal.Ssh2Client.loadPrivateKeyAndPublicBlob(privFile)
      assertTrue(pubBlob.isNotEmpty())

      // 2. VT100 control normalization & \r overwrite resolution
      val normalized = AnsiTextParser.normalizeVt100("\u001B[?1049h\u001B[2JProgress 10%\rProgress 100%")
      assertEquals("Progress 100%", normalized)

      // 3. Python input() reading piped stdinLines + sys.argv
      val pyInput =
        """
        name = input("Name: ")
        print("Hello " + name)
        """.trimIndent()
      File(tempDir, "greet.py").writeText(pyInput)
      val pyOut = Sa4cScriptEngine.runPython(listOf("greet.py"), tempDir, stdinLines = listOf("SA4C"))
      assertEquals("Hello SA4C", pyOut.first().first)

      // 4. Git init/add/commit/diff
      val repoDir = File(tempDir, "repo").apply { mkdirs() }
      val codeFile = File(repoDir, "app.py").apply { writeText("print('v1')\n") }
      kotlinx.coroutines.runBlocking {
        com.example.terminal.PosixAndGitTools.runGit(listOf("init"), repoDir)
        com.example.terminal.PosixAndGitTools.runGit(listOf("add", "."), repoDir)
        com.example.terminal.PosixAndGitTools.runGit(listOf("commit", "-m", "initial"), repoDir)
        codeFile.writeText("print('v2')\n")
        val diffOut = com.example.terminal.PosixAndGitTools.runGit(listOf("diff"), repoDir)
        assertTrue(diffOut.any { (line, _) -> line.contains("- print('v1')") })
        assertTrue(diffOut.any { (line, _) -> line.contains("+ print('v2')") })
      }

      // 5. RootBridge safe detection check (must not crash in unrooted JVM/container)
      val rooted = com.example.terminal.RootBridge.isDeviceRooted()
      assertTrue(rooted || !rooted)
    } finally {
      tempDir.deleteRecursively()
    }
  }

  @Test
  fun ecdsa_known_hosts_git_branches_stash_modules_and_rootfs_work() {
    val tempDir = File(System.getProperty("java.io.tmpdir"), "sa4c_v2_${System.nanoTime()}")
    tempDir.mkdirs()
    try {
      // 1. ECDSA P-256 SSH-2 keypair & TOFU known_hosts MITM check
      val sshDir = File(tempDir, ".ssh")
      val (ecPriv, ecPub) = com.example.terminal.Ssh2Client.generateEcdsaKeyPair(sshDir, "sa4c@ec")
      assertTrue(ecPriv.exists() && ecPub.readText().startsWith("ecdsa-sha2-nistp256 "))
      val (_, ecBlob) = com.example.terminal.Ssh2Client.loadPrivateKeyAndPublicBlob(ecPriv)
      val knownHosts = File(sshDir, "known_hosts")
      val savedNote = com.example.terminal.Ssh2Client.verifyAndSaveKnownHost("example.org", 22, ecBlob, knownHosts)
      assertTrue(savedNote.contains("Added example.org"))
      val verifiedNote = com.example.terminal.Ssh2Client.verifyAndSaveKnownHost("example.org", 22, ecBlob, knownHosts)
      assertTrue(verifiedNote.contains("Known host verified"))
      val tamperedBlob = ecBlob.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 0xFF).toByte() }
      var mitmBlocked = false
      try {
        com.example.terminal.Ssh2Client.verifyAndSaveKnownHost("example.org", 22, tamperedBlob, knownHosts)
      } catch (_: SecurityException) {
        mitmBlocked = true
      }
      assertTrue(mitmBlocked)

      // 2. Git checkout -b, stash, stash pop, show, merge
      val repoDir = File(tempDir, "gitrepo").apply { mkdirs() }
      val f = File(repoDir, "main.txt").apply { writeText("base\n") }
      kotlinx.coroutines.runBlocking {
        com.example.terminal.PosixAndGitTools.runGit(listOf("init"), repoDir)
        com.example.terminal.PosixAndGitTools.runGit(listOf("add", "."), repoDir)
        com.example.terminal.PosixAndGitTools.runGit(listOf("commit", "-m", "base"), repoDir)
        com.example.terminal.PosixAndGitTools.runGit(listOf("checkout", "-b", "feat"), repoDir)
        File(repoDir, "feat.txt").writeText("feature\n")
        com.example.terminal.PosixAndGitTools.runGit(listOf("add", "."), repoDir)
        com.example.terminal.PosixAndGitTools.runGit(listOf("commit", "-m", "add feat"), repoDir)
        f.writeText("wip\n")
        com.example.terminal.PosixAndGitTools.runGit(listOf("stash"), repoDir)
        assertEquals("base\n", f.readText())
        com.example.terminal.PosixAndGitTools.runGit(listOf("stash", "pop"), repoDir)
        assertEquals("wip\n", f.readText())
        f.writeText("base\n")
        com.example.terminal.PosixAndGitTools.runGit(listOf("checkout", "main"), repoDir)
        com.example.terminal.PosixAndGitTools.runGit(listOf("merge", "feat"), repoDir)
        assertTrue(File(repoDir, "feat.txt").exists())
        val showOut = com.example.terminal.PosixAndGitTools.runGit(listOf("show"), repoDir)
        assertTrue(showOut.isNotEmpty())
      }

      // 3. Python local module import + json.loads + C for-loop compilation
      val pyWork = File(tempDir, "pywork").apply { mkdirs() }
      File(pyWork, "helper.py").writeText("def double(n):\n    return n * 2\n")
      File(pyWork, "main.py").writeText(
        """
        import helper
        import json
        data = json.loads('{"val": 11}')
        print(helper.double(data["val"]))
        """.trimIndent()
      )
      val pyOut = Sa4cScriptEngine.runPython(listOf("main.py"), pyWork)
      assertEquals("22", pyOut.first().first)

      val cLoop =
        """
        #include <stdio.h>
        int main() {
            int sum = 0;
            for (int i = 1; i <= 4; i++) {
                sum = sum + i;
            }
            printf("Sum=%d\n", sum);
            return 0;
        }
        """.trimIndent()
      File(pyWork, "loop.c").writeText(cLoop)
      Sa4cScriptEngine.checkAndCompileC("gcc", listOf("loop.c", "-o", "loop"), pyWork, pyWork)
      assertTrue(File(pyWork, "loop").readText().contains("Sum=10"))

      // 4. Isolated per-distro & per-VM RootFS provisioning
      val kaliHome = com.example.data.Sa4cRegistryAndRootfs.provisionEnvironmentRootfs(tempDir, OsEnvironmentType.KALI_LINUX)
      val winHome = com.example.data.Sa4cRegistryAndRootfs.provisionEnvironmentRootfs(tempDir, OsEnvironmentType.WINDOWS_11)
      assertTrue(kaliHome.exists() && File(tempDir, "rootfs/kali/etc/os-release").exists())
      assertTrue(winHome.exists() && File(tempDir, "rootfs/win11/C/Windows/win.ini").exists())
    } finally {
      tempDir.deleteRecursively()
    }
  }
}
