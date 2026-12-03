package com.example.videodownloader

import android.app.Application
import android.util.Log
import com.farimarwat.youtubedl_android.YoutubeDL
import com.farimarwat.youtubedl_android.YoutubeDLException

class App : Application() {

    override fun onCreate() {
        super.onCreate()
        try {
            YoutubeDL.getInstance().init(this)
        } catch (e: YoutubeDLException) {
            Log.e("App", "Failed to initialize YoutubeDL", e)
        }
    }
}
