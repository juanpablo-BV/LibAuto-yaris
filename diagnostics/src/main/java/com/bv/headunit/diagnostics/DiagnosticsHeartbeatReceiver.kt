package com.bv.headunit.diagnostics

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat

class DiagnosticsHeartbeatReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_HEARTBEAT = "com.bv.headunit.diagnostics.HEARTBEAT"
        private const val REQUEST_CODE = 4402
        private const val INTERVAL_MS = 10L * 60L * 1000L

        fun schedule(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                Intent(context, DiagnosticsHeartbeatReceiver::class.java).apply {
                    action = ACTION_HEARTBEAT
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            alarmManager.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + INTERVAL_MS,
                INTERVAL_MS,
                pendingIntent
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_HEARTBEAT) return

        ContextCompat.startForegroundService(
            context,
            Intent(context, DiagnosticCaptureService::class.java).apply {
                action = DiagnosticCaptureService.ACTION_START
                putExtra("start_reason", "heartbeat")
            }
        )
    }
}
