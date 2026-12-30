package com.home.lights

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
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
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
 * The bulbs, the last state each one confirmed, and the Bluetooth side of things.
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
        // While the app is on screen the widget cannot be seen; it is updated on leaving
        if (!visible) Widget.update(context)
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
        dispatcher.forget(id)
        _bulbs.update { l -> l.filter { it.id != id } }
        store()
    }

    // ---- Orders ----

    /** Orders still waiting for the bulb to answer. Until then [bulbs] keeps the previous state. */
    private val _pending = MutableStateFlow<Map<String, LightState>>(emptyMap())
    val pending = _pending.asStateFlow()
    /** Bulbs that did not answer their last order. */
    private val _silent = MutableStateFlow<Set<String>>(emptySet())
    val silent = _silent.asStateFlow()

    fun setOn(id: String, on: Boolean) {
        val b = find(id) ?: return
        order(b, if (on) LightState(on = true, brightness = b.brightness) else LightState(on = false))
    }

    fun adjust(id: String, brightness: Int, tone: Int) {
        val b = find(id) ?: return
        val br = brightness.coerceIn(10, 1000); val to = tone.coerceIn(0, 1000)
        order(b, if (!b.on) LightState(true, br, to)
            else LightState(null, br.takeIf { it != b.brightness || to == b.tone }, to.takeIf { it != b.tone }))
    }

    /**
     * Bulbs ignore any counter that is not ahead of the last one they heard. Using Smart Life can leave
     * ours behind, so jump forward and send the current state again.
     */
    fun retry() {
        val ready = _bulbs.value.filter { it.detected }
        ready.map { it.sender }.distinct().forEach { setCounter(it, counter(it) + 100) }
        ready.forEach { order(it, if (it.on) LightState(true, it.brightness, it.tone) else LightState(on = false)) }
    }

    private fun order(b: Bulb, state: LightState) {
        if (!b.detected || adapter() == null) return
        _silent.update { it - b.id }
        listen()
        dispatcher.submit(b.id, state)
    }

    private val whenQuiet = ArrayList<() -> Unit>()

    /** Runs [then] once there are no orders left to answer and the app has stopped listening. */
    fun whenQuiet(then: () -> Unit) { whenQuiet += then; rest() }

    private val dispatcher: Dispatcher = Dispatcher(object : Dispatcher.Air {
        private val token = Any()

        override fun order(id: String, state: LightState, answer: Boolean) {
            val b = find(id) ?: return
            stopSending("ping")
            transmit("order", b.sender) { n -> P2.command(b.sender, b.node, n, P2.payload(state), b.localKey.toByteArray(), b.meshKey.hexToBytes(), answer) }
        }

        override fun ping(ids: Set<String>) {
            stopSending("order")
            // Nearly always a single home, and so a single ping for all of them
            ids.mapNotNull(::find).distinctBy { it.meshKey to it.sender }.forEach { b ->
                transmit("ping", b.sender) { n -> P2.ping(b.sender, n, b.meshKey.hexToBytes()) }
            }
        }

        override fun silence() { stopSending("order"); stopSending("ping") }
        override fun schedule(ms: Long, then: () -> Unit) { cancel(); handler.postAtTime(then, token, SystemClock.uptimeMillis() + ms) }
        override fun cancel() = handler.removeCallbacksAndMessages(token)
        override fun now() = SystemClock.uptimeMillis()
        override fun confirmed(id: String, state: LightState) = apply(id, state)

        override fun failed(id: String) {
            // If Android does not let us listen, there is no way to know: trust that the order arrived
            val asked = _pending.value[id]
            if (!hearing && asked != null) apply(id, asked) else _silent.update { it + id }
        }

        override fun changed() {
            _pending.value = dispatcher.pending
            if (!visible) Widget.update(context)
            if (_pending.value.isEmpty()) rest()
        }
    })

    /** Takes what a bulb says as its real state. */
    private fun apply(id: String, s: LightState) {
        val b = find(id) ?: return
        val new = b.copy(on = s.on ?: b.on, brightness = s.brightness ?: b.brightness, tone = s.tone ?: b.tone)
        _silent.update { it - id }
        if (new != b) { change(id) { new }; store() }
    }

    private fun counter(sender: Int) = prefs.getInt("counter.%04x".format(sender), 0)

    /** Written to disk before the frame goes out, so a counter is never used twice. */
    private fun setCounter(sender: Int, n: Int) {
        prefs.edit().putInt("counter.%04x".format(sender), if (n > 0xFFFF) 1 else n).commit()
    }

    // ---- Bluetooth: sending ----

    /** Updates [problem] with the current state of Bluetooth. */
    fun refresh() { adapter() }

    private fun bluetooth() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun adapter(): BluetoothAdapter? {
        val a = bluetooth()
        _problem.value = when {
            a == null -> Problem.UNSUPPORTED
            !a.isEnabled -> Problem.BLUETOOTH_OFF
            a.bluetoothLeAdvertiser == null -> Problem.UNSUPPORTED
            else -> null
        }
        return a.takeIf { _problem.value == null }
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
        stopSending(channel)
        onAir[channel] = callback
        return start()
    }

    private fun stopSending(channel: String) {
        val callback = onAir.remove(channel) ?: return
        runCatching { bluetooth()?.bluetoothLeAdvertiser?.stopAdvertising(callback) }
    }

    // ---- Bluetooth: listening ----

    /** Whether the app is on screen. */
    var visible = false
        set(v) { field = v; if (!v) { Widget.update(context); rest() } }

    /** False if Android gives us no results, as happens before version 12 when only the widget is in use. */
    private var hearing = false
    private val stopListening = Runnable {
        scan?.let { callback ->
            scan = null
            runCatching { bluetooth()?.bluetoothLeScanner?.stopScan(callback) }
        }
        val done = ArrayList(whenQuiet)
        whenQuiet.clear()
        done.forEach { it() }
    }

    /** Starts listening to the bulbs, or keeps doing it. */
    private fun listen(): Boolean {
        handler.removeCallbacks(stopListening)
        if (scan != null) return true
        val scanner = adapter()?.bluetoothLeScanner ?: return false
        val callback = object : ScanCallback() {
            private var last: ByteArray? = null

            override fun onScanResult(type: Int, r: ScanResult) {
                if (scan !== this) return
                val frame = meshFrame(r.scanRecord?.bytes ?: return) ?: return
                // Each frame is repeated many times on air
                if (last?.contentEquals(frame) == true) return
                last = frame
                heard(frame)
                detecting?.invoke(frame, r.device.address)
            }

            override fun onScanFailed(e: Int) {
                Log.w(TAG, "scan failed: $e")
                if (scan !== this) return
                scan = null; hearing = false
                _detection.update { it?.copy(failed = true) }
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        if (runCatching { scanner.startScan(null, settings, callback) }.isFailure) { hearing = false; return false }
        scan = callback
        hearing = visible || Build.VERSION.SDK_INT >= 31
        return true
    }

    /**
     * Stops listening if there is nothing left to wait for. While the app or the widget is in use it lingers,
     * because Android only lets a scan start five times every 30 seconds.
     */
    private fun rest() {
        if (detecting != null || dispatcher.pending.isNotEmpty()) return
        handler.removeCallbacks(stopListening)
        when {
            visible -> handler.postDelayed(stopListening, 10_000)
            whenQuiet.isNotEmpty() -> handler.postDelayed(stopListening, 6_000)
            else -> stopListening.run()
        }
    }

    /** Counters of the last reports, to tell a new one from a late copy relayed by another bulb. */
    private val recent = ArrayDeque<Pair<Int, Int>>()

    private fun heard(frame: ByteArray) {
        val ready = _bulbs.value.filter { it.detected }
        for (key in ready.map { it.meshKey }.distinct()) {
            val r = P2.report(frame, key.hexToBytes()) ?: continue
            val b = ready.firstOrNull { it.meshKey == key && it.node == r.node } ?: return
            if (r.node to r.counter in recent) return
            recent.addLast(r.node to r.counter)
            if (recent.size > 32) recent.removeFirst()
            Log.i(TAG, "node ${r.node}: ${r.state ?: "answers the ping"}")
            if (r.state == null) return dispatcher.answeredPing(b.id)
            val waiting = b.id in dispatcher.pending
            dispatcher.reported(b.id, r.state)
            // Not an answer to us: somebody else changed the light
            if (!waiting) apply(b.id, r.state)
            return
        }
    }

    // ---- Bluetooth: detecting a bulb ----

    private var detecting: ((ByteArray, String) -> Unit)? = null

    /**
     * Listens until the bulb is identified, in either of two ways:
     *  - an on/off command that Smart Life sends to it from another phone (see [Learner]);
     *  - its own answer to a ping, once the mesh key and its MAC address are known.
     */
    fun startDetection(id: String) {
        stopDetection()
        val b = withHome(find(id) ?: return)
        val meshKey = b.meshKey.takeIf { it.isNotEmpty() }?.hexToBytes()
        val learner = Learner(b.localKey.toByteArray(), meshKey)
        val search = { frame: ByteArray, address: String ->
            val node = meshKey?.let { P2.report(frame, it) }?.node
            if (node != null) {
                if (address.equals(b.mac, true)) detected(b.copy(node = node))
            } else {
                val found = learner.offer(frame)
                if (found == null) _detection.update { it?.copy(hint = learner.hint) }
                else {
                    if (found.counter > counter(found.sender)) setCounter(found.sender, found.counter)
                    detected(b.copy(node = found.node, sender = found.sender, meshKey = found.meshKey.toHex()))
                }
            }
        }
        if (adapter() == null) return
        detecting = search
        _detection.value = Detection(id, failed = !listen())
        if (meshKey != null && b.mac.isNotEmpty()) ping(b.sender, meshKey, search, 6)
    }

    private fun ping(sender: Int, meshKey: ByteArray, during: (ByteArray, String) -> Unit, times: Int) {
        if (detecting !== during || times == 0) return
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
        if (detecting == null) return
        detecting = null
        stopSending("ping")
        rest()
    }

    companion object {
        private const val TAG = "Lights"
        /** Used only when the mesh data is typed by hand without a sender; other projects report it works. */
        private const val DEFAULT_SENDER = 0x8001
        /** The longest a frame stays on air, in milliseconds. Same as Smart Life. */
        private const val AIR_TIME = 3500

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
