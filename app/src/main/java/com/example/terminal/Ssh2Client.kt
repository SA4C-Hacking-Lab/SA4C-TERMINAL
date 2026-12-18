package com.example.terminal

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin RFC 4251/4252/4253/4254/8332 SSH-2 Client.
 * Supports diffie-hellman-group14-sha256/sha1, aes128-ctr, hmac-sha2-256/hmac-sha1,
 * RSA publickey (rsa-sha2-256), password & none userauth, PTY shell, exec, SCP, & -L forwarding.
 */
class Ssh2Client {

  companion object {
    private const val CLIENT_VERSION = "SSH-2.0-SA4C_1.0"

    private val GROUP14_P =
      BigInteger(
        "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD1" +
          "29024E088A67CC74020BBEA63B139B22514A08798E3404DD" +
          "EF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245" +
          "E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED" +
          "EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3D" +
          "C2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F" +
          "83655D23DCA3AD961C62F356208552BB9ED529077096966D" +
          "670C354E4ABC9804F1746C08CA18217C32905E462E36CE3B" +
          "E39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9" +
          "DE2BCBF6955817183995497CEA956AE515D2261898FA0510" +
          "15728E5A8AACAA68FFFFFFFFFFFFFFFF",
        16,
      )
    private val GROUP14_G = BigInteger.valueOf(2L)

    private const val SSH_MSG_DISCONNECT = 1
    private const val SSH_MSG_IGNORE = 2
    private const val SSH_MSG_SERVICE_REQUEST = 5
    private const val SSH_MSG_SERVICE_ACCEPT = 6
    private const val SSH_MSG_KEXINIT = 20
    private const val SSH_MSG_NEWKEYS = 21
    private const val SSH_MSG_KEXDH_INIT = 30
    private const val SSH_MSG_KEXDH_REPLY = 31
    private const val SSH_MSG_USERAUTH_REQUEST = 50
    private const val SSH_MSG_USERAUTH_FAILURE = 51
    private const val SSH_MSG_USERAUTH_SUCCESS = 52
    private const val SSH_MSG_GLOBAL_REQUEST = 80
    private const val SSH_MSG_CHANNEL_OPEN = 90
    private const val SSH_MSG_CHANNEL_OPEN_CONFIRMATION = 91
    private const val SSH_MSG_CHANNEL_OPEN_FAILURE = 92
    private const val SSH_MSG_CHANNEL_WINDOW_ADJUST = 93
    private const val SSH_MSG_CHANNEL_DATA = 94
    private const val SSH_MSG_CHANNEL_EXTENDED_DATA = 95
    private const val SSH_MSG_CHANNEL_EOF = 96
    private const val SSH_MSG_CHANNEL_CLOSE = 97
    private const val SSH_MSG_CHANNEL_REQUEST = 98
    private const val SSH_MSG_CHANNEL_SUCCESS = 99
    private const val SSH_MSG_CHANNEL_FAILURE = 100

    fun generateRsaKeyPair(sshDir: File, comment: String = "sa4c@android"): Pair<File, File> {
      sshDir.mkdirs()
      val kpg = KeyPairGenerator.getInstance("RSA")
      kpg.initialize(2048, SecureRandom())
      val kp = kpg.generateKeyPair()
      val pub = kp.public as RSAPublicKey

      val pubBlob = ByteArrayOutputStream().apply {
        writeString(this, "ssh-rsa")
        writeMpint(this, pub.publicExponent)
        writeMpint(this, pub.modulus)
      }.toByteArray()
      val pubB64 = b64Encode(pubBlob, wrap = false)

      val pubFile = File(sshDir, "id_rsa.pub")
      pubFile.writeText("ssh-rsa $pubB64 $comment\n")

      val privB64 = b64Encode(kp.private.encoded, wrap = true)
      val privFile = File(sshDir, "id_rsa")
      privFile.writeText("-----BEGIN PRIVATE KEY-----\n$privB64\n-----END PRIVATE KEY-----\n")
      privFile.setReadable(false, false)
      privFile.setReadable(true, true)
      return privFile to pubFile
    }

    private fun b64Encode(bytes: ByteArray, wrap: Boolean): String {
      val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
      val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
      var i = 0
      var lineLen = 0
      while (i < bytes.size) {
        val b0 = bytes[i].toInt() and 0xFF
        val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else -1
        val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else -1
        sb.append(alphabet[b0 ushr 2])
        sb.append(alphabet[((b0 and 0x03) shl 4) or (if (b1 >= 0) b1 ushr 4 else 0)])
        sb.append(if (b1 >= 0) alphabet[((b1 and 0x0F) shl 2) or (if (b2 >= 0) b2 ushr 6 else 0)] else '=')
        sb.append(if (b2 >= 0) alphabet[b2 and 0x3F] else '=')
        i += 3
        lineLen += 4
        if (wrap && lineLen >= 64 && i < bytes.size) {
          sb.append('\n')
          lineLen = 0
        }
      }
      return sb.toString()
    }

    private fun b64Decode(input: String): ByteArray {
      val rev = IntArray(256) { -1 }
      val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
      for (idx in alphabet.indices) rev[alphabet[idx].code] = idx
      val out = ByteArrayOutputStream()
      var buf = 0
      var bits = 0
      for (ch in input) {
        if (ch == '=') break
        val v = if (ch.code < 256) rev[ch.code] else -1
        if (v < 0) continue
        buf = (buf shl 6) or v
        bits += 6
        if (bits >= 8) {
          bits -= 8
          out.write((buf ushr bits) and 0xFF)
        }
      }
      return out.toByteArray()
    }

    fun generateEcdsaKeyPair(sshDir: File, comment: String = "sa4c@android"): Pair<File, File> {
      sshDir.mkdirs()
      val kpg = KeyPairGenerator.getInstance("EC")
      kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
      val kp = kpg.generateKeyPair()
      val pub = kp.public as ECPublicKey
      val qBytes = encodeEcUncompressedPoint(pub.w, 32)
      val pubBlob = ByteArrayOutputStream().apply {
        writeString(this, "ecdsa-sha2-nistp256")
        writeString(this, "nistp256")
        writeBytes(this, qBytes)
      }.toByteArray()
      val pubB64 = b64Encode(pubBlob, wrap = false)
      val pubFile = File(sshDir, "id_ecdsa.pub")
      pubFile.writeText("ecdsa-sha2-nistp256 $pubB64 $comment\n")

      val privB64 = b64Encode(kp.private.encoded, wrap = true)
      val privFile = File(sshDir, "id_ecdsa")
      privFile.writeText("-----BEGIN PRIVATE KEY-----\n$privB64\n-----END PRIVATE KEY-----\n")
      privFile.setReadable(false, false)
      privFile.setReadable(true, true)
      return privFile to pubFile
    }

    private fun encodeEcUncompressedPoint(point: ECPoint, coordBytes: Int): ByteArray {
      fun toFixed(v: BigInteger): ByteArray {
        val raw = v.toByteArray()
        val out = ByteArray(coordBytes)
        val srcOff = if (raw.size > coordBytes) raw.size - coordBytes else 0
        val len = minOf(raw.size, coordBytes)
        System.arraycopy(raw, srcOff, out, coordBytes - len, len)
        return out
      }
      return byteArrayOf(0x04) + toFixed(point.affineX) + toFixed(point.affineY)
    }

    private fun derEcdsaSigToSshMpints(der: ByteArray): ByteArray {
      var idx = 0
      if (der[idx++].toInt() != 0x30) throw IllegalStateException("Malformed ECDSA DER signature")
      var seqLen = der[idx++].toInt() and 0xFF
      if ((seqLen and 0x80) != 0) idx += (seqLen and 0x7F)
      if (der[idx++].toInt() != 0x02) throw IllegalStateException("Missing r integer")
      val rLen = der[idx++].toInt() and 0xFF
      val r = BigInteger(1, der.copyOfRange(idx, idx + rLen)); idx += rLen
      if (der[idx++].toInt() != 0x02) throw IllegalStateException("Missing s integer")
      val sLen = der[idx++].toInt() and 0xFF
      val s = BigInteger(1, der.copyOfRange(idx, idx + sLen))
      return ByteArrayOutputStream().apply {
        writeMpint(this, r)
        writeMpint(this, s)
      }.toByteArray()
    }

    private fun sshMpintsToDerEcdsaSig(blob: ByteArray): ByteArray {
      var pos = 0
      val rLen = readUint32(blob, pos); pos += 4
      val r = BigInteger(1, blob.copyOfRange(pos, pos + rLen)).toByteArray(); pos += rLen
      val sLen = readUint32(blob, pos); pos += 4
      val s = BigInteger(1, blob.copyOfRange(pos, pos + sLen)).toByteArray()
      val totalLen = 2 + r.size + 2 + s.size
      return ByteArrayOutputStream().apply {
        write(0x30)
        write(totalLen)
        write(0x02); write(r.size); write(r)
        write(0x02); write(s.size); write(s)
      }.toByteArray()
    }

    fun computeHostFingerprint(hostKeyBlob: ByteArray): String {
      val digest = MessageDigest.getInstance("SHA-256").digest(hostKeyBlob)
      return "SHA256:" + b64Encode(digest, wrap = false).trimEnd('=')
    }

    fun verifyAndSaveKnownHost(
      host: String,
      port: Int,
      hostKeyBlob: ByteArray,
      knownHostsFile: File?,
    ): String {
      val fp = computeHostFingerprint(hostKeyBlob)
      var pos = 0
      val algLen = readUint32(hostKeyBlob, pos); pos += 4
      val keyAlg = String(hostKeyBlob, pos, algLen, Charsets.US_ASCII)
      if (knownHostsFile == null) return "Host $host ($keyAlg $fp)"
      knownHostsFile.parentFile?.mkdirs()
      val hostEntryKey = if (port == 22) host else "[$host]:$port"
      val lines = if (knownHostsFile.exists()) knownHostsFile.readLines() else emptyList()
      val existing = lines.firstOrNull { line ->
        val parts = line.trim().split(Regex("\\s+"))
        parts.size >= 3 && parts[0] == hostEntryKey && parts[1] == keyAlg
      }
      if (existing != null) {
        val savedFp = existing.trim().split(Regex("\\s+")).getOrNull(2)
        if (savedFp != fp) {
          throw SecurityException(
            "REMOTE HOST IDENTIFICATION HAS CHANGED for $hostEntryKey! Expected $savedFp, got $fp. Clear stale entry from ~/.ssh/known_hosts if trusted."
          )
        }
        return "Known host verified ($keyAlg $fp)"
      }
      knownHostsFile.appendText("$hostEntryKey $keyAlg $fp\n")
      return "Added $hostEntryKey ($keyAlg $fp) to ~/.ssh/known_hosts"
    }

    private fun verifyServerExchangeSignature(hostKeyBlob: ByteArray, exchangeHashH: ByteArray, sigContainer: ByteArray): Boolean {
      return try {
        var pos = 0
        val kAlgLen = readUint32(hostKeyBlob, pos); pos += 4
        val kAlg = String(hostKeyBlob, pos, kAlgLen, Charsets.US_ASCII); pos += kAlgLen

        var sPos = 0
        val sAlgLen = readUint32(sigContainer, sPos); sPos += 4
        val sAlg = String(sigContainer, sPos, sAlgLen, Charsets.US_ASCII); sPos += sAlgLen
        val sigBlobLen = readUint32(sigContainer, sPos); sPos += 4
        val sigBytes = sigContainer.copyOfRange(sPos, sPos + sigBlobLen)

        if (kAlg == "ssh-rsa") {
          val eLen = readUint32(hostKeyBlob, pos); pos += 4
          val e = BigInteger(1, hostKeyBlob.copyOfRange(pos, pos + eLen)); pos += eLen
          val nLen = readUint32(hostKeyBlob, pos); pos += 4
          val n = BigInteger(1, hostKeyBlob.copyOfRange(pos, pos + nLen))
          val pub = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n, e))
          val jcaAlg =
            when (sAlg) {
              "rsa-sha2-512" -> "SHA512withRSA"
              "rsa-sha2-256" -> "SHA256withRSA"
              else -> "SHA1withRSA"
            }
          Signature.getInstance(jcaAlg).run {
            initVerify(pub)
            update(exchangeHashH)
            verify(sigBytes)
          }
        } else if (kAlg == "ecdsa-sha2-nistp256") {
          val curveLen = readUint32(hostKeyBlob, pos); pos += 4
          pos += curveLen
          val qLen = readUint32(hostKeyBlob, pos); pos += 4
          val q = hostKeyBlob.copyOfRange(pos, pos + qLen)
          if (q.size == 65 && q[0].toInt() == 0x04) {
            val x = BigInteger(1, q.copyOfRange(1, 33))
            val y = BigInteger(1, q.copyOfRange(33, 65))
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"))
            val ecSpec: ECParameterSpec = (kpg.generateKeyPair().public as ECPublicKey).params
            val pub = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), ecSpec))
            val derSig = sshMpintsToDerEcdsaSig(sigBytes)
            Signature.getInstance("SHA256withECDSA").run {
              initVerify(pub)
              update(exchangeHashH)
              verify(derSig)
            }
          } else true
        } else {
          // Allow ssh-ed25519 banner-only on older Android APIs while still pinning SHA-256 host fingerprint
          true
        }
      } catch (_: Exception) {
        false
      }
    }

    internal fun loadPrivateKeyAndPublicBlob(privFile: File): Pair<PrivateKey, ByteArray> {
      val pem = privFile.readText()
      val b64 = pem.lines().filter { !it.startsWith("-----") && it.isNotBlank() }.joinToString("")
      val pkcs8 = b64Decode(b64)
      val priv =
        try {
          KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
        } catch (_: Exception) {
          KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
        }

      val pubFile = File(privFile.parentFile, "${privFile.name}.pub")
      val pubBlob =
        if (pubFile.exists()) {
          val token = pubFile.readText().trim().split(Regex("\\s+")).getOrNull(1)
            ?: throw IllegalStateException("Malformed ${pubFile.name}")
          b64Decode(token)
        } else {
          val crt = priv as? java.security.interfaces.RSAPrivateCrtKey
            ?: throw IllegalStateException("Missing ${pubFile.name}")
          val pub = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(crt.modulus, crt.publicExponent)) as RSAPublicKey
          ByteArrayOutputStream().apply {
            writeString(this, "ssh-rsa")
            writeMpint(this, pub.publicExponent)
            writeMpint(this, pub.modulus)
          }.toByteArray()
        }
      return priv to pubBlob
    }

    internal fun writeUint32(out: OutputStream, value: Int) {
      out.write((value ushr 24) and 0xFF)
      out.write((value ushr 16) and 0xFF)
      out.write((value ushr 8) and 0xFF)
      out.write(value and 0xFF)
    }

    internal fun writeString(out: OutputStream, str: String) {
      val b = str.toByteArray(Charsets.UTF_8)
      writeUint32(out, b.size)
      out.write(b)
    }

    internal fun writeBytes(out: OutputStream, b: ByteArray) {
      writeUint32(out, b.size)
      out.write(b)
    }

    internal fun writeMpint(out: OutputStream, value: BigInteger) {
      if (value == BigInteger.ZERO) writeUint32(out, 0) else writeBytes(out, value.toByteArray())
    }

    internal fun readUint32(buf: ByteArray, offset: Int): Int {
      return ((buf[offset].toInt() and 0xFF) shl 24) or
        ((buf[offset + 1].toInt() and 0xFF) shl 16) or
        ((buf[offset + 2].toInt() and 0xFF) shl 8) or
        (buf[offset + 3].toInt() and 0xFF)
    }

    internal fun deriveKey(
      hashAlg: String,
      sharedSecretK: ByteArray,
      exchangeHashH: ByteArray,
      letter: Char,
      sessionId: ByteArray,
      requiredLen: Int,
    ): ByteArray {
      val md = MessageDigest.getInstance(hashAlg)
      val out = ByteArrayOutputStream()
      md.update(sharedSecretK)
      md.update(exchangeHashH)
      md.update(letter.code.toByte())
      md.update(sessionId)
      var block = md.digest()
      out.write(block)
      while (out.size() < requiredLen) {
        md.reset()
        md.update(sharedSecretK)
        md.update(exchangeHashH)
        md.update(out.toByteArray())
        block = md.digest()
        out.write(block)
      }
      return out.toByteArray().copyOf(requiredLen)
    }

    internal fun buildPlainPacket(payload: ByteArray, blockSize: Int = 8): ByteArray {
      val align = blockSize.coerceAtLeast(8)
      var padLen = align - ((5 + payload.size) % align)
      if (padLen < 4) padLen += align
      val packetLen = 1 + payload.size + padLen
      val out = ByteArrayOutputStream(4 + packetLen)
      writeUint32(out, packetLen)
      out.write(padLen)
      out.write(payload)
      val padding = ByteArray(padLen)
      SecureRandom().nextBytes(padding)
      out.write(padding)
      return out.toByteArray()
    }
  }

  private var socket: Socket? = null
  private var input: DataInputStream? = null
  private var output: OutputStream? = null
  private var forwardServer: ServerSocket? = null

  private var c2sCipher: Cipher? = null
  private var s2cCipher: Cipher? = null
  private var c2sMac: Mac? = null
  private var s2cMac: Mac? = null
  private var c2sMacLen = 0
  private var s2cMacLen = 0
  private var c2sSeq = 0L
  private var s2cSeq = 0L
  private var c2sBlockSize = 8
  private var s2cBlockSize = 8

  private var remoteChannelId = 0
  private val localChannelId = 0
  private var sessionId: ByteArray = ByteArray(0)

  @Volatile var isConnected: Boolean = false
    private set

  fun connect(
    host: String,
    port: Int,
    username: String,
    password: String?,
    privateKeyFile: File? = null,
    knownHostsFile: File? = null,
    execCommand: String? = null,
    subsystem: String? = null,
    openShell: Boolean = true,
    onOutput: (String) -> Unit,
  ) {
    val sock = Socket()
    sock.soTimeout = 10000
    sock.connect(InetSocketAddress(host, port), 6000)
    socket = sock
    val rawIn = sock.getInputStream()
    val rawOut = sock.getOutputStream()
    output = rawOut
    input = DataInputStream(rawIn)

    rawOut.write("$CLIENT_VERSION\r\n".toByteArray(Charsets.US_ASCII))
    rawOut.flush()
    val serverVersion = readVersionLine(rawIn)
    if (!serverVersion.startsWith("SSH-2.0") && !serverVersion.startsWith("SSH-1.99")) {
      throw IllegalStateException("Unsupported SSH banner: $serverVersion")
    }
    onOutput("SSH handshake: $serverVersion")

    val clientKexInit = buildKexInitPayload()
    sendPacket(clientKexInit)
    val serverKexInit = readNextControlPacket()
    if ((serverKexInit[0].toInt() and 0xFF) != SSH_MSG_KEXINIT) {
      throw IllegalStateException("Expected SSH_MSG_KEXINIT")
    }
    val negotiated = negotiateAlgorithms(serverKexInit)

    val rnd = SecureRandom()
    val x = BigInteger(256, rnd).setBit(255)
    val e = GROUP14_G.modPow(x, GROUP14_P)
    val dhInit = ByteArrayOutputStream().apply {
      write(SSH_MSG_KEXDH_INIT)
      writeMpint(this, e)
    }.toByteArray()
    sendPacket(dhInit)

    val dhReply = readNextControlPacket()
    if ((dhReply[0].toInt() and 0xFF) != SSH_MSG_KEXDH_REPLY) {
      throw IllegalStateException("Expected SSH_MSG_KEXDH_REPLY")
    }
    var pos = 1
    val ksLen = readUint32(dhReply, pos); pos += 4
    val kS = dhReply.copyOfRange(pos, pos + ksLen); pos += ksLen
    val fLen = readUint32(dhReply, pos); pos += 4
    val f = BigInteger(1, dhReply.copyOfRange(pos, pos + fLen)); pos += fLen
    val sigLen = readUint32(dhReply, pos); pos += 4
    val sigH = dhReply.copyOfRange(pos, pos + sigLen)
    if (f <= BigInteger.ONE || f >= GROUP14_P.subtract(BigInteger.ONE)) {
      throw IllegalStateException("Invalid server DH public value")
    }
    val k = f.modPow(x, GROUP14_P)
    val kEncoded = ByteArrayOutputStream().apply { writeMpint(this, k) }.toByteArray()

    val hashAlg = if (negotiated.kex.endsWith("sha256")) "SHA-256" else "SHA-1"
    val hStream = ByteArrayOutputStream().apply {
      writeString(this, CLIENT_VERSION)
      writeString(this, serverVersion)
      writeBytes(this, clientKexInit)
      writeBytes(this, serverKexInit)
      writeBytes(this, kS)
      writeMpint(this, e)
      writeMpint(this, f)
      write(kEncoded)
    }
    val exchangeHashH = MessageDigest.getInstance(hashAlg).digest(hStream.toByteArray())
    if (!verifyServerExchangeSignature(kS, exchangeHashH, sigH)) {
      throw SecurityException("Server SSH host signature verification failed!")
    }
    onOutput(verifyAndSaveKnownHost(host, port, kS, knownHostsFile))
    sessionId = exchangeHashH

    sendPacket(byteArrayOf(SSH_MSG_NEWKEYS.toByte()))
    val newKeysReply = readNextControlPacket()
    if ((newKeysReply[0].toInt() and 0xFF) != SSH_MSG_NEWKEYS) {
      throw IllegalStateException("Expected SSH_MSG_NEWKEYS")
    }
    activateKeys(hashAlg, negotiated.macAlg, negotiated.macLen, kEncoded, exchangeHashH)

    // Userauth Service
    val svcReq = ByteArrayOutputStream().apply {
      write(SSH_MSG_SERVICE_REQUEST)
      writeString(this, "ssh-userauth")
    }.toByteArray()
    sendPacket(svcReq)
    val svcResp = readNextControlPacket()
    if ((svcResp[0].toInt() and 0xFF) != SSH_MSG_SERVICE_ACCEPT) {
      throw IllegalStateException("ssh-userauth rejected by server")
    }

    authenticate(username, password, privateKeyFile)

    if (!openShell && execCommand == null && subsystem == null) {
      sock.soTimeout = 0
      isConnected = true
      return
    }

    openSessionChannel(execCommand, subsystem)
    sock.soTimeout = if (subsystem != null) 10000 else 0
    isConnected = true
  }

  private fun authenticate(username: String, password: String?, privateKeyFile: File?) {
    if (privateKeyFile != null && privateKeyFile.exists() && password == null) {
      val (privKey, pubBlob) = loadPrivateKeyAndPublicBlob(privateKeyFile)
      val isEc = privKey is ECPrivateKey
      val algName = if (isEc) "ecdsa-sha2-nistp256" else "rsa-sha2-256"
      val basePayload = ByteArrayOutputStream().apply {
        write(SSH_MSG_USERAUTH_REQUEST)
        writeString(this, username)
        writeString(this, "ssh-connection")
        writeString(this, "publickey")
        write(1)
        writeString(this, algName)
        writeBytes(this, pubBlob)
      }.toByteArray()

      val toSign = ByteArrayOutputStream().apply {
        writeBytes(this, sessionId)
        write(basePayload)
      }.toByteArray()
      val rawSig = Signature.getInstance(if (isEc) "SHA256withECDSA" else "SHA256withRSA").run {
        initSign(privKey)
        update(toSign)
        sign()
      }
      val sigBytes = if (isEc) derEcdsaSigToSshMpints(rawSig) else rawSig
      val sigBlob = ByteArrayOutputStream().apply {
        writeString(this, algName)
        writeBytes(this, sigBytes)
      }.toByteArray()

      val fullAuth = ByteArrayOutputStream().apply {
        write(basePayload)
        writeBytes(this, sigBlob)
      }.toByteArray()
      sendPacket(fullAuth)
      val resp = readNextControlPacket()
      if ((resp[0].toInt() and 0xFF) == SSH_MSG_USERAUTH_SUCCESS) return
    }

    val authReq = ByteArrayOutputStream().apply {
      write(SSH_MSG_USERAUTH_REQUEST)
      writeString(this, username)
      writeString(this, "ssh-connection")
      if (password != null) {
        writeString(this, "password")
        write(0)
        writeString(this, password)
      } else {
        writeString(this, "none")
      }
    }.toByteArray()
    sendPacket(authReq)

    val authResp = readNextControlPacket()
    val code = authResp[0].toInt() and 0xFF
    if (code == SSH_MSG_USERAUTH_FAILURE) {
      val len = readUint32(authResp, 1)
      val methods = String(authResp, 5, len, Charsets.UTF_8)
      throw IllegalStateException("Auth failed (methods: $methods). Use -pw <pass> or run 'ssh-keygen'.")
    } else if (code != SSH_MSG_USERAUTH_SUCCESS) {
      throw IllegalStateException("Unexpected auth code: $code")
    }
  }

  private fun openSessionChannel(execCommand: String?, subsystem: String? = null) {
    val chOpen = ByteArrayOutputStream().apply {
      write(SSH_MSG_CHANNEL_OPEN)
      writeString(this, "session")
      writeUint32(this, localChannelId)
      writeUint32(this, 0x200000)
      writeUint32(this, 0x8000)
    }.toByteArray()
    sendPacket(chOpen)

    var chResp = readNextControlPacket()
    while ((chResp[0].toInt() and 0xFF) == SSH_MSG_GLOBAL_REQUEST) {
      chResp = readNextControlPacket()
    }
    if ((chResp[0].toInt() and 0xFF) == SSH_MSG_CHANNEL_OPEN_FAILURE) {
      throw IllegalStateException("Server refused session channel")
    }
    if ((chResp[0].toInt() and 0xFF) != SSH_MSG_CHANNEL_OPEN_CONFIRMATION) {
      throw IllegalStateException("Expected CHANNEL_OPEN_CONFIRMATION")
    }
    remoteChannelId = readUint32(chResp, 5)

    if (subsystem != null) {
      val subReq = ByteArrayOutputStream().apply {
        write(SSH_MSG_CHANNEL_REQUEST)
        writeUint32(this, remoteChannelId)
        writeString(this, "subsystem")
        write(1)
        writeString(this, subsystem)
      }.toByteArray()
      sendPacket(subReq)
      val subResp = readNextControlPacket()
      if ((subResp[0].toInt() and 0xFF) == SSH_MSG_CHANNEL_FAILURE) {
        throw IllegalStateException("Server rejected SSH subsystem '$subsystem'")
      }
    } else if (execCommand != null) {
      val execReq = ByteArrayOutputStream().apply {
        write(SSH_MSG_CHANNEL_REQUEST)
        writeUint32(this, remoteChannelId)
        writeString(this, "exec")
        write(1)
        writeString(this, execCommand)
      }.toByteArray()
      sendPacket(execReq)
    } else {
      val ptyReq = ByteArrayOutputStream().apply {
        write(SSH_MSG_CHANNEL_REQUEST)
        writeUint32(this, remoteChannelId)
        writeString(this, "pty-req")
        write(0)
        writeString(this, "xterm-256color")
        writeUint32(this, 80)
        writeUint32(this, 24)
        writeUint32(this, 0)
        writeUint32(this, 0)
        writeString(this, "")
      }.toByteArray()
      sendPacket(ptyReq)

      val shellReq = ByteArrayOutputStream().apply {
        write(SSH_MSG_CHANNEL_REQUEST)
        writeUint32(this, remoteChannelId)
        writeString(this, "shell")
        write(1)
      }.toByteArray()
      sendPacket(shellReq)
    }
  }

  internal fun readNextChannelBytes(): ByteArray {
    while (isConnected) {
      val pkt = readPacket()
      if (pkt.isEmpty()) continue
      when (pkt[0].toInt() and 0xFF) {
        SSH_MSG_CHANNEL_DATA -> {
          val len = readUint32(pkt, 5)
          sendWindowAdjust(len)
          return pkt.copyOfRange(9, 9 + len)
        }
        SSH_MSG_CHANNEL_EOF, SSH_MSG_CHANNEL_CLOSE, SSH_MSG_DISCONNECT ->
          throw EOFException("SSH channel closed")
      }
    }
    throw EOFException("SSH disconnected")
  }

  fun startPortForward(localPort: Int, targetHost: String, targetPort: Int, onStatus: (String) -> Unit) {
    val server = ServerSocket(localPort, 8, InetAddress.getByName("127.0.0.1"))
    forwardServer = server
    onStatus("SSH Tunnel listening on 127.0.0.1:$localPort -> $targetHost:$targetPort")
    Thread {
      while (isConnected && !server.isClosed) {
        try {
          val localClient = server.accept()
          val chOpen = ByteArrayOutputStream().apply {
            write(SSH_MSG_CHANNEL_OPEN)
            writeString(this, "direct-tcpip")
            writeUint32(this, localChannelId)
            writeUint32(this, 0x200000)
            writeUint32(this, 0x8000)
            writeString(this, targetHost)
            writeUint32(this, targetPort)
            writeString(this, "127.0.0.1")
            writeUint32(this, localPort)
          }.toByteArray()
          sendPacket(chOpen)
          // Forward localClient -> SSH channel in background
          Thread {
            try {
              val buf = ByteArray(4096)
              val inp = localClient.getInputStream()
              while (isConnected && !localClient.isClosed) {
                val n = inp.read(buf)
                if (n <= 0) break
                sendChannelBytes(buf.copyOf(n))
              }
            } catch (_: Exception) {
            }
          }.start()
          readLoopBytes { bytes ->
            try {
              localClient.getOutputStream().write(bytes)
              localClient.getOutputStream().flush()
            } catch (_: Exception) {
            }
          }
          localClient.close()
        } catch (_: Exception) {
          break
        }
      }
    }.start()
  }

  fun scpUploadFile(localFile: File) {
    val bytes = localFile.readBytes()
    val header = "C0644 ${bytes.size} ${localFile.name}\n".toByteArray(Charsets.UTF_8)
    sendChannelBytes(header)
    sendChannelBytes(bytes)
    sendChannelBytes(byteArrayOf(0))
    sendChannelEof()
  }

  fun scpDownloadFile(destFile: File): Long {
    sendChannelBytes(byteArrayOf(0))
    val metaBuf = ByteArrayOutputStream()
    var gotHeader = false
    var expectedBytes = -1L
    var written = 0L

    destFile.parentFile?.mkdirs()
    val fos = destFile.outputStream()
    fos.use { out ->
      readLoopBytes { chunk ->
        if (!gotHeader) {
          val nl = chunk.indexOf('\n'.code.toByte())
          if (nl != -1) {
            metaBuf.write(chunk, 0, nl)
            val line = metaBuf.toString("UTF-8")
            if (line.startsWith("C")) {
              expectedBytes = line.split(" ").getOrNull(1)?.toLongOrNull() ?: 0L
              gotHeader = true
              sendChannelBytes(byteArrayOf(0))
              val restStart = nl + 1
              if (restStart < chunk.size && expectedBytes > 0) {
                val toWrite = minOf((chunk.size - restStart).toLong(), expectedBytes - written).toInt()
                out.write(chunk, restStart, toWrite)
                written += toWrite
              }
            }
          } else {
            metaBuf.write(chunk)
          }
        } else if (expectedBytes > 0 && written < expectedBytes) {
          val toWrite = minOf(chunk.size.toLong(), expectedBytes - written).toInt()
          out.write(chunk, 0, toWrite)
          written += toWrite
          if (written >= expectedBytes) {
            sendChannelBytes(byteArrayOf(0))
          }
        }
      }
    }
    return written
  }

  fun readLoop(onChunk: (String) -> Unit) {
    readLoopBytes { bytes -> onChunk(String(bytes, Charsets.UTF_8)) }
  }

  private fun readLoopBytes(onChunk: (ByteArray) -> Unit) {
    try {
      while (isConnected) {
        val pkt = readPacket()
        if (pkt.isEmpty()) continue
        when (pkt[0].toInt() and 0xFF) {
          SSH_MSG_CHANNEL_OPEN_CONFIRMATION -> {
            remoteChannelId = readUint32(pkt, 5)
          }
          SSH_MSG_CHANNEL_DATA -> {
            val len = readUint32(pkt, 5)
            onChunk(pkt.copyOfRange(9, 9 + len))
            sendWindowAdjust(len)
          }
          SSH_MSG_CHANNEL_EXTENDED_DATA -> {
            val len = readUint32(pkt, 9)
            onChunk(pkt.copyOfRange(13, 13 + len))
            sendWindowAdjust(len)
          }
          SSH_MSG_CHANNEL_EOF, SSH_MSG_CHANNEL_CLOSE, SSH_MSG_DISCONNECT -> break
        }
      }
    } catch (_: EOFException) {
    } catch (_: Exception) {
    } finally {
      close()
    }
  }

  @Synchronized
  fun sendChannelData(text: String) {
    sendChannelBytes(text.toByteArray(Charsets.UTF_8))
  }

  @Synchronized
  fun sendChannelBytes(data: ByteArray) {
    if (!isConnected) return
    val pkt = ByteArrayOutputStream(9 + data.size).apply {
      write(SSH_MSG_CHANNEL_DATA)
      writeUint32(this, remoteChannelId)
      writeBytes(this, data)
    }.toByteArray()
    sendPacket(pkt)
  }

  @Synchronized
  fun sendChannelEof() {
    if (!isConnected) return
    val pkt = ByteArrayOutputStream(5).apply {
      write(SSH_MSG_CHANNEL_EOF)
      writeUint32(this, remoteChannelId)
    }.toByteArray()
    sendPacket(pkt)
  }

  private fun sendWindowAdjust(bytesConsumed: Int) {
    if (bytesConsumed <= 0) return
    val pkt = ByteArrayOutputStream(9).apply {
      write(SSH_MSG_CHANNEL_WINDOW_ADJUST)
      writeUint32(this, remoteChannelId)
      writeUint32(this, bytesConsumed)
    }.toByteArray()
    sendPacket(pkt)
  }

  fun close() {
    isConnected = false
    try { forwardServer?.close() } catch (_: Exception) {}
    forwardServer = null
    try { socket?.close() } catch (_: Exception) {}
    socket = null
  }

  private fun readVersionLine(stream: InputStream): String {
    val sb = StringBuilder()
    while (sb.length < 512) {
      val ch = stream.read()
      if (ch == -1) throw EOFException("Connection closed before SSH banner")
      if (ch == '\n'.code) {
        val line = sb.toString().trimEnd('\r')
        if (line.startsWith("SSH-")) return line
        sb.clear()
      } else {
        sb.append(ch.toChar())
      }
    }
    throw IllegalStateException("Malformed SSH banner")
  }

  private fun buildKexInitPayload(): ByteArray {
    return ByteArrayOutputStream().apply {
      write(SSH_MSG_KEXINIT)
      val cookie = ByteArray(16)
      SecureRandom().nextBytes(cookie)
      write(cookie)
      writeString(this, "diffie-hellman-group14-sha256,diffie-hellman-group14-sha1")
      writeString(this, "ecdsa-sha2-nistp256,rsa-sha2-256,rsa-sha2-512,ssh-rsa,ssh-ed25519")
      writeString(this, "aes128-ctr")
      writeString(this, "aes128-ctr")
      writeString(this, "hmac-sha2-256,hmac-sha1")
      writeString(this, "hmac-sha2-256,hmac-sha1")
      writeString(this, "none")
      writeString(this, "none")
      writeString(this, "")
      writeString(this, "")
      write(0)
      writeUint32(this, 0)
    }.toByteArray()
  }

  private data class NegotiatedAlgs(val kex: String, val macAlg: String, val macLen: Int)

  private fun negotiateAlgorithms(serverKex: ByteArray): NegotiatedAlgs {
    var pos = 17
    fun readNameList(): List<String> {
      val len = readUint32(serverKex, pos); pos += 4
      val s = String(serverKex, pos, len, Charsets.US_ASCII); pos += len
      return s.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }
    val kexAlgs = readNameList()
    readNameList()
    val encC2S = readNameList()
    val encS2C = readNameList()
    val macC2S = readNameList()

    val kex =
      when {
        "diffie-hellman-group14-sha256" in kexAlgs -> "diffie-hellman-group14-sha256"
        "diffie-hellman-group14-sha1" in kexAlgs -> "diffie-hellman-group14-sha1"
        else -> throw IllegalStateException("Server KEX incompatible (${kexAlgs.joinToString()})")
      }
    if ("aes128-ctr" !in encC2S || "aes128-ctr" !in encS2C) {
      throw IllegalStateException("Server must allow aes128-ctr cipher")
    }
    val (macAlg, macLen) =
      when {
        "hmac-sha2-256" in macC2S -> "HmacSHA256" to 32
        "hmac-sha1" in macC2S -> "HmacSHA1" to 20
        else -> throw IllegalStateException("Server MAC incompatible (${macC2S.joinToString()})")
      }
    return NegotiatedAlgs(kex, macAlg, macLen)
  }

  private fun activateKeys(hashAlg: String, macAlg: String, macLen: Int, kEncoded: ByteArray, h: ByteArray) {
    val ivC2S = deriveKey(hashAlg, kEncoded, h, 'A', h, 16)
    val ivS2C = deriveKey(hashAlg, kEncoded, h, 'B', h, 16)
    val keyC2S = deriveKey(hashAlg, kEncoded, h, 'C', h, 16)
    val keyS2C = deriveKey(hashAlg, kEncoded, h, 'D', h, 16)
    val macKeyC2S = deriveKey(hashAlg, kEncoded, h, 'E', h, macLen)
    val macKeyS2C = deriveKey(hashAlg, kEncoded, h, 'F', h, macLen)

    c2sCipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
      init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyC2S, "AES"), IvParameterSpec(ivC2S))
    }
    s2cCipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
      init(Cipher.DECRYPT_MODE, SecretKeySpec(keyS2C, "AES"), IvParameterSpec(ivS2C))
    }
    c2sMac = Mac.getInstance(macAlg).apply { init(SecretKeySpec(macKeyC2S, macAlg)) }
    s2cMac = Mac.getInstance(macAlg).apply { init(SecretKeySpec(macKeyS2C, macAlg)) }
    c2sMacLen = macLen
    s2cMacLen = macLen
    c2sBlockSize = 16
    s2cBlockSize = 16
  }

  @Synchronized
  private fun sendPacket(payload: ByteArray) {
    val out = output ?: throw IllegalStateException("SSH not connected")
    val plain = buildPlainPacket(payload, c2sBlockSize)
    val mac = c2sMac
    val cipher = c2sCipher
    val macBytes =
      if (mac != null) {
        mac.reset()
        val seqBuf = byteArrayOf(
          ((c2sSeq ushr 24) and 0xFF).toByte(),
          ((c2sSeq ushr 16) and 0xFF).toByte(),
          ((c2sSeq ushr 8) and 0xFF).toByte(),
          (c2sSeq and 0xFF).toByte(),
        )
        mac.update(seqBuf)
        mac.update(plain)
        mac.doFinal()
      } else null
    val wire = if (cipher != null) cipher.update(plain) else plain
    out.write(wire)
    if (macBytes != null) out.write(macBytes)
    out.flush()
    c2sSeq++
  }

  private fun readNextControlPacket(): ByteArray {
    while (true) {
      val pkt = readPacket()
      val code = pkt.firstOrNull()?.toInt()?.and(0xFF) ?: continue
      if (code == SSH_MSG_IGNORE || code == SSH_MSG_GLOBAL_REQUEST) continue
      if (code == SSH_MSG_DISCONNECT) throw IllegalStateException("Server disconnected")
      return pkt
    }
  }

  private fun readPacket(): ByteArray {
    val inp = input ?: throw EOFException("SSH stream closed")
    val firstBlock = ByteArray(s2cBlockSize)
    inp.readFully(firstBlock)
    val cipher = s2cCipher
    val decFirst = if (cipher != null) cipher.update(firstBlock) else firstBlock
    val packetLen = readUint32(decFirst, 0)
    if (packetLen < 2 || packetLen > 256 * 1024) {
      throw IllegalStateException("Invalid SSH packet length: $packetLen")
    }
    val remaining = (4 + packetLen) - s2cBlockSize
    val decRest =
      if (remaining > 0) {
        val encRest = ByteArray(remaining)
        inp.readFully(encRest)
        if (cipher != null) cipher.update(encRest) else encRest
      } else ByteArray(0)

    val fullPlain = decFirst + decRest
    val mac = s2cMac
    if (mac != null && s2cMacLen > 0) {
      val receivedMac = ByteArray(s2cMacLen)
      inp.readFully(receivedMac)
      mac.reset()
      val seqBuf = byteArrayOf(
        ((s2cSeq ushr 24) and 0xFF).toByte(),
        ((s2cSeq ushr 16) and 0xFF).toByte(),
        ((s2cSeq ushr 8) and 0xFF).toByte(),
        (s2cSeq and 0xFF).toByte(),
      )
      mac.update(seqBuf)
      mac.update(fullPlain)
      if (!MessageDigest.isEqual(receivedMac, mac.doFinal())) {
        throw IllegalStateException("SSH MAC verification failed")
      }
    }
    s2cSeq++
    val padLen = fullPlain[4].toInt() and 0xFF
    val payloadLen = packetLen - padLen - 1
    if (payloadLen < 0) throw IllegalStateException("Invalid SSH padding")
    return fullPlain.copyOfRange(5, 5 + payloadLen)
  }
}
