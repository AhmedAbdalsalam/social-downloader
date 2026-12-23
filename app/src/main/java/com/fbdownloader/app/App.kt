package com.fbdownloader.app

import android.app.Application
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

class App : Application() {

    @Volatile
    private var initialized = false

    @Volatile
    private var updateChecked = false

    @Synchronized
    fun ensureEngineReady() {
        if (!initialized) {
            YoutubeDL.getInstance().init(this)
            FFmpeg.getInstance().init(this)
            initialized = true
        }
        if (!updateChecked) {
            updateChecked = true
            try {
                YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel.STABLE)
            } catch (_: Exception) {
                // Keep bundled yt-dlp if update check fails or network is unavailable
            }
        }
    }
}
