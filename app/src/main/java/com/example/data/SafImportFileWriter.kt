package com.example.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Copies a SAF stream to a same-directory staging file and only exposes it after the
 * copy has completed. An existing destination is retained if staging or replacement fails.
 */
internal object SafImportFileWriter {
  fun copy(input: InputStream, destination: File) {
    val parent = destination.parentFile
      ?: throw IOException("SAF import destination has no parent directory.")
    if (!parent.isDirectory) {
      throw IOException("SAF import destination directory is unavailable.")
    }
    if (destination.exists() && destination.isDirectory) {
      throw IOException("SAF import destination is a directory.")
    }

    val staged = File.createTempFile(".sa4c-import-", ".partial", parent)
    var backup: File? = null
    var committed = false
    try {
      FileOutputStream(staged).use { output ->
        input.copyTo(output)
        output.flush()
        output.fd.sync()
      }

      if (destination.exists()) {
        val previous = File.createTempFile(".sa4c-import-", ".backup", parent)
        if (!previous.delete() || !destination.renameTo(previous)) {
          previous.delete()
          throw IOException("Unable to preserve the existing shared file before import.")
        }
        backup = previous
      }

      if (!staged.renameTo(destination)) {
        throw IOException("Unable to move the completed import into the shared folder.")
      }
      committed = true
      backup?.delete()
      backup = null
    } catch (failure: Exception) {
      val previous = backup
      if (!committed && previous != null && previous.exists()) {
        if (!destination.exists() || destination.delete()) {
          if (previous.renameTo(destination)) backup = null
        }
      }
      throw failure
    } finally {
      staged.delete()
    }
  }
}
