package com.example.ui.screens

import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

private fun positions(nodes: List<NmapNode>, width: Float, height: Float, turn: Double, moves: Map<String, Pair<Float, Float>>, fish: Boolean, focus: String): List<Pair<Float, Float>> {
  val ring = min(width, height) * 0.42f / nodes.maxOf { it.depth }.coerceAtLeast(1)
  val plain = nodes.map {
    val move = moves[it.label] ?: (0f to 0f)
    (width / 2 + ring * it.depth * cos(it.angle + turn).toFloat() + move.first * width) to (height / 2 + ring * it.depth * sin(it.angle + turn).toFloat() + move.second * height)
  }
  if (!fish) return plain
  val eye = plain[nodes.indexOfFirst { it.label == focus }.coerceAtLeast(0)]
  return plain.map { fisheye(it.first, it.second, eye.first, eye.second, min(width, height) * 0.35f) }
}

private fun draw(canvas: android.graphics.Canvas, nodes: List<NmapNode>, at: List<Pair<Float, Float>>, unit: Float, selected: String) {
  val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10 * unit; textAlign = Paint.Align.CENTER; strokeWidth = unit }
  val ring = min(canvas.width, canvas.height)
  paint.color = 0xFF64748B.toInt()
  nodes.forEachIndexed { i, n -> if (n.parent >= 0 && ring > 0) canvas.drawLine(at[n.parent].first, at[n.parent].second, at[i].first, at[i].second, paint) }
  nodes.forEachIndexed { i, n ->
    // Zenmap colours: green under 3 open ports, yellow 3-6, red above.
    paint.color = (if (n.label == "localhost") 0xFF22D3EE else if (n.open < 3) 0xFF22C55E else if (n.open <= 6) 0xFFFDE047 else 0xFFEF4444).toInt()
    canvas.drawCircle(at[i].first, at[i].second, (if (n.label == selected) 10 else 6) * unit, paint)
    paint.color = android.graphics.Color.WHITE
    canvas.drawText(n.label, at[i].first, at[i].second - 12 * unit, paint)
  }
}

@Composable
internal fun NmapTopology(hosts: List<NmapHost>, bangla: Boolean, selected: String, onSelect: (String) -> Unit) {
  val context = LocalContext.current
  val unit = LocalDensity.current.density
  var turn by rememberSaveable { mutableStateOf(0f) }
  var centre by rememberSaveable { mutableStateOf("") }
  val nodes = remember(hosts, centre) { recenter(topology(hosts), centre) }
  val moves = remember(hosts, centre) { mutableStateMapOf<String, Pair<Float, Float>>() }
  var fish by rememberSaveable { mutableStateOf(false) }
  var drag by rememberSaveable { mutableStateOf(false) }
  fun at(w: Float, h: Float) = positions(nodes, w, h, turn.toDouble(), moves, fish, selected)
  var zoom by rememberSaveable { mutableStateOf(1f) }
  var message by remember { mutableStateOf("") }
  val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
    if (uri != null) runCatching {
      val bitmap = android.graphics.Bitmap.createBitmap(1600, 1600, android.graphics.Bitmap.Config.ARGB_8888)
      val canvas = android.graphics.Canvas(bitmap)
      canvas.drawColor(android.graphics.Color.BLACK)
      draw(canvas, nodes, at(1600f, 1600f), 2.5f, selected)
      context.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }.onFailure { message = it.message.orEmpty() }
  }
  Row(Modifier.horizontalScroll(rememberScrollState())) {
    TextButton(onClick = { zoom = (zoom * 1.4f).coerceAtMost(6f) }) { Text("＋") }
    TextButton(onClick = { zoom = (zoom / 1.4f).coerceAtLeast(0.5f) }) { Text("－") }
    TextButton(onClick = { turn += 0.4f }) { Text("⟳") }
    TextButton(onClick = { save.launch("nmap-topology.png") }) { Text(if (bangla) "ছবি সেভ" else "Save image") }
  }
  Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    FilterChip(drag, { drag = !drag }, { Text(if (bangla) "টেনে সরাও" else "Drag nodes") })
    FilterChip(fish, { fish = !fish }, { Text("Fisheye") })
    TextButton(onClick = { centre = selected }, enabled = selected.isNotEmpty()) { Text(if (bangla) "মাঝে আনো" else "Centre") }
    TextButton(onClick = { centre = ""; turn = 0f; zoom = 1f; moves.clear() }) { Text("Reset") }
    TextButton(onClick = {
      val bitmap = android.graphics.Bitmap.createBitmap(1200, 1200, android.graphics.Bitmap.Config.ARGB_8888)
      val canvas = android.graphics.Canvas(bitmap)
      canvas.drawColor(android.graphics.Color.BLACK)
      draw(canvas, nodes, at(1200f, 1200f), 2f, selected)
      val bytes = java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
      nmapPrint(context, "<img style=\"width:100%\" src=\"data:image/png;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP) + "\">")
    }) { Text(if (bangla) "প্রিন্ট" else "Print") }
  }
  Row(Modifier.horizontalScroll(rememberScrollState())) {
    Canvas(Modifier.width((340 * zoom).dp).height((340 * zoom).dp).pointerInput(nodes, turn, zoom, drag, fish, selected) {
      if (drag) {
        var held = ""
        detectDragGestures(onDragStart = { start ->
          val now = at(size.width.toFloat(), size.height.toFloat())
          val i = now.indices.minByOrNull { hypot(now[it].first - start.x, now[it].second - start.y) }
          held = if (i != null && hypot(now[i].first - start.x, now[i].second - start.y) < 32 * unit) nodes[i].label else ""
        }) { change, amount ->
          if (held.isNotEmpty()) {
            change.consume()
            val old = moves[held] ?: (0f to 0f)
            moves[held] = (old.first + amount.x / size.width) to (old.second + amount.y / size.height)
          }
        }
      } else
      detectTapGestures { tap ->
        val now = at(size.width.toFloat(), size.height.toFloat())
        val i = now.indices.minByOrNull { hypot(now[it].first - tap.x, now[it].second - tap.y) } ?: return@detectTapGestures
        if (hypot(now[i].first - tap.x, now[i].second - tap.y) < 28 * unit) onSelect(nodes[i].label)
      }
    }) { draw(drawContext.canvas.nativeCanvas, nodes, at(size.width, size.height), unit, selected) }
  }
  Text(if (bangla) "সবুজ: ৩টির কম খোলা পোর্ট • হলুদ: ৩-৬ • লাল: ৬টির বেশি। নোডে ট্যাপ করলে তথ্য দেখাবে।" else "Green: under 3 open ports • yellow: 3-6 • red: over 6. Tap a node for details.", color = Color(0xFF94A3B8), fontSize = 11.sp)
  if (message.isNotEmpty()) Text(message, color = Color(0xFFFDE047))
  hosts.firstOrNull { it.address == selected }?.let { h ->
    Column { h.details.forEach { Text("${it.first}: ${it.second}", color = Color(0xFF94A3B8), fontSize = 12.sp) } }
  }
}

