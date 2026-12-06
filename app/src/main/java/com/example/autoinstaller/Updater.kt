package com.example.autoinstaller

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

    @Synchronized
    fun check(ctx: Context): String {
        val p = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val repo = p.getString("repo", "") ?: ""
        val token = p.getString("token", "") ?: ""
        if (repo.isEmpty()) return save(p, "রিপো দেওয়া হয়নি")
        return try {
            val c = open("https://api.github.com/repos/$repo/releases/tags/latest-debug", token, false)
            // ETag: kichu change na hole 304 ashe, ar GitHub rate limit-e gona hoy na
            p.getString("etag", "")?.takeIf { it.isNotEmpty() }?.let { c.setRequestProperty("If-None-Match", it) }
            when (c.responseCode) {
                304 -> return save(p, "আপ-টু-ডেট (${p.getString("last", "")})")
                404 -> return save(p, "latest-debug রিলিজ এখনো নেই")
                !in 200..299 -> return save(p, "GitHub ত্রুটি ${c.responseCode}")
            }
            val etag = c.getHeaderField("ETag") ?: ""
            val rel = JSONObject(c.inputStream.bufferedReader().readText())
            val sha = rel.getString("name")
            if (sha == p.getString("last", "")) {
                p.edit().putString("etag", etag).apply()
                return save(p, "আপ-টু-ডেট ($sha)")
            }
            // Notun build: age port pai kina dekhi (Wireless debugging off thakle download-i korbo na)
            val port = Mdns.find(ctx, "_adb-tls-connect._tcp.", 4000)
                ?: p.getString("port", "")?.toIntOrNull()
                ?: return save(p, "নতুন বিল্ড ($sha) আছে, কিন্তু Wireless debugging-এর পোর্ট পাওয়া যায়নি")
            val assetUrl = rel.getJSONArray("assets").getJSONObject(0).getString("url")
            val f = File(ctx.cacheDir, "update.apk")
            val d = open(assetUrl, token, true)
            val stream = if (d.responseCode in 301..308)
                URL(d.getHeaderField("Location")).openConnection().getInputStream() // redirect: auth chhara
            else d.inputStream
            stream.use { i -> f.outputStream().use { i.copyTo(it) } }
            val out = Adb.get(ctx).install(f, port)
            if (out.contains("Success")) {
                // etag shudhu success-er por save, nahole poroborti poll-e retry hobe na
                p.edit().putString("last", sha).putString("etag", etag).apply()
                save(p, "ইন্সটল হয়েছে $sha")
            } else save(p, "ইন্সটল ব্যর্থ: $out")
        } catch (e: Exception) { save(p, "ত্রুটি: ${e.message}") }
    }

    private fun save(p: SharedPreferences, s: String): String {
        p.edit().putString("status", s).apply(); return s
    }
}
