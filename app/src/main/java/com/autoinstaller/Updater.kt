package com.autoinstaller

import android.content.Context
import android.content.SharedPreferences
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class UpdateWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result { Updater.check(applicationContext); return Result.success() }
}

object Updater {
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
        if (repos.isEmpty()) return save(p, "রিপো দেওয়া হয়নি")
        val token = p.getString("token", "") ?: ""
        return save(p, repos.joinToString("\n") { r -> "$r: " + checkOne(ctx, p, r, token) })
    }

    private fun checkOne(ctx: Context, p: SharedPreferences, repo: String, token: String): String {
        val lastKey = "last:$repo"
        val etagKey = "etag:$repo"
        return try {
            val c = open("https://api.github.com/repos/$repo/releases/tags/latest-debug", token, false)
            // ETag: kichu change na hole 304 ashe, rate limit-e gona hoy na
            p.getString(etagKey, "")?.takeIf { it.isNotEmpty() }?.let { c.setRequestProperty("If-None-Match", it) }
            when (c.responseCode) {
                304 -> return "আপ-টু-ডেট (${(p.getString(lastKey, "") ?: "").take(7)})"
                404 -> return "latest-debug রিলিজ এখনো নেই"
                !in 200..299 -> return "GitHub ত্রুটি ${c.responseCode}"
            }
            val etag = c.getHeaderField("ETag") ?: ""
            val rel = JSONObject(c.inputStream.bufferedReader().readText())
            val sha = rel.getString("name")
            if (sha == p.getString(lastKey, "")) {
                p.edit().putString(etagKey, etag).apply()
                return "আপ-টু-ডেট (${sha.take(7)})"
            }
            // Notun build: age port pai kina dekhi (Wireless debugging off thakle download-i korbo na)
            val port = Mdns.find(ctx, "_adb-tls-connect._tcp.", 4000)
                ?: p.getString("port", "")?.toIntOrNull()
                ?: return "নতুন বিল্ড (${sha.take(7)}) আছে, কিন্তু Wireless debugging-এর পোর্ট পাওয়া যায়নি"
            val assetUrl = rel.getJSONArray("assets").getJSONObject(0).getString("url")
            val f = File(ctx.cacheDir, "update-${repo.replace('/', '_')}.apk")
            val d = open(assetUrl, token, true)
            val stream = if (d.responseCode in 301..308)
                URL(d.getHeaderField("Location")).openConnection().getInputStream() // redirect: auth chhara
            else d.inputStream
            stream.use { i -> f.outputStream().use { i.copyTo(it) } }
            var out = Adb.get(ctx).install(f, port)
            if (out.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE")) {
                val pkg = Regex("Existing package ([A-Za-z0-9_.]+) signatures").find(out)?.groupValues?.get(1)
                // Nijeke uninstall korle process-i mere jabe, tai eta auto kora jay na
                if (pkg == ctx.packageName)
                    return "সিগনেচার মেলেনি: এই অ্যাপ নিজেকে আনইন্সটল করে আপডেট করতে পারে না। একবার হাতে আনইন্সটল করে নতুন APK ইন্সটল করুন"
                if (pkg == null || !p.getBoolean("reinstall", false))
                    return "সিগনেচার মেলেনি (${pkg ?: "?"})। 'আনইন্সটল করে ইন্সটল' অপশন চালু করলে পুরনোটি মুছে নতুন ইন্সটল হবে"
                Adb.get(ctx).run("pm uninstall $pkg")
                out = Adb.get(ctx).install(f, port)
            }
            if (out.contains("Success")) {
                // etag shudhu success-er por save, nahole poroborti poll-e retry hobe na
                p.edit().putString(lastKey, sha).putString(etagKey, etag).apply()
                "ইন্সটল হয়েছে ${sha.take(7)}"
            } else "ইন্সটল ব্যর্থ: ${out.trim().take(200)}"
        } catch (e: Exception) { "ত্রুটি: ${e.message}" }
    }

    private fun save(p: SharedPreferences, s: String): String {
        p.edit().putString("status", s).apply(); return s
    }
}
