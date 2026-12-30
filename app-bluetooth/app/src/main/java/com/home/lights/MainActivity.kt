package com.home.lights

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import java.io.Serializable

fun permissions(): Array<String> = if (Build.VERSION.SDK_INT >= 31) arrayOf(
    Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

fun hasPermission(c: Context) = permissions().all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

/** Whether the app may use Bluetooth, and how to ask for it. */
class Access(val granted: Boolean, val ask: () -> Unit)

sealed interface Screen : Serializable {
    data object Home : Screen { private fun readResolve(): Any = Home }
    data object Help : Screen { private fun readResolve(): Any = Help }
    data class Light(val bulbId: String) : Screen
    data class Edit(val bulbId: String?) : Screen
    data class Detect(val bulbId: String) : Screen
}

class MainActivity : ComponentActivity() {
    private var granted by mutableStateOf(false)
    private val request = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasPermission(this)
        // After two refusals Android stops asking, and only the system settings can change it
        if (!granted && !couldExplain && permissions().none(::shouldShowRequestPermissionRationale) && asked)
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        asked = true
    }
    private var asked = false
    private var couldExplain = false
    private val bluetoothSwitch = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = Lights.of(c).refresh()
    }

    private fun askPermission() {
        couldExplain = permissions().any(::shouldShowRequestPermissionRationale)
        request.launch(permissions())
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        val lights = Lights.of(this)
        setContent { AppTheme { App(lights, Access(granted, ::askPermission)) } }
        if (state == null && !hasPermission(this) && lights.bulbs.value.isNotEmpty()) askPermission()
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(bluetoothSwitch, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
    }

    override fun onResume() {
        super.onResume()
        granted = hasPermission(this)
        Lights.of(this).run { visible = true; refresh() }
    }

    override fun onPause() { super.onPause(); Lights.of(this).visible = false }

    override fun onStop() { super.onStop(); unregisterReceiver(bluetoothSwitch) }
}

@Composable
private fun App(lights: Lights, access: Access) {
    var stack by rememberSaveable { mutableStateOf(arrayListOf<Screen>(Screen.Home)) }
    val go = { s: Screen -> stack = ArrayList(stack + s) }
    val back = { stack = ArrayList(stack.dropLast(1)) }
    /** Closes the current screen and, if given, puts another one in its place. */
    val finish = { next: Screen? -> stack = ArrayList(stack.dropLast(1) + listOfNotNull(next)) }
    /** Goes back to the list and, if given, opens a screen from there. */
    val restart = { next: Screen? -> stack = ArrayList(listOfNotNull(Screen.Home, next)) }
    val bulbs by lights.bulbs.collectAsState()
    BackHandler(stack.size > 1) { back() }

    key(stack.size, stack.last()) {
        when (val s = stack.last()) {
            Screen.Home -> HomeScreen(lights, access, go)
            Screen.Help -> HelpScreen(lights, access, back)
            is Screen.Light -> bulbs.firstOrNull { it.id == s.bulbId }?.let { LightScreen(lights, it, access, back, go) }
            is Screen.Edit -> EditScreen(lights, bulbs.firstOrNull { it.id == s.bulbId }, back, go, finish) { restart(null) }
            is Screen.Detect -> bulbs.firstOrNull { it.id == s.bulbId }?.let { DetectScreen(lights, it, access, back, finish, restart) }
        }
    }
}

/** Says what keeps the app from reaching the bulbs, with the button that solves it. Empty if all is well. */
@Composable
fun Notice(lights: Lights, access: Access, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val problem by lights.problem.collectAsState()
    val context = LocalContext.current
    val text = when {
        !access.granted -> if (Build.VERSION.SDK_INT >= 31) R.string.need_nearby else R.string.need_location
        problem == Problem.BLUETOOTH_OFF -> R.string.bluetooth_off
        problem == Problem.UNSUPPORTED -> R.string.bluetooth_unsupported
        problem == Problem.SEND_FAILED -> R.string.send_failed
        else -> return
    }
    Column(modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
        if (!access.granted) PlainButton(stringResource(R.string.give_permission), color = color, onClick = access.ask)
        else if (problem == Problem.BLUETOOTH_OFF) PlainButton(stringResource(R.string.turn_on_bluetooth), color = color) {
            runCatching { context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
        }
    }
}
