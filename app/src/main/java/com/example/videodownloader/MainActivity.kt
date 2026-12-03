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
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 64)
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
                    val downloadMethod = dl.javaClass.methods.firstOrNull { it.name == "download" }
                        ?: throw IllegalStateException("Метод download не найден в YoutubeDL")

                    when (downloadMethod.parameterCount) {
                        1 -> downloadMethod.invoke(dl, request)
                        2 -> downloadMethod.invoke(dl, request, null)
                        3 -> downloadMethod.invoke(dl, request, "download_task", null)
                        4 -> downloadMethod.invoke(dl, request, "download_task", 0f, null)
                        else -> throw IllegalStateException("Неожиданная сигнатура download: ${downloadMethod.parameterCount} параметров")
                    }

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
}
