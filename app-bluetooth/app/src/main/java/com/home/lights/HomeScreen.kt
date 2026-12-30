package com.home.lights

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(lights: Lights, access: Access, go: (Screen) -> Unit) {
    val bulbs by lights.bulbs.collectAsState()
    val pending by lights.pending.collectAsState()
    val silent by lights.silent.collectAsState()
    SystemBarIcons(MaterialTheme.colorScheme.onBackground)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (bulbs.isEmpty()) Empty(Modifier.weight(1f), go)
        else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.my_lights), Modifier.padding(start = 8.dp, bottom = 10.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium)
            bulbs.forEach { b ->
                key(b.id) { LightRow(b, b.id in pending, b.id in silent, access.granted, { lights.setOn(b.id, it) }) { go(Screen.Light(b.id)) } }
            }
        }
        Notice(lights, access, Modifier.padding(start = Margin, end = Margin, top = 12.dp))
        if (bulbs.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            val ready = bulbs.filter { it.detected }
            val anyOn = ready.any { it.on }
            if (ready.isNotEmpty()) BarButton(if (anyOn) R.string.turn_all_off else R.string.turn_all_on, access.granted) {
                ready.forEach { lights.setOn(it.id, !anyOn) }
            }
            Spacer(Modifier.weight(1f))
            BarButton(R.string.add) { go(Screen.Edit(null)) }
            BarButton(R.string.help) { go(Screen.Help) }
        }
    }
}

@Composable
private fun BarButton(text: Int, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, Modifier.heightIn(min = 48.dp), enabled) { Text(stringResource(text), maxLines = 1) }

/** One bulb of the list, tinted with the light it is giving. Tapping it opens its controls; the round button switches it. */
@Composable
private fun LightRow(b: Bulb, waiting: Boolean, silent: Boolean, enabled: Boolean, setOn: (Boolean) -> Unit, open: () -> Unit) {
    val target = LightColor.background(b, colorResource(R.color.panel_off).toArgb())
    val background by animateColorAsState(Color(target), tween(220), label = "row")
    val ink = Color(LightColor.ink(target))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(background).clickable(onClick = open)
        .padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).heightIn(min = 56.dp), Arrangement.Center) {
            Text(b.name, color = ink, style = MaterialTheme.typography.headlineSmall)
            Text(when {
                !b.detected -> stringResource(R.string.state_pending)
                waiting -> stringResource(R.string.state_sending)
                silent -> stringResource(R.string.state_silent)
                b.on -> stringResource(R.string.state_on_percent, LightColor.percent(b.brightness))
                else -> stringResource(R.string.state_off)
            }, color = ink, style = MaterialTheme.typography.bodyMedium)
        }
        if (b.detected) PowerIcon(b.on, waiting, ink, Color(target), 56.dp, Modifier.clip(CircleShape)
            .toggleable(b.on, enabled = enabled, role = Role.Switch, onValueChange = setOn).semantics { contentDescription = b.name })
    }
}

@Composable
private fun Empty(modifier: Modifier, go: (Screen) -> Unit) =
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Margin),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom)) {
        // The range of whites these bulbs give, as the only decoration
        Box(Modifier.fillMaxWidth().height(180.dp).clip(CircleShape).background(whites()))
        Text(stringResource(R.string.empty_title), Modifier.padding(top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.empty_text), style = MaterialTheme.typography.bodyLarge)
        MainButton(stringResource(R.string.add_bulb), Modifier.fillMaxWidth().padding(top = 8.dp)) { go(Screen.Edit(null)) }
        SecondButton(stringResource(R.string.open_guide), Modifier.fillMaxWidth()) { go(Screen.Help) }
    }
