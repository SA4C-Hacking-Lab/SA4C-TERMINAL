package com.example.shell

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import com.example.R
import java.io.File
import java.io.FileNotFoundException

/** Shows the SA4C home folder inside file managers (system picker, Material Files, ...). */
class Sa4cDocumentsProvider : DocumentsProvider() {
  private val home: File get() = File(context!!.filesDir, "home").apply { mkdirs() }.canonicalFile

  private fun fileFor(id: String): File {
    val f = File(home, id.removePrefix("home").trimStart('/')).canonicalFile
    if (f != home && !f.path.startsWith(home.path + "/")) throw FileNotFoundException(id)
    return f
  }

  private fun idFor(f: File) = "home" + f.absolutePath.removePrefix(home.path)

  override fun onCreate() = true

  override fun queryRoots(projection: Array<String>?): Cursor {
    val c = MatrixCursor(projection ?: arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_ICON, Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES))
    c.newRow()
      .add(Root.COLUMN_ROOT_ID, "home")
      .add(Root.COLUMN_DOCUMENT_ID, "home")
      .add(Root.COLUMN_TITLE, "SA4C Terminal")
      .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
      .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_LOCAL_ONLY)
      .add(Root.COLUMN_MIME_TYPES, "*/*")
    return c
  }

  private fun cursor(p: Array<String>?) = MatrixCursor(p ?: arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS))

  private fun mime(f: File) =
    if (f.isDirectory) Document.MIME_TYPE_DIR
    else MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"

  private fun add(c: MatrixCursor, f: File) {
    var flags = if (f.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
    if (f != home) flags = flags or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
    c.newRow()
      .add(Document.COLUMN_DOCUMENT_ID, idFor(f))
      .add(Document.COLUMN_DISPLAY_NAME, if (f == home) "home" else f.name)
      .add(Document.COLUMN_MIME_TYPE, mime(f))
      .add(Document.COLUMN_SIZE, f.length())
      .add(Document.COLUMN_LAST_MODIFIED, f.lastModified())
      .add(Document.COLUMN_FLAGS, flags)
  }

  override fun queryDocument(documentId: String, projection: Array<String>?): Cursor =
    cursor(projection).also { add(it, fileFor(documentId)) }

  override fun queryChildDocuments(parent: String, projection: Array<String>?, sortOrder: String?): Cursor {
    val c = cursor(projection)
    // Symlinks that lead outside home are not listed.
    fileFor(parent).listFiles()?.filter { it.canonicalPath.startsWith(home.path + "/") }?.forEach { add(c, it) }
    return c
  }

  override fun isChildDocument(parent: String, child: String) = fileFor(child).path.startsWith(fileFor(parent).path + "/")

  override fun openDocument(id: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
    ParcelFileDescriptor.open(fileFor(id), ParcelFileDescriptor.parseMode(mode))

  private fun child(parent: File, name: String): File {
    if (name.isBlank() || name.contains('/') || name == "." || name == "..") throw FileNotFoundException(name)
    var f = File(parent, name)
    var n = 1
    while (f.exists()) f = File(parent, "${n++}-$name")
    return f
  }

  override fun createDocument(parent: String, mimeType: String, name: String): String {
    val f = child(fileFor(parent), name)
    val ok = if (mimeType == Document.MIME_TYPE_DIR) f.mkdir() else f.createNewFile()
    if (!ok) throw FileNotFoundException("Cannot create $name")
    return idFor(f)
  }

  override fun renameDocument(id: String, name: String): String {
    val from = fileFor(id)
    val to = child(from.parentFile!!, name)
    if (from == home || !from.renameTo(to)) throw FileNotFoundException("Cannot rename")
    return idFor(to)
  }

  override fun deleteDocument(id: String) {
    val f = fileFor(id)
    if (f == home || !f.deleteRecursively()) throw FileNotFoundException("Cannot delete")
  }
}
