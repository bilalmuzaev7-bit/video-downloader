package com.example.videodownloader

import android.content.ContentValues
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Bundle
import android.os.Environment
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
import java.lang.reflect.Proxy
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView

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
            hint = "Вставь ссылку на видео (TikTok, YouTube и др.)"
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

        val downloadBtn = Button(this).apply {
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
            textSize = 15f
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
            val url = extractUrl(urlInput.text.toString())
            if (url.isEmpty()) {
                setStatus("Вставь корректную ссылку на видео")
                return@setOnClickListener
            }

            downloadBtn.isEnabled = false
            setStatus("Инициализация и загрузка...")

            thread {
                val workDir = File(cacheDir, "ydl_work").apply {
                    deleteRecursively()
                    mkdirs()
                }
                val startTime = System.currentTimeMillis() - 2000L

                try {
                    val outTemplate = File(workDir, "video_%(epoch)s.mp4").absolutePath

                    val requestClass = Class.forName("com.farimarwat.commons.YoutubeDLRequest")
                    val request = requestClass.getConstructor(String::class.java).newInstance(url)
                    val addOption = requestClass.getMethod(
                        "addOption",
                        String::class.java,
                        String::class.java
                    )
                    addOption.invoke(request, "-f", "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best")
                    addOption.invoke(request, "--merge-output-format", "mp4")
                    addOption.invoke(request, "--no-playlist")
                    addOption.invoke(request, "-o", outTemplate)

                    val dl = YoutubeDL.getInstance()
                    runOnUiThread {
                        setStatus("Скачиваю видео...")
                    }
                    invokeDownloadBlocking(dl, request)

                    val downloaded = findValidVideoFile(workDir, startTime)
                        ?: throw IllegalStateException(
                            "Видео не скачалось или файл пустой. Проверь ссылку, интернет/VPN и доступность видео."
                        )

                    val mp4File = ensureMp4File(downloaded)

                    runOnUiThread {
                        setStatus("Сохраняю в Галерею...")
                    }

                    val galleryPath = saveVideoToGallery(mp4File)
                    workDir.deleteRecursively()

                    runOnUiThread {
                        setStatus("Готово! Видео добавлено в Галерею:\n$galleryPath")
                        downloadBtn.isEnabled = true
                    }
                } catch (e: Throwable) {
                    workDir.deleteRecursively()
                    val cause = unwrapThrowable(e)
                    val details = buildErrorMessage(cause)
                    runOnUiThread {
                        setStatus("Ошибка: $details")
                        downloadBtn.isEnabled = true
                    }
                }
            }
        }
    }

    private fun setStatus(msg: String) {
        statusText.text = msg
    }

    private fun extractUrl(raw: String): String {
        val trimmed = raw.trim()
        val match = Regex("https?://\\S+").find(trimmed)
        return match?.value?.trimEnd(',', '.', ';', ')', ']') ?: ""
    }

    private fun unwrapThrowable(t: Throwable): Throwable {
        var cur: Throwable? = t
        while (cur is InvocationTargetException && cur.targetException != null) {
            cur = cur.targetException
        }
        return cur ?: t
    }

    private fun buildErrorMessage(t: Throwable): String {
        val msg = t.message?.takeIf { it.isNotBlank() }
        val name = t::class.java.simpleName
        return if (msg != null) "$name — $msg" else name
    }

    private fun findValidVideoFile(dir: File, minModifiedMs: Long): File? {
        if (!dir.exists()) return null
        return dir.walkTopDown()
            .filter { it.isFile }
            .filter { f ->
                val lower = f.name.lowercase()
                !lower.endsWith(".part") &&
                    !lower.endsWith(".ytdl") &&
                    !lower.endsWith(".temp") &&
                    !lower.endsWith(".tmp") &&
                    f.lastModified() >= minModifiedMs &&
                    f.length() > 100_000L
            }
            .maxByOrNull { it.length() }
    }

    private fun ensureMp4File(file: File): File {
        if (file.name.lowercase().endsWith(".mp4")) return file
        val target = File(file.parentFile, "${file.nameWithoutExtension}.mp4")
        return if (file.renameTo(target)) target else file
    }

    private fun saveVideoToGallery(sourceFile: File): String {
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
            val scannedPath = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "VideoDownloader/$fileName"
            ).absolutePath
            MediaScannerConnection.scanFile(
                applicationContext,
                arrayOf(scannedPath),
                arrayOf("video/mp4"),
                null
            )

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
            MediaScannerConnection.scanFile(
                applicationContext,
                arrayOf(dest.absolutePath),
                arrayOf("video/mp4"),
                null
            )
            return dest.absolutePath
        }
    }

    private fun invokeDownloadBlocking(dl: YoutubeDL, request: Any) {
        val methods = dl.javaClass.methods.filter { it.name == "download" }
        val chosen = methods.firstOrNull { it.parameterCount == 6 }
            ?: methods.minByOrNull { it.parameterCount }
            ?: throw IllegalStateException("Метод download не найден")

        val args = buildBlockingArgs(chosen, request)
        chosen.invoke(dl, *args)
    }

    private fun buildBlockingArgs(method: Method, request: Any): Array<Any?> {
        return method.parameterTypes.mapIndexed { index, paramType ->
            when {
                paramType.isInstance(request) -> request
                paramType == String::class.java -> "download_job"
                paramType == Float::class.java || paramType == java.lang.Float::class.java -> 0f
                paramType == Double::class.java || paramType == java.lang.Double::class.java -> 0.0
                paramType == Int::class.java || paramType == java.lang.Integer::class.java -> 0
                paramType == Long::class.java || paramType == java.lang.Long::class.java -> 0L
                paramType == Boolean::class.java || paramType == java.lang.Boolean::class.java -> false
                paramType.isInterface -> Proxy.newProxyInstance(
                    paramType.classLoader,
                    arrayOf(paramType)
                ) { _, m, mArgs ->
                    if (m.name == "onProgress" && mArgs != null && mArgs.isNotEmpty()) {
                        val p = mArgs[0]
                        if (p is Number) {
                            runOnUiThread {
                                setStatus("Скачиваю видео: ${p.toFloat().toInt()}%")
                            }
                        }
                    }
                    null
                }
                index == 0 -> request
                else -> null
            }
        }.toTypedArray()
    }
}
