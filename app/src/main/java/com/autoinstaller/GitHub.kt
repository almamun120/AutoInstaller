package com.autoinstaller

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Account-er shob repo scan kore list ane. */
object GitHub {
    class Repo(val name: String, val priv: Boolean)

    /** @return Pair(repo list, error message ba null) */
    fun scan(token: String, user: String): Pair<List<Repo>, String?> {
        if (token.isEmpty() && user.isEmpty()) return Pair(emptyList(), "ইউজারনেম বা টোকেন দিন")
        val out = ArrayList<Repo>()
        try {
            for (page in 1..10) {
                val url = if (token.isNotEmpty())
                    "https://api.github.com/user/repos?per_page=100&page=$page&sort=pushed&affiliation=owner,collaborator,organization_member"
                else "https://api.github.com/users/$user/repos?per_page=100&page=$page&sort=pushed"
                val c = Updater.open(url, token, false)
                val code = c.responseCode
                if (code !in 200..299) return Pair(emptyList(), when (code) {
                    401 -> "টোকেন ঠিক নয় বা মেয়াদ শেষ"
                    403 -> "GitHub অনুরোধের সীমা পার হয়েছে বা অনুমতি নেই"
                    404 -> "ইউজার পাওয়া যায়নি"
                    else -> "GitHub ত্রুটি $code"
                })
                val arr = JSONArray(c.inputStream.bufferedReader().readText())
                for (i in 0 until arr.length()) {
                    val r: JSONObject = arr.getJSONObject(i)
                    if (r.optBoolean("archived") || r.optBoolean("disabled")) continue
                    // Ihaw username dile shudhu oi account/org-er repo
                    if (user.isNotEmpty() && !r.getJSONObject("owner").getString("login").equals(user, true)) continue
                    out.add(Repo(r.getString("full_name"), r.optBoolean("private")))
                }
                if (arr.length() < 100) break
            }
        } catch (e: Exception) { return Pair(emptyList(), "ত্রুটি: ${e.message}") }
        return Pair(out, null)
    }

    fun save(ctx: Context, list: List<Repo>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("n", it.name).put("p", it.priv)) }
        ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).edit()
            .putString("allrepos", arr.toString()).putLong("scanned_at", System.currentTimeMillis()).apply()
    }

    fun load(ctx: Context): List<Repo> {
        val s = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).getString("allrepos", null) ?: return emptyList()
        return try {
            val arr = JSONArray(s)
            (0 until arr.length()).map { Repo(arr.getJSONObject(it).getString("n"), arr.getJSONObject(it).optBoolean("p")) }
        } catch (e: Exception) { emptyList() }
    }
}
