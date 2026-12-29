package com.example.ambihelp

import android.app.Application
import android.content.Context
import org.osmdroid.config.Configuration
import java.io.File

class AmbiHelpApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        configureOsmdroid(this)
    }
}

fun configureOsmdroid(context: Context) {
    val config = Configuration.getInstance()
    config.load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
    config.userAgentValue = "AmbiHelp/1.0 (${context.packageName})"

    val basePath = File(context.cacheDir, "osmdroid")
    val tileCache = File(basePath, "tiles")
    tileCache.mkdirs()
    config.osmdroidBasePath = basePath
    config.osmdroidTileCache = tileCache
}