/** Zenmap's script list: search, category filter, tick to add, tap a name for help. */
@Composable
internal fun NmapScripts(folder: File, bangla: Boolean, value: String, onChange: (String) -> Unit) {
  val scripts = remember { runCatching { parseScriptDb(File(folder, "script.db").readText()) }.getOrDefault(emptyList()) }
  var query by rememberSaveable { mutableStateOf("") }
  var category by rememberSaveable { mutableStateOf("") }
  var help by rememberSaveable { mutableStateOf("") }
  val picked = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
  OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
    label = { Text(if (bangla) "স্ক্রিপ্ট খুঁজুন (${scripts.size}টি)" else "Search ${scripts.size} scripts") })
  Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    scripts.flatMap { it.categories }.distinct().sorted().forEach { c -> FilterChip(category == c, { category = if (category == c) "" else c }, { Text(c) }) }
  }
  val found = scripts.filter { (category.isEmpty() || category in it.categories) && query.trim() in it.name }
  found.take(40).forEach { s ->
    Row(verticalAlignment = Alignment.CenterVertically) {
      Checkbox(s.name in picked, { on -> onChange((if (on) picked + s.name else picked - s.name).joinToString(",")) })
      Text(s.name, Modifier.clickable { help = if (help == s.name) "" else s.name }, color = Color.White, fontSize = 13.sp)
    }
    if (help == s.name) {
      val text = remember(s.name) { runCatching { scriptHelp(File(folder, s.name + ".nse").readText()) }.getOrDefault("") }
      Text(text, color = Color(0xFF94A3B8), fontSize = 12.sp)
    }
  }
  if (found.size > 40) Text(if (bangla) "আরও ${found.size - 40}টি, নাম লিখে খুঁজুন" else "${found.size - 40} more, type to narrow", color = Color(0xFF94A3B8), fontSize = 11.sp)
}

/** Descriptions of the built-in profiles, in the order of nmapProfiles. */
internal val nmapAbout = listOf(
  "সার্ভিস, OS, স্ক্রিপ্ট ও রুটসহ বিস্তারিত স্ক্যান" to "Detailed scan with services, OS, scripts and route",
  "Intense scan-এর সাথে UDP" to "Intense scan plus UDP",
  "সব TCP পোর্টে বিস্তারিত স্ক্যান" to "Intense scan of every TCP port",
  "Ping সাড়া না দিলেও বিস্তারিত স্ক্যান" to "Intense scan without host discovery",
  "শুধু কোন ডিভাইস চালু তা দেখে" to "Only finds which hosts are up",
  "কম পোর্টে দ্রুত স্ক্যান" to "Fast scan of fewer ports",
  "দ্রুত স্ক্যান, সাথে ভার্সন ও OS" to "Quick scan with versions and OS",
  "প্রতিটি ডিভাইসে যাওয়ার পথ দেখে" to "Finds the route to each host",
  "Nmap-এর সাধারণ স্ক্যান" to "Nmap's default scan",
  "অনেক পদ্ধতিতে ধীর ও পূর্ণ স্ক্যান" to "Slow scan using many techniques",
)
