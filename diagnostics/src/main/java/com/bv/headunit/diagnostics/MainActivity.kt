package com.bv.headunit.diagnostics

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider

class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        ContextCompat.startForegroundService(
            this,
            Intent(this, DiagnosticCaptureService::class.java).apply {
                action = DiagnosticCaptureService.ACTION_START
            }
        )
        updateStatus(
            "Captura automática iniciada. Sólo falta habilitar Accesibilidad una vez. " +
                "Los bloques cerrados se guardan en Download/BVHeadunitDiagnostics."
        )
    }

    override fun onResume() {
        super.onResume()
        val latest = DiagnosticLog.currentFile(this)
        if (latest != null) {
            updateStatus("Último log: ${latest.name}")
        }
    }

    private fun buildUi(): ScrollView {
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(36, 28, 36, 28)
        }

        val title = TextView(this).apply {
            text = "BV Headunit Diagnostics v0.4"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 18)
        }
        root.addView(title, matchWrap())

        val subtitle = TextView(this).apply {
            text = "Automático • bloques de 10 min • audio • iluminación • OBD-II"
            textSize = 16f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 22)
        }
        root.addView(subtitle, matchWrap())

        status = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(16, 16, 16, 16)
        }
        root.addView(status, matchWrap())

        root.addView(makeButton("1. Activar servicio de Accesibilidad") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, matchWrap())

        root.addView(makeButton("Iniciar captura manualmente (respaldo)") {
            ContextCompat.startForegroundService(
                this,
                Intent(this, DiagnosticCaptureService::class.java).apply {
                    action = DiagnosticCaptureService.ACTION_START
                }
            )
            updateStatus("Captura iniciada. Haz la llamada/reversa normalmente.")
        }, matchWrap())

        root.addView(makeButton("Snapshot ahora") {
            ContextCompat.startForegroundService(
                this,
                Intent(this, DiagnosticCaptureService::class.java).apply {
                    action = DiagnosticCaptureService.ACTION_SNAPSHOT
                }
            )
            updateStatus("Snapshot solicitado.")
        }, matchWrap())

        root.addView(TextView(this).apply {
            text = "Prueba de luces (estacionado): cambia el interruptor físico, espera 2 segundos y pulsa la opción correspondiente. Espera al menos 5 segundos entre marcas. Secuencia: apagadas → posición → bajas → apagadas."
            textSize = 16f
            setTextColor(Color.LTGRAY)
            setPadding(0, 20, 0, 6)
        }, matchWrap())

        root.addView(makeButton("Marcar luces APAGADAS") {
            markIllumination("LIGHTS_OFF", "Luces apagadas")
        }, matchWrap())
        root.addView(makeButton("Marcar luces de POSICIÓN") {
            markIllumination("POSITION_LIGHTS", "Luces de posición")
        }, matchWrap())
        root.addView(makeButton("Marcar luces BAJAS") {
            markIllumination("LOW_BEAM", "Luces bajas")
        }, matchWrap())

        root.addView(makeButton("Diagnóstico OBD-II / Bluetooth") {
            startActivity(Intent(this, ObdProbeActivity::class.java))
        }, matchWrap())

        root.addView(makeButton("Inventario de firmware (evaluar root)") {
            startActivity(Intent(this, RootInventoryActivity::class.java))
        }, matchWrap())

        root.addView(makeButton("Detener captura") {
            startService(
                Intent(this, DiagnosticCaptureService::class.java).apply {
                    action = DiagnosticCaptureService.ACTION_STOP
                }
            )
            updateStatus("Captura detenida.")
        }, matchWrap())

        root.addView(makeButton("Compartir bloque temporal actual") {
            shareLatestLog()
        }, matchWrap())

        scroll.addView(root)
        scroll.setBackgroundColor(Color.rgb(18, 20, 24))
        return scroll
    }

    private fun markIllumination(marker: String, label: String) {
        ContextCompat.startForegroundService(
            this,
            Intent(this, DiagnosticCaptureService::class.java).apply {
                action = DiagnosticCaptureService.ACTION_ILLUMINATION_MARKER
                putExtra(DiagnosticCaptureService.EXTRA_ILLUMINATION_MARKER, marker)
            }
        )
        updateStatus("Marca solicitada: " + label + ". Espera al menos 5 segundos.")
    }

    private fun makeButton(label: String, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 16f
            setOnClickListener { action() }
        }
    }

    private fun shareLatestLog() {
        val file = DiagnosticLog.currentFile(this)
        if (file == null || !file.exists()) {
            updateStatus("Todavía no existe un log para exportar.")
            return
        }
        val uri = FileProvider.getUriForFile(
            this,
            "${packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Compartir diagnóstico"))
    }

    private fun updateStatus(message: String) {
        status.text = message
    }

    private fun matchWrap(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(0, 6, 0, 6)
        }
    }
}
