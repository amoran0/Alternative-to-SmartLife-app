package com.home.lights

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** The controls of one bulb. The whole screen takes the color of its light, and the controls stay within reach of the thumb. */
@Composable
fun LightScreen(lights: Lights, b: Bulb, access: Access, onBack: () -> Unit, go: (Screen) -> Unit) {
    val pending by lights.pending.collectAsState()
    val silent by lights.silent.collectAsState()
    val waiting = b.id in pending
    // The sliders follow the finger. Once the bulb answers, or fails to, they show what it really has
    var brightness by remember { mutableIntStateOf(b.brightness) }
    var tone by remember { mutableIntStateOf(b.tone) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(dragging, waiting, b.brightness, b.tone) {
        if (!dragging && !waiting) { brightness = b.brightness; tone = b.tone }
    }
    val target = LightColor.background(b.copy(brightness = brightness, tone = tone), colorResource(R.color.panel_off).toArgb())
    val background by animateColorAsState(Color(target), tween(220), label = "light")
    val ink = Color(LightColor.ink(target))
    SystemBarIcons(ink)
    CompositionLocalProvider(LocalContentColor provides ink) {
        Column(Modifier.fillMaxSize().background(background).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.SpaceBetween) {
                IconButton(onBack, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                IconButton({ go(Screen.Edit(b.id)) }, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.edit_bulb, b.name)) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState(), reverseScrolling = true).padding(horizontal = Margin).padding(bottom = 32.dp),
                Arrangement.spacedBy(24.dp, Alignment.Bottom)) {
                // Messages go above, so that the controls never move under the finger
                Notice(lights, access, color = ink)
                if (b.id in silent) Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(stringResource(R.string.silent_text), style = MaterialTheme.typography.bodyMedium)
                    PlainButton(stringResource(R.string.help), color = ink) { go(Screen.Help) }
                }
                val toggle = if (b.detected) Modifier.clip(RoundedCornerShape(12.dp, 40.dp, 40.dp, 12.dp)).toggleable(b.on, enabled = access.granted, role = Role.Switch) { lights.setOn(b.id, it) } else Modifier
                Row(Modifier.fillMaxWidth().then(toggle), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(b.name, style = MaterialTheme.typography.headlineMedium)
                        Text(stringResource(when {
                            !b.detected -> R.string.state_pending
                            waiting -> R.string.state_sending
                            b.id in silent -> R.string.state_silent
                            b.on -> R.string.state_on
                            else -> R.string.state_off
                        }),
                            style = MaterialTheme.typography.bodyLarge)
                    }
                    if (b.detected) PowerIcon(b.on, waiting, ink, Color(target), 80.dp)
                }
                if (b.detected) {
                    Slider(stringResource(R.string.tone), stringResource(LightColor.toneName(tone)), tone / 1000f, ink, access.granted, whites = true) { v, released ->
                        dragging = !released; tone = (v * 1000).toInt(); lights.adjust(b.id, brightness, tone)
                    }
                    Slider(stringResource(R.string.brightness), stringResource(R.string.percent, LightColor.percent(brightness)), (brightness - 10) / 990f, ink, access.granted, whites = false) { v, released ->
                        dragging = !released; brightness = 10 + (v * 990).toInt(); lights.adjust(b.id, brightness, tone)
                    }
                } else {
                    Text(stringResource(R.string.pending_text), style = MaterialTheme.typography.bodyLarge)
                    MainButton(stringResource(R.string.detect), Modifier.fillMaxWidth(), access.granted, ink, Color(target)) { go(Screen.Detect(b.id)) }
                }
            }
        }
    }
}

private val SliderHeight = 64.dp

/** Wide bar to drag or tap. With [whites] it shows the tones from warm to cool; without, it fills up like a level. */
@Composable
private fun Slider(title: String, value: String, position: Float, ink: Color, enabled: Boolean, whites: Boolean, onChange: (Float, Boolean) -> Unit) {
    val change by rememberUpdatedState(onChange)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
        Canvas(Modifier.fillMaxWidth().height(SliderHeight)
            .semantics {
                contentDescription = title; stateDescription = value
                progressBarRangeInfo = ProgressBarRangeInfo(position, 0f..1f, 0)
                if (enabled) setProgress { v -> change(v.coerceIn(0f, 1f), true); true }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val edge = size.height / 2f
                fun at(x: Float) = ((x - edge) / (size.width - 2 * edge)).coerceIn(0f, 1f)
                awaitEachGesture {
                    val finger = awaitFirstDown()
                    var last = finger.position.x
                    val start = awaitHorizontalTouchSlopOrCancellation(finger.id) { c, _ -> c.consume(); last = c.position.x }
                    if (start == null) {
                        // A tap counts only if the finger was lifted here; otherwise it was a scroll
                        if (currentEvent.changes.all { !it.pressed && !it.isConsumed }) change(at(last), true)
                    } else {
                        var sent = SystemClock.uptimeMillis()
                        change(at(last), false)
                        horizontalDrag(start.id) { c ->
                            c.consume(); last = c.position.x
                            // Each order uses up one counter value and needs some time on air
                            val now = SystemClock.uptimeMillis()
                            if (now - sent >= 350) { sent = now; change(at(last), false) }
                        }
                        change(at(last), true)
                    }
                }
            }) {
            val r = size.height / 2
            val x = r + (size.width - 2 * r) * position
            val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }
            clipPath(shape) {
                if (whites) drawRect(whites(r, size.width - r))
                else {
                    drawRect(ink.copy(alpha = .14f))
                    drawRoundRect(ink, size = Size(x + r, size.height), cornerRadius = CornerRadius(r))
                }
            }
            if (whites) {
                drawPath(shape, ink.copy(alpha = .4f), style = Stroke(1.5.dp.toPx()))
                drawCircle(Color(0xFF14181D), r - 5.dp.toPx(), Offset(x, r))
                drawCircle(Color(LightColor.ofTone((position * 1000).toInt())), r - 9.dp.toPx(), Offset(x, r))
            }
        }
    }
}
