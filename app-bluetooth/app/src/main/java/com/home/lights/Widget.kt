package com.home.lights

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.widget.RemoteViewsCompat

/**
 * Home screen widget: a button for each bulb chosen for it. Every widget has its own choice, so there can be
 * one per room or one per bulb. If the buttons do not fit, they scroll.
 */
class Widget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = ids.forEach { draw(c, m, it) }
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, options: Bundle) = draw(c, m, id)
    override fun onDeleted(c: Context, ids: IntArray) = choices(c).edit().run { ids.forEach { remove("$it") }; apply() }

    companion object {
        private fun choices(c: Context) = c.getSharedPreferences("widgets", Context.MODE_PRIVATE)

        /** Ids of the bulbs chosen for a widget. */
        fun chosen(c: Context, id: Int): Set<String> = choices(c).getStringSet("$id", null).orEmpty()

        fun choose(c: Context, id: Int, bulbs: Set<String>) {
            choices(c).edit().putStringSet("$id", bulbs).apply()
            draw(c, AppWidgetManager.getInstance(c), id)
        }

        /** Draws every widget again. */
        fun update(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return
            m.getAppWidgetIds(ComponentName(c, Widget::class.java)).forEach { draw(c, m, it) }
        }

        private fun draw(c: Context, m: AppWidgetManager, id: Int) {
            val chosen = chosen(c, id)
            val bulbs = Lights.of(c).bulbs.value.filter { it.id in chosen }
            val size = m.getAppWidgetOptions(id)
            val columns = (size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) / 140).coerceAtLeast(1)
            val rows = (size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) / 48).coerceAtLeast(1)
            m.updateAppWidget(id, when {
                !hasPermission(c) -> fill(c, listOf(message(c, R.string.widget_open, openApp(c))), 1)
                bulbs.isEmpty() -> fill(c, listOf(message(c, R.string.widget_choose, WidgetSetup.open(c, id))), 1)
                bulbs.size <= columns * rows -> fill(c, bulbs.map { b ->
                    tile(c, b).apply { setOnClickPendingIntent(R.id.tile, if (b.detected) WidgetTap.on(c, b) else openApp(c)) }
                }, columns)
                else -> scroll(c, id, bulbs, columns)
            })
        }

        /** The tiles share all the room there is. */
        private fun fill(c: Context, tiles: List<RemoteViews>, columns: Int) = RemoteViews(c.packageName, R.layout.widget).apply {
            removeAllViews(android.R.id.background)
            for (line in tiles.chunked(columns)) {
                val row = RemoteViews(c.packageName, R.layout.widget_row)
                row.removeAllViews(R.id.row)
                line.forEach { row.addView(R.id.row, it) }
                addView(android.R.id.background, row)
            }
        }

        /** There are more tiles than room. */
        private fun scroll(c: Context, id: Int, bulbs: List<Bulb>, columns: Int) = RemoteViews(c.packageName, R.layout.widget_grid).apply {
            val items = RemoteViewsCompat.RemoteCollectionItems.Builder().setHasStableIds(true)
            bulbs.forEach { items.addItem(it.id.hashCode().toLong(), tile(c, it).apply {
                setInt(R.id.tile_content, "setMinimumHeight", (60 * c.resources.displayMetrics.density).toInt())
                setOnClickFillInIntent(R.id.tile, WidgetTap.fillIn(it))
            }) }
            setInt(R.id.grid, "setNumColumns", columns)
            setPendingIntentTemplate(R.id.grid, WidgetTap.template(c))
            RemoteViewsCompat.setRemoteAdapter(c, this, id, R.id.grid, items.build())
        }

        private fun openApp(c: Context) =
            PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

        private fun message(c: Context, text: Int, action: PendingIntent) = RemoteViews(c.packageName, R.layout.widget_tile).apply {
            setTextViewText(R.id.tile_name, c.getString(text))
            setViewVisibility(R.id.tile_button, View.GONE)
            setOnClickPendingIntent(R.id.tile, action)
        }

        /** The color of the light and a filled button say that a bulb is on. There is text only if something needs saying. */
        private fun tile(c: Context, b: Bulb) = RemoteViews(c.packageName, R.layout.widget_tile).apply {
            val lights = Lights.of(c)
            val note = when {
                !b.detected -> R.string.state_pending
                lights.problem.value == Problem.BLUETOOTH_OFF -> R.string.widget_bluetooth
                b.id in lights.pending.value -> R.string.state_sending
                b.id in lights.silent.value -> R.string.state_silent
                else -> null
            }
            setTextViewText(R.id.tile_name, b.name)
            setViewVisibility(R.id.tile_state, if (note == null) View.GONE else View.VISIBLE)
            if (note != null) setTextViewText(R.id.tile_state, c.getString(note))
            setContentDescription(R.id.tile, listOfNotNull(b.name, c.getString(if (b.on) R.string.state_on else R.string.state_off),
                note?.let(c::getString)).joinToString())

            setInt(R.id.tile_circle, "setImageAlpha", if (b.on) 255 else 30)
            if (b.on || Build.VERSION.SDK_INT < 31) {
                val background = LightColor.background(b, c.getColor(R.color.panel_off))
                val ink = LightColor.ink(background)
                setInt(R.id.tile_background, "setColorFilter", background)
                setInt(R.id.tile_circle, "setColorFilter", ink)
                setInt(R.id.tile_icon, "setColorFilter", if (b.on) background else ink)
                setTextColor(R.id.tile_name, ink); setTextColor(R.id.tile_state, ink)
            } else {
                // Set by resource, so the launcher changes them by itself between light and dark mode
                setColor(R.id.tile_background, "setColorFilter", R.color.panel_off)
                setColor(R.id.tile_circle, "setColorFilter", R.color.ink); setColor(R.id.tile_icon, "setColorFilter", R.color.ink)
                setColor(R.id.tile_name, "setTextColor", R.color.ink); setColor(R.id.tile_state, "setTextColor", R.color.ink)
            }
        }
    }
}
