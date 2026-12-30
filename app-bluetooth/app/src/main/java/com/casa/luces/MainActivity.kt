package com.casa.luces

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun permisos(): Array<String> = if (Build.VERSION.SDK_INT >= 31) arrayOf(
    Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

fun conPermiso(c: Context) = permisos().all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

class MainActivity : ComponentActivity() {
    private var permitido by mutableStateOf(false)
    private val pedir = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { revisar() }

    private fun revisar() {
        permitido = conPermiso(this)
        if (permitido) Luces.de(this).buscar()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Pantalla(Luces.de(this), permitido) { pedir.launch(permisos()) }
            }
        }
        if (!conPermiso(this)) pedir.launch(permisos())
    }

    override fun onResume() { super.onResume(); revisar() }
    override fun onPause() { super.onPause(); Luces.de(this).parar() }
}

@Composable
private fun Pantalla(luces: Luces, permitido: Boolean, pedir: () -> Unit) {
    val lista by luces.bombillas.collectAsState()
    val aviso by luces.aviso.collectAsState()
    var ayuda by remember { mutableStateOf(false) }
    val base = Color(LocalContext.current.getColor(R.color.base))
    val tinta = Color(LocalContext.current.getColor(R.color.tinta))
    Column(Modifier.fillMaxSize().background(base)) {
        Column(Modifier.weight(1f)) {
            lista.forEachIndexed { i, b ->
                Mitad(b, Modifier.weight(1f), arriba = i == 0, activa = permitido,
                    encender = { luces.encender(b.id, it) },
                    ajustar = { br, to, fin -> luces.ajustar(b.id, br, to, fin) },
                    buscar = { luces.buscar() })
            }
        }
        val texto = if (!permitido) "La app necesita el permiso de dispositivos cercanos para enviar órdenes por Bluetooth" else aviso
        if (texto != null) Text(texto, Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, color = tinta, fontSize = 15.sp)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            val colores = ButtonDefaults.textButtonColors(contentColor = tinta)
            val usables = lista.filter { it.nodo != 0 }
            val alguna = usables.any { it.encendida }
            if (!permitido) TextButton(pedir, colors = colores) { Text("Dar permiso", fontSize = 16.sp) }
            else TextButton({ usables.forEach { luces.encender(it.id, !alguna) } }, colors = colores) {
                Text(if (alguna) "Apagar todo" else "Encender todo", fontSize = 16.sp)
            }
            TextButton({ ayuda = true }, colors = colores) { Text("¿No responde?", fontSize = 16.sp) }
        }
    }
    if (ayuda) AlertDialog(onDismissRequest = { ayuda = false },
        title = { Text("Si una luz no responde") },
        text = { Text("Comprueba que tiene corriente desde el interruptor de la pared y que el móvil está cerca, con el Bluetooth encendido.\n\nSi has usado Smart Life hace poco, pulsa Reintentar: la bombilla ignora las órdenes hasta que esta app se pone al día.") },
        confirmButton = { TextButton({ luces.recuperar(); ayuda = false }, enabled = permitido) { Text("Reintentar") } },
        dismissButton = { TextButton({ ayuda = false }) { Text("Cerrar") } })
}

