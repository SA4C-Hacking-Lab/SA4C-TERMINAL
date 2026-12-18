package com.example.data

import java.io.File

/** Resolves provider-supplied display names to a single safe child of the shared folder. */
internal object SafImportPathPolicy {
  fun destination(sharedDir: File, displayName: String): File {
    require(displayName.isNotBlank()) { "SAF entry name must not be blank." }
    require(displayName != "." && displayName != "..") { "SAF entry name must be a plain filename." }
    require('\u0000' !in displayName) { "SAF entry name contains a NUL character." }
    require('/' !in displayName && '\\' !in displayName) {
      "SAF entry name must not contain path separators."
    }

    val base = sharedDir.canonicalFile
    val destination = File(base, displayName).canonicalFile
    val prefix = base.path + File.separator
    require(destination.path.startsWith(prefix)) {
      "SAF destination must remain inside the shared folder."
    }
    return destination
  }
}
