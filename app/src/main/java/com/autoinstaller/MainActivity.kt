package com.autoinstaller

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

class MainActivity : Activity() {
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val blue = 0xFF1565C0.toInt()
    private val gray = 0xFF607D8B.toInt()
    private val ink = 0xFF37474F.toInt()

    private lateinit var p: SharedPreferences
    private lateinit var status: TextView
    private lateinit var conn: TextView
    private lateinit var pendingBox: LinearLayout
    private lateinit var progCard: LinearLayout
    private lateinit var progLabel: TextView
    private lateinit var progBar: ProgressBar
    private lateinit var userF: EditText
    private lateinit var searchF: EditText
    private lateinit var repoList: LinearLayout
    private lateinit var countTv: TextView
    private lateinit var tokenF: EditText
    private lateinit var portF: EditText
    private lateinit var spinner: Spinner
    private lateinit var logView: TextView
    private var res: BuildLog.Result? = null

    // Watcher-er status ba pending list bodlale UI nijei hal-nagad hobe
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { sp, key ->
        if (key == "status") runOnUiThread { status.text = sp.getString("status", "") }
        else if (key != null && key.startsWith("pending:")) runOnUiThread { refreshPending() }
    }

    // ---------- UI helpers ----------
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun bg(color: Int, r: Int = 12, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun tv(parent: ViewGroup, t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t; v.textSize = size; v.setTextColor(color)
        if (bold) v.setTypeface(v.typeface, Typeface.BOLD)
        parent.addView(v)
        return v
    }

    private fun card(parent: ViewGroup, title: String): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = bg(Color.WHITE, 16)
        c.elevation = dp(2).toFloat()
        c.setPadding(dp(16), dp(14), dp(16), dp(16))
        c.layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(14), dp(7), dp(14), dp(7)) }
        tv(c, title, 16f, 0xFF0D47A1.toInt(), true).setPadding(0, 0, 0, dp(6))
        parent.addView(c)
        return c
    }

    private fun button(parent: ViewGroup, t: String, primary: Boolean = true, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = t; b.isAllCaps = false; b.textSize = 14f; b.stateListAnimator = null
        b.setTextColor(if (primary) Color.WHITE else blue)
        val shape = bg(if (primary) blue else Color.WHITE, 12, if (primary) 0 else blue)
        b.background = RippleDrawable(ColorStateList.valueOf(if (primary) 0x44FFFFFF else 0x221565C0), shape, null)
        b.layoutParams = LinearLayout.LayoutParams(MATCH, dp(46)).apply { topMargin = dp(8) }
        b.setOnClickListener { onClick() }
        parent.addView(b)
        return b
    }

    private fun input(parent: ViewGroup, hint: String, value: String, type: Int, lines: Int = 1): EditText {
        val e = EditText(this)
        e.hint = hint; e.setText(value); e.inputType = type; e.textSize = 14f
        if (lines > 1) { e.minLines = lines; e.gravity = Gravity.TOP }
        e.background = bg(0xFFF5F7FA.toInt(), 10, 0xFFCFD8DC.toInt())
        e.setPadding(dp(12), dp(10), dp(12), dp(10))
        e.layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) }
        parent.addView(e)
        return e
    }

    // ---------- Screen ----------
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        window.statusBarColor = 0xFF0D47A1.toInt()
        p = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(0, 0, 0, dp(24))

        // হেডার
        val header = LinearLayout(this)
        header.orientation = LinearLayout.VERTICAL
        header.setPadding(dp(20), dp(22), dp(20), dp(26))
        header.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0D47A1.toInt(), 0xFF1E88E5.toInt())
        )
        tv(header, "অটো ইন্সটলার", 26f, Color.WHITE, true)
        tv(header, "GitHub-এর নতুন বিল্ড নিজে নিজে ইন্সটল হবে", 13f, 0xCCFFFFFF.toInt())
        conn = tv(header, "○ ADB সংযুক্ত নয়", 12f, Color.WHITE)
        conn.background = bg(0x33FFFFFF, 20)
        conn.setPadding(dp(12), dp(5), dp(12), dp(5))
        conn.layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(12) }
        content.addView(header)

        // অগ্রগতি (চলার সময়ই দেখা যায়)
        progCard = card(content, "অগ্রগতি")
        progLabel = tv(progCard, "", 13f, ink)
        progBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        progBar.max = 100
        progBar.progressTintList = ColorStateList.valueOf(blue)
        progBar.indeterminateTintList = ColorStateList.valueOf(blue)
        progBar.layoutParams = LinearLayout.LayoutParams(MATCH, dp(8)).apply { topMargin = dp(10) }
        progCard.addView(progBar)
        progCard.visibility = View.GONE

        // APK বাছাইয়ের অপেক্ষায় থাকা রিপো
        pendingBox = LinearLayout(this)
        pendingBox.orientation = LinearLayout.VERTICAL
        content.addView(pendingBox)

        // অবস্থা
        val cStatus = card(content, "অবস্থা")
        status = tv(cStatus, p.getString("status", null) ?: "এখনো কোনো চেক হয়নি", 13f, ink)

        // সংযোগ
        val cConn = card(content, "সংযোগ (ADB)")
        tv(cConn, "Wireless debugging চালু রেখে একবার পেয়ার করুন। পেয়ারিং কোড নোটিফিকেশনে লিখতে হয়।", 13f, gray)
        button(cConn, "পেয়ার করুন (কোড নোটিফিকেশনে)") {
            saveAll()
            Notif.ask(this, "Wireless debugging খুলে 'Pair with code' চাপুন, তারপর এখানে কোড লিখুন")
            status.text = "নোটিফিকেশনে কোড লিখুন"
        }
        val sw = Switch(this)
        sw.text = "ওয়াইফাই ছাড়া মোড (ADB পোর্ট ৫৫৫৫)"
        sw.isChecked = p.getBoolean("tcpip", false)
        sw.setPadding(0, dp(14), 0, dp(2))
        cConn.addView(sw)
        tv(cConn, "চালু করতে একবার Wireless debugging-এ সংযুক্ত থাকতে হবে। পোর্ট ৫৫৫৫ নেটওয়ার্কের অন্য ডিভাইসের জন্যও খোলা থাকে (অনুমোদন ছাড়া ঢোকা যায় না), তাই বিশ্বস্ত নেটওয়ার্কে ব্যবহার করুন। রিবুটে মোডটি বন্ধ হয়, অ্যাপ নিজেই আবার চালু করে নেয়।", 12f, gray)
        portF = input(cConn, "কানেক্ট পোর্ট (ঐচ্ছিক, অ্যাপ নিজে খুঁজে নেবে)", p.getString("port", "") ?: "",
            InputType.TYPE_CLASS_NUMBER)
        var reverting = false
        sw.setOnCheckedChangeListener { _, on ->
            if (reverting) return@setOnCheckedChangeListener
            saveAll()
            if (!on) {
                p.edit().putBoolean("tcpip", false).apply()
                status.text = "ওয়াইফাই-ছাড়া মোড বন্ধ করা হয়েছে"
                return@setOnCheckedChangeListener
            }
            status.text = "৫৫৫৫ মোড চালু করা হচ্ছে..."
            Thread {
                val a = Adb.get(this)
                val err = if (a.isConnected || a.connectWireless(this)) a.enableTcpip()
                          else "আগে Wireless debugging-এ পেয়ার করে সংযুক্ত হন"
                runOnUiThread {
                    if (err == null) {
                        p.edit().putBoolean("tcpip", true).apply()
                        status.text = "৫৫৫৫ মোড চালু হয়েছে"
                    } else {
                        reverting = true; sw.isChecked = false; reverting = false
                        status.text = err
                    }
                    refreshConn()
                }
            }.start()
        }

        // GitHub অ্যাকাউন্ট
        val cRepo = card(content, "GitHub অ্যাকাউন্ট")
        tv(cRepo, "শুধু ইউজারনেম আর টোকেন (PAT) দিন, অ্যাপ নিজেই সব রিপো খুঁজে আনবে।", 13f, gray)
        userF = input(cRepo, "GitHub ইউজারনেম", p.getString("user", "") ?: "", InputType.TYPE_CLASS_TEXT)
        tokenF = input(cRepo, "টোকেন / PAT (github_pat_...)", p.getString("token", "") ?: "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        button(cRepo, "রিপো স্ক্যান করুন") { saveAll(); scanRepos(true) }

        // রিপো বাছাই
        val cList = card(content, "রিপো বেছে নিন")
        countTv = tv(cList, "", 13f, gray)
        tv(cList, "মার্ক করা রিপোগুলোই নজরে থাকবে ও ইন্সটল হবে।", 12f, gray)
        searchF = input(cList, "রিপো খুঁজুন", "", InputType.TYPE_CLASS_TEXT)
        searchF.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { renderRepos() }
        })
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for ((t, on) in listOf("সব মার্ক" to true, "সব বাদ" to false)) {
            val bt = button(row, t, false) { markVisible(on) }
            bt.layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(2), dp(8), dp(2), 0) }
        }
        cList.addView(row)
        repoList = LinearLayout(this)
        repoList.orientation = LinearLayout.VERTICAL
        cList.addView(repoList)
        renderRepos()

        // অটো আপডেট
        val cUpd = card(content, "অটো আপডেট")
        tv(cUpd, "ওয়াচার চালু থাকলে প্রতি ~৬০ সেকেন্ডে নতুন বিল্ড খোঁজা হয়, রিবুটের পরও নিজে চালু হয়।", 13f, gray)
        button(cUpd, "ওয়াচার চালু করুন") {
            saveAll()
            p.edit().putBoolean("watch", true).apply()
            startForegroundService(Intent(this, WatchService::class.java))
            val pm = getSystemService(PowerManager::class.java)
            if (!pm.isIgnoringBatteryOptimizations(packageName))
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            status.text = "ওয়াচার চালু আছে"
        }
        button(cUpd, "ওয়াচার বন্ধ করুন", false) {
            p.edit().putBoolean("watch", false).apply()
            stopService(Intent(this, WatchService::class.java))
            status.text = "ওয়াচার বন্ধ হয়েছে"
        }
        button(cUpd, "এখনই চেক করুন", false) {
            saveAll()
            WorkManager.getInstance(this).enqueue(OneTimeWorkRequestBuilder<UpdateWorker>().build())
            status.text = "চেক করা হচ্ছে..."
        }
        val cb = CheckBox(this)
        cb.text = "সিগনেচার না মিললে আনইন্সটল করে ইন্সটল করুন (ঐ অ্যাপের সব ডেটা মুছে যাবে)"
        cb.isChecked = p.getBoolean("reinstall", false)
        cb.setPadding(0, dp(10), 0, 0)
        cb.setOnCheckedChangeListener { _, v -> p.edit().putBoolean("reinstall", v).apply() }
        cUpd.addView(cb)

        // বিল্ড লগ
        val cLog = card(content, "বিল্ড লগ (ব্যর্থ হলে)")
        tv(cLog, "যে রিপোর শেষ রান ব্যর্থ হয়েছে, তার লগ এনে কপি করুন।", 13f, gray)
        spinner = Spinner(this)
        cLog.addView(spinner)
        refreshRepos()
        button(cLog, "বিল্ড লগ আনুন") {
            saveAll()
            status.text = "লগ নামানো হচ্ছে..."
            val sel = spinner.selectedItem as? String ?: ""
            Thread {
                val r = BuildLog.fetch(this, sel)
                res = r
                runOnUiThread { status.text = r.info; logView.text = r.errors }
            }.start()
        }
        button(cLog, "কপি: এরর অংশ", false) { copy(res?.errors, "build errors") }
        button(cLog, "কপি: পুরো লগ", false) { copy(res?.full, "build log") }
        logView = tv(cLog, "", 11f, ink)
        logView.setTextIsSelectable(true)
        logView.typeface = Typeface.MONOSPACE

        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.addView(content)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        p.registerOnSharedPreferenceChangeListener(prefListener)
        Progress.listener = { s -> runOnUiThread { showProgress(s) } }
        showProgress(Progress.current)
        refreshPending()
        refreshConn()
        val hasAcct = !(p.getString("user", "")).isNullOrEmpty() || !(p.getString("token", "")).isNullOrEmpty()
        if (hasAcct && System.currentTimeMillis() - p.getLong("scanned_at", 0) > 3_600_000) scanRepos(false)
        // নোটিফিকেশনে ট্যাপ করলে সরাসরি তালিকা
        intent.getStringExtra("pick")?.let { intent.removeExtra("pick"); showPicker(it) }
    }

    override fun onPause() {
        super.onPause()
        p.unregisterOnSharedPreferenceChangeListener(prefListener)
        Progress.listener = null
    }

    // ---------- Actions ----------
    private fun saveAll() {
        p.edit().putString("user", userF.text.toString().trim())
            .putString("token", tokenF.text.toString().trim())
            .putString("port", portF.text.toString().trim()).apply()
        refreshRepos()
    }

    private fun refreshRepos() {
        val sel = spinner.selectedItem as? String
        val l = Updater.repos(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, l)
        sel?.let { s -> l.indexOf(s).takeIf { it >= 0 }?.let { spinner.setSelection(it) } }
    }

    private fun copy(t: String?, label: String) {
        if (t.isNullOrEmpty()) { Toast.makeText(this, "আগে 'বিল্ড লগ আনুন' চাপুন", Toast.LENGTH_SHORT).show(); return }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, t))
        Toast.makeText(this, "কপি হয়েছে (${t.length} অক্ষর)", Toast.LENGTH_SHORT).show()
    }

    private fun refreshConn() {
        Thread {
            val ok = try { Adb.get(this).isConnected } catch (e: Exception) { false }
            runOnUiThread { conn.text = if (ok) "● ADB সংযুক্ত" else "○ ADB সংযুক্ত নয়" }
        }.start()
    }

    private fun showProgress(s: Progress.State?) {
        if (s == null) { progCard.visibility = View.GONE; refreshConn(); return }
        progCard.visibility = View.VISIBLE
        progLabel.text = "${s.stage}\n${s.repo}" + if (s.pct >= 0) "  •  ${s.pct}%" else ""
        progBar.isIndeterminate = s.pct < 0
        if (s.pct >= 0) progBar.progress = s.pct
    }

    private fun refreshPending() {
        pendingBox.removeAllViews()
        for (repo in Updater.pendingRepos(this)) {
            val c = card(pendingBox, "কোন APK ইন্সটল করবেন?")
            tv(c, "$repo — একাধিক APK পাওয়া গেছে", 13f, gray)
            button(c, "তালিকা দেখুন ও বেছে নিন") { showPicker(repo) }
        }
    }

    private fun showPicker(repo: String) {
        val items = Updater.pendingItems(this, repo)
        if (items.isEmpty()) { refreshPending(); return }
        android.app.AlertDialog.Builder(this)
            .setTitle("$repo — ইন্সটল করার APK বেছে নিন")
            .setItems(items.toTypedArray()) { _, i ->
                status.text = "ইন্সটল শুরু হচ্ছে..."
                Thread {
                    val r = Updater.installChosen(this, repo, i)
                    runOnUiThread { status.text = r; refreshPending() }
                }.start()
            }
            .setNegativeButton("বাতিল", null).show()
    }

    // ---------- রিপো তালিকা ----------
    private fun allNames(): List<String> = (GitHub.load(this).map { it.name } + Updater.repos(this)).distinct()

    private fun visibleNames(): List<String> {
        val q = searchF.text.toString().trim().lowercase()
        return allNames().filter { q.isEmpty() || it.lowercase().contains(q) }
    }

    private fun updateCount() {
        countTv.text = "${Updater.repos(this).size}টি মার্ক করা • মোট ${allNames().size}টি রিপো"
    }

    private fun renderRepos() {
        repoList.removeAllViews()
        val sel = Updater.repos(this).toSet()
        val priv = GitHub.load(this).filter { it.priv }.map { it.name }.toSet()
        for (n in visibleNames()) {
            val cb = CheckBox(this)
            cb.text = if (n in priv) "$n  (প্রাইভেট)" else n
            cb.isChecked = n in sel
            cb.setOnCheckedChangeListener { _, on -> toggle(n, on) }
            repoList.addView(cb)
        }
        updateCount()
    }

    private fun setSelected(l: List<String>) {
        p.edit().putString("repo", l.joinToString("\n")).apply()
        refreshRepos()
        updateCount()
    }

    private fun toggle(name: String, on: Boolean) {
        val cur = Updater.repos(this).toMutableList()
        if (on) { if (name !in cur) cur.add(name) } else cur.remove(name)
        setSelected(cur)
    }

    private fun markVisible(on: Boolean) {
        val vis = visibleNames().toSet()
        val cur = Updater.repos(this).filter { it !in vis }.toMutableList()
        if (on) cur.addAll(vis)
        setSelected(cur)
        renderRepos()
    }

    private fun scanRepos(manual: Boolean) {
        val token = p.getString("token", "") ?: ""
        val user = p.getString("user", "") ?: ""
        if (manual) status.text = "রিপো স্ক্যান হচ্ছে..."
        Thread {
            val (list, err) = GitHub.scan(token, user)
            runOnUiThread {
                if (err != null) { if (manual) status.text = err }
                else {
                    GitHub.save(this, list)
                    renderRepos()
                    if (manual) status.text = "${list.size}টি রিপো পাওয়া গেছে, যেগুলো চান মার্ক করুন"
                }
            }
        }.start()
    }
}
