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
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.runBlocking

class MainActivity : AppCompatActivity() {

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
            setPadding(48, 120, 48, 64)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val inputBackground = GradientDrawable().apply {
            setColor(Color.parseColor("#F2F4F7"))
            cornerRadius = 24f
            setStroke(3, Color.parseColor("#CBD5E1"))
        }

        val urlInput = EditText(this).apply {
            hint = "Вставь ссылку на видео сюда"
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
                topMargin = 24
                bottomMargin = 32
            }
        }

        val downloadBtn = Button(this).apply {
            text = "Скачать"
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 36
            }
        }

        val statusText = TextView(this).apply {
            text = "Готово к работе"
            setTextColor(Color.DKGRAY)
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        layout.addView(urlInput)
        layout.addView(downloadBtn)
        layout.addView(statusText)
        scrollView.addView(layout)
        setContentView(scrollView)

        downloadBtn.setOnClickListener {
            val rawUrl = urlInput.text.toString().trim()
            val url = if (rawUrl.startsWith("http")) {
                rawUrl
            } else {
                val idx = rawUrl.indexOf("http")
                if (idx >= 0) rawUrl.substring(idx) else rawUrl
            }

            if (url.isEmpty()) {
                statusText.text = "Сначала вставь ссылку на видео"
                return@setOnClickListener
            }

            downloadBtn.isEnabled = false
            statusText.text = "Скачиваю видео в MP4..."

            thread {
                val tempDir = File(cacheDir, "dl_tmp").apply {
                    deleteRecursively()
                    mkdirs()
                }
                val startTime = System.currentTimeMillis() - 3000L

                try {
                    val outputTemplate = File(tempDir, "video.%(ext)s").absolutePath

                    val requestClass = Class.forName("com.farimarwat.commons.YoutubeDLRequest")
                    val request = requestClass.getConstructor(String::class.java).newInstance(url)
                    val addOption = requestClass.getMethod(
                        "addOption",
                        String::class.java,
                        String::class.java
                    )
                    addOption.invoke(request, "-f", "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/b")
                    addOption.invoke(request, "--merge-output-format", "mp4")
                    addOption.invoke(request, "-o", outputTemplate)

                    val dl = YoutubeDL.getInstance()
                    runBlocking {
                        invokeDownloadSuspend(dl, request)
                    }

                    val searchDirs = listOfNotNull(
                        tempDir,
                        cacheDir,
                        filesDir,
                        getExternalFilesDir(null)
                    )
                    val downloadedFile = findNewestDownloadedFile(searchDirs, startTime)
                        ?: throw IllegalStateException("Файл не создан (проверь ссылку/VPN/интернет)")

                    val finalMp4 = ensureMp4Extension(downloadedFile)

                    runOnUiThread {
                        statusText.text = "Сохраняю в Галерею..."
                    }

                    val savedLocation = saveToGalleryOnly(finalMp4)
                    if (finalMp4.parentFile == tempDir || finalMp4.parentFile == cacheDir) {
                        finalMp4.delete()
                    }
                    tempDir.deleteRecursively()

                    runOnUiThread {
                        statusText.text = "Готово! Сохранено в Галерею:\n$savedLocation"
                        downloadBtn.isEnabled = true
                    }
                } catch (e: Throwable) {
                    val cause = unwrapThrowable(e)
                    runOnUiThread {
                        statusText.text = "Ошибка: ${cause.message ?: cause::class.java.simpleName}"
                        downloadBtn.isEnabled = true
                    }
                }
            }
        }
    }

    private fun unwrapThrowable(t: Throwable): Throwable {
        var cur: Throwable? = t
        while (cur is InvocationTargetException && cur.targetException != null) {
            cur = cur.targetException
        }
        return cur ?: t
    }

    private fun findNewestDownloadedFile(dirs: List<File>, minModifiedMs: Long): File? {
        val candidates = mutableListOf<File>()
        for (dir in dirs) {
            if (!dir.exists()) continue
            dir.walkTopDown()
                .filter { it.isFile }
                .filter { f ->
                    val name = f.name.lowercase()
                    !name.endsWith(".ytdl") &&
                        !name.endsWith(".temp") &&
                        !name.endsWith(".tmp") &&
                        !name.contains("yt-dlp") &&
                        !name.contains("ffmpeg") &&
                        !name.contains("aria2") &&
                        !name.contains("python") &&
                        f.lastModified() >= minModifiedMs &&
                        f.length() > 0L
                }
                .forEach { candidates.add(it) }
        }
        return candidates.maxByOrNull { it.lastModified() }
    }

    private fun ensureMp4Extension(file: File): File {
        if (file.name.lowercase().endsWith(".mp4")) return file
        val target = File(file.parentFile, file.nameWithoutExtension + ".mp4")
        return if (file.renameTo(target)) target else file
    }

    private fun saveToGalleryOnly(sourceFile: File): String {
        val displayName = if (sourceFile.name.lowercase().endsWith(".mp4")) {
            sourceFile.name
        } else {
            "${sourceFile.name}.mp4"
        }
        val galleryRelativeDir = "${Environment.DIRECTORY_MOVIES}/VideoDownloader"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, galleryRelativeDir)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }

            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Не удалось создать видеозапись в Галерее")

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
            val publicVideoPath = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "VideoDownloader/$displayName"
            ).absolutePath
            MediaScannerConnection.scanFile(
                applicationContext,
                arrayOf(publicVideoPath),
                arrayOf("video/mp4"),
                null
            )

            return "$galleryRelativeDir/$displayName"
        } else {
            @Suppress("DEPRECATION")
            val galleryDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "VideoDownloader"
            ).apply { mkdirs() }
            val destFile = File(galleryDir, displayName)
            sourceFile.inputStream().use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            MediaScannerConnection.scanFile(
                applicationContext,
                arrayOf(destFile.absolutePath),
                arrayOf("video/mp4"),
                null
            )
            return destFile.absolutePath
        }
    }

    private suspend fun invokeDownloadSuspend(dl: YoutubeDL, request: Any) {
        val methods = dl.javaClass.methods.filter { it.name == "download" }
        val targetMethod = methods.firstOrNull { it.parameterCount == 6 }
            ?: methods.minByOrNull { it.parameterCount }
            ?: throw IllegalStateException("Метод download не найден в YoutubeDL")

        val hasContinuation = targetMethod.parameterTypes.any { it == Continuation::class.java }
        if (!hasContinuation) {
            val args = buildArgsForMethod(targetMethod, request, null)
            targetMethod.invoke(dl, *args)
            return
        }

        suspendCoroutine<Any?> { cont ->
            try {
                val args = buildArgsForMethod(targetMethod, request, cont)
                val res = targetMethod.invoke(dl, *args)
                if (res != kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED) {
                    cont.resume(res)
                }
            } catch (e: Throwable) {
                cont.resumeWithException(unwrapThrowable(e))
            }
        }
    }

    private fun buildArgsForMethod(
        method: Method,
        request: Any,
        continuation: Continuation<Any?>?
    ): Array<Any?> {
        return method.parameterTypes.mapIndexed { index, paramType ->
            when {
                paramType.isInstance(request) -> request
                paramType == String::class.java -> "download_task"
                paramType == Float::class.java || paramType == java.lang.Float::class.java -> 0f
                paramType == Double::class.java || paramType == java.lang.Double::class.java -> 0.0
                paramType == Int::class.java || paramType == java.lang.Integer::class.java -> 0
                paramType == Long::class.java || paramType == java.lang.Long::class.java -> 0L
                paramType == Boolean::class.java || paramType == java.lang.Boolean::class.java -> false
                paramType == Continuation::class.java -> continuation ?: object : Continuation<Any?> {
                    override val context: CoroutineContext = EmptyCoroutineContext
                    override fun resumeWith(result: Result<Any?>) {
                        result.exceptionOrNull()?.let { throw it }
                    }
                }
                paramType.isInterface -> Proxy.newProxyInstance(
                    paramType.classLoader,
                    arrayOf(paramType)
                ) { _, _, _ -> null }
                index == 0 -> request
                else -> null
            }
        }.toTypedArray()
    }
}
