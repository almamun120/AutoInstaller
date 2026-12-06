package com.example.autoinstaller

import android.content.Context
import org.json.JSONObject
import java.net.URL
import java.util.zip.ZipInputStream

/** Shesh GitHub Actions run fail hole tar log zip nambiye text ber kore. */
object BuildLog {
    class Result(val info: String, val errors: String = "", val full: String = "")

    fun fetch(ctx: Context): Result {
        val p = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val repo = p.getString("repo", "") ?: ""
        val token = p.getString("token", "") ?: ""
        if (repo.isEmpty()) return Result("রিপো দেওয়া হয়নি")
        if (token.isEmpty()) return Result("লগ নামাতে টোকেন লাগবে (Actions: Read অনুমতিসহ)")
        return try {
            val runs = JSONObject(
                Updater.open("https://api.github.com/repos/$repo/actions/runs?per_page=1", token, false)
                    .inputStream.bufferedReader().readText()
            ).getJSONArray("workflow_runs")
            if (runs.length() == 0) return Result("কোনো রান নেই")
            val run = runs.getJSONObject(0)
            val status = run.getString("status")
            val concl = run.optString("conclusion", "")
            val head = "রান #${run.getInt("run_number")} • ${run.getString("head_sha").take(7)} • $status $concl"
            if (status != "completed") return Result("$head — বিল্ড এখনো চলছে")
            if (concl != "failure") return Result("$head — বিল্ড ব্যর্থ হয়নি")

            val c = Updater.open("https://api.github.com/repos/$repo/actions/runs/${run.getLong("id")}/logs", token, false)
            val zip = if (c.responseCode in 301..308)
                URL(c.getHeaderField("Location")).openConnection().getInputStream() // redirect: auth chhara
            else c.inputStream

            val files = ArrayList<Pair<String, String>>()
            ZipInputStream(zip).use { z ->
                var e = z.nextEntry
                while (e != null) {
                    if (!e.isDirectory && e.name.endsWith(".txt"))
                        files.add(e.name to z.readBytes().toString(Charsets.UTF_8))
                    e = z.nextEntry
                }
            }
            // Top-level file gulo-i poora job log; na thakle shob nao
            val use = files.filter { !it.first.contains('/') }.ifEmpty { files }
            val ts = Regex("(?m)^\\uFEFF?\\d{4}-\\d{2}-\\d{2}T[\\d:.]+Z ")
            val full = use.joinToString("\n") { "===== ${it.first} =====\n" + it.second.replace(ts, "") }
            Result(head, extractErrors(full), full.takeLast(500_000))
        } catch (e: Exception) { Result("ত্রুটি: ${e.message}") }
    }

    private fun extractErrors(full: String): String {
        val lines = full.lines()
        val pat = Regex("(\\be: |error:|##\\[error\\]|\\bFAILED\\b|FAILURE:|What went wrong|Caused by|Exception)", RegexOption.IGNORE_CASE)
        val keep = sortedSetOf<Int>()
        lines.forEachIndexed { i, l ->
            if (pat.containsMatchIn(l)) for (k in (i - 2)..(i + 3)) if (k in lines.indices) keep.add(k)
        }
        if (keep.isEmpty()) return lines.takeLast(80).joinToString("\n")
        val sb = StringBuilder()
        var prev = -2
        for (i in keep) { if (i != prev + 1) sb.append("...\n"); sb.append(lines[i]).append('\n'); prev = i }
        return sb.toString().takeLast(60_000)
    }
}
