package com.casa.luces

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import android.widget.Toast

/** Widget con las dos luces: un toque enciende o apaga. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = pintar(c)

    override fun onReceive(c: Context, i: Intent) {
        if (i.action != TOCAR) return super.onReceive(c, i)
        val luces = Luces.de(c)
        val id = i.data?.schemeSpecificPart ?: return
        val b = luces.bombillas.value.firstOrNull { it.id == id } ?: return
        luces.encender(id, !b.encendida)
        luces.aviso.value?.let { Toast.makeText(c, it, Toast.LENGTH_LONG).show() }
        // El anuncio dura unos segundos: se mantiene vivo el proceso hasta que termine
        val fin = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({ fin.finish() }, Luces.DURACION + 300L)
    }

    companion object {
        private const val TOCAR = "com.casa.luces.TOCAR"
        private val huecos = listOf(
            Hueco("lampara", R.id.zona1, R.id.fondo1, R.id.icono1, R.id.nombre1, R.id.estado1),
            Hueco("techo", R.id.zona2, R.id.fondo2, R.id.icono2, R.id.nombre2, R.id.estado2))

        private class Hueco(val id: String, val zona: Int, val fondo: Int, val icono: Int, val nombre: Int, val estado: Int)

        fun pintar(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return
            val ids = m.getAppWidgetIds(ComponentName(c, Widget::class.java))
            if (ids.isEmpty()) return
            val v = RemoteViews(c.packageName, R.layout.widget)
            val abrir = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            for (h in huecos) {
                val b = Luces.de(c).de(h.id)
                val listo = b.nodo != 0 && conPermiso(c)
                v.setTextViewText(h.nombre, b.nombre)
                v.setTextViewText(h.estado, when { b.nodo == 0 -> "Sin detectar"; !listo -> "Abre la app"; b.encendida -> "Encendida"; else -> "Apagada" })
                if (b.encendida) {
                    val f = Luz.fondo(b, c.getColor(R.color.apagada)); val t = Luz.tinta(f)
                    v.setInt(h.fondo, "setColorFilter", f); v.setInt(h.icono, "setColorFilter", t)
                    v.setTextColor(h.nombre, t); v.setTextColor(h.estado, t)
                } else if (Build.VERSION.SDK_INT >= 31) {
                    // Por recurso: así cambia solo cuando el móvil pasa a modo oscuro
                    v.setColor(h.fondo, "setColorFilter", R.color.apagada); v.setColor(h.icono, "setColorFilter", R.color.tinta)
                    v.setColor(h.nombre, "setTextColor", R.color.tinta); v.setColor(h.estado, "setTextColor", R.color.tinta)
                } else {
                    val t = c.getColor(R.color.tinta)
                    v.setInt(h.fondo, "setColorFilter", c.getColor(R.color.apagada)); v.setInt(h.icono, "setColorFilter", t)
                    v.setTextColor(h.nombre, t); v.setTextColor(h.estado, t)
                }
                val tocar = Intent(c, Widget::class.java).setAction(TOCAR).setData(Uri.fromParts("luz", h.id, null))
                v.setOnClickPendingIntent(h.zona, if (listo)
                    PendingIntent.getBroadcast(c, 0, tocar, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) else abrir)
            }
            m.updateAppWidget(ids, v)
        }
    }
}
