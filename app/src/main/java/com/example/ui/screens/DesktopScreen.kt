package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.shell.ShellViewModel
import com.example.terminal.VncConnectionState
import com.example.terminal.VncRfbClient

/** Built-in viewer for the XFCE desktop that `sa4c-desktop` serves on 127.0.0.1:5901. */
@Composable
fun DesktopScreen(vm: ShellViewModel, onOpenShell: () -> Unit) {
  val scope = rememberCoroutineScope()
  val client = remember { VncRfbClient() }
  val state by client.state.collectAsStateWithLifecycle()
  val frame by client.frameBitmap.collectAsStateWithLifecycle()
  var password by rememberSaveable { mutableStateOf("") }
  var typed by rememberSaveable { mutableStateOf("") }
  DisposableEffect(Unit) { onDispose { client.disconnect() } }

  val connected = state as? VncConnectionState.Connected
  Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (connected == null) {
      Text("1. Start the desktop in a Linux. 2. Come back here, enter the VNC password and connect.")
      vm.installedDistros.forEach { d ->
        OutlinedButton(
          onClick = {
            vm.runInNewTab("${d.id} sa4c-desktop")
            onOpenShell()
          }
        ) {
          Text("Start desktop in ${d.title}")
        }
      }
      if (vm.installedDistros.isEmpty()) Text("Install a Linux from the Shell tab first.")
      OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        label = { Text("VNC password") },
        modifier = Modifier.fillMaxWidth(),
      )
      Button(onClick = { client.connect(scope, "127.0.0.1", 5901, password) }) { Text("Connect") }
      (state as? VncConnectionState.Error)?.let { Text(it.reason) }
      (state as? VncConnectionState.Connecting)?.let { Text("Connecting…") }
      return@Column
    }

    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
      val image = frame ?: return@Box
      // The box has the desktop's aspect ratio, so touch positions scale directly.
      fun toRemote(o: Offset, size: IntSize) =
        (o.x * connected.width / size.width.coerceAtLeast(1)).toInt() to
          (o.y * connected.height / size.height.coerceAtLeast(1)).toInt()
      Image(
        bitmap = image,
        contentDescription = "Linux desktop",
        contentScale = ContentScale.FillBounds,
        modifier =
          Modifier.aspectRatio(connected.width.toFloat() / connected.height)
            .pointerInput(connected) {
              detectTapGestures(
                onTap = {
                  val (x, y) = toRemote(it, size)
                  client.sendPointerEvent(scope, x, y, 1)
                  client.sendPointerEvent(scope, x, y, 0)
                },
                onLongPress = {
                  val (x, y) = toRemote(it, size)
                  client.sendPointerEvent(scope, x, y, 4)
                  client.sendPointerEvent(scope, x, y, 0)
                },
              )
            }
            .pointerInput(connected) {
              var last = Offset.Zero
              detectDragGestures(
                onDragStart = {
                  last = it
                  val (x, y) = toRemote(it, size)
                  client.sendPointerEvent(scope, x, y, 1)
                },
                onDrag = { change, _ ->
                  change.consume()
                  last = change.position
                  val (x, y) = toRemote(last, size)
                  client.sendPointerEvent(scope, x, y, 1)
                },
                onDragEnd = {
                  val (x, y) = toRemote(last, size)
                  client.sendPointerEvent(scope, x, y, 0)
                },
              )
            },
      )
    }
    OutlinedTextField(
      value = typed,
      onValueChange = { typed = it },
      singleLine = true,
      label = { Text("Type text (sent with Enter)") },
      modifier = Modifier.fillMaxWidth(),
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Button(
        onClick = {
          client.sendText(scope, typed)
          typed = ""
        }
      ) {
        Text("Send")
      }
      fun key(sym: Int) {
        client.sendKeyEvent(scope, true, sym)
        client.sendKeyEvent(scope, false, sym)
      }
      OutlinedButton(onClick = { key(0xFF08) }) { Text("⌫") }
      OutlinedButton(onClick = { key(0xFF1B) }) { Text("Esc") }
      OutlinedButton(onClick = { key(0xFF09) }) { Text("Tab") }
      OutlinedButton(onClick = { client.sendWheelScroll(scope, connected.width / 2, connected.height / 2, true) }) { Text("▲") }
      OutlinedButton(onClick = { client.sendWheelScroll(scope, connected.width / 2, connected.height / 2, false) }) { Text("▼") }
      OutlinedButton(onClick = { client.disconnect() }) { Text("Close") }
    }
  }
}
