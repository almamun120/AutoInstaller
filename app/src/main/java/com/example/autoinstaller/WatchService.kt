package com.example.autoinstaller

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Persistent notification soho foreground service: protit ~60 sec-e GitHub check kore. */
class WatchService : Service() {
    @Volatile private var running = false

    override fun onBind(i: Intent?): IBinder? = null

    private fun build(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("watch", "আপডেট ওয়াচার", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "watch")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("অটো ইন্সটলার চলছে").setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setOngoing(true).build()
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val n = build("শুরু হচ্ছে...")
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        if (!running) {
            running = true
            Thread {
                val nm = getSystemService(NotificationManager::class.java)
                while (running) {
                    val s = Updater.check(this)
                    nm.notify(1, build(s))
                    try { Thread.sleep(60_000) } catch (_: InterruptedException) {}
                }
            }.start()
        }
        return START_STICKY
    }

    override fun onDestroy() { running = false }
}
