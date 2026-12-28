package com.example.shell

import java.io.File
import java.io.FileNotFoundException

/** One browsable environment: the shared home, the native prefix or an installed Linux system. */
class Sa4cArea(val id: String, val title: String, val dir: File)

/** Plain Kotlin helpers for reading the app's environments safely. */
object Sa4cFiles {
  fun areas(filesDir: File): List<Sa4cArea> {
    val list = mutableListOf(Sa4cArea("home", "Home", File(filesDir, "home").apply { mkdirs() }))
    File(filesDir, "usr").takeIf { it.isDirectory }?.let { list.add(Sa4cArea("usr", "Native", it)) }
    Distro.values().forEach { d ->
      val dir = File(filesDir, "distro/${d.id}")
      if (File(dir, ".sa4c-installed").exists()) list.add(Sa4cArea("distro-${d.id}", d.title, dir))
    }
    return list
  }

  /**
   * The real file for [path] inside [root]. Inside a Linux system an absolute symlink means
   * "from that system's /", so links are followed that way and can never leave [root].
   * [readLink] returns a link's target, or null for anything that is not a link.
   */
  fun resolve(root: File, path: String, readLink: (File) -> String?): File {
    val todo = ArrayDeque(path.split('/'))
    val done = mutableListOf<String>()
    var links = 0
    while (todo.isNotEmpty()) {
      val part = todo.removeFirst()
      if (part.isEmpty() || part == ".") continue
      if (part == "..") {
        done.removeLastOrNull()
        continue
      }
      val here = File(root, (done + part).joinToString("/"))
      val target = readLink(here)
      if (target == null) {
        done.add(part)
        continue
      }
      if (++links > 40) throw FileNotFoundException("Too many links: $path")
      // Links that spell out the host path of this same system keep working.
      val inside = if (target == root.path || target.startsWith(root.path + "/")) "/" + target.removePrefix(root.path) else target
      if (inside.startsWith("/")) done.clear()
      inside.split('/').reversed().forEach { todo.addFirst(it) }
    }
    return if (done.isEmpty()) root else File(root, done.joinToString("/"))
  }

  /** Deletes a file or folder without ever following a link out of it. */
  fun delete(file: File, readLink: (File) -> String?): Boolean {
    if (readLink(file) == null && file.isDirectory) file.listFiles()?.forEach { delete(it, readLink) }
    return file.delete()
  }

  val androidLink: (File) -> String? = { runCatching { android.system.Os.readlink(it.path) }.getOrNull() }
}
