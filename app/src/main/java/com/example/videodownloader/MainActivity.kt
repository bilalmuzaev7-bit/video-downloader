package com.example.videodownloader

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.farimarwat.library.YoutubeDL
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.concurrent.thread
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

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
            val url = urlInput.text.toString().trim()
            if (url.isEmpty()) {
                statusText.text = "Сначала вставь ссылку на видео"
                return@setOnClickListener
            }

            downloadBtn.isEnabled = false
            statusText.text = "Запускаю загрузку..."

            thread {
                try {
                    val outDir = getExternalFilesDir(null) ?: filesDir
                    val outputTemplate = File(outDir, "%(title)s.%(ext)s").absolutePath

                    val requestClass = Class.forName("com.farimarwat.commons.YoutubeDLRequest")
                    val request = requestClass.getConstructor(String::class.java).newInstance(url)
                    requestClass.getMethod("addOption", String::class.java, String::class.java)
                        .invoke(request, "-o", outputTemplate)

                    val dl = YoutubeDL.getInstance()
                    invokeDownload(dl, request)

                    runOnUiThread {
                        statusText.text = "Готово! Файл сохранён в:\n${outDir.absolutePath}"
                        downloadBtn.isEnabled = true
                    }
                } catch (e: Throwable) {
                    val cause = e.cause ?: e
                    runOnUiThread {
                        statusText.text = "Ошибка: ${cause.message ?: cause::class.java.simpleName}"
                        downloadBtn.isEnabled = true
                    }
                }
            }
        }
    }

    private fun invokeDownload(dl: YoutubeDL, request: Any) {
        val methods = dl.javaClass.methods.filter { it.name == "download" }
        val sixParamMethod = methods.firstOrNull { it.parameterCount == 6 }

        if (sixParamMethod != null) {
            val args = buildArgsForMethod(sixParamMethod, request)
            sixParamMethod.invoke(dl, *args)
            return
        }

        val fallbackMethod = methods.minByOrNull { it.parameterCount }
            ?: throw IllegalStateException("Метод download не найден в YoutubeDL")
        val args = buildArgsForMethod(fallbackMethod, request)
        fallbackMethod.invoke(dl, *args)
    }

    private fun buildArgsForMethod(method: Method, request: Any): Array<Any?> {
        return method.parameterTypes.mapIndexed { index, paramType ->
            when {
                paramType.isInstance(request) -> request
                paramType == String::class.java -> "download_task"
                paramType == Float::class.java || paramType == java.lang.Float::class.java -> 0f
                paramType == Double::class.java || paramType == java.lang.Double::class.java -> 0.0
                paramType == Int::class.java || paramType == java.lang.Integer::class.java -> 0
                paramType == Long::class.java || paramType == java.lang.Long::class.java -> 0L
                paramType == Boolean::class.java || paramType == java.lang.Boolean::class.java -> false
                paramType == Continuation::class.java -> object : Continuation<Any?> {
                    override val context: CoroutineContext = EmptyCoroutineContext
                    override fun resumeWith(result: Result<Any?>) {
                        result.exceptionOrNull()?.let { throw it }
                    }
                }
                paramType.isInterface -> Proxy.newProxyInstance(
                    paramType.classLoader,
                    arrayOf(paramType)
                ) { _, m, mArgs ->
                    if (m.name == "onProgress" && mArgs != null && mArgs.isNotEmpty()) {
                        val p = mArgs[0]
                        if (p is Number) {
                            runOnUiThread {
                                findViewById<TextView>(android.R.id.text1)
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
