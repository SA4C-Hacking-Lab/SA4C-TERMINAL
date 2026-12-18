package com.example.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuServiceIdentityPolicyTest {
  @Test
  fun nullUidRemainsUnknown() {
    assertEquals(
      ShizukuServiceIdentity.UNKNOWN,
      ShizukuServiceIdentityPolicy.classify(null),
    )
  }

  @Test
  fun uidZeroIsIdentifiedAsRoot() {
    assertEquals(
      ShizukuServiceIdentity.ROOT,
      ShizukuServiceIdentityPolicy.classify(0),
    )
  }

  @Test
  fun shellUidIsNotMisidentifiedAsRoot() {
    assertEquals(
      ShizukuServiceIdentity.ADB_SHELL,
      ShizukuServiceIdentityPolicy.classify(2000),
    )
  }

  @Test
  fun anyOtherUidIsReportedAsOther() {
    assertEquals(
      ShizukuServiceIdentity.OTHER,
      ShizukuServiceIdentityPolicy.classify(10000),
    )
    assertEquals(
      ShizukuServiceIdentity.OTHER,
      ShizukuServiceIdentityPolicy.classify(12345),
    )
  }
}
