package com.home.lights

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * Switches a bulb when its button on the widget is tapped, and stays until the bulb answers.
 *
 * It is a short foreground service, not a broadcast receiver, because Android delivers broadcasts one at a
 * time: each tap would have to wait until the bulb of the previous one had answered.
 */
class WidgetTap : Service() {
    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notification())
        val lights = Lights.of(this)
        val b = lights.find(i?.data?.schemeSpecificPart.orEmpty())
        if (b != null && hasPermission(this)) lights.setOn(b.id, !b.on)
        Widget.update(this)
        lights.whenQuiet { stopSelf(startId) }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) = stopSelf()

    /** Android asks for one. It is hardly ever seen: from version 13 it is hidden, and in 12 it takes ten seconds to appear. */
    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("widget", getString(R.string.widget_channel), NotificationManager.IMPORTANCE_MIN))
        return Notification.Builder(this, "widget").setSmallIcon(R.drawable.ic_power).setContentTitle(getString(R.string.state_sending)).build()
    }

    companion object {
        fun fillIn(b: Bulb): Intent = Intent().setData(Uri.fromParts("bulb", b.id, null))

        /** The action of a button. */
        fun on(c: Context, b: Bulb): PendingIntent = PendingIntent.getForegroundService(c, 0,
            fillIn(b).setClass(c, WidgetTap::class.java), PendingIntent.FLAG_IMMUTABLE)

        /** The action shared by the buttons of a list, which Android completes with [fillIn]. */
        fun template(c: Context): PendingIntent = PendingIntent.getForegroundService(c, 1,
            Intent(c, WidgetTap::class.java), if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
    }
}
