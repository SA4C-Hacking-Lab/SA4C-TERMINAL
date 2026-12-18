package com.example.terminal

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed class VncConnectionState {
  data object Disconnected : VncConnectionState()
  data class Connecting(val target: String) : VncConnectionState()
  data class Connected(val serverName: String, val width: Int, val height: Int) : VncConnectionState()
  data class Error(val reason: String) : VncConnectionState()
}

class VncRfbClient {

  private val _state = MutableStateFlow<VncConnectionState>(VncConnectionState.Disconnected)
  val state: StateFlow<VncConnectionState> = _state.asStateFlow()

  private val _frameBitmap = MutableStateFlow<ImageBitmap?>(null)
  val frameBitmap: StateFlow<ImageBitmap?> = _frameBitmap.asStateFlow()

  private val _serverClipboard = MutableStateFlow<String?>(null)
  val serverClipboard: StateFlow<String?> = _serverClipboard.asStateFlow()

  private var socket: Socket? = null
  private var outStream: DataOutputStream? = null
  private var readerJob: Job? = null
  private var fbWidth = 0
  private var fbHeight = 0
  private var pixelBuffer = IntArray(0)
  private var zlibInflater = Inflater()

  fun connect(scope: CoroutineScope, host: String, port: Int, password: String = "") {
    disconnect()
    zlibInflater = Inflater()
    _state.value = VncConnectionState.Connecting("$host:$port")

    readerJob =
      scope.launch(Dispatchers.IO) {
        try {
          val sock = Socket()
          sock.soTimeout = 6000
          sock.connect(InetSocketAddress(host, port), 3500)
          socket = sock

          val input = DataInputStream(BufferedInputStream(sock.getInputStream()))
          val output = DataOutputStream(sock.getOutputStream())
          outStream = output

          val verBytes = ByteArray(12)
          input.readFully(verBytes)
          val serverVer = String(verBytes).trim()
          if (!serverVer.startsWith("RFB ")) {
            throw IllegalStateException("Not an RFB/VNC server ($serverVer)")
          }
          val isRfb33 = serverVer.contains("003.003")
          output.write((if (isRfb33) "RFB 003.003\n" else "RFB 003.008\n").toByteArray())
          output.flush()

          val chosenSec =
            if (isRfb33) {
              input.readInt()
            } else {
              val count = input.readUnsignedByte()
              if (count == 0) {
                val errLen = input.readInt().coerceIn(0, 512)
                val errBytes = ByteArray(errLen)
                input.readFully(errBytes)
                throw IllegalStateException(String(errBytes))
              }
              val types = ByteArray(count)
              input.readFully(types)
              val chosen =
                when {
                  types.contains(1.toByte()) -> 1
                  types.contains(2.toByte()) -> 2
                  else -> throw IllegalStateException("Unsupported VNC auth types")
                }
              output.writeByte(chosen)
              output.flush()
              chosen
            }

          if (chosenSec == 2) {
            val challenge = ByteArray(16)
            input.readFully(challenge)
            output.write(encryptVncChallenge(password, challenge))
            output.flush()
          }

          if (!isRfb33 || chosenSec == 2) {
            val secResult = input.readInt()
            if (secResult != 0) throw IllegalStateException("VNC authentication failed (code $secResult)")
          }

          output.writeByte(1)
          output.flush()

          fbWidth = input.readUnsignedShort().coerceIn(1, 4096)
          fbHeight = input.readUnsignedShort().coerceIn(1, 4096)
          input.readFully(ByteArray(16))
          val nameLen = input.readInt().coerceIn(0, 1024)
          val nameBytes = ByteArray(nameLen)
          input.readFully(nameBytes)
          val desktopName = String(nameBytes).ifBlank { "$host:$port" }

          pixelBuffer = IntArray(fbWidth * fbHeight)
          _state.value = VncConnectionState.Connected(desktopName, fbWidth, fbHeight)

          synchronized(output) {
            // SetPixelFormat: 32bpp little-endian RGB888
            output.writeByte(0)
            output.write(byteArrayOf(0, 0, 0))
            output.writeByte(32)
            output.writeByte(24)
            output.writeByte(0)
            output.writeByte(1)
            output.writeShort(255)
            output.writeShort(255)
            output.writeShort(255)
            output.writeByte(16)
            output.writeByte(8)
            output.writeByte(0)
            output.write(byteArrayOf(0, 0, 0))

            // SetEncodings: Zlib (6), CopyRect (1), RRE (2), Raw (0)
            output.writeByte(2)
            output.writeByte(0)
            output.writeShort(4)
            output.writeInt(6)
            output.writeInt(1)
            output.writeInt(2)
            output.writeInt(0)
            output.flush()
          }

          sock.soTimeout = 0
          requestUpdate(output, incremental = false)

          while (isActive && !sock.isClosed) {
            val msgType = input.readUnsignedByte()
            when (msgType) {
              0 -> {
                input.readUnsignedByte()
                val numRects = input.readUnsignedShort()
                for (r in 0 until numRects) {
                  val rx = input.readUnsignedShort()
                  val ry = input.readUnsignedShort()
                  val rw = input.readUnsignedShort()
                  val rh = input.readUnsignedShort()
                  val enc = input.readInt()
                  when (enc) {
                    0 -> decodeRawBytes(input, rx, ry, rw, rh)
                    1 -> decodeCopyRect(input, rx, ry, rw, rh)
                    2 -> decodeRreRect(input, rx, ry, rw, rh)
                    6 -> decodeZlibRect(input, rx, ry, rw, rh)
                    else -> throw IllegalStateException("Unsupported RFB encoding $enc")
                  }
                }
                val bmp = Bitmap.createBitmap(pixelBuffer, fbWidth, fbHeight, Bitmap.Config.ARGB_8888)
                _frameBitmap.value = bmp.asImageBitmap()
                requestUpdate(output, incremental = true)
              }
              1 -> {
                input.readUnsignedByte()
                input.readUnsignedShort()
                val count = input.readUnsignedShort()
                input.skipBytes(count * 6)
              }
              2 -> Unit
              3 -> {
                input.read(ByteArray(3))
                val len = input.readInt().coerceIn(0, 65536)
                val clipBytes = ByteArray(len)
                input.readFully(clipBytes)
                _serverClipboard.value = String(clipBytes, Charsets.ISO_8859_1)
              }
            }
          }
        } catch (e: Exception) {
          if (isActive) {
            _state.value = VncConnectionState.Error(e.message ?: "VNC connection closed")
          }
        }
      }
  }

