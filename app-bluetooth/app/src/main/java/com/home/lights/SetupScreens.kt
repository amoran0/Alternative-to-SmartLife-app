package com.home.lights

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.util.UUID

/** Adds a bulb, or edits one when [bulb] is given. */
@Composable
fun EditScreen(lights: Lights, bulb: Bulb?, onBack: () -> Unit, go: (Screen) -> Unit, finish: (Screen?) -> Unit, onDeleted: () -> Unit) {
    fun hex(n: Int) = if (n == 0) "" else "%04x".format(n)
    var name by rememberSaveable { mutableStateOf(bulb?.name.orEmpty()) }
    var localKey by rememberSaveable { mutableStateOf(bulb?.localKey.orEmpty()) }
    var mac by rememberSaveable { mutableStateOf(bulb?.mac.orEmpty()) }
    var meshKey by rememberSaveable { mutableStateOf(bulb?.meshKey.orEmpty()) }
    var node by rememberSaveable { mutableStateOf(hex(bulb?.node ?: 0)) }
    var sender by rememberSaveable { mutableStateOf(hex(bulb?.sender ?: 0)) }
    var showMesh by rememberSaveable { mutableStateOf(false) }
    var checked by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val id = rememberSaveable { bulb?.id ?: UUID.randomUUID().toString() }

    val okKey = Input.localKey(localKey); val okMac = Input.mac(mac); val okMesh = Input.meshKey(meshKey)
    val okNode = Input.hex16(node, 0x7FFF); val okSender = Input.hex16(sender)
    val result = if (name.isBlank() || okKey == null || okMac == null || okMesh == null || okNode == null || okSender == null) null
        else lights.withHome((bulb ?: Bulb(id, "", "")).copy(name = name.trim(), localKey = okKey, mac = okMac, meshKey = okMesh, node = okNode, sender = okSender))

    fun save(detect: Boolean) {
        checked = true
        if (okMesh == null || okNode == null || okSender == null) showMesh = true
        val b = result ?: return
        lights.save(b)
        finish(if (detect || !b.detected) Screen.Detect(b.id) else null)
    }

    @Composable fun error(bad: Boolean, text: Int) = if (checked && bad) stringResource(text) else null
    // Password type keeps the keyboard from learning or correcting the keys; the text stays visible
    val code = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Next)

    Page(stringResource(if (bulb == null) R.string.add_bulb else R.string.edit_title), onBack) {
        Field(stringResource(R.string.name), name, null, error(name.isBlank(), R.string.name_error),
            KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next)) { name = it }
        Field(stringResource(R.string.local_key), localKey, stringResource(R.string.local_key_help), error(okKey == null, R.string.local_key_error), code) { localKey = it }
        Field(stringResource(R.string.mac), mac, stringResource(R.string.mac_help), error(okMac == null, R.string.mac_error), code) { mac = it }
        if (showMesh) {
            Section(stringResource(R.string.mesh_title))
            Text(stringResource(R.string.mesh_text), style = MaterialTheme.typography.bodyMedium)
            Field(stringResource(R.string.mesh_key), meshKey, stringResource(R.string.mesh_key_help), error(okMesh == null, R.string.mesh_key_error), code) { meshKey = it }
            Field(stringResource(R.string.node), node, stringResource(R.string.node_help), error(okNode == null, R.string.node_error), code) { node = it }
            Field(stringResource(R.string.sender), sender, stringResource(R.string.sender_help), error(okSender == null, R.string.sender_error), code) { sender = it }
        } else Column {
            PlainButton(stringResource(R.string.open_guide)) { go(Screen.Help) }
            PlainButton(stringResource(if (bulb == null) R.string.mesh_show else R.string.mesh_title)) { showMesh = true }
        }
        MainButton(stringResource(if (result?.detected == true) R.string.save else R.string.save_and_detect), Modifier.fillMaxWidth()) { save(false) }
        if (bulb != null) {
            if (result?.detected == true) SecondButton(stringResource(R.string.detect_again), Modifier.fillMaxWidth()) { save(true) }
            PlainButton(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) { deleting = true }
        }
    }
    if (deleting && bulb != null) AlertDialog({ deleting = false },
        title = { Text(stringResource(R.string.delete_title, bulb.name)) }, text = { Text(stringResource(R.string.delete_text)) },
        confirmButton = {
            TextButton({ deleting = false; onDeleted(); lights.delete(bulb.id) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.delete))
            }
        },
        dismissButton = { TextButton({ deleting = false }) { Text(stringResource(R.string.cancel)) } })
}

