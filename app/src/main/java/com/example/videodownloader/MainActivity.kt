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
import com.farimarwat.library.YoutubeDL
import java.io.File
import java.io.FileInputStream
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var downloadBtn: Button

    @Volatile
    private var isDownloading = false

    private val formats = listOf(
        "best[ext=mp4]/best",
        "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best",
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
                LinearLayout.LayoutParams.WRAP_CONTENT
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
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 24
            }
        }

        downloadBtn = Button(this).apply {
            text = "Скачать"
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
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
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        layout.addView(titleText)
        layout.addView(urlInput)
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
                    val dl = YoutubeDL.getInstance()
                    initEngine(dl)

                    var downloadedFile: File? = null
                    var lastError: Throwable? = null

                    for ((index, fmt) in formats.withIndex()) {
                        runOnUiThread {
                            setStatus("Скачиваю (${index + 1}/${formats.size})...")
                        }

                        try {
                            val outTemplate = File(workDir, "clip_${index}_%(epoch)s.mp4").absolutePath
                            val request = buildRequest(url, outTemplate, fmt)
                            runDownload(dl, request)

                            val candidate = waitAndFindVideo(workDir, startTime)
                            if (candidate != null && isValidPlayableMp4(candidate)) {
                                downloadedFile = candidate
                                break
                            }
                        } catch (e: Throwable) {
                            lastError = unwrap(e)
                        }
                    }

                    val validFile = downloadedFile
                        ?: throw (lastError ?: IllegalStateException(
                            "Не удалось скачать воспроизводимое видео. Проверь ссылку и сеть/VPN."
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
                    val cause = unwrap(e)
                    val message = cause.message?.takeIf { it.isNotBlank() } ?: cause::class.java.simpleName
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

    private fun unwrap(t: Throwable): Throwable {
        var current: Throwable? = t
        while (current is InvocationTargetException && current.targetException != null) {
            current = current.targetException
        }
        return current ?: t
    }

    private fun initEngine(dl: YoutubeDL) {
        for (method in dl.javaClass.methods.filter { it.name == "init" }) {
            try {
                when (method.parameterCount) {
                    0 -> {
                        method.invoke(dl)
                        return
                    }
                    1 -> {
                        if (method.parameterTypes[0].isInstance(applicationContext)) {
                            method.invoke(dl, applicationContext)
                            return
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun buildRequest(url: String, outputTemplate: String, formatSpec: String?): Any {
        val requestClass = Class.forName("com.farimarwat.commons.YoutubeDLRequest")
        val request = requestClass.getConstructor(String::class.java).newInstance(url)
        val addOption = requestClass.getMethod("addOption", String::class.java, String::class.java)

        if (!formatSpec.isNullOrBlank()) {
            addOption.invoke(request, "-f", formatSpec)
        }
        addOption.invoke(request, "--merge-output-format", "mp4")
        addOption.invoke(request, "--no-playlist")
        addOption.invoke(request, "-o", outputTemplate)
        return request
    }

    private fun runDownload(dl: YoutubeDL, request: Any) {
        val methods = dl.javaClass.methods
            .filter { it.name == "download" }
            .sortedBy { it.parameterCount }

        if (methods.isEmpty()) {
            throw IllegalStateException("Метод download не найден")
        }

        var lastError: Throwable? = null

        for (method in methods) {
            try {
                val args = buildDownloadArgs(method, request)
                method.invoke(dl, *args)
                return
            } catch (e: Throwable) {
                lastError = unwrap(e)
            }
        }

        throw lastError ?: IllegalStateException("Ошибка вызова YoutubeDL.download")
    }

    private fun buildDownloadArgs(method: Method, request: Any): Array<Any?> {
        return method.parameterTypes.mapIndexed { idx, type ->
            when {
                type.isInstance(request) -> request
                type == String::class.java -> "job_${System.currentTimeMillis()}"
                type.isInterface -> null
                type == Int::class.java || type == java.lang.Integer::class.java -> 0
                type == Long::class.java || type == java.lang.Long::class.java -> 0L
                type == Float::class.java || type == java.lang.Float::class.java -> 0f
                type == Double::class.java || type == java.lang.Double::class.java -> 0.0
                type == Boolean::class.java || type == java.lang.Boolean::class.java -> false
                idx == 0 -> request
                else -> null
            }
        }.toTypedArray()
    }

    private fun waitAndFindVideo(workDir: File, minModifiedMs: Long): File? {
        @Suppress("DEPRECATION")
        val searchRoots = buildList {
            add(workDir)
            add(cacheDir)
            add(filesDir)
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.let { add(it) }
        }.distinct()

        val deadline = SystemClock.elapsedRealtime() + 6000L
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
            SystemClock.sleep(400L)
        }
    }

    private fun isValidPlayableMp4(file: File): Boolean {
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
            "${sourceFile.name}.mp4"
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
