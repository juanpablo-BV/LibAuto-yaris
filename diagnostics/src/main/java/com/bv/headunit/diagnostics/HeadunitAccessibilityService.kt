package com.bv.headunit.diagnostics

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import androidx.core.content.ContextCompat
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

class HeadunitAccessibilityService : AccessibilityService() {

    private var lastServiceKickMs = 0L

    override fun onServiceConnected() {
        DiagnosticsHeartbeatReceiver.schedule(this)
        kickCaptureService("accessibility-connected")
        DiagnosticLog.append(this, "ACCESSIBILITY", "service connected; diagnostics capture requested")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString().orEmpty()
        val cls = event.className?.toString().orEmpty()

        kickCaptureService("accessibility-event")

        DiagnosticLog.append(
            this,
            "WINDOW",
            "event=${eventName(event.eventType)} package=$pkg class=$cls windowId=${event.windowId}"
        )

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            (pkg == "com.nwd.android.phone" || pkg == "com.bt.bc03" || pkg.contains("phone", ignoreCase = true))
        ) {
            DiagnosticLog.append(
                this,
                "PHONE_OVERLAY",
                "package=$pkg class=$cls windowId=${event.windowId}"
            )
            ContextCompat.startForegroundService(
                this,
                Intent(this, DiagnosticCaptureService::class.java).apply {
                    action = DiagnosticCaptureService.ACTION_SNAPSHOT
                    putExtra("snapshot_reason", "phone-overlay:$pkg/$cls")
                }
            )
        }

        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            dumpWindows()
        }
    }

    private fun kickCaptureService(reason: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastServiceKickMs < 30_000L) return
        lastServiceKickMs = now

        ContextCompat.startForegroundService(
            this,
            Intent(this, DiagnosticCaptureService::class.java).apply {
                action = DiagnosticCaptureService.ACTION_START
                putExtra("start_reason", reason)
            }
        )
    }

    override fun onInterrupt() {
        DiagnosticLog.append(this, "ACCESSIBILITY", "service interrupted")
    }

    private fun dumpWindows() {
        runCatching {
            windows.forEachIndexed { index, window ->
                val root = window.root
                DiagnosticLog.append(
                    this,
                    "WINDOW",
                    "index=$index type=${windowType(window.type)} layer=${window.layer} " +
                        "active=${window.isActive} focused=${window.isFocused} " +
                        "title=${window.title ?: ""} rootPackage=${root?.packageName ?: ""} " +
                        "rootClass=${root?.className ?: ""}"
                )
            }
        }.onFailure {
            DiagnosticLog.append(this, "WINDOW", "window enumeration failed: ${it.javaClass.simpleName}: ${it.message}")
        }
    }

    private fun eventName(type: Int): String = when (type) {
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "WINDOW_STATE_CHANGED"
        AccessibilityEvent.TYPE_WINDOWS_CHANGED -> "WINDOWS_CHANGED"
        AccessibilityEvent.TYPE_VIEW_FOCUSED -> "VIEW_FOCUSED"
        else -> type.toString()
    }

    private fun windowType(type: Int): String = when (type) {
        AccessibilityWindowInfo.TYPE_APPLICATION -> "APPLICATION"
        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "INPUT_METHOD"
        AccessibilityWindowInfo.TYPE_SYSTEM -> "SYSTEM"
        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "ACCESSIBILITY_OVERLAY"
        else -> type.toString()
    }
}
