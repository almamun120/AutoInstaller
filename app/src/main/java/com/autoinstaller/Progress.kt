package com.autoinstaller

import android.content.Context

/** Download/install-er obostha: UI ar notification dutoi ekhan theke pay. pct = -1 mane ogonito */
object Progress {
    class State(val repo: String, val stage: String, val pct: Int)

    @Volatile var current: State? = null
    @Volatile var listener: ((State?) -> Unit)? = null
    private var lastStage = ""
    private var lastPct = -9

    fun report(ctx: Context, repo: String, stage: String, pct: Int) {
        val s = State(repo, stage, pct)
        current = s
        listener?.invoke(s)
        // Notification beshi jhoto update korle rate-limit khay, tai 3% por por
        if (stage != lastStage || pct < 0 || kotlin.math.abs(pct - lastPct) >= 3) {
            lastStage = stage; lastPct = pct
            Notif.progress(ctx, repo, stage, pct)
        }
    }

    fun done(ctx: Context) {
        current = null
        listener?.invoke(null)
        if (lastStage.isNotEmpty()) { lastStage = ""; Notif.clearProgress(ctx) }
    }
}
