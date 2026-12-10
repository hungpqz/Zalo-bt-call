package com.fytcan.zalobt

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Nhật ký đơn giản ghi ra file trong bộ nhớ riêng của app, để chia sẻ khi cần dò lỗi. */
object EventLog {
    private const val MAX_BYTES = 300_000L
    private lateinit var file: File
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "log.txt")
    }

    @Synchronized
    fun add(msg: String) {
        Log.i("ZaloBT", msg)
        if (!::file.isInitialized) return
        try {
            if (file.length() > MAX_BYTES) {
                val keep = file.readText().takeLast((MAX_BYTES / 2).toInt())
                file.writeText(keep)
            }
            file.appendText("${fmt.format(Date())} $msg\n")
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun tail(lines: Int): String {
        if (!::file.isInitialized || !file.exists()) return ""
        return file.readLines().takeLast(lines).joinToString("\n")
    }

    @Synchronized
    fun text(maxChars: Int): String =
        if (!::file.isInitialized || !file.exists()) "" else file.readText().takeLast(maxChars)

    @Synchronized
    fun clear() {
        if (::file.isInitialized) file.delete()
    }
}
