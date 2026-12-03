package com.example.videodownloader

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.farimarwat.commons.YoutubeDLRequest
import com.farimarwat.library.YoutubeDL
import java.io.File
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }

        val urlInput = EditText(this).apply {
            hint = "Вставь ссылку на видео"
            setSingleLine(true)
        }

        val downloadBtn = Button(this).apply {
            text = "Скачать"
        }

        val statusText = TextView(this).apply {
            setPadding(0, 36, 0, 0)
            textSize = 15f
            text = "Готово к работе"
        }

        layout.addView(urlInput)
        layout.addView(downloadBtn)
        layout.addView(statusText)
        setContentView(layout)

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
                    val request = YoutubeDLRequest(url)
                    request.addOption("-o", File(outDir, "%(title)s.%(ext)s").absolutePath)

                    YoutubeDL.getInstance().download(request)

                    runOnUiThread {
                        statusText.text = "Готово! Файл сохранён в:\n${outDir.absolutePath}"
                        downloadBtn.isEnabled = true
                    }
                } catch (e: Throwable) {
                    runOnUiThread {
                        statusText.text = "Ошибка: ${e.message ?: e::class.java.simpleName}"
                        downloadBtn.isEnabled = true
                    }
                }
            }
        }
    }
}
