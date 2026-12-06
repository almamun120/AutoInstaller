package com.example.autoinstaller

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.widget.*
import androidx.work.*

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        val p = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 80, 40, 40) }
        fun field(hint: String, key: String, num: Boolean = false): EditText = EditText(this).apply {
            this.hint = hint; setText(p.getString(key, "")); if (num) inputType = InputType.TYPE_CLASS_NUMBER
            root.addView(this)
        }
        fun btn(t: String, on: () -> Unit) = Button(this).apply { text = t; setOnClickListener { on() }; root.addView(this) }

        val repo = field("GitHub রিপো (owner/name)", "repo")
        val token = field("টোকেন (প্রাইভেট রিপো হলে)", "token")
        val port = field("কানেক্ট পোর্ট (ঐচ্ছিক, অ্যাপ নিজে খুঁজে নেবে)", "port", true)

        fun saveAll() = p.edit().putString("repo", repo.text.toString().trim())
            .putString("token", token.text.toString().trim()).putString("port", port.text.toString().trim()).apply()

        btn("১) পেয়ার করুন (কোড নোটিফিকেশনে লিখুন)") {
            saveAll()
            Notif.ask(this, "Wireless debugging খুলে 'Pair with code' চাপুন, তারপর এখানে কোড লিখুন")
            status.text = "নোটিফিকেশনে কোড লিখুন"
        }
        btn("২) ওয়াচার চালু করুন (সবসময়, ~৬০ সেকেন্ড)") {
            saveAll()
            p.edit().putBoolean("watch", true).apply()
            startForegroundService(Intent(this, WatchService::class.java))
            val pm = getSystemService(PowerManager::class.java)
            if (!pm.isIgnoringBatteryOptimizations(packageName))
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            status.text = "ওয়াচার চালু আছে"
        }
        btn("ওয়াচার বন্ধ করুন") {
            p.edit().putBoolean("watch", false).apply()
            stopService(Intent(this, WatchService::class.java))
            status.text = "ওয়াচার বন্ধ হয়েছে"
        }
        btn("এখনই চেক করুন") {
            saveAll()
            WorkManager.getInstance(this).enqueue(OneTimeWorkRequestBuilder<UpdateWorker>().build())
            status.text = "চেক করা হচ্ছে..."
        }
        status = TextView(this).apply { text = p.getString("status", ""); root.addView(this) }

        // --- Build log (fail hole) ---
        var res: BuildLog.Result? = null
        lateinit var logView: TextView
        fun copy(t: String?, label: String) {
            if (t.isNullOrEmpty()) { Toast.makeText(this, "আগে 'বিল্ড লগ আনুন' চাপুন", Toast.LENGTH_SHORT).show(); return }
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, t))
            Toast.makeText(this, "কপি হয়েছে (${t.length} অক্ষর)", Toast.LENGTH_SHORT).show()
        }
        btn("বিল্ড লগ আনুন (শেষ রান ব্যর্থ হলে)") {
            saveAll()
            status.text = "লগ নামানো হচ্ছে..."
            Thread {
                val r = BuildLog.fetch(this)
                res = r
                runOnUiThread { status.text = r.info; logView.text = r.errors }
            }.start()
        }
        btn("কপি: এরর অংশ") { copy(res?.errors, "build errors") }
        btn("কপি: পুরো লগ") { copy(res?.full, "build log") }
        logView = TextView(this).apply { setTextIsSelectable(true); textSize = 11f; root.addView(this) }
        setContentView(ScrollView(this).apply { addView(root) })
    }
}
