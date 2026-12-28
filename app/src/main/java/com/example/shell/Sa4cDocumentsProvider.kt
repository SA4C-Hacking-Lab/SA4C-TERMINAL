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

/** Shows home, the native prefix and every installed Linux system in file managers (Material Files, ...). */
class Sa4cDocumentsProvider : DocumentsProvider() {
  private val areas: List<Sa4cArea> get() = Sa4cFiles.areas(context!!.filesDir.canonicalFile)

  // A document id is "<area>" or "<area>/path/inside".
  private fun area(id: String) = areas.firstOrNull { it.id == id.substringBefore('/') } ?: throw FileNotFoundException(id)

  private fun inside(id: String) = id.substringAfter('/', "")

  /** The file the id names; links are followed. */
  private fun fileFor(id: String) = Sa4cFiles.resolve(area(id).dir, inside(id), Sa4cFiles.androidLink)

  /** The entry itself: a link is not followed, so rename and delete act on the link. */
  private fun entryFor(id: String): File {
    val path = inside(id)
    if (path.isEmpty()) return area(id).dir
    if (path.split('/').last() == "..") throw FileNotFoundException(id)
    return File(Sa4cFiles.resolve(area(id).dir, path.substringBeforeLast('/', ""), Sa4cFiles.androidLink), path.substringAfterLast('/'))
  }

  private fun childId(parent: String, name: String) = "$parent/$name"

  override fun onCreate() = true

  override fun queryRoots(projection: Array<String>?): Cursor {
    val c = MatrixCursor(projection ?: arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_ICON, Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES))
    areas.forEach { a ->
      c.newRow()
        .add(Root.COLUMN_ROOT_ID, a.id)
        .add(Root.COLUMN_DOCUMENT_ID, a.id)
        .add(Root.COLUMN_TITLE, if (a.id == "home") "SA4C Terminal" else "SA4C " + a.title)
        .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
        .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_LOCAL_ONLY)
        .add(Root.COLUMN_MIME_TYPES, "*/*")
    }
    return c
  }

  private fun cursor(p: Array<String>?) = MatrixCursor(p ?: arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS))

  private fun mime(f: File) =
    if (f.isDirectory) Document.MIME_TYPE_DIR
    else MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"

  private fun add(c: MatrixCursor, id: String) {
    val f = runCatching { fileFor(id) }.getOrNull() ?: entryFor(id)
    val top = '/' !in id
    var flags = if (f.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
    if (!top) flags = flags or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
    c.newRow()
      .add(Document.COLUMN_DOCUMENT_ID, id)
      .add(Document.COLUMN_DISPLAY_NAME, if (top) area(id).title else id.substringAfterLast('/'))
      .add(Document.COLUMN_MIME_TYPE, mime(f))
      .add(Document.COLUMN_SIZE, f.length())
      .add(Document.COLUMN_LAST_MODIFIED, f.lastModified())
      .add(Document.COLUMN_FLAGS, flags)
  }

  override fun queryDocument(documentId: String, projection: Array<String>?): Cursor =
    cursor(projection).also { add(it, documentId) }

  override fun queryChildDocuments(parent: String, projection: Array<String>?, sortOrder: String?): Cursor {
    val c = cursor(projection)
    fileFor(parent).list()?.forEach { add(c, childId(parent, it)) }
    return c
  }

  override fun isChildDocument(parent: String, child: String) = child.startsWith("$parent/") && ".." !in child.split('/')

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
    return childId(parent, f.name)
  }

  override fun renameDocument(id: String, name: String): String {
    if ('/' !in id) throw FileNotFoundException("Cannot rename")
    val from = entryFor(id)
    val to = child(from.parentFile!!, name)
    if (!from.renameTo(to)) throw FileNotFoundException("Cannot rename")
    return childId(id.substringBeforeLast('/'), to.name)
  }

  override fun deleteDocument(id: String) {
    if ('/' !in id || !Sa4cFiles.delete(entryFor(id), Sa4cFiles.androidLink)) throw FileNotFoundException("Cannot delete")
  }
}
