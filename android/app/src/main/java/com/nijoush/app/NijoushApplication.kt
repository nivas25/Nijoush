package com.nijoush.app

import android.app.Application
import com.nijoush.app.di.DatabaseModule

class NijoushApplication : Application() {
    lateinit var databaseModule: DatabaseModule
        private set

    override fun onCreate() {
        super.onCreate()
        databaseModule = DatabaseModule(this)
        databaseModule.warmUpOnStartup()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!::databaseModule.isInitialized) return
        // 10 is TRIM_MEMORY_RUNNING_LOW. UI-hidden and stronger trims are higher.
        if (level >= 10) {
            databaseModule.liteRtLmEngineManager.release()
        }
    }
}
