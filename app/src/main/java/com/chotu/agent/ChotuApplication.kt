package com.chotu.agent

import android.app.Application
import com.chotu.agent.tts.HybridTtsManager

class ChotuApplication : Application() {
    lateinit var ttsManager: HybridTtsManager
        private set

    override fun onCreate() {
        super.onCreate()
        ttsManager = HybridTtsManager(this)
    }
}
