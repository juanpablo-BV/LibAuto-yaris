package com.bv.headunit.diagnostics

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DiagnosticLog {
    private const val SEGMENT_MS = 10L * 60L * 1000L
    private const val PUBLIC_FOLDER = "BVHeadunitDiagnostics"

    private val lock = Any()

    @Volatile
    private var activeFile: File? = null

    @Volatile
    private var activeStartedAtMs: Long = 0L

    fun recoverPendingSegments(context: Context) {
        synchronized(lock) {
            val dir = privateDir(context)
            dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".part") }
                ?.sortedBy { it.lastModified() }
                ?.forEach { pending ->
                    if (pending != activeFile) {
                        publishSegment(context, pending, recovered = true)
                    }
                }
        }
    }

    fun startSegment(context: Context, reason: String): File {
        synchronized(lock) {
            activeFile?.let { return it }

            val dir = privateDir(context)
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val output = File(dir, "bv-headunit-diagnostics-$stamp.part")
            activeFile = output
            activeStartedAtMs = System.currentTimeMillis()
            output.writeText("=== BV Headunit Diagnostics ===\n")
            appendLocked(
                output,
                "SEGMENT",
                "started reason=$reason temp=${output.absolutePath} public=Download/$PUBLIC_FOLDER"
            )
            return output
        }
    }

    fun rotateIfDue(context: Context): Boolean {
        synchronized(lock) {
            val current = activeFile ?: return false
            if (System.currentTimeMillis() - activeStartedAtMs < SEGMENT_MS) {
                return false
            }
            appendLocked(current, "SEGMENT", "rotation due after 10 minutes")
            finalizeLocked(context, current, "10-minute rotation")
            startSegment(context, "10-minute rotation")
            return true
        }
    }

    fun finalizeSegment(context: Context, reason: String): Boolean {
        synchronized(lock) {
            val current = activeFile ?: return false
            appendLocked(current, "SEGMENT", "closing reason=$reason")
            return finalizeLocked(context, current, reason)
        }
    }

    fun currentFile(context: Context): File? {
        val current = activeFile
        if (current != null && current.exists()) return current

        val dir = privateDir(context)
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".part") }
            ?.maxByOrNull { it.lastModified() }
    }

    fun append(context: Context, source: String, message: String) {
        synchronized(lock) {
            if (activeFile != null &&
                System.currentTimeMillis() - activeStartedAtMs >= SEGMENT_MS
            ) {
                val current = activeFile
                if (current != null) {
                    appendLocked(current, "SEGMENT", "rotation due from append path")
                    finalizeLocked(context, current, "append-path rotation")
                }
            }

            val output = activeFile ?: startSegment(context, "implicit")
            appendLocked(output, source, message)
        }
    }

    private fun appendLocked(output: File, source: String, message: String) {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        runCatching {
            output.appendText("$ts [$source] $message\n")
        }
    }

    private fun finalizeLocked(context: Context, current: File, reason: String): Boolean {
        val published = publishSegment(context, current, recovered = false)
        if (published) {
            if (activeFile == current) {
                activeFile = null
                activeStartedAtMs = 0L
            }
            runCatching { current.delete() }
        } else {
            appendLocked(
                current,
                "SEGMENT",
                "publish failed reason=$reason; retained temp for retry"
            )
        }
        return published
    }

    private fun publishSegment(context: Context, source: File, recovered: Boolean): Boolean {
        if (!source.exists() || source.length() == 0L) return false

        val displayName = source.name.removeSuffix(".part") + ".txt"

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/$PUBLIC_FOLDER"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val uri = resolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    values
                ) ?: return@runCatching false

                resolver.openOutputStream(uri, "w")?.use { output ->
                    source.inputStream().use { input ->
                        input.copyTo(output)
                    }
                } ?: return@runCatching false

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } else {
                val downloads = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS
                )
                val targetDir = File(downloads, PUBLIC_FOLDER)
                targetDir.mkdirs()
                source.copyTo(File(targetDir, displayName), overwrite = true)
            }

            if (recovered) {
                runCatching { source.delete() }
            }
            true
        }.getOrDefault(false)
    }

    private fun privateDir(context: Context): File {
        return File(context.getExternalFilesDir(null), "Diagnostics").apply {
            mkdirs()
        }
    }
}
