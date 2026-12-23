package com.fbdownloader.app

import android.Manifest
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var urlInput: EditText
    private lateinit var pasteButton: Button
    private lateinit var radioHd: RadioButton
    private lateinit var downloadButton: Button
    private lateinit var cancelButton: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView

    @Volatile
    private var activeProcessId: String? = null

    @Volatile
    private var isCancelled = false

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startDownload()
        } else {
            statusText.setText(R.string.status_permission_denied)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        urlInput = findViewById(R.id.urlInput)
        pasteButton = findViewById(R.id.pasteButton)
        radioHd = findViewById(R.id.radioHd)
        downloadButton = findViewById(R.id.downloadButton)
        cancelButton = findViewById(R.id.cancelButton)
        progressBar = findViewById(R.id.progressBar)
        statusText = findViewById(R.id.statusText)

        pasteButton.setOnClickListener { pasteFromClipboard() }
        downloadButton.setOnClickListener { onDownloadClicked() }
        cancelButton.setOnClickListener { cancelDownload() }

        handleShareIntent(intent)
        AppUpdateChecker.checkForUpdate(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
            val url = UrlExtractor.extractSupportedUrl(shared)
            if (url != null) {
                urlInput.setText(url)
                statusText.setText(R.string.quality_label)
            } else if (!shared.isNullOrBlank()) {
                urlInput.setText(shared.trim())
                statusText.setText(R.string.status_invalid_url)
            }
        }
    }

    private fun pasteFromClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
        if (!text.isNullOrBlank()) {
            val url = UrlExtractor.extractSupportedUrl(text) ?: text.trim()
            urlInput.setText(url)
        }
    }

    private fun onDownloadClicked() {
        val url = UrlExtractor.extractSupportedUrl(urlInput.text.toString())
        if (url == null) {
            statusText.setText(R.string.status_invalid_url)
            return
        }

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }

        startDownload()
    }

    private fun startDownload() {
        val url = UrlExtractor.extractSupportedUrl(urlInput.text.toString()) ?: return
        val isHd = radioHd.isChecked
        val processId = UUID.randomUUID().toString()
        activeProcessId = processId
        isCancelled = false

        setDownloadingUi(true)
        progressBar.isIndeterminate = true
        statusText.setText(R.string.status_preparing)

        Thread {
            val tempDir = File(cacheDir, "dl_$processId").apply { mkdirs() }
            try {
                (application as App).ensureEngineReady()

                if (isCancelled) {
                    runOnUiThread { finishUi(getString(R.string.status_cancelled)) }
                    return@Thread
                }

                runOnUiThread {
                    progressBar.isIndeterminate = false
                    progressBar.progress = 0
                    statusText.setText(R.string.status_downloading)
                }

                val formatSelector = if (isHd) {
                    "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best"
                } else {
                    "best[height<=480][ext=mp4]/worst[ext=mp4]/best[height<=480]/best"
                }

                val request = YoutubeDLRequest(url).apply {
                    addOption("-f", formatSelector)
                    addOption("--merge-output-format", "mp4")
                    addOption("--no-playlist")
                    addOption("--no-update")
                    addOption("-o", File(tempDir, "%(title).80s.%(ext)s").absolutePath)
                }

                YoutubeDL.getInstance().execute(request, processId) { progress, _, line ->
                    val pct = progress.toInt().coerceIn(0, 100)
                    runOnUiThread {
                        progressBar.progress = pct
                        statusText.text = if (line.isNotBlank()) "$pct%  $line" else "$pct%"
                    }
                }

                val downloadedFile = tempDir.listFiles()
                    ?.firstOrNull { it.isFile && it.length() > 0L }
                    ?: error("لم يتم العثور على ملف الفيديو بعد التنزيل")

                runOnUiThread { statusText.setText(R.string.status_saving) }
                saveToDownloads(downloadedFile)

                runOnUiThread { finishUi(getString(R.string.status_done)) }
            } catch (e: Exception) {
                val msg = if (isCancelled) {
                    getString(R.string.status_cancelled)
                } else {
                    "فشل التنزيل: ${e.message ?: "خطأ غير معروف"}"
                }
                runOnUiThread { finishUi(msg) }
            } finally {
                tempDir.deleteRecursively()
                activeProcessId = null
            }
        }.start()
    }

    private fun cancelDownload() {
        val pid = activeProcessId ?: return
        isCancelled = true
        YoutubeDL.getInstance().destroyProcessById(pid)
        cancelButton.isEnabled = false
    }

    private fun saveToDownloads(source: File) {
        val fileName = source.name
        val mimeType = "video/mp4"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/FBDownloader")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("تعذر إنشاء الملف في مجلد Downloads")

            resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            } ?: error("تعذر الكتابة إلى مجلد Downloads")

            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val targetDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "FBDownloader"
            ).apply { mkdirs() }
            val target = File(targetDir, fileName)
            source.copyTo(target, overwrite = true)
            MediaScannerConnection.scanFile(this, arrayOf(target.absolutePath), arrayOf(mimeType), null)
        }
    }

    private fun setDownloadingUi(downloading: Boolean) {
        downloadButton.isEnabled = !downloading
        pasteButton.isEnabled = !downloading
        cancelButton.isEnabled = downloading
        progressBar.visibility = if (downloading) View.VISIBLE else View.INVISIBLE
    }

    private fun finishUi(message: String) {
        setDownloadingUi(false)
        progressBar.isIndeterminate = false
        statusText.text = message
    }
}
