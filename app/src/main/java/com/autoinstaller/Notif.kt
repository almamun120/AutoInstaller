package com.autoinstaller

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

    private fun pid(repo: String) = 2000 + (repo.hashCode() and 0xFFF)

    /** "Kon APK install korbo?" notification: tap korle app khule list dekhay */
    fun pick(ctx: Context, repo: String, n: Int) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("pick", "APK নির্বাচন", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(
            ctx, pid(repo), Intent(ctx, MainActivity::class.java).putExtra("pick", repo),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        nm.notify(pid(repo), Notification.Builder(ctx, "pick")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("কোন APK ইন্সটল করবেন?")
            .setContentText("$repo — ${n}টি APK পাওয়া গেছে, বেছে নিন")
            .setContentIntent(pi).setAutoCancel(true).build())
    }

    fun cancelPick(ctx: Context, repo: String) =
        ctx.getSystemService(NotificationManager::class.java).cancel(pid(repo))

    /** Download/install progress notification (id 3) */
    fun progress(ctx: Context, repo: String, stage: String, pct: Int) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("progress", "অগ্রগতি", NotificationManager.IMPORTANCE_LOW))
        nm.notify(3, Notification.Builder(ctx, "progress")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(stage).setContentText(repo)
            .setProgress(100, pct.coerceAtLeast(0), pct < 0)
            .setOngoing(true).setOnlyAlertOnce(true).build())
    }

    fun clearProgress(ctx: Context) =
        ctx.getSystemService(NotificationManager::class.java).cancel(3)
}
