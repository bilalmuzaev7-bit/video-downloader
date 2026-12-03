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
            setPadding(40, 80, 40, 40)
        }

        val urlInput = EditText(this).apply {
            hint = "Вставь ссылку на видео"
        }

        val downloadBtn = Button(this).apply {
            text = "Скачать"
        }

        val statusText = TextView(this).apply {
            setPadding(0, 32, 0, 0)
            text = "Готово к работе"
        }

        layout.addView(urlInput)
        layout.addView(downloadBtn)
        layout.addView(statusText)
        setContentView(layout)

        downloadBtn.setOnClickListener {
            val url = urlInput.text.toString().trim()
            if (url.isEmpty()) {
                statusText.text = "Сначала вставь ссылку"
                return@setOnClickListener
            }

            downloadBtn.isEnabled = false
            statusText.text = "Скачиваю..."

            thread {
                try {
                    val outDir = getExternalFilesDir(null) ?: filesDir
                    val request = YoutubeDLRequest(url).apply {
                        addOption("-o", File(outDir, "%(title)s.%(ext)s").absolutePath)
                    }
                    YoutubeDL.getInstance().download(
                        request = request,
                        processId = "download_task",
                        callback = { progress: Float, _: Long, _: String ->
                            runOnUiThread {
                                statusText.text = "Прогресс: ${progress.toInt()}%"
                            }
                        }
                    )
                    runOnUiThread {
                        statusText.text = "Готово! Сохранено в:\n${outDir.absolutePath}"
                        downloadBtn.isEnabled = true
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        statusText.text = "Ошибка: ${e.message}"
                        downloadBtn.isEnabled = true
                    }
                }
            }
        }
    }
}
