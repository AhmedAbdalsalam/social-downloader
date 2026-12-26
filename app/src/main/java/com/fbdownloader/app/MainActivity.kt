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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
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

    private data class QualityOption(
        val label: String,
        val formatSelector: String,
        val audioOnly: Boolean = false
    )

    private data class PlaylistItem(
        val index: Int,
        val title: String
    )

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            proceedWithUrl()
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

        proceedWithUrl()
    }

    private fun proceedWithUrl() {
        val url = UrlExtractor.extractSupportedUrl(urlInput.text.toString()) ?: return

        if (UrlExtractor.isYouTubeUrl(url)) {
            when {
                UrlExtractor.hasVideoAndPlaylist(url) -> showVideoOrPlaylistDialog(url)
                UrlExtractor.isPurePlaylistUrl(url) -> fetchPlaylistItems(url)
                else -> fetchSingleVideoQualities(url)
            }
            return
        }

        val isHd = radioHd.isChecked
        val option = if (isHd) {
            QualityOption("HD", "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best")
        } else {
            QualityOption("SD", "best[height<=480][ext=mp4]/worst[ext=mp4]/best[height<=480]/best")
        }
        startDownload(url = url, quality = option, playlistItems = null)
    }

    private fun showVideoOrPlaylistDialog(url: String) {
        val choices = arrayOf("فيديو واحد فقط", "قائمة التشغيل كاملة")
        AlertDialog.Builder(this)
            .setTitle("الرابط يحتوي على قائمة تشغيل")
            .setItems(choices) { _, which ->
                if (which == 0) {
                    fetchSingleVideoQualities(url)
                } else {
                    fetchPlaylistItems(url)
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun fetchSingleVideoQualities(url: String) {
        setDownloadingUi(true)
        progressBar.isIndeterminate = true
        statusText.text = "جاري جلب الجودات المتاحة..."

        Thread {
            val heights = mutableSetOf<Int>()
            try {
                (application as App).ensureEngineReady()
                val req = YoutubeDLRequest(url).apply {
                    addOption("--dump-json")
                    addOption("--no-playlist")
                    addOption("--no-update")
                }
                val response = YoutubeDL.getInstance().execute(req)
                val formats = JSONObject(response.out).optJSONArray("formats")
                if (formats != null) {
                    for (i in 0 until formats.length()) {
                        val f = formats.getJSONObject(i)
                        val vcodec = f.optString("vcodec", "none")
                        val h = f.optInt("height", 0)
                        if (vcodec != "none" && h > 0) {
                            heights.add(h)
                        }
                    }
                }
            } catch (_: Exception) {
                // Fall back to preset heights below
            }

            val options = buildQualityOptions(heights.sortedDescending())
            runOnUiThread {
                finishUi("اختر الجودة المطلوبة:")
                if (isFinishing || isDestroyed) return@runOnUiThread
                showQualityDialog(options) { selected ->
                    startDownload(url = url, quality = selected, playlistItems = null)
                }
            }
        }.start()
    }

    private fun fetchPlaylistItems(url: String) {
        setDownloadingUi(true)
        progressBar.isIndeterminate = true
        statusText.text = "جاري جلب فيديوهات قائمة التشغيل..."

        Thread {
            try {
                (application as App).ensureEngineReady()
                val req = YoutubeDLRequest(url).apply {
                    addOption("--flat-playlist")
                    addOption("--dump-single-json")
                    addOption("--no-update")
                }
                val response = YoutubeDL.getInstance().execute(req)
                val entries = JSONObject(response.out).optJSONArray("entries")
                    ?: error("تعذر قراءة عناصر قائمة التشغيل")

                val items = mutableListOf<PlaylistItem>()
                for (i in 0 until entries.length()) {
                    val entry = entries.optJSONObject(i) ?: continue
                    val title = entry.optString("title").ifBlank { "فيديو ${i + 1}" }
                    items.add(PlaylistItem(index = i + 1, title = "${i + 1}. $title"))
                }

                if (items.isEmpty()) error("قائمة التشغيل فارغة")

                runOnUiThread {
                    finishUi("اختر الفيديوهات المطلوبة من القائمة:")
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    showPlaylistSelectionDialog(url, items)
                }
            } catch (e: Exception) {
                runOnUiThread { finishUi("فشل قراءة قائمة التشغيل: ${e.message ?: "خطأ غير معروف"}") }
            }
        }.start()
    }

    private fun showPlaylistSelectionDialog(url: String, items: List<PlaylistItem>) {
        val labels = items.map { it.title }.toTypedArray()
        val checked = BooleanArray(items.size) { true }

        AlertDialog.Builder(this)
            .setTitle("اختر الفيديوهات (${items.size})")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("اختيار الجودة") { _, _ ->
                val selectedIndices = items.indices
                    .filter { checked[it] }
                    .map { items[it].index }

                if (selectedIndices.isEmpty()) {
                    statusText.text = "اختر فيديو واحد على الأقل."
                    return@setPositiveButton
                }

                val presetOptions = buildQualityOptions(listOf(1080, 720, 480, 360))
                showQualityDialog(presetOptions) { selectedQuality ->
                    startDownload(
                        url = url,
                        quality = selectedQuality,
                        playlistItems = selectedIndices.joinToString(",")
                    )
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun buildQualityOptions(heightsDesc: List<Int>): List<QualityOption> {
        val list = mutableListOf<QualityOption>()
        val targetHeights = if (heightsDesc.isNotEmpty()) heightsDesc else listOf(1080, 720, 480, 360)
        for (h in targetHeights) {
            list.add(
                QualityOption(
                    label = "${h}p",
                    formatSelector = "bestvideo[height<=$h]+bestaudio/best[height<=$h]/best"
                )
            )
        }
        list.add(
            QualityOption(
                label = "صوت فقط (MP3)",
                formatSelector = "bestaudio/best",
                audioOnly = true
            )
        )
        return list
    }

    private fun showQualityDialog(
        options: List<QualityOption>,
        onSelected: (QualityOption) -> Unit
    ) {
        val labels = options.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("اختر الجودة")
            .setItems(labels) { _, which -> onSelected(options[which]) }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun startDownload(
        url: String,
        quality: QualityOption,
        playlistItems: String?
    ) {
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

                val isPlaylist = !playlistItems.isNullOrBlank()
                val outputTemplate = if (isPlaylist) {
                    "%(playlist_index)02d - %(title).70s.%(ext)s"
                } else {
                    "%(title).80s.%(ext)s"
                }

                val request = YoutubeDLRequest(url).apply {
                    addOption("-f", quality.formatSelector)
                    if (quality.audioOnly) {
                        addOption("-x")
                        addOption("--audio-format", "mp3")
                    } else {
                        addOption("--merge-output-format", "mp4")
                    }
                    if (isPlaylist) {
                        addOption("--playlist-items", playlistItems!!)
                    } else {
                        addOption("--no-playlist")
                    }
                    addOption("--no-update")
                    addOption("-o", File(tempDir, outputTemplate).absolutePath)
                }

                YoutubeDL.getInstance().execute(request, processId) { progress, _, line ->
                    val pct = progress.toInt().coerceIn(0, 100)
                    runOnUiThread {
                        progressBar.progress = pct
                        statusText.text = if (line.isNotBlank()) "$pct%  $line" else "$pct%"
                    }
                }

                val downloadedFiles = tempDir.listFiles()
                    ?.filter { it.isFile && it.length() > 0L }
                    ?.sortedBy { it.name }
                    ?: emptyList()

                if (downloadedFiles.isEmpty()) {
                    error("لم يتم العثور على ملفات بعد التنزيل")
                }

                runOnUiThread { statusText.setText(R.string.status_saving) }
                for (file in downloadedFiles) {
                    saveToDownloads(file)
                }

                val doneMessage = if (downloadedFiles.size == 1) {
                    getString(R.string.status_done)
                } else {
                    "تم حفظ ${downloadedFiles.size} ملفات بنجاح في Downloads/FBDownloader"
                }
                runOnUiThread { finishUi(doneMessage) }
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
        val mimeType = when (source.extension.lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            else -> "video/mp4"
        }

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
