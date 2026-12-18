// Terminal emulator core (VT100/xterm parser + PTY JNI), vendored from Termux (Apache License 2.0).
// See THIRD_PARTY_NOTICES.md.
plugins { alias(libs.plugins.android.library) }

android {
  namespace = "com.termux.emulator"
  compileSdk = 36
  ndkVersion = "29.0.14206865"

  defaultConfig {
    minSdk = 24
    externalNativeBuild {
      ndkBuild {
        cFlags += listOf("-std=c11", "-Wall", "-Wextra", "-Os", "-fno-stack-protector", "-Wl,--gc-sections")
      }
    }
    ndk { abiFilters += listOf("x86_64", "armeabi-v7a", "arm64-v8a") }
  }

  externalNativeBuild { ndkBuild { path = file("src/main/jni/Android.mk") } }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
}

dependencies { implementation(libs.androidx.annotation) }