  private fun requestUpdate(output: DataOutputStream, incremental: Boolean) {
    synchronized(output) {
      output.writeByte(3)
      output.writeByte(if (incremental) 1 else 0)
      output.writeShort(0)
      output.writeShort(0)
      output.writeShort(fbWidth)
      output.writeShort(fbHeight)
      output.flush()
    }
  }

  private fun decodeRawBytes(input: DataInputStream, rx: Int, ry: Int, rw: Int, rh: Int) {
    val rowBytes = ByteArray(rw * 4)
    for (row in 0 until rh) {
      input.readFully(rowBytes)
      val y = ry + row
      if (y !in 0 until fbHeight) continue
      val rowOffset = y * fbWidth
      for (col in 0 until rw) {
        val x = rx + col
        if (x !in 0 until fbWidth) continue
        val idx = col * 4
        val b = rowBytes[idx].toInt() and 0xFF
        val g = rowBytes[idx + 1].toInt() and 0xFF
        val r = rowBytes[idx + 2].toInt() and 0xFF
        pixelBuffer[rowOffset + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
      }
    }
  }

  private fun decodeZlibRect(input: DataInputStream, rx: Int, ry: Int, rw: Int, rh: Int) {
    val compLen = input.readInt().coerceIn(0, 32 * 1024 * 1024)
    val compressed = ByteArray(compLen)
    input.readFully(compressed)

    val expectedSize = rw * rh * 4
    val raw = ByteArray(expectedSize)
    zlibInflater.setInput(compressed)
    var offset = 0
    while (offset < expectedSize && !zlibInflater.finished()) {
      val count = zlibInflater.inflate(raw, offset, expectedSize - offset)
      if (count == 0) {
        if (zlibInflater.needsInput() || zlibInflater.needsDictionary()) break
      }
      offset += count
    }
    decodeRawBytes(DataInputStream(ByteArrayInputStream(raw)), rx, ry, rw, rh)
  }

  private fun decodeRreRect(input: DataInputStream, rx: Int, ry: Int, rw: Int, rh: Int) {
    val numSubrects = input.readInt().coerceIn(0, 100000)
    val bg = readPixel32(input)
    fillRect(rx, ry, rw, rh, bg)
    for (i in 0 until numSubrects) {
      val color = readPixel32(input)
      val sx = input.readUnsignedShort()
      val sy = input.readUnsignedShort()
      val sw = input.readUnsignedShort()
      val sh = input.readUnsignedShort()
      fillRect(rx + sx, ry + sy, sw, sh, color)
    }
  }

  private fun readPixel32(input: DataInputStream): Int {
    val b = input.readUnsignedByte()
    val g = input.readUnsignedByte()
    val r = input.readUnsignedByte()
    input.readUnsignedByte()
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
  }

  private fun fillRect(rx: Int, ry: Int, rw: Int, rh: Int, argb: Int) {
    for (row in 0 until rh) {
      val y = ry + row
      if (y !in 0 until fbHeight) continue
      val rowOffset = y * fbWidth
      for (col in 0 until rw) {
        val x = rx + col
        if (x in 0 until fbWidth) pixelBuffer[rowOffset + x] = argb
      }
    }
  }

  private fun decodeCopyRect(input: DataInputStream, rx: Int, ry: Int, rw: Int, rh: Int) {
    val srcX = input.readUnsignedShort()
    val srcY = input.readUnsignedShort()
    val copy = IntArray(rw * rh)
    for (row in 0 until rh) {
      for (col in 0 until rw) {
        val sy = (srcY + row).coerceIn(0, fbHeight - 1)
        val sx = (srcX + col).coerceIn(0, fbWidth - 1)
        copy[row * rw + col] = pixelBuffer[sy * fbWidth + sx]
      }
    }
    for (row in 0 until rh) {
      val dy = ry + row
      if (dy !in 0 until fbHeight) continue
      for (col in 0 until rw) {
        val dx = rx + col
        if (dx in 0 until fbWidth) pixelBuffer[dy * fbWidth + dx] = copy[row * rw + col]
      }
    }
  }

  fun sendPointerEvent(scope: CoroutineScope, x: Int, y: Int, buttonMask: Int) {
    val out = outStream ?: return
    scope.launch(Dispatchers.IO) {
      try {
        synchronized(out) {
          out.writeByte(5)
          out.writeByte(buttonMask)
          out.writeShort(x.coerceIn(0, (fbWidth - 1).coerceAtLeast(0)))
          out.writeShort(y.coerceIn(0, (fbHeight - 1).coerceAtLeast(0)))
          out.flush()
        }
      } catch (_: Exception) {
      }
    }
  }

  fun sendWheelScroll(scope: CoroutineScope, x: Int, y: Int, up: Boolean) {
    val out = outStream ?: return
    scope.launch(Dispatchers.IO) {
      try {
        val cx = x.coerceIn(0, (fbWidth - 1).coerceAtLeast(0))
        val cy = y.coerceIn(0, (fbHeight - 1).coerceAtLeast(0))
        val mask = if (up) 8 else 16
        synchronized(out) {
          out.writeByte(5); out.writeByte(mask); out.writeShort(cx); out.writeShort(cy)
          out.writeByte(5); out.writeByte(0); out.writeShort(cx); out.writeShort(cy)
          out.flush()
        }
      } catch (_: Exception) {
      }
    }
  }

  fun sendKeyEvent(scope: CoroutineScope, down: Boolean, keySym: Int) {
    val out = outStream ?: return
    scope.launch(Dispatchers.IO) {
      try {
        synchronized(out) {
          out.writeByte(4)
          out.writeByte(if (down) 1 else 0)
          out.writeShort(0)
          out.writeInt(keySym)
          out.flush()
        }
      } catch (_: Exception) {
      }
    }
  }

  fun sendText(scope: CoroutineScope, text: String) {
    val out = outStream ?: return
    scope.launch(Dispatchers.IO) {
      try {
        synchronized(out) {
          for (ch in text) {
            val sym = ch.code
            out.writeByte(4)
            out.writeByte(1)
            out.writeShort(0)
            out.writeInt(sym)
            out.writeByte(4)
            out.writeByte(0)
            out.writeShort(0)
            out.writeInt(sym)
          }
          // Send Enter (Return = 0xFF0D)
          out.writeByte(4); out.writeByte(1); out.writeShort(0); out.writeInt(0xFF0D)
          out.writeByte(4); out.writeByte(0); out.writeShort(0); out.writeInt(0xFF0D)
          out.flush()
        }
      } catch (_: Exception) {
      }
    }
  }

  fun sendCtrlAltDel(scope: CoroutineScope) {
    val out = outStream ?: return
    scope.launch(Dispatchers.IO) {
      try {
        synchronized(out) {
          val keys = intArrayOf(0xFFE3, 0xFFE9, 0xFFFF) // Ctrl_L, Alt_L, Delete
          for (k in keys) { out.writeByte(4); out.writeByte(1); out.writeShort(0); out.writeInt(k) }
          for (k in keys.reversed()) { out.writeByte(4); out.writeByte(0); out.writeShort(0); out.writeInt(k) }
          out.flush()
        }
      } catch (_: Exception) {
      }
    }
  }

  fun sendClientCutText(scope: CoroutineScope, text: String) {
    val out = outStream ?: return
    scope.launch(Dispatchers.IO) {
      try {
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        synchronized(out) {
          out.writeByte(6) // ClientCutText
          out.write(byteArrayOf(0, 0, 0))
          out.writeInt(bytes.size)
          out.write(bytes)
          out.flush()
        }
      } catch (_: Exception) {
      }
    }
  }

  private fun encryptVncChallenge(password: String, challenge: ByteArray): ByteArray {
    val keyBytes = ByteArray(8)
    val pwBytes = password.toByteArray(Charsets.ISO_8859_1)
    for (i in 0 until minOf(8, pwBytes.size)) {
      var b = pwBytes[i].toInt() and 0xFF
      var rev = 0
      for (bit in 0 until 8) {
        rev = (rev shl 1) or (b and 1)
        b = b ushr 1
      }
      keyBytes[i] = rev.toByte()
    }
    val cipher = Cipher.getInstance("DES/ECB/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "DES"))
    return cipher.doFinal(challenge)
  }

  fun disconnect() {
    readerJob?.cancel()
    readerJob = null
    try {
      socket?.close()
    } catch (_: Exception) {
    }
    socket = null
    outStream = null
    _state.value = VncConnectionState.Disconnected
  }
}
