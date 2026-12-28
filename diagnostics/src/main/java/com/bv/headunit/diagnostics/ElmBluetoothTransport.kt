package com.bv.headunit.diagnostics

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val MAX_REPLY = 16384
private fun deadline(ms: Long) = System.nanoTime() + ms * 1_000_000L
private fun remaining(until: Long) = ((until - System.nanoTime()) / 1_000_000L).coerceAtLeast(0L)
private fun shortUuid(id: String) = UUID.fromString("0000$id-0000-1000-8000-00805f9b34fb")
private fun checkReply(buffer: StringBuilder, bytes: ByteArray): String? {
    for (b in bytes) {
        val c = (b.toInt() and 255).toChar()
        if (c == '>') return buffer.toString()
        if (buffer.length >= MAX_REPLY) throw IOException("Respuesta ELM demasiado larga")
        buffer.append(c)
    }
    return null
}

internal class SppElmTransport(private val device: BluetoothDevice, private val insecure: Boolean = false) : ElmTransport {
    private val closed = AtomicBoolean(false)
    @Volatile private var socket: BluetoothSocket? = null
    override fun open() {
        if (closed.get()) throw IOException("Prueba cancelada")
        if (device.bondState != BluetoothDevice.BOND_BONDED) throw IOException("Vincula el adaptador en ajustes Bluetooth primero")
        val uuid = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
        val next = if (insecure) device.createInsecureRfcommSocketToServiceRecord(uuid)
        else device.createRfcommSocketToServiceRecord(uuid)
        socket = next
        if (closed.get()) { next.close(); throw IOException("Prueba cancelada") }
        val watchdog = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
        val timedOut = AtomicBoolean(false)
        val timer = watchdog.schedule({
            timedOut.set(true)
            runCatching { next.close() }
        }, 12L, TimeUnit.SECONDS)
        try {
            next.connect()
            if (closed.get() || timedOut.get()) throw IOException("SPP conexión cancelada o vencida")
        } catch (error: Exception) {
            if (timedOut.get()) throw IOException("SPP sin conexión después de 12 segundos", error)
            throw error
        } finally {
            timer.cancel(false)
            watchdog.shutdownNow()
        }
    }

    override fun command(value: String, timeoutMs: Long): String {
        val current = socket ?: throw IOException("SPP no conectado")
        val input = current.inputStream
        // No concurrent commands or unsolicited data. Ignore a residual prompt before sending.
        var flushed = 0
        while (input.available() > 0 && flushed < MAX_REPLY) {
            if (input.read() < 0) throw IOException("SPP cerrado")
            flushed++
        }
        if (flushed >= MAX_REPLY) throw IOException("Flujo SPP inesperado")
        current.outputStream.write((value + "\r").toByteArray(Charsets.US_ASCII))
        current.outputStream.flush()
        val end = deadline(timeoutMs)
        val response = StringBuilder()
        val chunk = ByteArray(256)
        while (!closed.get() && remaining(end) > 0) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val available = input.available()
            if (available <= 0) {
                Thread.sleep(15)
                continue
            }
            val count = input.read(chunk, 0, minOf(available, chunk.size))
            if (count < 0) throw IOException("SPP cerrado")
            checkReply(response, chunk.copyOf(count))?.let { return it }
        }
        throw IOException("SPP: sin prompt ELM para $value en ${timeoutMs}ms")
    }

    override fun close() {
        closed.set(true)
        runCatching { socket?.close() }
    }
}

/**
 * Serial BLE bridge. Only known UUID triples with verified notify and write
 * capabilities are used; no generic characteristic probing or unknown writes.
 */
