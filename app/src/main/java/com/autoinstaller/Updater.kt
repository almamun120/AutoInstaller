package com.autoinstaller

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

class UpdateWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result { Updater.check(applicationContext); return Result.success() }
}

object Updater {
    private class Apk(val name: String, val file: File)
    private class Latest(val version: String, val etagKey: String, val etag: String, val download: () -> List<Apk>)
    private class Probe(val latest: Latest? = null, val msg: String? = null) // dutoi null = ei source-e kichu nai

    fun open(url: String, token: String, octet: Boolean): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.setRequestProperty("Accept", if (octet) "application/octet-stream" else "application/vnd.github+json")
        if (token.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $token")
        return c
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    /** Repo list: protit line-e (ba comma diye) ekta, owner/name akare */
    fun repos(ctx: Context): List<String> =
        (prefs(ctx).getString("repo", "") ?: "").split(Regex("[\\s,]+"))
            .filter { it.contains('/') }.distinct()

    @Synchronized
    fun check(ctx: Context): String {
        val p = prefs(ctx)
        val repos = repos(ctx)
        if (repos.isEmpty()) return save(p, "কোনো রিপো বেছে নেওয়া হয়নি")
        val token = p.getString("token", "") ?: ""
        return save(p, repos.joinToString("\n") { r -> "$r: " + checkOne(ctx, p, r, token) })
    }

    private fun checkOne(ctx: Context, p: SharedPreferences, repo: String, token: String): String {
        return try {
            // 1) latest-debug release, na thakle 2) Actions artifact (zip)
            var pr = probeRelease(ctx, p, repo, token)
            if (pr.latest == null && pr.msg == null) pr = probeArtifacts(ctx, p, repo, token)
            pr.msg?.let { return it }
            val latest = pr.latest ?: return "কোনো বিল্ড পাওয়া যায়নি"

            // Ei build-er list age-i toiri, user-er bachai-er opekkhay
            pendingJson(p, repo)?.let { if (it.optString("version") == latest.version) return pendingMsg(it) }

            // Notun build: age ADB connection nishchit kori (ADB na thakle download-i korbo na)
            Adb.get(ctx).ensure(ctx)?.let { return "নতুন বিল্ড (${latest.version.take(7)}) আছে, কিন্তু ADB সংযোগ হয়নি: $it" }

            val apks = latest.download()
            val apk = pick(apks)
            if (apk == null) {
                // debug/release nam diye bujha gelo na: shob APK-er list user-ke dekhai
                if (apks.isEmpty()) return "কোনো APK পাওয়া যায়নি"
                savePending(p, repo, latest, apks)
                Notif.pick(ctx, repo, apks.size)
                return "${apks.size}টি APK পাওয়া গেছে, অ্যাপ খুলে বেছে নিন"
            }
            val err = doInstall(ctx, p, repo, apk.file)
            if (err != null) return err
            // etag shudhu success-er por save, nahole poroborti poll-e retry hobe na
            p.edit().putString("last:$repo", latest.version).putString(latest.etagKey, latest.etag)
                .remove("pending:$repo").apply()
            Notif.cancelPick(ctx, repo)
            "ইন্সটল হয়েছে ${latest.version.take(7)}"
        } catch (e: Exception) { "ত্রুটি: ${e.message}" } finally { Progress.done(ctx) }
    }

    /** @return null = shofol, nahole error message */
    private fun doInstall(ctx: Context, p: SharedPreferences, repo: String, f: File): String? {
        val report = { pct: Int -> Progress.report(ctx, repo, if (pct < 0) "ইন্সটল চূড়ান্ত হচ্ছে" else "ইন্সটল হচ্ছে", pct) }
        var out = Adb.get(ctx).install(f, report)
        if (out.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE")) {
            val pkg = Regex("Existing package ([A-Za-z0-9_.]+) signatures").find(out)?.groupValues?.get(1)
            // Nijeke uninstall korle process-i mere jabe, tai eta auto kora jay na
            if (pkg == ctx.packageName)
                return "সিগনেচার মেলেনি: এই অ্যাপ নিজেকে আনইন্সটল করে আপডেট করতে পারে না। একবার হাতে আনইন্সটল করে নতুন APK ইন্সটল করুন"
            if (pkg == null || !p.getBoolean("reinstall", false))
                return "সিগনেচার মেলেনি (${pkg ?: "?"})। 'আনইন্সটল করে ইন্সটল' অপশন চালু করলে পুরনোটি মুছে নতুন ইন্সটল হবে"
            Adb.get(ctx).run("pm uninstall $pkg")
            out = Adb.get(ctx).install(f, report)
        }
        return if (out.contains("Success")) null else "ইন্সটল ব্যর্থ: ${out.trim().take(200)}"
    }

    // ---------- User-er bachai (pending list) ----------
    private fun pendingJson(p: SharedPreferences, repo: String): JSONObject? =
        p.getString("pending:$repo", null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun pendingMsg(j: JSONObject) = "${j.getJSONArray("apks").length()}টি APK পাওয়া গেছে, অ্যাপ খুলে বেছে নিন"

    private fun savePending(p: SharedPreferences, repo: String, latest: Latest, apks: List<Apk>) {
        val arr = JSONArray()
        apks.forEach { arr.put(JSONObject().put("name", it.name).put("path", it.file.absolutePath)) }
        val j = JSONObject().put("version", latest.version).put("etagKey", latest.etagKey)
            .put("etag", latest.etag).put("apks", arr)
        // etag ekhoni save: nahole protit poll-e API abar dak porbe
        p.edit().putString("pending:$repo", j.toString()).putString(latest.etagKey, latest.etag).apply()
    }

    fun pendingRepos(ctx: Context): List<String> {
        val p = prefs(ctx)
        return repos(ctx).filter { pendingJson(p, it) != null }
    }

    fun pendingItems(ctx: Context, repo: String): List<String> {
        val a = pendingJson(prefs(ctx), repo)?.getJSONArray("apks") ?: return emptyList()
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            "${o.getString("name")} (${File(o.getString("path")).length() / 1024} KB)"
        }
    }

    /** User list theke index bachar por install */
    @Synchronized
    fun installChosen(ctx: Context, repo: String, index: Int): String {
        val p = prefs(ctx)
        val j = pendingJson(p, repo) ?: return "অপেক্ষমাণ কোনো APK নেই"
        return try {
            val o = j.getJSONArray("apks").getJSONObject(index)
            val f = File(o.getString("path"))
            if (!f.exists()) {
                p.edit().remove("pending:$repo").remove(j.getString("etagKey")).apply()
                return "ফাইলটি আর নেই; পরের চেকে আবার নামানো হবে"
            }
            Adb.get(ctx).ensure(ctx)?.let { return "ADB সংযোগ হয়নি: $it" }
            val err = doInstall(ctx, p, repo, f)
            if (err != null) return err
            p.edit().putString("last:$repo", j.getString("version"))
                .putString(j.getString("etagKey"), j.getString("etag")).remove("pending:$repo").apply()
            Notif.cancelPick(ctx, repo)
            "ইন্সটল হয়েছে: ${o.getString("name").substringAfterLast('/')}"
        } catch (e: Exception) { "ত্রুটি: ${e.message}" } finally { Progress.done(ctx) }
    }

    private fun upToDate(p: SharedPreferences, repo: String): String =
        pendingJson(p, repo)?.let { pendingMsg(it) }
            ?: "আপ-টু-ডেট (${(p.getString("last:$repo", "") ?: "").take(7)})"

    // ---------- Source 1: latest-debug release ----------
    private fun probeRelease(ctx: Context, p: SharedPreferences, repo: String, token: String): Probe {
        val ek = "etag:$repo"
        val c = open("https://api.github.com/repos/$repo/releases/tags/latest-debug", token, false)
        p.getString(ek, "")?.takeIf { it.isNotEmpty() }?.let { c.setRequestProperty("If-None-Match", it) }
        when (c.responseCode) {
            304 -> return Probe(msg = upToDate(p, repo))
            404 -> return Probe()
            !in 200..299 -> return Probe(msg = "GitHub ত্রুটি ${c.responseCode}")
        }
        val etag = c.getHeaderField("ETag") ?: ""
        val rel = JSONObject(c.inputStream.bufferedReader().readText())
        val arr = rel.getJSONArray("assets")
        val assets = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { val n = it.getString("name"); n.endsWith(".apk", true) || n.endsWith(".zip", true) }
        if (assets.isEmpty()) return Probe(msg = "রিলিজে কোনো APK বা জিপ নেই")
        val a = assets.firstOrNull { it.getString("name").contains("debug", true) } ?: assets[0]
        val version = rel.getString("name") + "@" + a.optString("updated_at")
        if (version == p.getString("last:$repo", "")) {
            p.edit().putString(ek, etag).apply(); return Probe(msg = upToDate(p, repo))
        }
        // Debug nam-er asset na thakle shob asset-i nai (zip hole bhitore dekhbo)
        val chosen = if (a.getString("name").contains("debug", true)) listOf(a) else assets
        return Probe(Latest(version, ek, etag) {
            val dir = freshDir(ctx, repo)
            val rep = { pct: Int -> Progress.report(ctx, repo, "ডাউনলোড হচ্ছে", pct) }
            chosen.flatMap { downloadApks(token, it.getString("url"), it.getString("name"), true, dir, rep) }
        })
    }

    // ---------- Source 2: GitHub Actions artifacts (zip) ----------
    private fun probeArtifacts(ctx: Context, p: SharedPreferences, repo: String, token: String): Probe {
        if (token.isEmpty()) return Probe(msg = "latest-debug রিলিজ নেই; আর্টিফ্যাক্ট নামাতে টোকেন লাগবে")
        val ek = "aetag:$repo"
        val c = open("https://api.github.com/repos/$repo/actions/artifacts?per_page=30", token, false)
        p.getString(ek, "")?.takeIf { it.isNotEmpty() }?.let { c.setRequestProperty("If-None-Match", it) }
        when (c.responseCode) {
            304 -> return Probe(msg = upToDate(p, repo))
            !in 200..299 -> return Probe(msg = "GitHub ত্রুটি ${c.responseCode}")
        }
        val etag = c.getHeaderField("ETag") ?: ""
        val arr = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("artifacts")
        val all = (0 until arr.length()).map { arr.getJSONObject(it) }.filter { !it.optBoolean("expired") }
        if (all.isEmpty()) return Probe(msg = "রিলিজ বা আর্টিফ্যাক্ট কিছুই পাওয়া যায়নি")
        // Shobcheye notun run-er shob artifact (debug/release alada zip hole-o ek run-er)
        fun runId(a: JSONObject) = a.optJSONObject("workflow_run")?.optLong("id") ?: 0L
        val rid = runId(all[0])
        val mine = all.filter { runId(it) == rid }
        val sha = all[0].optJSONObject("workflow_run")?.optString("head_sha").orEmpty()
        val version = "${sha.ifEmpty { all[0].getLong("id").toString() }}@$rid"
        if (version == p.getString("last:$repo", "")) {
            p.edit().putString(ek, etag).apply(); return Probe(msg = upToDate(p, repo))
        }
        return Probe(Latest(version, ek, etag) {
            val dir = freshDir(ctx, repo)
            val found = ArrayList<Apk>()
            val rep = { pct: Int -> Progress.report(ctx, repo, "ডাউনলোড হচ্ছে", pct) }
            // "debug" nam-er zip age; debug nam-er APK pelei thamo, nahole shob zip-er APK jora kori
            for (a in mine.sortedBy { if (it.getString("name").contains("debug", true)) 0 else 1 }) {
                found += downloadApks(token, a.getString("archive_download_url"), a.getString("name"), false, dir, rep)
                if (found.any { it.name.contains("debug", true) }) break
            }
            found
        })
    }

    // ---------- Download + zip (nested zip shoho) ----------
    private fun freshDir(ctx: Context, repo: String) =
        File(ctx.cacheDir, "dl/" + repo.replace('/', '_')).apply { deleteRecursively(); mkdirs() }

    /** Pora bytes gune % janay (Content-Length na thakle -1) */
    private class ProgressStream(s: InputStream, private val total: Long, private val cb: (Int) -> Unit) : FilterInputStream(s) {
        private var done = 0L
        private var last = -2
        private fun add(n: Int) {
            if (n <= 0) return
            done += n
            val pct = if (total > 0) (done * 100 / total).toInt().coerceAtMost(100) else -1
            if (pct != last) { last = pct; cb(pct) }
        }
        override fun read(): Int { val b = super.read(); if (b >= 0) add(1); return b }
        override fun read(b: ByteArray, off: Int, len: Int): Int { val n = super.read(b, off, len); add(n); return n }
    }

    private fun downloadApks(token: String, url: String, name: String, octet: Boolean, dir: File, onPct: (Int) -> Unit): List<Apk> {
        onPct(0)
        val d = open(url, token, octet)
        val code = d.responseCode
        val conn: HttpURLConnection = when {
            code in 301..308 -> URL(d.getHeaderField("Location")).openConnection() as HttpURLConnection // redirect: auth chhara
            code in 200..299 -> d
            else -> throw Exception("ডাউনলোড ব্যর্থ ($code)")
        }
        val stream: InputStream = ProgressStream(conn.inputStream, conn.contentLengthLong, onPct)
        return stream.use { s ->
            if (name.endsWith(".apk", true)) {
                val f = File.createTempFile("apk_", ".apk", dir)
                f.outputStream().use { s.copyTo(it) }
                listOf(Apk(name, f))
            } else extractApks(s, dir, "$name/", 0)
        }
    }

    private fun extractApks(s: InputStream, dir: File, prefix: String, depth: Int): List<Apk> {
        val res = ArrayList<Apk>()
        ZipInputStream(s).use { z ->
            var e = z.nextEntry
            while (e != null) {
                val n = e.name
                if (!e.isDirectory) {
                    if (n.endsWith(".apk", true)) {
                        val f = File.createTempFile("apk_", ".apk", dir)
                        f.outputStream().use { z.copyTo(it) }
                        res.add(Apk(prefix + n, f))
                    } else if (n.endsWith(".zip", true) && depth < 2) {
                        res += extractApks(ByteArrayInputStream(z.readBytes()), dir, "$prefix$n/", depth + 1)
                    }
                }
                e = z.nextEntry
            }
        }
        return res
    }

    /** Nam dekhe nishchit hole-i auto: "debug" ache, ba release/unsigned bade ekmatro ekta. Nahole null (user bachbe) */
    private fun pick(apks: List<Apk>): Apk? {
        val dbg = apks.filter { it.name.contains("debug", true) }
        if (dbg.isNotEmpty()) {
            for (abi in Build.SUPPORTED_ABIS) dbg.firstOrNull { it.name.contains(abi, true) }?.let { return it }
            return dbg.firstOrNull { it.name.contains("universal", true) } ?: dbg.first()
        }
        return apks.singleOrNull { !it.name.contains("release", true) && !it.name.contains("unsigned", true) }
            ?.takeIf { apks.size == 1 || apks.any { a -> a.name.contains("release", true) } }
    }

    private fun save(p: SharedPreferences, s: String): String {
        p.edit().putString("status", s).apply(); return s
    }
}