/** Listens for the bulb while it is on screen. */
@Composable
fun DetectScreen(lights: Lights, bulb: Bulb, access: Access, onBack: () -> Unit, finish: (Screen?) -> Unit, restart: (Screen?) -> Unit) {
    val detection by lights.detection.collectAsState()
    val problem by lights.problem.collectAsState()
    var done by rememberSaveable { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val automatic = remember { bulb.mac.isNotEmpty() && lights.withHome(bulb).meshKey.isNotEmpty() }
    if (detection?.bulbId == bulb.id && detection?.done == true) done = true

    // Bluetooth being switched on also starts a new attempt
    if (!done && access.granted) LifecycleResumeEffect(attempt, problem == Problem.BLUETOOTH_OFF) {
        lights.startDetection(bulb.id)
        onPauseOrDispose { lights.stopDetection() }
    }
    // The person is busy with the other phone, so keep this one awake
    val view = LocalView.current
    DisposableEffect(done) { view.keepScreenOn = !done; onDispose { view.keepScreenOn = false } }

    if (done) return Page(stringResource(R.string.detect_done, bulb.name), { restart(null) }) {
        Text(stringResource(R.string.detect_done_text), style = MaterialTheme.typography.bodyLarge)
        MainButton(stringResource(R.string.control_now), Modifier.fillMaxWidth().padding(top = 8.dp)) { restart(Screen.Light(bulb.id)) }
    }
    Page(stringResource(R.string.detect_title, bulb.name), onBack) {
        Text(stringResource(R.string.detect_near), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(if (automatic) R.string.detect_auto else R.string.detect_first), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(if (automatic) R.string.detect_auto_else else R.string.detect_first_why), style = MaterialTheme.typography.bodyMedium)
        Notice(lights, access)
        if (detection?.failed == true) {
            Text(stringResource(R.string.detect_failed), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
            MainButton(stringResource(R.string.try_again)) { attempt++ }
        } else detection?.let { d ->
            val wrong = d.hint == Learner.Hint.WRONG_KEY
            Row(Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                if (!wrong) CircularProgressIndicator(Modifier.size(28.dp).clearAndSetSemantics {}, strokeWidth = 3.dp)
                Text(stringResource(when (d.hint) {
                    Learner.Hint.LISTENING -> R.string.hint_listening
                    Learner.Hint.HEARD_ON -> R.string.hint_heard_on
                    Learner.Hint.HEARD_OFF -> R.string.hint_heard_off
                    Learner.Hint.WRONG_KEY -> R.string.hint_wrong_key
                }), style = if (wrong) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
                    color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
        }
        SecondButton(stringResource(R.string.edit_details)) { finish(Screen.Edit(bulb.id)) }
    }
}

/** What to do when a light does not respond, and the installation guide. */
@Composable
fun HelpScreen(lights: Lights, access: Access, onBack: () -> Unit) {
    val context = LocalContext.current
    val bulbs by lights.bulbs.collectAsState()
    var sent by rememberSaveable { mutableStateOf(false) }
    @Composable fun body(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)

    Page(stringResource(R.string.help), onBack) {
        if (bulbs.any { it.detected }) {
            Section(stringResource(R.string.retry_title))
            body(R.string.retry_text)
            Notice(lights, access)
            MainButton(stringResource(R.string.retry), enabled = access.granted) { lights.retry(); sent = lights.problem.value == null }
            if (sent) Text(stringResource(R.string.retry_done), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(R.string.guide_title), Modifier.padding(top = 20.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Section(stringResource(R.string.guide_needs_title))
        body(R.string.guide_needs)
        Section(stringResource(R.string.guide_shortcut_title))
        body(R.string.guide_shortcut)
        steps.forEachIndexed { i, (title, text) ->
            Row(Modifier.padding(top = 12.dp)) {
                Text("${i + 1}", Modifier.width(32.dp), style = MaterialTheme.typography.titleMedium)
                Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    body(text)
                    if (text == R.string.guide_2) SecondButton(stringResource(R.string.guide_2_button)) {
                        // Opening the browser does not need the internet permission
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(context.getString(R.string.tuya_url)))) }
                    }
                }
            }
        }
        Section(stringResource(R.string.guide_notes_title))
        body(R.string.guide_notes)
    }
}

private val steps = listOf(
    R.string.guide_1_title to R.string.guide_1, R.string.guide_2_title to R.string.guide_2, R.string.guide_3_title to R.string.guide_3,
    R.string.guide_4_title to R.string.guide_4, R.string.guide_5_title to R.string.guide_5, R.string.guide_6_title to R.string.guide_6)
