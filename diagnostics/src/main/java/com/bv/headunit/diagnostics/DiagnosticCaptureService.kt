package com.bv.headunit.diagnostics

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class DiagnosticCaptureService : Service() {

    companion object {
        const val ACTION_START = "com.bv.headunit.diagnostics.START"
        const val ACTION_STOP = "com.bv.headunit.diagnostics.STOP"
        const val ACTION_SNAPSHOT = "com.bv.headunit.diagnostics.SNAPSHOT"
        const val ACTION_ILLUMINATION_MARKER = "com.bv.headunit.diagnostics.ILLUMINATION_MARKER"
        const val EXTRA_ILLUMINATION_MARKER = "illumination_marker"
        private const val CHANNEL_ID = "bv_diagnostics"
        private const val NOTIFICATION_ID = 4401
    }

    private lateinit var audioManager: AudioManager
    private lateinit var powerManager: PowerManager
    private lateinit var illumination: IlluminationDiagnostics

    private val handler = Handler(Looper.getMainLooper())

    private var lastAudioState = ""
    private var lastLibAutoState = ""
    private var lastSystemState = ""
    private var running = false
    private var screenActive = false
    private var pollCounter = 0L

    private val diagnosticPoll = object : Runnable {
        override fun run() {
            if (!running || !screenActive) return

            logAudioState()
            illumination.sample("poll")
            pollCounter += 1L

            if (pollCounter % 2L == 0L) {
                logLibAutoState()
            }
            if (pollCounter % 5L == 0L) {
                logSystemState()
            }

            if (DiagnosticLog.rotateIfDue(this@DiagnosticCaptureService)) {
                resetStateCache()
                DiagnosticLog.append(
                    this@DiagnosticCaptureService,
                    "SEGMENT",
                    "new 10-minute segment active"
                )
                logBluetoothState()
                logAudioState(force = true)
                logLibAutoState(force = true)
                logSystemState(force = true)
                illumination.sample("segment-rotation", force = true)
            }

            handler.postDelayed(this, 1000L)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent ?: return

            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    beginScreenSession("screen-on")
                }

                Intent.ACTION_SCREEN_OFF -> {
                    endScreenSession("screen-off")
                }

                Intent.ACTION_SHUTDOWN -> {
                    endScreenSession("shutdown")
                }

                AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED -> {
                    if (!screenActive) return
                    val state = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1)
                    val previous = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_PREVIOUS_STATE, -1)
                    DiagnosticLog.append(
                        this@DiagnosticCaptureService,
                        "SCO",
                        "state=${scoState(state)} previous=${scoState(previous)}"
                    )
                }

                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    if (!screenActive) return
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    val previous = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1)
                    DiagnosticLog.append(
                        this@DiagnosticCaptureService,
                        "HFP",
                        "connection=${profileState(state)} previous=${profileState(previous)}"
                    )
                }

                BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED -> {
                    if (!screenActive) return
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    val previous = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1)
                    DiagnosticLog.append(
                        this@DiagnosticCaptureService,
                        "HFP",
                        "audio=${headsetAudioState(state)} previous=${headsetAudioState(previous)}"
                    )

                    if (state == BluetoothHeadset.STATE_AUDIO_CONNECTED) {
                        captureSystemSnapshot("hfp-audio-connected")
                    }
                }

                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    if (!screenActive) return
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
                    DiagnosticLog.append(
                        this@DiagnosticCaptureService,
                        "BT",
                        "adapterState=$state"
                    )
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        illumination = IlluminationDiagnostics(this, handler)
        createNotificationChannel()
        registerDiagnosticReceiver()
        DiagnosticsHeartbeatReceiver.schedule(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: ACTION_START) {
            ACTION_STOP -> {
                stopCapture()
                stopSelf()
            }

            ACTION_ILLUMINATION_MARKER -> {
                ensureForeground()
                if (!running) startCapture()
                if (!screenActive && powerManager.isInteractive) {
                    beginScreenSession("manual-illumination-marker")
                }
                if (screenActive) {
                    intent?.getStringExtra(EXTRA_ILLUMINATION_MARKER)?.let { illumination.mark(it) }
                }
            }

            ACTION_SNAPSHOT -> {
                ensureForeground()
                if (!running) {
                    startCapture(intent?.getStringExtra("boot_action"))
                }
                if (!screenActive) {
                    beginScreenSession("manual-snapshot")
                }
                captureSystemSnapshot(intent?.getStringExtra("snapshot_reason") ?: "manual")
            }

            else -> {
                ensureForeground()
                startCapture(intent?.getStringExtra("boot_action"))
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        stopCapture()
        illumination.close()
        runCatching { unregisterReceiver(receiver) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startCapture(bootAction: String? = null) {
        if (running) {
            if (powerManager.isInteractive && !screenActive) {
                beginScreenSession("service-restart")
            }
            return
        }

        DiagnosticLog.recoverPendingSegments(this)
        running = true

        if (powerManager.isInteractive) {
            beginScreenSession(
                if (bootAction.isNullOrBlank()) "service-start" else "boot:$bootAction"
            )
        }
    }

    private fun stopCapture() {
        if (!running) return

        if (screenActive) {
            endScreenSession("service-stop")
        }

        running = false
        handler.removeCallbacks(diagnosticPoll)
    }

    private fun beginScreenSession(reason: String) {
        if (!running || screenActive) return

        screenActive = true
        pollCounter = 0L
        resetStateCache()

        DiagnosticLog.startSegment(this, reason)
        illumination.start()
        DiagnosticLog.append(
            this,
            "SYSTEM",
            "screen active reason=$reason manufacturer=${Build.MANUFACTURER} " +
                "model=${Build.MODEL} display=${Build.DISPLAY} " +
                "sdk=${Build.VERSION.SDK_INT} release=${Build.VERSION.RELEASE}"
        )

        logBluetoothState()
        logAudioState(force = true)
        logLibAutoState(force = true)
        logSystemState(force = true)

        handler.removeCallbacks(diagnosticPoll)
        handler.post(diagnosticPoll)

        captureSystemSnapshot("screen-session-start")
    }

    private fun endScreenSession(reason: String) {
        if (!screenActive) return

        logAudioState(force = true)
        logLibAutoState(force = true)
        logSystemState(force = true)

        handler.removeCallbacks(diagnosticPoll)
        illumination.stop()

        DiagnosticLog.append(
            this,
            "SYSTEM",
            "screen inactive reason=$reason"
        )
        DiagnosticLog.finalizeSegment(this, reason)

        screenActive = false
        resetStateCache()
    }

    private fun resetStateCache() {
        lastAudioState = ""
        lastLibAutoState = ""
        lastSystemState = ""
    }

    private fun ensureForeground() {
        val openIntent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("BV Headunit Diagnostics")
            .setContentText("Diagnóstico automático activo")
            .setContentIntent(pending)
            .setOngoing(true)
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    private fun registerDiagnosticReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SHUTDOWN)
            addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }

        registerReceiver(receiver, filter)
    }

    private fun logAudioState(force: Boolean = false) {
        val outputs = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .joinToString(";") { describeDevice(it) }
        }.getOrElse { "ERROR:${it.javaClass.simpleName}" }

        val inputs = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                .joinToString(";") { describeDevice(it) }
        }.getOrElse { "ERROR:${it.javaClass.simpleName}" }

        val state = buildString {
            append("mode=${audioMode(audioManager.mode)}")
            append(" scoOn=${audioManager.isBluetoothScoOn}")
            append(" speakerOn=${audioManager.isSpeakerphoneOn}")
            append(" micMute=${audioManager.isMicrophoneMute}")
            append(" voiceVol=${audioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL)}")
            append("/${audioManager.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)}")
            append(" musicVol=${audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)}")
            append("/${audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}")
            append(" outputs=[$outputs] inputs=[$inputs]")
        }

        if (force || state != lastAudioState) {
            lastAudioState = state
            DiagnosticLog.append(this, "AUDIO", state)
        }
    }

    private fun logLibAutoState(force: Boolean = false) {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

        val processInfo = runCatching {
            activityManager.runningAppProcesses
                ?.firstOrNull { it.processName == "com.bv.libauto.yaris" }
        }.getOrNull()

        val shellProbe = runCatching {
            val process = ProcessBuilder(
                "sh",
                "-c",
                "pidof com.bv.libauto.yaris; ps -A 2>/dev/null | grep com.bv.libauto.yaris"
            )
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText().trim() }
            process.waitFor(1, TimeUnit.SECONDS)
            output
        }.getOrDefault("")

        val state = if (processInfo != null) {
            "present=true pid=${processInfo.pid} importance=${processInfo.importance} lru=${processInfo.lru}"
        } else if (shellProbe.isNotBlank()) {
            "present=true source=shell probe=${shellProbe.replace("\n", " | ")}"
        } else {
            "present=false"
        }

        if (force || state != lastLibAutoState) {
            lastLibAutoState = state
            DiagnosticLog.append(this, "LIBAUTO", state)
        }
    }

    private fun logSystemState(force: Boolean = false) {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)

        val state = "interactive=${powerManager.isInteractive} " +
            "lowMemory=${memoryInfo.lowMemory} " +
            "availMemMB=${memoryInfo.availMem / (1024L * 1024L)} " +
            "thresholdMB=${memoryInfo.threshold / (1024L * 1024L)}"

        if (force || state != lastSystemState) {
            lastSystemState = state
            DiagnosticLog.append(this, "SYSTEM_STATE", state)
        }
    }

    private fun logBluetoothState() {
        val adapter = BluetoothAdapter.getDefaultAdapter()

        if (adapter == null) {
            DiagnosticLog.append(this, "BT", "adapter unavailable")
            return
        }

        val state = runCatching {
            val headset = adapter.getProfileConnectionState(BluetoothProfile.HEADSET)
            val a2dp = adapter.getProfileConnectionState(BluetoothProfile.A2DP)
            val bonded = adapter.bondedDevices.joinToString(";") {
                "${it.name ?: "?"}(${it.address},bond=${it.bondState})"
            }

            "enabled=${adapter.isEnabled} " +
                "headset=${profileState(headset)} " +
                "a2dp=${profileState(a2dp)} bonded=[$bonded]"
        }.getOrElse {
            "state read failed: ${it.javaClass.simpleName}: ${it.message}"
        }

        DiagnosticLog.append(this, "BT", state)
    }

    private fun captureSystemSnapshot(reason: String) {
        if (!screenActive) return
        illumination.sample("snapshot:" + reason, force = true)

        thread(name = "bv-diagnostics-snapshot") {
            DiagnosticLog.append(this, "SNAPSHOT", "begin reason=$reason")

            val commands = listOf(
                "dumpsys window windows",
                "dumpsys activity activities",
                "dumpsys audio",
                "dumpsys bluetooth_manager",
                "dumpsys media.audio_flinger",
                "getprop",
                "pm list packages -f"
            )

            commands.forEach { command ->
                val output = runShell(command)
                DiagnosticLog.append(
                    this,
                    "SHELL",
                    "command=$command\n$output"
                )
            }

            DiagnosticLog.append(this, "SNAPSHOT", "end reason=$reason")
        }
    }

    private fun runShell(command: String): String {
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()

            val output = process.inputStream.bufferedReader().use { reader ->
                val sb = StringBuilder()
                val buffer = CharArray(4096)

                while (true) {
                    val read = reader.read(buffer)
                    if (read <= 0) break

                    if (sb.length < 200_000) {
                        sb.append(
                            buffer,
                            0,
                            minOf(read, 200_000 - sb.length)
                        )
                    }
                }

                sb.toString()
            }

            process.waitFor(4, TimeUnit.SECONDS)

            "exit=${runCatching { process.exitValue() }.getOrDefault(-1)}\n$output"
        } catch (t: Throwable) {
            "ERROR ${t.javaClass.simpleName}: ${t.message}"
        }
    }

    private fun describeDevice(device: AudioDeviceInfo): String {
        return "id=${device.id},type=${audioDeviceType(device.type)},name=${device.productName}"
    }

    private fun audioDeviceType(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "BUILTIN_EARPIECE"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "BUILTIN_SPEAKER"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "WIRED_HEADSET"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "WIRED_HEADPHONES"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "BLUETOOTH_SCO"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "BLUETOOTH_A2DP"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB_DEVICE"
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB_ACCESSORY"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "BUILTIN_MIC"
        AudioDeviceInfo.TYPE_AUX_LINE -> "AUX_LINE"
        else -> type.toString()
    }

    private fun audioMode(mode: Int): String = when (mode) {
        AudioManager.MODE_NORMAL -> "NORMAL"
        AudioManager.MODE_RINGTONE -> "RINGTONE"
        AudioManager.MODE_IN_CALL -> "IN_CALL"
        AudioManager.MODE_IN_COMMUNICATION -> "IN_COMMUNICATION"
        else -> mode.toString()
    }

    private fun scoState(state: Int): String = when (state) {
        AudioManager.SCO_AUDIO_STATE_DISCONNECTED -> "DISCONNECTED"
        AudioManager.SCO_AUDIO_STATE_CONNECTING -> "CONNECTING"
        AudioManager.SCO_AUDIO_STATE_CONNECTED -> "CONNECTED"
        AudioManager.SCO_AUDIO_STATE_ERROR -> "ERROR"
        else -> state.toString()
    }

    private fun profileState(state: Int): String = when (state) {
        BluetoothProfile.STATE_DISCONNECTED -> "DISCONNECTED"
        BluetoothProfile.STATE_CONNECTING -> "CONNECTING"
        BluetoothProfile.STATE_CONNECTED -> "CONNECTED"
        BluetoothProfile.STATE_DISCONNECTING -> "DISCONNECTING"
        else -> state.toString()
    }

    private fun headsetAudioState(state: Int): String = when (state) {
        BluetoothHeadset.STATE_AUDIO_DISCONNECTED -> "DISCONNECTED"
        BluetoothHeadset.STATE_AUDIO_CONNECTING -> "CONNECTING"
        BluetoothHeadset.STATE_AUDIO_CONNECTED -> "CONNECTED"
        else -> state.toString()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Headunit diagnostics",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }
}
