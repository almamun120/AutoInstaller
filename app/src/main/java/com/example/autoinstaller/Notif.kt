package com.example.autoinstaller

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon

object Notif {
    const val KEY = "code"
    private const val CH = "pair"
    private const val ID = 1

    private fun nm(ctx: Context): NotificationManager =
        ctx.getSystemService(NotificationManager::class.java).also {
            it.createNotificationChannel(NotificationChannel(CH, "পেয়ারিং", NotificationManager.IMPORTANCE_HIGH))
        }

    /** Notification-er vitore code likhar ghor (inline reply) */
    fun ask(ctx: Context, msg: String) {
        val ri = RemoteInput.Builder(KEY).setLabel("কোড (অথবা: পোর্ট কোড)").build()
        val pi = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, PairReceiver::class.java).setPackage(ctx.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        val act = Notification.Action.Builder(
            Icon.createWithResource(ctx, android.R.drawable.ic_menu_edit), "কোড লিখুন", pi
        ).addRemoteInput(ri).build()
        nm(ctx).notify(ID, Notification.Builder(ctx, CH)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("ADB পেয়ারিং").setContentText(msg)
            .setOnlyAlertOnce(true).setAutoCancel(false).addAction(act).build())
    }

    fun done(ctx: Context, msg: String) {
        nm(ctx).notify(ID, Notification.Builder(ctx, CH)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("ADB পেয়ারিং").setContentText(msg).setAutoCancel(true).build())
    }
}
