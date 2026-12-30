package com.casa.luces

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import android.widget.Toast

/** Home screen widget: one tile per bulb, one tap to turn it on or off. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = update(c)
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, options: Bundle) = update(c)

    override fun onReceive(c: Context, i: Intent) {
        if (i.action != TOGGLE) return super.onReceive(c, i)
        val lights = Lights.of(c)
        val b = lights.find(i.data?.schemeSpecificPart ?: return) ?: return update(c)
        lights.setOn(b.id, !b.on)
        val problem = when (lights.problem.value) {
            Problem.BLUETOOTH_OFF -> R.string.bluetooth_off
            Problem.UNSUPPORTED -> R.string.bluetooth_unsupported
            Problem.SEND_FAILED -> R.string.send_failed
            null -> null
        }
        if (problem != null) Toast.makeText(c, problem, Toast.LENGTH_LONG).show()
        // Keep the process alive until the bulb answers, or until it is clear that it will not
        val result = goAsync()
        var open = true
        val finish = { if (open) { open = false; result.finish() } }
        lights.whenIdle {
            if (b.id in lights.silent.value) Toast.makeText(c, c.getString(R.string.silent_toast, b.name), Toast.LENGTH_LONG).show()
            finish()
        }
        Handler(Looper.getMainLooper()).postDelayed(finish, 9_000)
    }

    companion object {
        private const val TOGGLE = "com.casa.luces.TOGGLE"

        fun update(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return
            for (id in m.getAppWidgetIds(ComponentName(c, Widget::class.java))) {
                val size = m.getAppWidgetOptions(id)
                val columns = if (size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250) >= 220) 2 else 1
                val rows = (size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 56) / 56).coerceAtLeast(1)
                val root = RemoteViews(c.packageName, R.layout.widget)
                root.removeAllViews(android.R.id.background)
                // As many bulbs as fit; making the widget taller shows more
                val tiles = Lights.of(c).bulbs.value.take(columns * rows).map { tile(c, it) }.ifEmpty { listOf(emptyTile(c)) }
                for (line in tiles.chunked(columns)) {
                    val row = RemoteViews(c.packageName, R.layout.widget_row)
                    row.removeAllViews(R.id.row)
                    line.forEach { row.addView(R.id.row, it) }
                    root.addView(android.R.id.background, row)
                }
                m.updateAppWidget(id, root)
            }
        }

        private fun openApp(c: Context) =
            PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

        private fun emptyTile(c: Context) = RemoteViews(c.packageName, R.layout.widget_tile).apply {
            setTextViewText(R.id.tile_name, c.getString(R.string.add_bulb))
            setTextViewText(R.id.tile_state, c.getString(R.string.widget_open))
            setOnClickPendingIntent(R.id.tile, openApp(c))
        }

        private fun tile(c: Context, b: Bulb) = RemoteViews(c.packageName, R.layout.widget_tile).apply {
            val ready = b.detected && hasPermission(c)
            setTextViewText(R.id.tile_name, b.name)
            setTextViewText(R.id.tile_state, c.getString(when {
                !b.detected -> R.string.state_pending
                !ready -> R.string.widget_open
                b.id in Lights.of(c).pending.value -> R.string.state_sending
                b.id in Lights.of(c).silent.value -> R.string.state_silent
                b.on -> R.string.state_on
                else -> R.string.state_off
            }))
            if (b.on && ready) {
                val background = LightColor.background(b, c.getColor(R.color.panel_off)); val ink = LightColor.ink(background)
                setInt(R.id.tile_background, "setColorFilter", background); setInt(R.id.tile_icon, "setColorFilter", ink)
                setTextColor(R.id.tile_name, ink); setTextColor(R.id.tile_state, ink)
            } else if (Build.VERSION.SDK_INT >= 31) {
                // Set by resource, so the launcher changes them by itself between light and dark mode
                setColor(R.id.tile_background, "setColorFilter", R.color.panel_off); setColor(R.id.tile_icon, "setColorFilter", R.color.ink)
                setColor(R.id.tile_name, "setTextColor", R.color.ink); setColor(R.id.tile_state, "setTextColor", R.color.ink)
            } else {
                val ink = c.getColor(R.color.ink)
                setInt(R.id.tile_background, "setColorFilter", c.getColor(R.color.panel_off)); setInt(R.id.tile_icon, "setColorFilter", ink)
                setTextColor(R.id.tile_name, ink); setTextColor(R.id.tile_state, ink)
            }
            val toggle = Intent(c, Widget::class.java).setAction(TOGGLE).setData(Uri.fromParts("bulb", b.id, null))
            setOnClickPendingIntent(R.id.tile, if (ready)
                PendingIntent.getBroadcast(c, 0, toggle, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) else openApp(c))
        }
    }
}
