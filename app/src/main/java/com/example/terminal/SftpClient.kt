package com.example.terminal

import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Pure-Kotlin SFTP v3 client running over an authenticated [Ssh2Client] "sftp" subsystem channel.
 */
class SftpClient(private val ssh: Ssh2Client) {

  companion object {
    private const val SSH_FXP_INIT = 1
    private const val SSH_FXP_VERSION = 2
    private const val SSH_FXP_OPEN = 3
    private const val SSH_FXP_CLOSE = 4
    private const val SSH_FXP_READ = 5
    private const val SSH_FXP_WRITE = 6
    private const val SSH_FXP_OPENDIR = 11
    private const val SSH_FXP_READDIR = 12
    private const val SSH_FXP_REMOVE = 13
    private const val SSH_FXP_MKDIR = 14
    private const val SSH_FXP_REALPATH = 16
    private const val SSH_FXP_STATUS = 101
    private const val SSH_FXP_HANDLE = 102
    private const val SSH_FXP_DATA = 103
    private const val SSH_FXP_NAME = 104

    private const val FXF_READ = 0x00000001
    private const val FXF_WRITE = 0x00000002
    private const val FXF_CREAT = 0x00000008
    private const val FXF_TRUNC = 0x00000010
  }

  private var nextReqId = 1
  private val rxBuffer = ByteArrayOutputStream()

  fun initSession(): Int {
    val initPkt = ByteArrayOutputStream().apply {
      write(SSH_FXP_INIT)
      Ssh2Client.writeUint32(this, 3)
    }.toByteArray()
    sendSftpPacket(initPkt)
    val resp = readSftpPacket()
    if ((resp[0].toInt() and 0xFF) != SSH_FXP_VERSION) {
      throw IllegalStateException("Expected SSH_FXP_VERSION")
    }
    return Ssh2Client.readUint32(resp, 1)
  }

  fun realPath(path: String): String {
    val id = nextReqId++
    val pkt = ByteArrayOutputStream().apply {
      write(SSH_FXP_REALPATH)
      Ssh2Client.writeUint32(this, id)
      Ssh2Client.writeString(this, path)
    }.toByteArray()
    sendSftpPacket(pkt)
    val resp = readSftpPacket()
    if ((resp[0].toInt() and 0xFF) == SSH_FXP_NAME) {
      var pos = 9
      val nameLen = Ssh2Client.readUint32(resp, pos); pos += 4
      return String(resp, pos, nameLen, Charsets.UTF_8)
    }
    return path
  }

  fun listDirectory(remotePath: String): List<String> {
    val id = nextReqId++
    val openPkt = ByteArrayOutputStream().apply {
      write(SSH_FXP_OPENDIR)
      Ssh2Client.writeUint32(this, id)
      Ssh2Client.writeString(this, remotePath)
    }.toByteArray()
    sendSftpPacket(openPkt)
    val handleResp = readSftpPacket()
    val handle = extractHandleOrThrow(handleResp)

    val entries = mutableListOf<String>()
    try {
      while (true) {
        val rId = nextReqId++
        val readDirPkt = ByteArrayOutputStream().apply {
          write(SSH_FXP_READDIR)
          Ssh2Client.writeUint32(this, rId)
          Ssh2Client.writeBytes(this, handle)
        }.toByteArray()
        sendSftpPacket(readDirPkt)
        val resp = readSftpPacket()
        val type = resp[0].toInt() and 0xFF
        if (type == SSH_FXP_STATUS) break
        if (type == SSH_FXP_NAME) {
          var pos = 5
          val count = Ssh2Client.readUint32(resp, pos); pos += 4
          for (i in 0 until count) {
            val fLen = Ssh2Client.readUint32(resp, pos); pos += 4
            val fName = String(resp, pos, fLen, Charsets.UTF_8); pos += fLen
            val longLen = Ssh2Client.readUint32(resp, pos); pos += 4
            val longName = String(resp, pos, longLen, Charsets.UTF_8); pos += longLen
            pos = skipAttrs(resp, pos)
            if (fName != "." && fName != "..") entries.add(longName.ifBlank { fName })
          }
        }
      }
    } finally {
      closeHandle(handle)
    }
    return entries.sorted()
  }

  fun downloadFile(remotePath: String, destFile: File): Long {
    val id = nextReqId++
    val openPkt = ByteArrayOutputStream().apply {
      write(SSH_FXP_OPEN)
      Ssh2Client.writeUint32(this, id)
      Ssh2Client.writeString(this, remotePath)
      Ssh2Client.writeUint32(this, FXF_READ)
      Ssh2Client.writeUint32(this, 0)
    }.toByteArray()
    sendSftpPacket(openPkt)
    val handle = extractHandleOrThrow(readSftpPacket())

    var offset = 0L
    destFile.parentFile?.mkdirs()
    destFile.outputStream().use { fos ->
      try {
        while (true) {
          val rId = nextReqId++
          val readPkt = ByteArrayOutputStream().apply {
            write(SSH_FXP_READ)
            Ssh2Client.writeUint32(this, rId)
            Ssh2Client.writeBytes(this, handle)
            writeUint64(this, offset)
            Ssh2Client.writeUint32(this, 16384)
          }.toByteArray()
          sendSftpPacket(readPkt)
          val resp = readSftpPacket()
          val type = resp[0].toInt() and 0xFF
          if (type == SSH_FXP_STATUS) break
          if (type == SSH_FXP_DATA) {
            val len = Ssh2Client.readUint32(resp, 5)
            if (len <= 0) break
            fos.write(resp, 9, len)
            offset += len
          } else break
        }
      } finally {
        closeHandle(handle)
      }
    }
    return offset
  }

