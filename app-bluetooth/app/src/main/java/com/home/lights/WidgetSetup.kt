package com.home.lights

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Chooses the bulbs of one widget. Android opens it when the widget is placed and from the widget's own settings. */
class WidgetSetup : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        // Leaving without saving means that a new widget is not placed
        setResult(RESULT_CANCELED, result)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        enableEdgeToEdge()
        setContent {
            AppTheme {
                val bulbs by Lights.of(this).bulbs.collectAsState()
                Choose(bulbs, Widget.chosen(this, id), ::finish, { startActivity(Intent(this, MainActivity::class.java)) }) {
                    Widget.choose(this, id, it)
                    setResult(RESULT_OK, result)
                    finish()
                }
            }
        }
    }

    companion object {
        /** Opens the choice of a widget that is already placed. The data keeps the intents of different widgets apart. */
        fun open(c: Context, id: Int): PendingIntent = PendingIntent.getActivity(c, 0,
            Intent(c, WidgetSetup::class.java).setData(Uri.fromParts("widget", "$id", null)).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

@Composable
private fun Choose(bulbs: List<Bulb>, before: Set<String>, back: () -> Unit, openApp: () -> Unit, save: (Set<String>) -> Unit) {
    val ready = bulbs.filter { it.detected }
    var chosen by rememberSaveable { mutableStateOf(HashSet(before.ifEmpty { ready.singleOrNull()?.let { setOf(it.id) }.orEmpty() })) }
    val valid = ready.map { it.id }.filter { it in chosen }.toSet()

    Page(stringResource(R.string.widget_title), back, bottom = {
        val button = Modifier.fillMaxWidth().padding(horizontal = Margin, vertical = 12.dp)
        if (ready.isEmpty()) MainButton(stringResource(R.string.widget_open), button, onClick = openApp)
        else MainButton(stringResource(R.string.save), button, enabled = valid.isNotEmpty()) { save(valid) }
    }) {
        Text(stringResource(if (ready.isEmpty()) R.string.widget_none else R.string.widget_text), style = MaterialTheme.typography.bodyLarge)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            bulbs.forEach { b ->
                key(b.id) {
                    BulbOption(b, b.id in valid) { on -> chosen = HashSet(if (on) chosen + b.id else chosen - b.id) }
                }
            }
        }
    }
}

@Composable
private fun BulbOption(b: Bulb, chosen: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .toggleable(chosen, enabled = b.detected, role = Role.Checkbox, onValueChange = onChange)
        .heightIn(min = 64.dp).padding(start = 20.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(b.name, style = MaterialTheme.typography.titleMedium)
            if (!b.detected) Text(stringResource(R.string.state_pending), style = MaterialTheme.typography.bodyMedium)
        }
        Checkbox(chosen, null, enabled = b.detected)
    }