@Composable
private fun Mitad(b: Bombilla, mod: Modifier, arriba: Boolean, activa: Boolean, encender: (Boolean) -> Unit,
                  ajustar: (Int, Int, Boolean) -> Unit, buscar: () -> Unit) {
    val apagado = LocalContext.current.getColor(if (arriba) R.color.apagada else R.color.apagada2)
    // Mientras se arrastra manda el dedo; al soltar, el valor guardado
    var brillo by remember(b.brillo) { mutableIntStateOf(b.brillo) }
    var tono by remember(b.tono) { mutableIntStateOf(b.tono) }
    val destino = Luz.fondo(b.copy(brillo = brillo, tono = tono), apagado)
    val fondo by animateColorAsState(Color(destino), tween(220), label = "fondo")
    val tinta = Color(Luz.tinta(destino))
    Column(mod.fillMaxWidth().background(fondo).then(if (arriba) Modifier.statusBarsPadding() else Modifier)
        .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
        val lista = b.nodo != 0
        Row(Modifier.fillMaxWidth().then(if (!lista) Modifier else Modifier.clip(CircleShape).toggleable(
            b.encendida, enabled = activa, role = Role.Switch, onValueChange = encender)), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(b.nombre, color = tinta, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold)
                Text(when { !lista -> "Sin detectar"; b.encendida -> "Encendida"; else -> "Apagada" }, color = tinta, fontSize = 17.sp)
            }
            if (lista) Box(Modifier.size(68.dp).clip(CircleShape).background(if (b.encendida) tinta else tinta.copy(alpha = .12f)),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.encendido), null, Modifier.size(30.dp), tint = if (b.encendida) Color(destino) else tinta)
            }
        }
        if (!lista) {
            Text("Enciéndela desde el interruptor de la pared y pulsa Buscar. La app la recordará.", color = tinta, fontSize = 17.sp)
            Button(buscar, enabled = activa, colors = ButtonDefaults.buttonColors(containerColor = tinta, contentColor = Color(destino)),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp)) { Text("Buscar", fontSize = 17.sp) }
        } else {
            Barra("Tono", Luz.nombreTono(tono), tono / 1000f, tinta, activa,
                relleno = null, cambia = { v, fin -> tono = (v * 1000).toInt(); ajustar(brillo, tono, fin) })
            Barra("Brillo", "${Luz.porcentaje(brillo)} %", (brillo - 10) / 990f, tinta, activa,
                relleno = tinta, cambia = { v, fin -> brillo = 10 + (v * 990).toInt(); ajustar(brillo, tono, fin) })
        }
    }
}

/** Barra ancha para arrastrar. Con [relleno] se llena como un nivel; sin él, enseña los tonos de cálido a frío. */
@Composable
private fun Barra(titulo: String, valor: String, pos: Float, tinta: Color, activa: Boolean, relleno: Color?, cambia: (Float, Boolean) -> Unit) {
    val manda by rememberUpdatedState(cambia)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(titulo, color = tinta, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(valor, color = tinta, fontSize = 16.sp)
        }
        Canvas(Modifier.fillMaxWidth().height(52.dp)
            .semantics {
                contentDescription = titulo; stateDescription = valor
                progressBarRangeInfo = ProgressBarRangeInfo(pos, 0f..1f, 0)
                if (activa) setProgress { v -> manda(v.coerceIn(0f, 1f), true); true }
            }
            .pointerInput(activa) {
                if (!activa) return@pointerInput
                val margen = size.height / 2f
                fun de(x: Float) = ((x - margen) / (size.width - 2 * margen)).coerceIn(0f, 1f)
                awaitEachGesture {
                    val dedo = awaitFirstDown()
                    var ultimo = dedo.position.x
                    val inicio = awaitHorizontalTouchSlopOrCancellation(dedo.id) { c, _ -> c.consume(); ultimo = c.position.x }
                    if (inicio == null) {
                        // Toque sin arrastrar: solo cuenta si se levantó el dedo ahí mismo (si no, era un desplazamiento)
                        if (currentEvent.changes.all { !it.pressed && !it.isConsumed }) manda(de(ultimo), true)
                    } else {
                        var antes = SystemClock.uptimeMillis()
                        manda(de(ultimo), false)
                        horizontalDrag(inicio.id) { c ->
                            c.consume(); ultimo = c.position.x
                            val ahora = SystemClock.uptimeMillis()
                            if (ahora - antes >= 350) { antes = ahora; manda(de(ultimo), false) }
                        }
                        manda(de(ultimo), true)
                    }
                }
            }) {
            val r = size.height / 2
            val x = r + (size.width - 2 * r) * pos
            val forma = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }
            clipPath(forma) {
                if (relleno == null) drawRect(Brush.horizontalGradient(listOf(0, 350, 650, 1000).map { Color(Luz.tono(it)) }, r, size.width - r))
                else {
                    drawRect(tinta.copy(alpha = .14f))
                    drawRoundRect(relleno, size = Size(x + r, size.height), cornerRadius = CornerRadius(r))
                }
            }
            if (relleno == null) {
                drawPath(forma, tinta.copy(alpha = .4f), style = Stroke(1.5.dp.toPx()))
                drawCircle(Color(0xFF14181D), r - 5.dp.toPx(), Offset(x, r))
                drawCircle(Color(Luz.tono((pos * 1000).toInt())), r - 9.dp.toPx(), Offset(x, r))
            }
        }
    }
}
