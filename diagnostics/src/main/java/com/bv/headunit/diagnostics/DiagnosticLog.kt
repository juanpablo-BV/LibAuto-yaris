package com.bv.headunit.diagnostics

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DiagnosticLog {
    private val lock = Any()
    @Volatile private var activeFile: File? = null

    fun startSession(context: Context): File {
        synchronized(lock) {
            val dir = File(context.getExternalFilesDir(null), "Diagnostics")
            dir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val output = File(dir, "bv-headunit-diagnostics-$stamp.txt")
            activeFile = output
            output.writeText("=== BV Headunit Diagnostics ===\n")
            append(context, "SESSION", "started file=${output.absolutePath}")
            return output
        }
    }

    fun currentFile(context: Context): File? {
        val current = activeFile
        if (current != null && current.exists()) return current
        val dir = File(context.getExternalFilesDir(null), "Diagnostics")
        return dir.listFiles()?.filter { it.isFile }?.maxByOrNull { it.lastModified() }
    }

    fun append(context: Context, source: String, message: String) {
        synchronized(lock) {
            val output = activeFile ?: currentFile(context) ?: startSession(context)
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            runCatching {
                output.appendText("$ts [$source] $message\n")
            }
        }
    }
}
