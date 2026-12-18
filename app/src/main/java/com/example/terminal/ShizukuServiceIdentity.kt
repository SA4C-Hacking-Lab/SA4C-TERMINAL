package com.example.terminal

/**
 * Describes the identity reported by an authorized Shizuku service.
 *
 * This is identity metadata only, not a capability grant. In particular,
 * Android's shell UID (2000) must never be represented as root.
 */
internal enum class ShizukuServiceIdentity {
  UNKNOWN,
  ROOT,
  ADB_SHELL,
  OTHER,
}

internal object ShizukuServiceIdentityPolicy {
  fun classify(uid: Int?): ShizukuServiceIdentity {
    return when (uid) {
      null -> ShizukuServiceIdentity.UNKNOWN
      0 -> ShizukuServiceIdentity.ROOT
      2000 -> ShizukuServiceIdentity.ADB_SHELL
      else -> ShizukuServiceIdentity.OTHER
    }
  }
}