  fun uploadFile(localFile: File, remotePath: String): Long {
    val bytes = localFile.readBytes()
    val id = nextReqId++
    val openPkt = ByteArrayOutputStream().apply {
      write(SSH_FXP_OPEN)
      Ssh2Client.writeUint32(this, id)
      Ssh2Client.writeString(this, remotePath)
      Ssh2Client.writeUint32(this, FXF_WRITE or FXF_CREAT or FXF_TRUNC)
      Ssh2Client.writeUint32(this, 0)
    }.toByteArray()
    sendSftpPacket(openPkt)
    val handle = extractHandleOrThrow(readSftpPacket())

    try {
      var offset = 0
      while (offset < bytes.size) {
        val chunkLen = minOf(16384, bytes.size - offset)
        val wId = nextReqId++
        val wPkt = ByteArrayOutputStream().apply {
          write(SSH_FXP_WRITE)
          Ssh2Client.writeUint32(this, wId)
          Ssh2Client.writeBytes(this, handle)
          writeUint64(this, offset.toLong())
          Ssh2Client.writeUint32(this, chunkLen)
          write(bytes, offset, chunkLen)
        }.toByteArray()
        sendSftpPacket(wPkt)
        val st = readSftpPacket()
        if ((st[0].toInt() and 0xFF) == SSH_FXP_STATUS && Ssh2Client.readUint32(st, 5) != 0) {
          throw IllegalStateException("SFTP write failed")
        }
        offset += chunkLen
      }
    } finally {
      closeHandle(handle)
    }
    return bytes.size.toLong()
  }

  fun mkdir(remotePath: String) {
    val id = nextReqId++
    val pkt = ByteArrayOutputStream().apply {
      write(SSH_FXP_MKDIR)
      Ssh2Client.writeUint32(this, id)
      Ssh2Client.writeString(this, remotePath)
      Ssh2Client.writeUint32(this, 0)
    }.toByteArray()
    sendSftpPacket(pkt)
    readSftpPacket()
  }

  fun remove(remotePath: String) {
    val id = nextReqId++
    val pkt = ByteArrayOutputStream().apply {
      write(SSH_FXP_REMOVE)
      Ssh2Client.writeUint32(this, id)
      Ssh2Client.writeString(this, remotePath)
    }.toByteArray()
    sendSftpPacket(pkt)
    readSftpPacket()
  }

  private fun closeHandle(handle: ByteArray) {
    val pkt = ByteArrayOutputStream().apply {
      write(SSH_FXP_CLOSE)
      Ssh2Client.writeUint32(this, nextReqId++)
      Ssh2Client.writeBytes(this, handle)
    }.toByteArray()
    sendSftpPacket(pkt)
    runCatching { readSftpPacket() }
  }

  private fun extractHandleOrThrow(resp: ByteArray): ByteArray {
    val type = resp[0].toInt() and 0xFF
    if (type == SSH_FXP_STATUS) {
      val code = Ssh2Client.readUint32(resp, 5)
      throw IllegalStateException("SFTP error status $code")
    }
    if (type != SSH_FXP_HANDLE) throw IllegalStateException("Expected SSH_FXP_HANDLE (got $type)")
    val hLen = Ssh2Client.readUint32(resp, 5)
    return resp.copyOfRange(9, 9 + hLen)
  }

  private fun skipAttrs(buf: ByteArray, start: Int): Int {
    var pos = start
    val flags = Ssh2Client.readUint32(buf, pos); pos += 4
    if ((flags and 0x01) != 0) pos += 8 // size
    if ((flags and 0x02) != 0) pos += 8 // uid/gid
    if ((flags and 0x04) != 0) pos += 4 // permissions
    if ((flags and 0x08) != 0) pos += 8 // atime/mtime
    if ((flags and 0x80000000.toInt()) != 0) {
      val count = Ssh2Client.readUint32(buf, pos); pos += 4
      for (i in 0 until count) {
        val kLen = Ssh2Client.readUint32(buf, pos); pos += 4 + kLen
        val vLen = Ssh2Client.readUint32(buf, pos); pos += 4 + vLen
      }
    }
    return pos
  }

  private fun writeUint64(out: ByteArrayOutputStream, v: Long) {
    for (shift in 56 downTo 0 step 8) out.write(((v ushr shift) and 0xFF).toInt())
  }

  private fun sendSftpPacket(payload: ByteArray) {
    val framed = ByteArrayOutputStream(4 + payload.size).apply {
      Ssh2Client.writeUint32(this, payload.size)
      write(payload)
    }.toByteArray()
    ssh.sendChannelBytes(framed)
  }

  private fun readSftpPacket(): ByteArray {
    while (true) {
      val current = rxBuffer.toByteArray()
      if (current.size >= 4) {
        val len = Ssh2Client.readUint32(current, 0)
        if (current.size >= 4 + len) {
          val pkt = current.copyOfRange(4, 4 + len)
          rxBuffer.reset()
          if (current.size > 4 + len) rxBuffer.write(current, 4 + len, current.size - 4 - len)
          return pkt
        }
      }
      val chunk = ssh.readNextChannelBytes()
      rxBuffer.write(chunk)
    }
  }
}
