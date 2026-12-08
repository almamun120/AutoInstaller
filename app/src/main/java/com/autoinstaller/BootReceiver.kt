package com.autoinstaller

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (c.getSharedPreferences("cfg", Context.MODE_PRIVATE).getBoolean("watch", false))
            try { c.startForegroundService(Intent(c, WatchService::class.java)) } catch (ignored: Exception) {}
    }
}
