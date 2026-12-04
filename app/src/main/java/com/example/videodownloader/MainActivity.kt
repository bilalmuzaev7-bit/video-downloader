package com.example.videodownloader

import android.content.ContentValues
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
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
    private lateinit var downloadBtn: Button

    @Volatile
    private var isDownloading = false

    private val formatCandidates = listOf(
        "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best",
        "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/b",
        "best[ext=mp4]/best",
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

            val url = extractUrl(urlInput.text.toString())
            if (url.isEmpty()) {
                setStatus("Вставь корректную ссылку на видео")
                return@setOnClickListener
            }

            isDownloading = true
            downloadBtn.isEnabled = false
            setStatus("Подготовка движка...")

            thread {
                val workDir = File(cacheDir, "ydl_work").apply {
                    deleteRecursively()
                    mkdirs()
                }
                val startTime = System.currentTimeMillis() - 3000L

                try {
                    val dl = YoutubeDL.getInstance()
                    ensureEngineInitialized(dl)

                    var validVideo: File? = null
                    var lastError: Throwable? = null

                    for ((attemptIdx, fmt) in formatCandidates.withIndex()) {
                        runOnUiThread {
                            setStatus("Скачиваю видео (попытка ${attemptIdx + 1}/${formatCandidates.size})...")
                        }

                        try {
                            val outTemplate = File(workDir, "video_${attemptIdx}_%(epoch)s.mp4").absolutePath
                            val request = createDownloadRequest(url, outTemplate, fmt)
                            invokeYoutubeDownload(dl, request)

                            val found = findValidVideoFile(workDir, startTime)
                            if (found != null && isPlayableVideo(found)) {
                                validVideo = found
                                break
                            }
                        } catch (e: Throwable) {
                            lastError = unwrapThrowable(e)
                        }
                    }

                    val targetVideo = validVideo
                        ?: throw (lastError ?: IllegalStateException(
                            "Не удалось скачать воспроизводимое видео. Проверь ссылку, интернет/VPN и доступность ролика."
                        ))

                    val mp4File = ensureMp4File(targetVideo)

                    runOnUiThread {
                        setStatus("Сохраняю MP4 в Галерею...")
                    }

                    val galleryPath = saveVideoToGalleryOnly(mp4File)

                    runOnUiThread {
                        setStatus("Готово! Сохранено в Галерею:\n$galleryPath")
                    }
                } catch (e: Throwable) {
                    val cause = unwrapThrowable(e)
                    val msg = formatFriendlyError(cause)
                    runOnUiThread {
                        setStatus("Ошибка: $msg")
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

    private fun setStatus(msg: String) {
        statusText.text = msg
    }

    private fun extractUrl(raw: String): String {
        val trimmed = raw.trim()
        val match = Regex("https?://\\S+").find(trimmed)
        return match?.value?.trimEnd(',', '.', ';', ')', ']', '"', '\'') ?: ""
    }

    private fun unwrapThrowable(t: Throwable): Throwable {
        var cur: Throwable? = t
        while (cur is InvocationTargetException && cur.targetException != null) {
            cur = cur.targetException
        }
        return cur ?: t
    }

    private fun formatFriendlyError(cause: Throwable): String {
        val raw = cause.message?.takeIf { it.isNotBlank() } ?: cause::class.java.simpleName
        return if (raw.contains("Wrong number of arguments", ignoreCase = true)) {
            "Несовпадение сигнатуры вызова движка. Проверь сеть/VPN или другую ссылку."
        } else {
            raw
        }
    }

    private fun ensureEngineInitialized(dl: YoutubeDL) {
        val initMethods = dl.javaClass.methods.filter { it.name == "init" }
        for (m in initMethods) {
            try {
                when (m.parameterCount) {
                    0 -> {
                        m.invoke(dl)
                        return
                    }
                    1 -> {
                        val p0 = m.parameterTypes[0]
                        if (p0.isInstance(applicationContext)) {
                            m.invoke(dl, applicationContext)
                            return
                        }
                        if (p0.isInstance(this)) {
                            m.invoke(dl, this)
                            return
                        }
                    }
                    2 -> {
                        val p0 = m.parameterTypes[0]
                        val p1 = m.parameterTypes[1]
                        val ctx = if (p0.isInstance(applicationContext)) applicationContext else null
                        val second = when {
                            p1.isInstance(applicationContext) -> applicationContext
                            p1 == String::class.java -> filesDir.absolutePath
                            else -> null
                        }
                        if (ctx != null) {
                            m.invoke(dl, ctx, second)
                            return
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun createDownloadRequest(url: String, outputTemplate: String, formatSpec: String?): Any {
        val requestClass = Class.forName("com.farimarwat.commons.YoutubeDLRequest")
        val request = requestClass.getConstructor(String::class.java).newInstance(url)
        val addOption = requestClass.getMethod(
            "addOption",
            String::class.java,
            String::class.java
        )
        if (!formatSpec.isNullOrBlank()) {
            addOption.invoke(request, "-f", formatSpec)
        }
        addOption.invoke(request, "--merge-output-format", "mp4")
        addOption.invoke(request, "--no-playlist")
        addOption.invoke(request, "-o", outputTemplate)
        return request
    }

    private fun createKotlinFunctionProxy(className: String, expectedArity: Int): Any? {
        return try {
            val fnClass = Class.forName(className)
            Proxy.newProxyInstance(
                fnClass.classLoader,
                arrayOf(fnClass)
            ) { _, method, args ->
                val argCount = args?.size ?: 0
                if (method.name == "onProgress" && argCount > 0 && args != null) {
                    val first = args[0]
                    if (first is Number) {
                        val pct = first.toFloat().toInt().coerceIn(0, 100)
                        runOnUiThread {
                            setStatus("Скачиваю видео: $pct%")
                        }
                    }
                }
                if (method.name == "invoke" && argCount != expectedArity) {
                    defaultReturnValue(method.returnType)
                } else {
                    defaultReturnValue(method.returnType)
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun defaultReturnValue(returnType: Class<*>): Any? {
        return when (returnType) {
            Void.TYPE -> null
            Boolean::class.java, java.lang.Boolean::class.java -> false
            Byte::class.java, java.lang.Byte::class.java -> 0.toByte()
            Short::class.java, java.lang.Short::class.java -> 0.toShort()
            Int::class.java, java.lang.Integer::class.java -> 0
            Long::class.java, java.lang.Long::class.java -> 0L
            Float::class.java, java.lang.Float::class.java -> 0f
            Double::class.java, java.lang.Double::class.java -> 0.0
            Char::class.java, java.lang.Character::class.java -> '\u0000'
            else -> if (returnType.name == "kotlin.Unit") Unit else null
        }
    }

    private fun invokeYoutubeDownload(dl: YoutubeDL, request: Any) {
        val methods = dl.javaClass.methods.filter { it.name == "download" }
        if (methods.isEmpty()) {
            throw IllegalStateException("Метод download не найден в YoutubeDL")
        }

        val ordered = methods.sortedWith(
            compareBy<Method> { if (it.parameterCount == 6) 0 else 1 }
                .thenBy { it.parameterCount }
        )

        val fn3 = createKotlinFunctionProxy("kotlin.jvm.functions.Function3", 3)
        val fn2 = createKotlinFunctionProxy("kotlin.jvm.functions.Function2", 2)
        val fn1A = createKotlinFunctionProxy("kotlin.jvm.functions.Function1", 1)
        val fn1B = createKotlinFunctionProxy("kotlin.jvm.functions.Function1", 1)
        val fn1C = createKotlinFunctionProxy("kotlin.jvm.functions.Function1", 1)

        var lastError: Throwable? = null
        for (method in ordered) {
            for (useNonNullCallbacks in listOf(true, false)) {
                try {
                    val args = buildArgsForDownloadMethod(
                        method = method,
                        request = request,
                        fn3 = if (useNonNullCallbacks) fn3 else null,
                        fn2 = if (useNonNullCallbacks) fn2 else null,
                        fn1List = if (useNonNullCallbacks) listOfNotNull(fn1A, fn1B, fn1C) else emptyList()
                    )
                    method.invoke(dl, *args)
                    return
                } catch (e: Throwable) {
                    lastError = unwrapThrowable(e)
                }
            }
        }
        throw lastError ?: IllegalStateException("Не удалось вызвать YoutubeDL.download")
    }

    private fun buildArgsForDownloadMethod(
        method: Method,
        request: Any,
        fn3: Any?,
        fn2: Any?,
        fn1List: List<Any>
    ): Array<Any?> {
        var fn1Idx = 0
        return method.parameterTypes.mapIndexed { index, paramType ->
            when {
                paramType.isInstance(request) -> request
                paramType == String::class.java -> "dl_${System.currentTimeMillis()}"
                paramType.name.contains("Function3") -> fn3 ?: createInterfaceNoop(paramType)
                paramType.name.contains("Function2") -> fn2 ?: createInterfaceNoop(paramType)
                paramType.name.contains("Function1") -> {
                    val item = fn1List.getOrNull(fn1Idx)
                    fn1Idx++
                    item ?: createInterfaceNoop(paramType)
                }
                paramType.isInterface -> createInterfaceNoop(paramType)
                paramType == Int::class.java || paramType == java.lang.Integer::class.java -> 0
                paramType == Long::class.java || paramType == java.lang.Long::class.java -> 0L
                paramType == Float::class.java || paramType == java.lang.Float::class.java -> 0f
                paramType == Double::class.java || paramType == java.lang.Double::class.java -> 0.0
                paramType == Boolean::class.java || paramType == java.lang.Boolean::class.java -> false
                index == 0 -> request
                else -> null
            }
        }.toTypedArray()
    }

    private fun createInterfaceNoop(iface: Class<*>): Any? {
        return try {
            Proxy.newProxyInstance(
                iface.classLoader,
                arrayOf(iface)
            ) { _, method, _ -> defaultReturnValue(method.returnType) }
        } catch (_: Throwable) {
            null
        }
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

    private fun isPlayableVideo(file: File): Boolean {
        if (!file.exists() || file.length() <= 100_000L) return false
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val durationMs = durationStr?.toLongOrNull() ?: 0L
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

    private fun ensureMp4File(file: File): File {
        if (file.name.lowercase().endsWith(".mp4")) return file
        val target = File(file.parentFile, "${file.nameWithoutExtension}.mp4")
        return if (file.renameTo(target)) target else file
    }

    private fun saveVideoToGalleryOnly(sourceFile: File): String {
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
                ?: throw IllegalStateException("Не удалось создать запись в Галерее")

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
}
