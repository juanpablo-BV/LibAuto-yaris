package com.bv.headunit.diagnostics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class DiagnosticsBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        DiagnosticsHeartbeatReceiver.schedule(context)
        ContextCompat.startForegroundService(
            context,
            Intent(context, DiagnosticCaptureService::class.java).apply {
                action = DiagnosticCaptureService.ACTION_START
                putExtra("boot_action", intent?.action ?: "unknown")
                putExtra("start_reason", "boot")
            }
        )
    }
}
