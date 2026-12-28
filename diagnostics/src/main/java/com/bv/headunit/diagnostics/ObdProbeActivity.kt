package com.bv.headunit.diagnostics

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.usb.UsbManager
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale

/**
 * Foreground-only ELM survey. Explicitly selected adapter, read-only mode 01,
 * no ECU writes, USB permission requests, or automatic pairing.
 */
class ObdProbeActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter?
        get() = getSystemService(BluetoothManager::class.java)?.adapter
    private lateinit var report: TextView
    private lateinit var devices: LinearLayout
    private lateinit var bonded: LinearLayout
    private var elmTransport: ElmTransport? = null
    private var elmThread: Thread? = null
    private var elmTimeout: Runnable? = null
    private val lines = mutableListOf<String>()
    private val discovered = linkedMapOf<String, BluetoothDevice>()
    private var scan: ScanCallback? = null
    private var gatt: BluetoothGatt? = null
    private var scanTimeout: Runnable? = null
    private var gattTimeout: Runnable? = null
    private var active = false
    private var generation = 0
    private var permissionPending = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
            setBackgroundColor(Color.rgb(18, 20, 24))
        }
        layout.addView(TextView(this).apply {
            text = "OBD-II · diagnóstico de conexión"
            textSize = 24f
            setTextColor(Color.WHITE)
        })
        layout.addView(TextView(this).apply {
            text = "Prueba estacionado. Conecta el adaptador y pon el contacto. " +
                "Para evitar interferencias, prueba primero sin Android Auto inalámbrico. " +
                "Sólo consultas OBD-II de lectura; no se borrarán códigos ni cambiará la ECU."
            textSize = 16f
            setTextColor(Color.LTGRAY)
        })
        layout.addView(button("Vincular adaptador en ajustes Bluetooth") {
            runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                .onFailure { log("No se pudieron abrir los ajustes Bluetooth de Android.") }
        })
        layout.addView(button("Inventario Bluetooth clásico / USB") { inventory() })
        layout.addView(button("Buscar dispositivos BLE (10 segundos)") { requestScan() })
        layout.addView(button("Detener prueba") { stopAll("Detenido por el usuario") })
        layout.addView(button("Compartir resultado OBD-II") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n"))
            }, "Compartir diagnóstico OBD-II"))
        })
        layout.addView(TextView(this).apply {
            text = "Vinculados: selecciona únicamente tu adaptador OBD-II."
            setTextColor(Color.LTGRAY)
        })
        bonded = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(bonded)
        layout.addView(TextView(this).apply {
            text = "Dispositivos BLE encontrados:"
            setTextColor(Color.LTGRAY)
        })
        devices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(devices)
        report = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setTextIsSelectable(true)
        }
        layout.addView(report)
        setContentView(ScrollView(this).apply { addView(layout) })
        inventory()
    }

    override fun onResume() {
        super.onResume()
        active = true
    }

    override fun onPause() {
        active = false
        stopAll("Prueba detenida al salir")
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun log(message: String) {
        lines.add(message)
        if (lines.size > 850) lines.removeAt(0)
        report.text = lines.joinToString("\n")
        // Keep the existing export path as well as the separate text share.
        runCatching { DiagnosticLog.append(this, "OBD_PROBE", message) }
    }

    private fun inventory() {
        bonded.removeAllViews()
        val pm = packageManager
        log("Android API ${android.os.Build.VERSION.SDK_INT}; BLE feature=${pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)}")
        try {
            val bt = adapter
            if (bt == null) {
                log("Android no expone un adaptador Bluetooth.")
            } else {
                log("Bluetooth Android habilitado=${bt.isEnabled}; vinculados=${bt.bondedDevices.size}")
                bt.bondedDevices.forEach { device ->
                    val name = device.name ?: "(sin nombre)"
                    log("Vinculado: $name; tipo=${device.type}; posible OBD=${candidate(name)}")
                    if (device.type != BluetoothDevice.DEVICE_TYPE_LE || candidate(name)) {
                        // User explicitly selects the actual adapter, even if its name is unusual.
                        bonded.addView(button("Probar ELM SPP: $name") {
                            confirmElm(name, "SPP") { _ -> SppElmTransport(device) }
                        })
                        bonded.addView(button("SPP alternativo (sin autenticación): $name") {
                            confirmElm(name, "SPP alternativo") { _ -> SppElmTransport(device, insecure = true) }
                        })
                    }
                }
            }
        } catch (error: Exception) {
            log("Inventario Bluetooth no disponible: ${error.javaClass.simpleName}")
        }
        try {
            val usb = getSystemService(Context.USB_SERVICE) as UsbManager
            log("USB host: ${usb.deviceList.size} dispositivo(s)")
            usb.deviceList.values.forEach { device ->
                log("USB VID=%04X PID=%04X interfaces=%d permiso=%s".format(
                    Locale.US, device.vendorId, device.productId, device.interfaceCount, usb.hasPermission(device)))
            }
        } catch (error: Exception) {
            log("Inventario USB no disponible: ${error.javaClass.simpleName}")
        }
    }

    private fun candidate(name: String): Boolean {
        val normalized = name.uppercase(Locale.ROOT)
        return listOf("OBD", "V-LINK", "VLINK", "VGATE", "ICAR", "VHM", "ELM").any { normalized.contains(it) }
    }

    private fun requestScan() {
        if (permissionPending) return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissionPending = true
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 101)
            return
        }
        startScan()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 101) return
        permissionPending = false
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            // The permission dialog may still own focus. User explicitly starts
            // the scan again, avoiding a background scan during the transition.
            log("Permiso concedido. Pulsa Buscar dispositivos BLE de nuevo.")
        } else {
            log("Permiso de ubicación denegado. Android 10 lo requiere para buscar BLE.")
        }
    }

    private fun startScan() {
        if (!active) return
        stopAll(null)
        discovered.clear()
        devices.removeAllViews()
        try {
            val location = getSystemService(LocationManager::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 28 && location?.isLocationEnabled != true) {
                log("Ubicación apagada. Android 10 requiere activarla para escanear BLE.")
                devices.addView(button("Abrir ajustes de ubicación") {
                    startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                })
                return
            }
            val bt = adapter
            if (bt == null || !bt.isEnabled) {
                log("Bluetooth Android no disponible o apagado. No se cambiará su configuración.")
                return
            }
            val scanner = bt.bluetoothLeScanner
            if (scanner == null) {
                log("Bluetooth Android no expone un escáner BLE.")
                return
            }
            val token = generation
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    handler.post { if (active && token == generation && scan === this) addResult(result) }
                }
                override fun onBatchScanResults(results: MutableList<ScanResult>) {
                    handler.post {
                        if (active && token == generation && scan === this) results.forEach { addResult(it) }
                    }
                }
                override fun onScanFailed(errorCode: Int) {
                    handler.post {
                        if (token == generation && scan === this) {
                            log("Escaneo BLE falló: código $errorCode")
                            stopScan()
                        }
                    }
                }
            }
            scan = callback
            scanner.startScan(null, ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
            log("Escaneo BLE iniciado. Busca V-LINK / ANDROID-VLINK u otro adaptador.")
            scanTimeout = Runnable {
                if (token == generation && scan === callback) {
                    stopScan()
                    log("Escaneo finalizado: ${discovered.size} dispositivo(s). Selecciona tu adaptador para descubrir GATT.")
                }
            }.also { handler.postDelayed(it, 10_000L) }
        } catch (error: Exception) {
            stopScan()
            log("No se pudo escanear BLE: ${error.javaClass.simpleName}: ${error.message}")
        }
    }

    private fun addResult(result: ScanResult) {
        try {
            val device = result.device
            val name = result.scanRecord?.deviceName ?: device.name ?: "(sin nombre)"
            val address = device.address
            if (discovered.containsKey(address) || discovered.size >= 60) return
            discovered[address] = device
            val number = discovered.size
            val services = result.scanRecord?.serviceUuids?.joinToString() ?: "no anunciados"
            val label = "#$number $name · ${result.rssi} dBm" + if (candidate(name)) " · posible OBD" else ""
            log("BLE $label; servicios anunciados=$services")
            // Selection stays explicit; neighboring Bluetooth devices are never connected automatically.
            devices.addView(button("Inspeccionar GATT: $label") { connectGatt(device, name) })
            devices.addView(button("Probar ELM BLE: $label") {
                confirmElm(name, "BLE") { emit -> BleElmTransport(applicationContext, device, emit) }
            })
        } catch (error: Exception) {
            log("No se pudo leer anuncio BLE: ${error.javaClass.simpleName}")
        }
    }

    private fun confirmElm(name: String, kind: String, factory: ((String) -> Unit) -> ElmTransport) {
        if (!active) return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Prueba OBD-II por $kind")
            .setMessage("Confirma que $name es tu adaptador OBD-II, el vehículo está estacionado y ninguna otra app está usando el adaptador. La prueba sólo lee datos.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Comenzar") { _, _ -> startElm(name, kind, factory) }
            .show()
    }

    private fun startElm(name: String, kind: String, factory: ((String) -> Unit) -> ElmTransport) {
        if (!active) return
        stopAll(null)
        // Keep the live report for one run; prior runs remain in Diagnostics log blocks.
        lines.clear()
        log("=== ELM / ${kind} / $name ===")
        val token = generation
        val emit: (String) -> Unit = { msg ->
            handler.post { if (active && token == generation) log(msg) }
        }
        val transport = factory(emit)
        elmTransport = transport
        val worker = Thread({
            try {
                ElmSurvey.run(transport, emit)
            } catch (error: Exception) {
                emit("Prueba interrumpida: ${error.javaClass.simpleName}: ${error.message}")
            } finally {
                runCatching { transport.close() }
                handler.post {
                    if (active && token == generation) {
                        elmTimeout?.let { handler.removeCallbacks(it) }
                        elmTimeout = null
                        elmTransport = null
                        elmThread = null
                        log("Conexión cerrada. Comparte el resultado OBD-II.")
                    }
                }
            }
        }, "bv-obd-survey")
        elmThread = worker
        elmTimeout = Runnable {
            if (generation == token && elmThread != null) stopAll("Tiempo máximo de prueba alcanzado (180 s). Comparte resultados parciales.")
        }.also { handler.postDelayed(it, 180_000L) }
        worker.start()
    }

    private fun stopElm() {
        elmTimeout?.let { handler.removeCallbacks(it) }
        elmTimeout = null
        val transport = elmTransport
        elmTransport = null
        val worker = elmThread
        elmThread = null
        worker?.interrupt()
        runCatching { transport?.close() }
    }

    private fun stopScan() {
        scanTimeout?.let { handler.removeCallbacks(it) }
        scanTimeout = null
        val current = scan ?: return
        scan = null
        runCatching { adapter?.bluetoothLeScanner?.stopScan(current) }
    }

    private fun connectGatt(device: BluetoothDevice, name: String) {
        if (!active) return
        stopAll(null)
        val token = generation
        try {
            log("Conectando a GATT de $name (sólo estructura de servicios).")
            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(client: BluetoothGatt, status: Int, newState: Int) {
                    handler.post {
                        if (!active || token != generation || gatt !== client) return@post
                        log("GATT conexión: status=$status state=$newState")
                        if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                            val requested = runCatching { client.discoverServices() }.getOrDefault(false)
                            if (!requested) {
                                log("GATT no aceptó descubrir servicios.")
                                closeGatt()
                            }
                        } else {
                            closeGatt()
                        }
                    }
                }
                override fun onServicesDiscovered(client: BluetoothGatt, status: Int) {
                    handler.post {
                        if (!active || token != generation || gatt !== client) return@post
                        log("GATT servicios: status=$status")
                        if (status == BluetoothGatt.GATT_SUCCESS) {
                            log("Servicios encontrados: ${client.services.size}")
                            client.services.forEach { service ->
                                log("Servicio ${service.uuid}")
                                service.characteristics.forEach { characteristic ->
                                    log("  Característica ${characteristic.uuid} propiedades=0x${characteristic.properties.toString(16)}")
                                }
                            }
                            log("Conectividad GATT comprobada. Aún NO se han probado ELM ni los datos de la ECU.")
                        }
                        closeGatt()
                    }
                }
            }
            gatt = device.connectGatt(this, false, callback, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) {
                log("Android no pudo abrir GATT.")
                return
            }
            gattTimeout = Runnable {
                if (token == generation && gatt != null) {
                    log("GATT sin respuesta en 12 segundos.")
                    closeGatt()
                }
            }.also { handler.postDelayed(it, 12_000L) }
        } catch (error: Exception) {
            log("Conexión GATT falló: ${error.javaClass.simpleName}: ${error.message}")
            closeGatt()
        }
    }

    private fun closeGatt() {
        gattTimeout?.let { handler.removeCallbacks(it) }
        gattTimeout = null
        val current = gatt ?: return
        gatt = null
        runCatching { current.disconnect() }
        runCatching { current.close() }
    }

    private fun stopAll(reason: String?) {
        val hadWork = scan != null || gatt != null || elmThread != null
        generation++
        stopScan()
        closeGatt()
        stopElm()
        if (reason != null && (hadWork || active)) log(reason)
    }
}
