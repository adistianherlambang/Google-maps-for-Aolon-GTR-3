package com.aolon.gtr3maps

import android.app.Application
import com.aolon.gtr3maps.data.BridgeRepository

class AolonMapsApp : Application() {
    lateinit var repository: BridgeRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = BridgeRepository(applicationContext)
    }
}
