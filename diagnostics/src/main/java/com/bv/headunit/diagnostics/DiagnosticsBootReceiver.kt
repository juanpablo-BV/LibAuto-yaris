package com.bv.headunit.diagnostics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class DiagnosticsBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        DiagnosticLog.append(
            context,
            "BOOT",
            "received action=${intent?.action ?: "unknown"}; starting diagnostics"
        )
        ContextCompat.startForegroundService(
            context,
            Intent(context, DiagnosticCaptureService::class.java).apply {
                action = DiagnosticCaptureService.ACTION_START
            }
        )
    }
}
