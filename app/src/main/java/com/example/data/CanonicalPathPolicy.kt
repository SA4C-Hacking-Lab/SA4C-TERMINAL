package com.example.data

import java.io.File

/**
 * Canonical, separator-aware containment checks for app-managed filesystem paths.
 *
 * Canonicalization resolves dot segments and existing symlinks before the boundary
 * comparison. This is a path-validation helper, not a substitute for atomic,
 * descriptor-based operations when defending against concurrent filesystem changes.
 */
internal object CanonicalPathPolicy {
  fun isWithin(base: File, candidate: File): Boolean {
    val basePath = base.canonicalPath
    val candidatePath = candidate.canonicalPath
    if (candidatePath == basePath) return true
    val prefix = if (basePath.endsWith(File.separator)) basePath else basePath + File.separator
    return candidatePath.startsWith(prefix)
  }
}
