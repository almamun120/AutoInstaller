package com.example.autoinstaller

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class PairReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val txt = RemoteInput.getResultsFromIntent(i)?.getCharSequence(Notif.KEY)?.toString()?.trim() ?: return
        val pending = goAsync()
        Thread {
            try {
                val parts = txt.split(Regex("\\s+"))
                val code = parts.last()
                // "port code" dile port nibe, nahole mDNS diye pairing port khuje nibe
                val port = if (parts.size > 1) parts[0].toIntOrNull()
                           else Mdns.find(ctx, "_adb-tls-pairing._tcp.", 4000)
                if (port == null) Notif.ask(ctx, "পেয়ারিং পোর্ট পাওয়া যায়নি। 'পোর্ট কোড' আকারে লিখুন")
                else if (Adb.get(ctx).pair("127.0.0.1", port, code)) Notif.done(ctx, "পেয়ারিং সফল হয়েছে ✓")
                else Notif.ask(ctx, "পেয়ারিং হয়নি। আবার কোড লিখুন")
            } catch (e: Exception) {
                Notif.ask(ctx, "ত্রুটি: ${e.message}")
            } finally { pending.finish() }
        }.start()
    }
}
