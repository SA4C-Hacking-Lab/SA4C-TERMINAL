package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.shell.Distro
import com.example.shell.ShellViewModel

// Package names only: nothing here can break out of the shell command line.
private val PACKAGE_NAMES = Regex("[A-Za-z0-9][A-Za-z0-9+._-]*( +[A-Za-z0-9][A-Za-z0-9+._-]*)*")

private val popular = listOf("python3", "git", "curl", "nano", "vim", "htop", "openssh", "nmap", "nodejs")

private const val NATIVE = "native"

/** Real package manager front-end: every button runs `pkg` in a new Shell tab. */
@Composable
fun RealPackagesScreen(vm: ShellViewModel, onOpenShell: () -> Unit) {
  var chosen by rememberSaveable { mutableStateOf<String?>(null) }
  var query by rememberSaveable { mutableStateOf("") }
  val installed = vm.installedDistros
  val distro = installed.firstOrNull { it.id == chosen } ?: installed.firstOrNull()
  val useNative = vm.nativeReady && (chosen == null || chosen == NATIVE)

  fun run(args: String) {
    val command = if (useNative) "pkg $args" else "SA4C_DISTRO=${distro?.id ?: return} sa4c-pkg $args"
    vm.runInNewTab(command)
    onOpenShell()
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text("Packages", style = MaterialTheme.typography.titleLarge)
    OutlinedButton(
      onClick = {
        vm.runInNewTab("sa4c-vm")
        onOpenShell()
      }
    ) {
      Text("Start VM (systemd + Docker)")
    }
    if (distro == null && !vm.nativeReady) {
      Text("Install a Linux first.")
      Distro.values().forEach { d ->
        OutlinedButton(
          onClick = {
            vm.installLinux(d)
            onOpenShell()
          }
        ) {
          Text("Install ${d.title}")
        }
      }
      return@Column
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      if (vm.nativeReady) FilterChip(selected = useNative, onClick = { chosen = NATIVE }, label = { Text("Native") })
      installed.forEach { d ->
        FilterChip(selected = !useNative && d == distro, onClick = { chosen = d.id }, label = { Text(d.title) })
      }
    }
    val name = query.trim()
    val valid = PACKAGE_NAMES.matches(name)
    OutlinedTextField(
      value = query,
      onValueChange = { query = it },
      singleLine = true,
      label = { Text("Package name") },
      modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(enabled = valid, onClick = { run("install $name") }) { Text("Install") }
      OutlinedButton(enabled = valid, onClick = { run("search $name") }) { Text("Search") }
      OutlinedButton(enabled = valid, onClick = { run("remove $name") }) { Text("Remove") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedButton(onClick = { run("update") }) { Text("Update") }
      OutlinedButton(onClick = { run("upgrade") }) { Text("Upgrade") }
      OutlinedButton(onClick = { run("list-installed") }) { Text("Installed") }
    }
    Text("Popular", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      popular.forEach { p -> OutlinedButton(onClick = { query = p }) { Text(p) } }
    }
  }
}
