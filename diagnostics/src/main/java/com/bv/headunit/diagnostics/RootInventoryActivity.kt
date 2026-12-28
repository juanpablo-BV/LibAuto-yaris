package com.bv.headunit.diagnostics

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.concurrent.TimeUnit

/** No su, adb root, bootloader changes, writes or reboot. Only a whitelisted property report. */
class RootInventoryActivity : AppCompatActivity() {
    private lateinit var report: TextView
    private lateinit var collect: Button
    private lateinit var share: Button
    private var result = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
            setBackgroundColor(Color.rgb(18, 20, 24))
        }
        content.addView(TextView(this).apply {
            text = "Inventario de firmware · sólo lectura"
            textSize = 23f
            setTextColor(Color.WHITE)
        })
        content.addView(TextView(this).apply {
            text = "Identifica la variante del equipo antes de evaluar root. No instala Magisk ni solicita privilegios."
            setTextColor(Color.LTGRAY)
        })
        collect = Button(this).apply {
            text = "Recopilar datos del sistema"
            isAllCaps = false
            setOnClickListener { collectInventory() }
        }
        share = Button(this).apply {
            text = "Compartir inventario de firmware"
            isAllCaps = false
            isEnabled = false
            setOnClickListener {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, result)
                }, "Inventario de firmware"))
            }
        }
        report = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setTextIsSelectable(true)
        }
        content.addView(collect)
        content.addView(share)
        content.addView(report)
        setContentView(ScrollView(this).apply { addView(content) })
    }

    private fun getProp(key: String): String {
        return try {
            val process = ProcessBuilder("/system/bin/getprop", key).redirectErrorStream(true).start()
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                "(tiempo agotado)"
            } else {
                process.inputStream.bufferedReader().use { it.readText().trim().take(500).ifBlank { "(sin valor)" } }
            }
        } catch (error: Exception) {
            "(no accesible: ${error.javaClass.simpleName})"
        }
    }

    private fun collectInventory() {
        collect.isEnabled = false
        share.isEnabled = false
        report.text = "Recopilando…"
        Thread({
            val props = listOf(
                "ro.build.fingerprint", "ro.build.display.id", "ro.build.version.release",
                "ro.build.version.sdk", "ro.build.version.security_patch", "ro.build.type",
                "ro.build.tags", "ro.debuggable", "ro.secure", "ro.product.board",
                "ro.product.device", "ro.product.model", "ro.product.manufacturer", "ro.hardware",
                "ro.board.platform", "ro.product.cpu.abilist", "ro.boot.hardware",
                "ro.boot.bootloader", "ro.boot.slot_suffix", "ro.boot.dynamic_partitions",
                "ro.boot.verifiedbootstate", "ro.boot.vbmeta.device_state", "ro.boot.flash.locked",
                "ro.boot.veritymode", "ro.boot.avb_version",
                "service.adb.tcp.port", "persist.adb.tcp.port"
            )
            val output = buildString {
                appendLine("=== BV firmware inventory (no privileged operations) ===")
                props.forEach { appendLine("$it=${getProp(it)}") }
                val adb = runCatching { Settings.Global.getInt(contentResolver, Settings.Global.ADB_ENABLED, -1) }.getOrDefault(-1)
                appendLine("adb_enabled=$adb")
                // Listing only; Android's app sandbox may prohibit access.
                for (path in listOf("/dev/block/by-name", "/dev/block/bootdevice/by-name")) {
                    val entries = runCatching { File(path).list()?.sorted()?.joinToString(" ") }.getOrNull()
                    appendLine("$path=${entries ?: "(no visible desde app)"}")
                }
                appendLine("su_path_visible=" + listOf("/system/bin/su", "/system/xbin/su", "/sbin/su").filter {
                    runCatching { File(it).exists() }.getOrDefault(false)
                }.joinToString(" ").ifBlank { "(no visible; no demuestra ausencia de root)" })
                appendLine("Sin cambios al sistema. Requiere corroboración por ADB y firmware original.")
            }
            runCatching { DiagnosticLog.append(applicationContext, "ROOT_INVENTORY", output) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result = output
                report.text = result
                collect.isEnabled = true
                share.isEnabled = true
            }
        }, "bv-root-inventory").start()
    }
}
