package com.casa.luces

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanRecord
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

/** [nodo] es el número de la bombilla en la red de la casa; 0 si aún no se conoce. */
data class Bombilla(
    val id: String, val nombre: String, val mac: String, val nodo: Int,
    val encendida: Boolean = false, val brillo: Int = 1000, val tono: Int = 300,
)

/** Estado y control de las bombillas. Todo va por Bluetooth: la app no tiene permiso de internet. */
@SuppressLint("MissingPermission") // la pantalla y el widget comprueban el permiso antes
class Luces private constructor(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("contador", Context.MODE_PRIVATE)
    private val casa = BuildConfig.CASA_KEY.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val claves = mapOf("lampara" to BuildConfig.LAMPARA_KEY.toByteArray(), "techo" to BuildConfig.TECHO_KEY.toByteArray())
    private val emitiendo = HashMap<String, AdvertiseCallback>()
    private val reloj = Handler(Looper.getMainLooper())
    private var escucha: ScanCallback? = null

    private val _bombillas = MutableStateFlow(listOf(
        cargar(Bombilla("lampara", "Lámpara", BuildConfig.LAMPARA_MAC, BuildConfig.LAMPARA_NODO)),
        cargar(Bombilla("techo", "Luz techo", BuildConfig.TECHO_MAC, BuildConfig.TECHO_NODO)),
    ))
    val bombillas = _bombillas.asStateFlow()
    private val _aviso = MutableStateFlow<String?>(null)
    val aviso = _aviso.asStateFlow()

    fun de(id: String) = _bombillas.value.first { it.id == id }

    private fun cargar(b: Bombilla) = b.copy(
        nodo = prefs.getInt("${b.id}.nodo", b.nodo), encendida = prefs.getBoolean("${b.id}.on", b.encendida),
        brillo = prefs.getInt("${b.id}.brillo", b.brillo), tono = prefs.getInt("${b.id}.tono", b.tono))

    private fun cambiar(id: String, f: (Bombilla) -> Bombilla): Bombilla {
        _bombillas.update { l -> l.map { if (it.id == id) f(it) else it } }
        return de(id)
    }

    private fun guardar(b: Bombilla) {
        prefs.edit().putInt("${b.id}.nodo", b.nodo).putBoolean("${b.id}.on", b.encendida)
            .putInt("${b.id}.brillo", b.brillo).putInt("${b.id}.tono", b.tono).apply()
        Widget.pintar(ctx)
    }

    // ---- Órdenes ----

    fun encender(id: String, si: Boolean) {
        val b = de(id)
        if (enviar(b, if (si) P2.encender(b.brillo) else P2.apagar())) guardar(cambiar(id) { it.copy(encendida = si) })
    }

    /** Mientras se arrastra ([soltado] = false) se manda la orden, pero no se guarda aún. */
    fun ajustar(id: String, brillo: Int = de(id).brillo, tono: Int = de(id).tono, soltado: Boolean) {
        val br = brillo.coerceIn(10, 1000); val to = tono.coerceIn(0, 1000)
        if (!enviar(de(id), P2.ajustar(br, to))) return
        val b = cambiar(id) { it.copy(encendida = true, brillo = br, tono = to) }
        if (soltado) guardar(b)
    }

    /** Si una bombilla ignora las órdenes, casi siempre es porque su contador va por delante (se usó Smart Life). */
    fun recuperar() {
        sn = sn + 100
        _bombillas.value.filter { it.nodo != 0 }.forEach { b ->
            enviar(b, if (b.encendida) P2.ajustar(b.brillo, b.tono) else P2.apagar())
        }
        buscar()
    }

    private var sn: Int
        get() = prefs.getInt("sn", 160)
        set(v) { prefs.edit().putInt("sn", if (v > 0xFFFF) 1 else v).commit() }

    private fun adaptador(): BluetoothAdapter? {
        val a = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        _aviso.value = if (a == null || !a.isEnabled) "Enciende el Bluetooth del móvil para controlar las luces" else null
        return a?.takeIf { it.isEnabled }
    }

    private fun enviar(b: Bombilla, datos: ByteArray): Boolean {
        if (b.nodo == 0) return false
        return emitir(b.id) { n -> P2.orden(ORIGEN, b.nodo, n, datos, claves.getValue(b.id), casa) }
    }

    /** Emite como Smart Life: un anuncio de unos segundos. Una orden nueva sustituye a la anterior de esa bombilla. */
    private fun emitir(canal: String, trama: (Int) -> ByteArray): Boolean {
        val le = adaptador()?.bluetoothLeAdvertiser ?: return false
        sn = sn + 1 // se guarda antes de emitir: las bombillas ignoran números repetidos
        val f = trama(sn)
        val datos = AdvertiseData.Builder()
        for (i in f.indices step 2) datos.addServiceUuid(ParcelUuid(UUID.fromString(
            "%02x%02x".format(f[i + 1], f[i]).let { "0000$it-0000-1000-8000-00805f9b34fb" })))
        val ajustes = AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).setTimeout(DURACION).build()
        val cb = object : AdvertiseCallback() {
            override fun onStartFailure(e: Int) {
                Log.w(TAG, "emitir $canal: error $e")
                _aviso.value = "El Bluetooth del móvil no ha podido enviar la orden. Vuelve a intentarlo"
            }
        }
        emitiendo.put(canal, cb)?.let { runCatching { le.stopAdvertising(it) } }
        return runCatching { le.startAdvertising(ajustes, datos.build(), cb) }
            .onFailure { Log.w(TAG, "emitir $canal: ${it.javaClass.simpleName}") }.isSuccess
    }

    // ---- Búsqueda: solo para conocer el número de una bombilla ----

    /** Pregunta quién está ahí y escucha unos segundos. No cambia la luz. */
    fun buscar() {
        val sc = adaptador()?.bluetoothLeScanner ?: return
        if (escucha != null) return
        val cb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) {
                val f = trama(r.scanRecord ?: return) ?: return
                val m = P2.leer(f, casa) ?: return
                val b = _bombillas.value.firstOrNull { it.mac.equals(r.device.address, true) }
                Log.i(TAG, "contesta nodo ${m.nodo} sub ${m.sub} bombilla ${b?.id} señal ${r.rssi}")
                if (b != null && b.nodo != m.nodo) guardar(cambiar(b.id) { it.copy(nodo = m.nodo) })
            }
            override fun onScanFailed(e: Int) { Log.w(TAG, "escuchar: error $e") }
        }
        escucha = cb
        val aj = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        if (runCatching { sc.startScan(null, aj, cb) }.isFailure) { escucha = null; return }
        emitir("buscar") { n -> P2.preguntar(ORIGEN, n, casa) }
        reloj.postDelayed({ parar() }, 8000)
    }

    fun parar() {
        val cb = escucha ?: return
        escucha = null
        runCatching { adaptador()?.bluetoothLeScanner?.stopScan(cb) }
    }

    private fun trama(r: ScanRecord): ByteArray? {
        val d = r.bytes ?: return null
        var i = 0
        while (i + 1 < d.size) {
            val n = d[i].toInt() and 0xFF
            if (n == 0 || i + n >= d.size) return null
            if (n == 27 && d[i + 1].toInt() == 3) return d.copyOfRange(i + 2, i + 28)
            i += n + 1
        }
        return null
    }

    companion object {
        private const val TAG = "Luces"
        private const val ORIGEN = BuildConfig.MOVIL_ID // el identificador que Smart Life usa en este móvil
        const val DURACION = 3500
        @SuppressLint("StaticFieldLeak") @Volatile private var una: Luces? = null
        fun de(c: Context) = una ?: synchronized(this) { una ?: Luces(c.applicationContext).also { una = it } }
    }
}
