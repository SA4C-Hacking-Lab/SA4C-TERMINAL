package com.example.shell

import android.app.Application
import android.content.Context

/**
 * Keeps the shell state (terminal sessions, tabs, install state) alive for as long as the app process lives.
 * A normal ViewModel is cleared when the Activity is removed from Recents, which used to kill every session.
 * The foreground service (Sa4cSessionService) keeps the process itself alive in the background.
 */
object ShellHost {
  @Volatile private var instance: ShellViewModel? = null

  fun get(context: Context): ShellViewModel =
    instance ?: synchronized(this) {
      instance ?: ShellViewModel(context.applicationContext as Application).also { instance = it }
    }
}
