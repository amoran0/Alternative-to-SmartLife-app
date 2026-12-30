package com.casa.luces

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray

enum class Problem { BLUETOOTH_OFF, UNSUPPORTED, SEND_FAILED }

/** Progress of the search for one bulb. */
data class Detection(val bulbId: String, val hint: Learner.Hint = Learner.Hint.LISTENING, val done: Boolean = false, val failed: Boolean = false)

/**
 * The bulbs, the last order sent to each one, and the Bluetooth side of things.
 * Nothing leaves the phone except Bluetooth advertisements: the app has no internet permission.
 */
@SuppressLint("MissingPermission") // The screens and the widget check the permission before calling
class Lights private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("lights", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val onAir = HashMap<String, AdvertiseCallback>()
    private var scan: ScanCallback? = null

    private val _bulbs = MutableStateFlow(load())
    val bulbs = _bulbs.asStateFlow()
    private val _problem = MutableStateFlow<Problem?>(null)
    val problem = _problem.asStateFlow()
    private val _detection = MutableStateFlow<Detection?>(null)
    val detection = _detection.asStateFlow()

    // ---- Storage ----

    private fun load(): List<Bulb> = runCatching {
        val a = JSONArray(prefs.getString("bulbs", "[]"))
        List(a.length()) { Bulb.from(a.getJSONObject(it)) }
    }.onFailure { Log.e(TAG, "stored bulbs could not be read: ${it.javaClass.simpleName}") }.getOrDefault(emptyList())

    private fun store() {
        val a = JSONArray()
        _bulbs.value.forEach { a.put(it.toJson()) }
        prefs.edit().putString("bulbs", a.toString()).apply()
        Widget.update(context)
    }

    fun find(id: String) = _bulbs.value.firstOrNull { it.id == id }

    private fun change(id: String, f: (Bulb) -> Bulb) = _bulbs.update { l -> l.map { if (it.id == id) f(it) else it } }

    /** Bulbs of one home share the mesh key and the sender, so a new bulb borrows them from the others. */
    fun withHome(b: Bulb): Bulb {
        val others = _bulbs.value.filter { it.id != b.id && it.detected }
        val key = b.meshKey.ifEmpty { others.lastOrNull()?.meshKey ?: return b }
        return b.copy(meshKey = key,
            sender = if (b.sender != 0) b.sender else others.lastOrNull { it.meshKey == key }?.sender ?: DEFAULT_SENDER)
    }

    fun save(b: Bulb) {
        val full = withHome(b)
        if (find(b.id) == null) _bulbs.update { it + full } else change(b.id) { full }
        store()
    }

    fun delete(id: String) {
        _bulbs.update { l -> l.filter { it.id != id } }
        store()
    }

    // ---- Orders ----

    fun setOn(id: String, on: Boolean) {
        val b = find(id) ?: return
        if (!send(b, if (on) P2.turnOn(b.brightness) else P2.turnOff())) return
        change(id) { it.copy(on = on) }
        store()
    }

    /** While the finger is still moving ([released] = false) the order is sent but not stored yet. */
    fun adjust(id: String, brightness: Int, tone: Int, released: Boolean) {
        val b = find(id) ?: return
        val br = brightness.coerceIn(10, 1000); val to = tone.coerceIn(0, 1000)
        if (!send(b, P2.adjust(br, to))) return
        change(id) { it.copy(on = true, brightness = br, tone = to) }
        if (released) store()
    }

    /**
     * Bulbs ignore any counter that is not ahead of the last one they heard. Using Smart Life can leave
     * ours behind, so jump forward and send the current state again.
     */
    fun retry() {
        val ready = _bulbs.value.filter { it.detected }
        ready.map { it.sender }.distinct().forEach { setCounter(it, counter(it) + 100) }
        ready.forEach { send(it, if (it.on) P2.adjust(it.brightness, it.tone) else P2.turnOff()) }
    }

    private fun counter(sender: Int) = prefs.getInt("counter.%04x".format(sender), 0)

    /** Written to disk before the frame goes out, so a counter is never used twice. */
    private fun setCounter(sender: Int, n: Int) {
        prefs.edit().putInt("counter.%04x".format(sender), if (n > 0xFFFF) 1 else n).commit()
    }

    // ---- Bluetooth: sending ----

    /** Updates [problem] with the current state of Bluetooth. */
    fun refresh() { adapter() }

    private fun adapter(): BluetoothAdapter? {
        val a = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        _problem.value = when {
            a == null -> Problem.UNSUPPORTED
            !a.isEnabled -> Problem.BLUETOOTH_OFF
            a.bluetoothLeAdvertiser == null -> Problem.UNSUPPORTED
            else -> null
        }
        return a.takeIf { _problem.value == null }
    }

    private fun send(b: Bulb, payload: ByteArray): Boolean {
        if (!b.detected) return false
        return transmit(b.id, b.sender) { n -> P2.command(b.sender, b.node, n, payload, b.localKey.toByteArray(), b.meshKey.hexToBytes()) }
    }

    /** Puts a frame on air for a few seconds. A new frame replaces the previous one of the same [channel]. */
    private fun transmit(channel: String, sender: Int, frame: (Int) -> ByteArray): Boolean {
        val advertiser = adapter()?.bluetoothLeAdvertiser ?: return false
        setCounter(sender, counter(sender) + 1)
        val f = frame(counter(sender))
        // The 26 bytes travel as 13 little-endian 16-bit service UUIDs
        val data = AdvertiseData.Builder()
        for (i in f.indices step 2) data.addServiceUuid(ParcelUuid(UUID.fromString(
            "0000%02x%02x-0000-1000-8000-00805f9b34fb".format(f[i + 1], f[i]))))
        val settings = AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).setTimeout(AIR_TIME).build()
        var attempts = 0
        lateinit var start: () -> Boolean
        val callback = object : AdvertiseCallback() {
            override fun onStartFailure(e: Int) {
                // Phones only keep a few advertisements at once: wait for one to finish
                if (e == ADVERTISE_FAILED_TOO_MANY_ADVERTISERS && attempts++ < 8) {
                    handler.postDelayed({ if (onAir[channel] === this) start() }, 700)
                    return
                }
                Log.w(TAG, "send failed: $e")
                _problem.value = Problem.SEND_FAILED
            }
        }
        start = {
            runCatching { advertiser.startAdvertising(settings, data.build(), callback) }
                .onFailure { Log.w(TAG, "send failed: ${it.javaClass.simpleName}"); _problem.value = Problem.SEND_FAILED }.isSuccess
        }
        onAir.put(channel, callback)?.let { runCatching { advertiser.stopAdvertising(it) } }
        return start()
    }

    // ---- Bluetooth: detecting a bulb ----

    /**
     * Listens until the bulb is identified, in either of two ways:
     *  - an on/off command that Smart Life sends to it from another phone (see [Learner]);
     *  - its own answer to a ping, once the mesh key and its MAC address are known.
     */
    fun startDetection(id: String) {
        stopDetection()
        val b = withHome(find(id) ?: return)
        val scanner = adapter()?.bluetoothLeScanner ?: return
        val meshKey = b.meshKey.takeIf { it.isNotEmpty() }?.hexToBytes()
        val learner = Learner(b.localKey.toByteArray(), meshKey)
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) {
                if (scan !== this) return
                val frame = meshFrame(r.scanRecord?.bytes ?: return) ?: return
                val node = meshKey?.let { P2.reportingNode(frame, it) }
                if (node != null) {
                    if (r.device.address.equals(b.mac, true)) detected(b.copy(node = node))
                    return
                }
                learner.offer(frame)?.let {
                    if (it.counter > counter(it.sender)) setCounter(it.sender, it.counter)
                    detected(b.copy(node = it.node, sender = it.sender, meshKey = it.meshKey.toHex()))
                    return
                }
                _detection.update { it?.copy(hint = learner.hint) }
            }

            override fun onScanFailed(e: Int) {
                Log.w(TAG, "scan failed: $e")
                if (scan === this) _detection.update { it?.copy(failed = true) }
            }
        }
        scan = callback
        _detection.value = Detection(id)
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        if (runCatching { scanner.startScan(null, settings, callback) }.isFailure) {
            _detection.value = Detection(id, failed = true)
            return
        }
        if (meshKey != null && b.mac.isNotEmpty()) ping(b.sender, meshKey, callback, 6)
    }

    private fun ping(sender: Int, meshKey: ByteArray, during: ScanCallback, times: Int) {
        if (scan !== during || times == 0) return
        transmit("ping", sender) { n -> P2.ping(sender, n, meshKey) }
        handler.postDelayed({ ping(sender, meshKey, during, times - 1) }, AIR_TIME + 500L)
    }

    private fun detected(b: Bulb) {
        stopDetection()
        change(b.id) { it.copy(node = b.node, sender = b.sender, meshKey = b.meshKey) }
        store()
        _detection.value = Detection(b.id, done = true)
    }

    fun stopDetection() {
        _detection.value = null
        val callback = scan ?: return
        scan = null
        runCatching { adapter()?.bluetoothLeScanner?.stopScan(callback) }
    }

    companion object {
        private const val TAG = "Luces"
        /** Used only when the mesh data is typed by hand without a sender; other projects report it works. */
        private const val DEFAULT_SENDER = 0x8001
        /** How long each order stays on air, in milliseconds. Same as Smart Life. */
        const val AIR_TIME = 3500

        @SuppressLint("StaticFieldLeak") // Holds the application context only
        @Volatile private var instance: Lights? = null
        fun of(c: Context) = instance ?: synchronized(this) { instance ?: Lights(c.applicationContext).also { instance = it } }

        /** Extracts the mesh frame from raw advertisement bytes: a list of exactly 13 16-bit UUIDs. */
        fun meshFrame(ad: ByteArray): ByteArray? {
            var i = 0
            while (i + 1 < ad.size) {
                val n = ad[i].toInt() and 0xFF
                if (n == 0 || i + n >= ad.size) return null
                if (n == P2.FRAME_SIZE + 1 && ad[i + 1].toInt() == 3) return ad.copyOfRange(i + 2, i + 2 + P2.FRAME_SIZE)
                i += n + 1
            }
            return null
        }
    }
}
