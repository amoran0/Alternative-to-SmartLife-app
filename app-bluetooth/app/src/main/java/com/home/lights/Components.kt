package com.home.lights

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** Margin and button height shared by every screen. */
val Margin = 24.dp
val ControlHeight = 52.dp

/** Neutral on purpose: the only color in the app is the light of the bulbs. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val base = colorResource(R.color.base); val ink = colorResource(R.color.ink); val panel = colorResource(R.color.panel_off)
    val scheme = (if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()).copy(
        primary = ink, onPrimary = base, background = base, onBackground = ink, surface = base, onSurface = ink,
        surfaceContainerHigh = panel, onSurfaceVariant = ink.copy(alpha = .78f), outline = ink.copy(alpha = .5f),
        error = colorResource(R.color.error))
    val type = Typography(
        headlineMedium = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
        headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 25.sp),
        bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
        bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
        labelLarge = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium))
    MaterialTheme(scheme, typography = type) {
        Surface(color = base, contentColor = ink, content = content)
    }
}

/** Makes the icons of the system bars dark or light, to match the [ink] of what is under them. */
@Composable
fun SystemBarIcons(ink: Color) {
    val view = LocalView.current
    val dark = ink.luminance() < .5f
    SideEffect {
        (view.context as? Activity)?.let {
            val bars = WindowCompat.getInsetsController(it.window, view)
            bars.isAppearanceLightStatusBars = dark; bars.isAppearanceLightNavigationBars = dark
        }
    }
}

/** Every screen except the home screen: a way back, a title and content that scrolls. What is in [bottom] is always in sight. */
@Composable
fun Page(title: String, onBack: () -> Unit, bottom: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    SystemBarIcons(MaterialTheme.colorScheme.onBackground)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        IconButton(onBack, Modifier.padding(start = 12.dp, top = 4.dp).size(48.dp)) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin).padding(top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            content()
        }
        bottom()
    }
}

@Composable
fun Section(title: String) =
    Text(title, Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

/** Whites that these bulbs can give, from warm to cool. */
fun whites(startX: Float = 0f, endX: Float = Float.POSITIVE_INFINITY) =
    Brush.horizontalGradient(listOf(0, 350, 650, 1000).map { Color(LightColor.ofTone(it)) }, startX, endX)

/** Round on/off button: filled when the light is on, with a turning ring while [waiting] for the bulb. The caller decides what a tap does. */
@Composable
fun PowerIcon(on: Boolean, waiting: Boolean, ink: Color, background: Color, size: Dp, modifier: Modifier = Modifier) =
    Box(modifier.size(size).clip(CircleShape).background(if (on) ink else ink.copy(alpha = .12f)), Alignment.Center) {
        Icon(painterResource(R.drawable.ic_power), null, Modifier.size(size * .44f), if (on) background else ink)
        if (waiting) CircularProgressIndicator(Modifier.size(size * .84f).clearAndSetSemantics {}, if (on) background else ink, 3.dp)
    }

/** The main action of a screen. On a lit panel, pass the colors of that panel. */
@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true,
               color: Color = MaterialTheme.colorScheme.primary, textColor: Color = MaterialTheme.colorScheme.onPrimary, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = ControlHeight), enabled, CircleShape,
        ButtonDefaults.buttonColors(containerColor = color, contentColor = textColor),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp)) { Text(text) }

@Composable
fun SecondButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier.heightIn(min = ControlHeight), enabled, CircleShape,
        ButtonDefaults.outlinedButtonColors(contentColor = color), border = BorderStroke(1.5.dp, color.copy(alpha = .5f)),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp)) { Text(text) }

/** A quiet action. It is shifted so that its text lines up with the margin. */
@Composable
fun PlainButton(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) =
    TextButton(onClick, modifier.offset(x = (-12).dp).heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = color)) { Text(text, textDecoration = TextDecoration.Underline) }

@Composable
fun Field(label: String, value: String, help: String?, error: String?, keyboard: KeyboardOptions, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge, isError = error != null, keyboardOptions = keyboard, shape = RoundedCornerShape(14.dp),
        supportingText = (error ?: help)?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } })
