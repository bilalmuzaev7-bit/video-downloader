package com.example.videodownloader

import android.content.ContentValues
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.FileInputStream
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var downloadBtn: Button

    @Volatile
    private var isDownloading = false

    @Volatile
    private var isYtDlpUpdated = false

    private val formats = listOf(
        "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best",
        "bestvideo+bestaudio/best",
        null
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            fitsSystemWindows = true
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 128, 48, 64)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val titleText = TextView(this).apply {
            text = "Загрузчик видео (MP4 → Галерея)"
            setTextColor(Color.BLACK)
            textSize = 20f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 28
            }
        }

        val inputBackground = GradientDrawable().apply {
            setColor(Color.parseColor("#F2F4F7"))
            cornerRadius = 24f
            setStroke(3, Color.parseColor("#CBD5E1"))
        }

        val urlInput = EditText(this).apply {
            hint = "Вставь ссылку на видео"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.BLACK)
            textSize = 16f
            setSingleLine(true)
            background = inputBackground
            setPadding(36, 32, 36, 32)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 20
            }
        }

        val cookiesFile = File(filesDir, "ig_cookies.txt")
        val cookiesInput = EditText(this).apply {
            hint = "Необязательно: вставь содержимое cookies.txt для Instagram"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.BLACK)
            textSize = 13f
            minLines = 2
            maxLines = 4
            background = inputBackground
            setPadding(36, 24, 36, 24)
            if (cookiesFile.exists()) {
                setText(cookiesFile.readText())
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 24
            }
        }

        downloadBtn = Button(this).apply {
            text = "Скачать"
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 32
            }
        }

        statusText = TextView(this).apply {
            text = "Готово к работе"
            setTextColor(Color.DKGRAY)
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        layout.addView(titleText)
        layout.addView(urlInput)
        layout.addView(cookiesInput)
        layout.addView(downloadBtn)
        layout.addView(statusText)
        scrollView.addView(layout)
        setContentView(scrollView)

        downloadBtn.setOnClickListener {
            if (isDownloading) return@setOnClickListener

            val url = Regex("https?://\\S+")
                .find(urlInput.text.toString().trim())
                ?.value
                ?.trimEnd(',', '.', ';', ')', ']', '"', '\'')
                .orEmpty()

            if (url.isEmpty()) {
                setStatus("Вставь корректную ссылку")
                return@setOnClickListener
            }

            val cookiesRaw = cookiesInput.text.toString().trim()
            if (cookiesRaw.isNotEmpty()) {
                cookiesFile.writeText(cookiesRaw + "\n")
            } else if (cookiesFile.exists()) {
                cookiesFile.delete()
            }

            val activeCookiesFile = cookiesFile.takeIf { it.exists() && it.length() > 10L }

            isDownloading = true
            downloadBtn.isEnabled = false
            setStatus("Подготовка...")

            thread {
                val workDir = File(cacheDir, "ydl_work").apply {
                    deleteRecursively()
                    mkdirs()
                }
                val startTime = System.currentTimeMillis() - 3000L

                try {
                    ensureInitialized()
                    updateYtDlpIfNeeded()

                    var downloadedFile: File? = null
                    var lastError: Throwable? = null

                    for ((index, fmt) in formats.withIndex()) {
                        runOnUiThread {
                            setStatus("Скачиваю (${index + 1}/${formats.size})...")
                        }

                        try {
                            val outTemplate = File(workDir, "video_${index}_%(epoch)s.%(ext)s").absolutePath
                            val request = YoutubeDLRequest(url).apply {
                                if (!fmt.isNullOrBlank()) {
                                    addOption("-f", fmt)
                                }
                                if (activeCookiesFile != null) {
                                    addOption("--cookies", activeCookiesFile.absolutePath)
                                }
                                addOption("--merge-output-format", "mp4")
                                addOption("--no-playlist")
                                addOption("-o", outTemplate)
                            }

                            YoutubeDL.getInstance().execute(request)

                            val candidate = findVideoFile(workDir, startTime)
                            if (candidate != null && isValidPlayableVideo(candidate)) {
                                downloadedFile = candidate
                                break
                            }
                        } catch (e: Throwable) {
                            lastError = e
                        }
                    }

                    val validFile = downloadedFile
                        ?: throw (lastError ?: IllegalStateException(
                            "Не удалось скачать воспроизводимое видео"
                        ))

                    val mp4File = ensureMp4Extension(validFile)

                    runOnUiThread {
                        setStatus("Сохраняю в Галерею...")
                    }

                    val savedPath = saveToGallery(mp4File)

                    runOnUiThread {
                        setStatus("Готово:\n$savedPath")
                    }
                } catch (e: Throwable) {
                    val message = e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName
                    runOnUiThread {
                        setStatus("Ошибка: $message")
                    }
                } finally {
                    workDir.deleteRecursively()
                    isDownloading = false
                    runOnUiThread {
                        downloadBtn.isEnabled = true
                    }
                }
            }
        }
    }

    private fun setStatus(text: String) {
        statusText.text = text
    }

    private fun ensureInitialized() {
        try {
            YoutubeDL.getInstance().init(applicationContext)
        } catch (_: Throwable) {
        }
        try {
            FFmpeg.getInstance().init(applicationContext)
        } catch (_: Throwable) {
        }
    }

    private fun updateYtDlpIfNeeded() {
        if (isYtDlpUpdated) return
        runOnUiThread {
            setStatus("Обновляю yt-dlp...")
        }
        try {
            YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
            isYtDlpUpdated = true
        } catch (_: Throwable) {
        }
    }

    private fun findVideoFile(workDir: File, minModifiedMs: Long): File? {
        @Suppress("DEPRECATION")
        val searchRoots = buildList {
            add(workDir)
            add(cacheDir)
            add(filesDir)
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.let { add(it) }
        }.distinct()

        val deadline = SystemClock.elapsedRealtime() + 4000L
        var bestFile: File? = null
        var lastSize = -1L

        while (true) {
            val found = searchRoots
                .asSequence()
                .filter { it.exists() }
                .flatMap { root ->
                    if (root == cacheDir) {
                        root.listFiles()?.asSequence()?.filter { it != workDir }?.flatMap { child ->
                            if (child.isDirectory) child.walkTopDown() else sequenceOf(child)
                        } ?: emptySequence()
                    } else {
                        root.walkTopDown()
                    }
                }
                .filter { it.isFile }
                .filter { file ->
                    val name = file.name.lowercase()
                    !name.endsWith(".part") &&
                        !name.endsWith(".ytdl") &&
                        !name.endsWith(".temp") &&
                        !name.endsWith(".tmp") &&
                        file.lastModified() >= minModifiedMs &&
                        file.length() > 100_000L
                }
                .maxByOrNull { it.length() }

            if (found != null) {
                val currentSize = found.length()
                if (bestFile?.absolutePath == found.absolutePath && currentSize == lastSize) {
                    return found
                }
                bestFile = found
                lastSize = currentSize
            }

            if (SystemClock.elapsedRealtime() >= deadline) {
                return bestFile
            }
            SystemClock.sleep(300L)
        }
    }

    private fun isValidPlayableVideo(file: File): Boolean {
        if (!file.exists() || file.length() <= 100_000L) return false
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            (hasVideo == "yes" || hasVideo == null) && durationMs > 0L
        } catch (_: Throwable) {
            false
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun ensureMp4Extension(file: File): File {
        if (file.name.lowercase().endsWith(".mp4")) return file
        val renamed = File(file.parentFile, "${file.nameWithoutExtension}.mp4")
        return if (file.renameTo(renamed)) renamed else file
    }

    private fun saveToGallery(sourceFile: File): String {
        val fileName = if (sourceFile.name.lowercase().endsWith(".mp4")) {
            sourceFile.name
        } else {
            "${sourceFile.nameWithoutExtension}.mp4"
        }
        val relativeDir = "${Environment.DIRECTORY_MOVIES}/VideoDownloader"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, relativeDir)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }

            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Не удалось создать запись в MediaStore")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Не удалось открыть поток записи в Галерею")

                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                resolver.delete(uri, null, null)
                throw e
            }

            @Suppress("DEPRECATION")
            val fullPath = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "VideoDownloader/$fileName"
            ).absolutePath
            MediaScannerConnection.scanFile(applicationContext, arrayOf(fullPath), arrayOf("video/mp4"), null)
            return "$relativeDir/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "VideoDownloader"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            sourceFile.inputStream().use { input ->
                dest.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            MediaScannerConnection.scanFile(applicationContext, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
            return dest.absolutePath
        }
    }
}
