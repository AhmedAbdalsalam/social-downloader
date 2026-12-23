package com.fbdownloader.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AlertDialog
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object AppUpdateChecker {

    fun checkForUpdate(activity: Activity) {
        val repo = BuildConfig.GITHUB_REPO
        if (repo.isBlank()) return

        Thread {
            try {
                val conn = (URL("https://api.github.com/repos/$repo/releases/latest")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("Accept", "application/vnd.github+json")
                }

                if (conn.responseCode != HttpURLConnection.HTTP_OK) return@Thread

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val json = JSONObject(body)
                val latestTag = json.optString("tag_name").removePrefix("v").trim()
                if (!isNewerVersion(latestTag, BuildConfig.VERSION_NAME)) return@Thread

                val assets = json.optJSONArray("assets")
                var downloadUrl = json.optString("html_url")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            downloadUrl = asset.optString("browser_download_url", downloadUrl)
                            break
                        }
                    }
                }

                if (downloadUrl.isBlank()) return@Thread

                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    AlertDialog.Builder(activity)
                        .setTitle("يتوفر تحديث جديد ($latestTag)")
                        .setMessage("الإصدار الحالي: ${BuildConfig.VERSION_NAME}\nهل تريد تنزيل أحدث نسخة من التطبيق؟")
                        .setPositiveButton("تنزيل") { _, _ ->
                            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)))
                        }
                        .setNegativeButton("لاحقًا", null)
                        .show()
                }
            } catch (_: Exception) {
                // Ignore network/update check errors silently
            }
        }.start()
    }

    private fun isNewerVersion(latest: String, current: String): Boolean {
        val latestParts = latest.split('.').mapNotNull { it.toIntOrNull() }
        val currentParts = current.split('.').mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }
}