internal class BleElmTransport(private val context: Context, private val device: BluetoothDevice,
                               private val log: (String) -> Unit) : ElmTransport {
    private data class Profile(val name: String, val service: UUID, val rx: UUID, val tx: UUID)
    private val profiles = listOf(
        Profile("Vgate 18F0", shortUuid("18f0"), shortUuid("2af0"), shortUuid("2af1")),
        Profile("Vgate E781", UUID.fromString("e7810a71-73ae-499d-8c15-faa9aef0c3f2"),
            UUID.fromString("bef8d6c9-9c21-4c9e-b632-bd58c1009f9f"), UUID.fromString("bef8d6c9-9c21-4c9e-b632-bd58c1009f9f")),
        Profile("FFF0", shortUuid("fff0"), shortUuid("fff1"), shortUuid("fff2")),
        Profile("FFE0 split", shortUuid("ffe0"), shortUuid("ffe1"), shortUuid("ffe2")),
        Profile("FFE0 shared", shortUuid("ffe0"), shortUuid("ffe1"), shortUuid("ffe1")),
        Profile("Nordic UART", UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e"),
            UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e"), UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e"))
    )
    private val closed = AtomicBoolean(false)
    private val ready = CountDownLatch(1)
    private val incoming = ArrayBlockingQueue<ByteArray>(128)
    private val cccd = shortUuid("2902")
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var write: BluetoothGattCharacteristic? = null
    @Volatile private var receive: BluetoothGattCharacteristic? = null
    @Volatile private var fault: String? = null

    private fun fail(message: String) {
        fault = message
        ready.countDown()
    }

    private fun enqueue(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        if (!closed.get() && characteristic.uuid == receive?.uuid && !incoming.offer(value.copyOf())) fail("BLE desbordó la cola")
    }

    @Suppress("DEPRECATION")
    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(client: BluetoothGatt, status: Int, newState: Int) {
            if (closed.get()) return
            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                fail("GATT desconectado status=$status state=$newState")
            } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (!runCatching { client.discoverServices() }.getOrDefault(false)) fail("No se pudo descubrir servicios GATT")
            }
        }

        override fun onServicesDiscovered(client: BluetoothGatt, status: Int) {
            if (closed.get()) return
            if (status != BluetoothGatt.GATT_SUCCESS) { fail("GATT servicios status=$status"); return }
            try {
                log("Servicios GATT: " + client.services.joinToString { it.uuid.toString() })
                for (profile in profiles) {
                    val service = client.getService(profile.service) ?: continue
                    val rx = service.getCharacteristic(profile.rx) ?: continue
                    val tx = service.getCharacteristic(profile.tx) ?: continue
                    val notify = rx.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
                    val indicate = rx.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0
                    val canWrite = tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
                    val noResponse = tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
                    val descriptor = rx.getDescriptor(cccd) ?: continue
                    if ((!notify && !indicate) || (!canWrite && !noResponse)) continue
                    receive = rx
                    write = tx
                    tx.writeType = if (canWrite) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    log("Perfil serial BLE: ${profile.name} RX=${rx.uuid} TX=${tx.uuid}")
                    if (!client.setCharacteristicNotification(rx, true)) { fail("GATT no habilitó notificaciones"); return }
                    descriptor.value = if (notify) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    if (!client.writeDescriptor(descriptor)) fail("GATT no aceptó CCCD")
                    return
                }
                fail("No hay perfil serial BLE reconocido. Usa descubrimiento GATT y comparte UUIDs; no se enviaron comandos.")
            } catch (error: Exception) {
                fail("GATT servicios: ${error.javaClass.simpleName}: ${error.message}")
            }
        }

        override fun onDescriptorWrite(client: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (closed.get() || descriptor.uuid != cccd || descriptor.characteristic.uuid != receive?.uuid) return
            if (status == BluetoothGatt.GATT_SUCCESS) ready.countDown() else fail("CCCD status=$status")
        }

        override fun onCharacteristicWrite(client: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (!closed.get() && status != BluetoothGatt.GATT_SUCCESS) fail("BLE escritura status=$status")
        }

        override fun onCharacteristicChanged(client: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            characteristic.value?.let { enqueue(characteristic, it) }
        }

        override fun onCharacteristicChanged(client: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            enqueue(characteristic, value)
        }
    }

    override fun open() {
        if (closed.get()) throw IOException("Prueba cancelada")
        val next = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("Android no abrió GATT")
        gatt = next
        if (closed.get()) { next.close(); throw IOException("Prueba cancelada") }
        if (!ready.await(14, TimeUnit.SECONDS)) throw IOException("BLE: conexión/suscripción vencida")
        fault?.let { throw IOException(it) }
        if (closed.get() || write == null) throw IOException("BLE no listo")
    }

    @Suppress("DEPRECATION")
    override fun command(value: String, timeoutMs: Long): String {
        fault?.let { throw IOException(it) }
        if (closed.get()) throw IOException("Prueba cancelada")
        val client = gatt ?: throw IOException("BLE no conectado")
        val tx = write ?: throw IOException("BLE sin canal serial")
        incoming.clear()
        tx.value = (value + "\r").toByteArray(Charsets.US_ASCII)
        if (!client.writeCharacteristic(tx)) throw IOException("GATT rechazó escritura $value")
        val end = deadline(timeoutMs)
        val reply = StringBuilder()
        while (!closed.get() && remaining(end) > 0) {
            fault?.let { throw IOException(it) }
            val packet = incoming.poll(minOf(100L, remaining(end)), TimeUnit.MILLISECONDS) ?: continue
            checkReply(reply, packet)?.let { return it }
        }
        throw IOException("BLE: sin prompt ELM para $value en ${timeoutMs}ms")
    }

    override fun close() {
        closed.set(true)
        ready.countDown()
        val current = gatt
        gatt = null
        runCatching { current?.disconnect() }
        runCatching { current?.close() }
        incoming.clear()
    }
}
