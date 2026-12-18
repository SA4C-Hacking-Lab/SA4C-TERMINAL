package com.example

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.Sa4cCatalog
import com.example.data.Sa4cEnvironmentRepository
import com.example.model.OsEnvironmentType
import com.example.model.PackageManagerType
import com.example.terminal.AnsiTextParser
import com.example.terminal.BuiltInCliTools
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `app name matches SA4C-TERMINAL`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("SA4C-TERMINAL", appName)
  }

  @Test
  fun `catalog covers all 12 package managers and linux to windows systems`() {
    val coveredManagers = Sa4cCatalog.packages.map { it.manager }.toSet()
    assertEquals(PackageManagerType.entries.toSet(), coveredManagers)
    assertTrue(Sa4cCatalog.systems.any { it.envType == OsEnvironmentType.KALI_LINUX })
    assertTrue(Sa4cCatalog.systems.any { it.envType == OsEnvironmentType.WINDOWS_11 })
    assertTrue(Sa4cCatalog.systems.any { it.envType == OsEnvironmentType.WINE_BOX64 })
  }

  @Test
  fun `ansi parser strips escape codes cleanly`() {
    val parsed = AnsiTextParser.parse("\u001B[32mSA4C\u001B[0m ready", Color.White)
    assertEquals("SA4C ready", parsed.text)
    assertTrue(parsed.spanStyles.isNotEmpty())
  }

  @Test
  fun `built in cli tools work in sandbox`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = Sa4cEnvironmentRepository(context)
    repo.bootstrapFilesystem()

    val base64Out = BuiltInCliTools.runBase64(listOf("SA4C"), repo.homeDir)
    assertEquals("U0E0Qw==", base64Out.first().first)

    val jsonFile = File(repo.homeDir, "projects/config.json")
    assertTrue(jsonFile.exists())
    val jqOut = BuiltInCliTools.runJq(listOf("projects/config.json"), repo.homeDir)
    assertTrue(jqOut.any { it.first.contains("SA4C-TERMINAL") })

    val kaliRes = repo.executeCommand("proot-distro login kali", OsEnvironmentType.SA4C_NATIVE, "~")
    assertTrue(kaliRes is Sa4cEnvironmentRepository.CommandResult.Immediate)
    val immediate = kaliRes as Sa4cEnvironmentRepository.CommandResult.Immediate
    assertEquals(OsEnvironmentType.KALI_LINUX, immediate.switchEnvironment)
  }
}
