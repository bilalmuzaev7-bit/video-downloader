package com.example.videodownloader

import android.app.Application
import android.util.Log
import com.farimarwat.library.YoutubeDL
import com.farimarwat.library.YoutubeDLException

class App : Application() {

    override fun onCreate() {
        super.onCreate()
        try {
            YoutubeDL.getInstance().init(this)
        } catch (e: YoutubeDLException) {
            Log.e("App", "YoutubeDL init failed", e)
        } catch (e: Exception) {
            Log.e("App", "Unexpected init error", e)
        }
    }
}
