package com.autoinstaller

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
    private lateinit var pendingBox: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        val p = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 80, 40, 40) }
        pendingBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(pendingBox)
        fun field(hint: String, key: String, num: Boolean = false, multi: Boolean = false): EditText = EditText(this).apply {
            this.hint = hint; setText(p.getString(key, "")); if (num) inputType = InputType.TYPE_CLASS_NUMBER
            if (multi) { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; minLines = 3; gravity = android.view.Gravity.TOP }
            root.addView(this)
        }
        fun btn(t: String, on: () -> Unit) = Button(this).apply { text = t; setOnClickListener { on() }; root.addView(this) }

        val repo = field("রিপো তালিকা — প্রতি লাইনে একটি (যেমন: myname/myapp)", "repo", multi = true)
        val token = field("টোকেন (github_pat_...) — সব রিপোর জন্য একটাই", "token")
        val port = field("কানেক্ট পোর্ট (ঐচ্ছিক, অ্যাপ নিজে খুঁজে নেবে)", "port", true)

        CheckBox(this).apply {
            text = "সিগনেচার না মিললে আনইন্সটল করে ইন্সটল করুন (ঐ অ্যাপের সব ডেটা মুছে যাবে)"
            isChecked = p.getBoolean("reinstall", false)
            setOnCheckedChangeListener { _, v -> p.edit().putBoolean("reinstall", v).apply() }
            root.addView(this)
        }
        val spinner = Spinner(this)
        fun refreshRepos() {
            val sel = spinner.selectedItem as? String
            val l = Updater.repos(this)
            spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, l)
            sel?.let { s -> l.indexOf(s).takeIf { it >= 0 }?.let { spinner.setSelection(it) } }
        }
        fun saveAll() = p.edit().putString("repo", repo.text.toString().trim())
            .putString("token", token.text.toString().trim()).putString("port", port.text.toString().trim()).apply().also { refreshRepos() }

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
        TextView(this).apply { text = "বিল্ড লগের জন্য রিপো বেছে নিন"; root.addView(this) }
        refreshRepos()
        root.addView(spinner)
        btn("বিল্ড লগ আনুন (শেষ রান ব্যর্থ হলে)") {
            saveAll()
            status.text = "লগ নামানো হচ্ছে..."
            val sel = spinner.selectedItem as? String ?: ""
            Thread {
                val r = BuildLog.fetch(this, sel)
                res = r
                runOnUiThread { status.text = r.info; logView.text = r.errors }
            }.start()
        }
        btn("কপি: এরর অংশ") { copy(res?.errors, "build errors") }
        btn("কপি: পুরো লগ") { copy(res?.full, "build log") }
        logView = TextView(this).apply { setTextIsSelectable(true); textSize = 11f; root.addView(this) }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    /** Je repo-te APK bachai baki, tar jonno button */
    private fun refreshPending() {
        pendingBox.removeAllViews()
        for (repo in Updater.pendingRepos(this)) {
            Button(this).apply {
                text = "$repo — কোন APK ইন্সটল করবেন? বেছে নিন"
                setOnClickListener { showPicker(repo) }
                pendingBox.addView(this)
            }
        }
    }

    private fun showPicker(repo: String) {
        val items = Updater.pendingItems(this, repo)
        if (items.isEmpty()) { refreshPending(); return }
        android.app.AlertDialog.Builder(this)
            .setTitle("$repo — ইন্সটল করার APK বেছে নিন")
            .setItems(items.toTypedArray()) { _, i ->
                status.text = "ইন্সটল চলছে..."
                Thread {
                    val r = Updater.installChosen(this, repo, i)
                    runOnUiThread { status.text = r; refreshPending() }
                }.start()
            }
            .setNegativeButton("বাতিল", null).show()
    }

    override fun onResume() {
        super.onResume()
        refreshPending()
        // Notification tap korle shorashori list
        intent.getStringExtra("pick")?.let { intent.removeExtra("pick"); showPicker(it) }
    }
}
