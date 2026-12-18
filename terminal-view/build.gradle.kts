// Terminal view (rendering, gestures, text selection), vendored from Termux (Apache License 2.0).
// See THIRD_PARTY_NOTICES.md.
plugins { alias(libs.plugins.android.library) }

android {
  namespace = "com.termux.view"
  compileSdk = 36

  defaultConfig { minSdk = 24 }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
}

dependencies {
  implementation(libs.androidx.annotation)
  api(project(":terminal-emulator"))
}
