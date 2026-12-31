package io.github.abdullahamr871.neuropad

import android.app.Application
import io.github.abdullahamr871.neuropad.haptics.CrashLog

class NeuroPadApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
