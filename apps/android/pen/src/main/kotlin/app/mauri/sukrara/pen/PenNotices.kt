// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.mauri.sukrara.core.model.KindOrder
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.pen.engine.Ledger
import app.mauri.sukrara.pen.engine.PenEntry
import kotlinx.coroutines.launch

/** Where the pen's question notification goes (`AppGraph` wires the `:monitor` channel and Sukrara's info group). */
class PenNotificationPorts(
    val checkChannel: String,
    val group: String,
    val post: (Notification) -> Unit,
    val cancel: () -> Unit,
)

/**
 * The pen's one notification, *Pen doses to check*: what waits for the person (a question), ongoing, posted again on
 * every change and app start until it's answered. A read's result has none: its full-screen moment shows it, and the
 * treatment it logged is in Sukrara's list like any other.
 */
class PenNotices(
    private val ctx: Context,
    private val ports: PenNotificationPorts,
) {
    private val text = PenCardText(ctx)

    private fun base(channel: String) =
        Notification
            .Builder(ctx, channel)
            .setSmallIcon(ctx.applicationInfo.icon)
            .setOnlyAlertOnce(true)
            .setGroup(ports.group)
            .setContentIntent(openApp())

    private fun openApp(): PendingIntent? =
        ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
            PendingIntent.getActivity(ctx, 400, it, PendingIntent.FLAG_IMMUTABLE)
        }

    private fun action(
        a: PenAction,
        label: String,
    ): Notification.Action {
        val intent = PenActionReceiver.intent(ctx, a)
        // one PendingIntent per action and question: a newer question can never retarget an older button
        val pending = PendingIntent.getBroadcast(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(null, label, pending).build()
    }

    private fun label(a: PenAction): String =
        when (a) {
            PenAction.Undo -> ctx.getString(R.string.pen_undo)
            PenAction.TurnOn -> ctx.getString(R.string.pen_turn_on)
            PenAction.No -> ctx.getString(R.string.pen_no)
            is PenAction.Suggest -> a.label
            is PenAction.AllPriming -> ctx.getString(R.string.pen_all_priming)
            is PenAction.Same -> ctx.getString(if (a.entry != null) R.string.pen_m_same else R.string.pen_m_different)
            is PenAction.OpenPen -> ctx.getString(R.string.pen_check_it)
            is PenAction.Review -> ctx.getString(R.string.pen_review)
            is PenAction.Choose -> ctx.getString(R.string.pen_choose)
        }

    /** The questions still open: the oldest with its answers, or a count; cancelled when none is open. */
    fun sync(
        l: Ledger,
        log: List<app.mauri.sukrara.pen.engine.PenEntry>,
    ) {
        val open = l.open().sortedBy { it.at }
        if (open.isEmpty()) {
            ports.cancel()
            return
        }
        val q = open.first()
        val b =
            base(ports.checkChannel)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
        if (open.size > 1) {
            b.setContentTitle(ctx.resources.getQuantityString(R.plurals.pen_q_several, open.size, open.size))
        } else {
            b.setContentTitle(text.questionTitle(q)).setContentText(text.questionLine(q, l, log))
            text.questionActions(q, l, log).forEach { a ->
                // *Choose* opens the app (home's card and its sheet); the answers act from the notification
                if (a is PenAction.Choose) {
                    b.addAction(Notification.Action.Builder(null, label(a), openApp()).build())
                } else {
                    b.addAction(action(a, label(a)))
                }
            }
        }
        ports.post(b.build())
    }

    companion object {
        /** Sukrara's home (a question chosen on its card). */
        fun home(
            ctx: Context,
        ): Intent? = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Settings › Insulin pens › this pen (the app's main screen); [review]: its last big read in Doses read. */
        fun penPage(
            ctx: Context,
            serial: String,
            review: Boolean = false,
        ): Intent =
            // the app's own main activity, explicitly (no intent filter: nothing else can open it this way)
            (ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent().setPackage(ctx.packageName))
                .setAction(NavTargets.ACTION_PEN_PAGE)
                .putExtra(NavTargets.EXTRA_PEN_SERIAL, serial)
                .putExtra(NavTargets.EXTRA_PEN_REVIEW, review)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

/** The notifications' buttons (not exported: only Sukrara's own PendingIntents reach it). */
class PenActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        ctx: Context,
        i: Intent,
    ) {
        val module = (ctx.applicationContext as PensHost).pens
        val pending = goAsync()
        val qid = i.getStringExtra(EXTRA_QUESTION)
        val keys = i.getStringArrayExtra(EXTRA_KEYS)?.toList()
        module.scope.launch {
            try {
                runCatching {
                    module.ready()
                    when (i.action) {
                        SUGGEST -> qid?.let { module.pens.acceptSuggestion(it, keys) }
                        PRIMING -> qid?.let { module.pens.allPriming(it, keys) }
                        SAME -> qid?.let { module.pens.answerMatch(it, i.getStringExtra(EXTRA_ENTRY), keys) }
                    }
                }.onFailure { android.util.Log.e("SukraraPen", "pen notification action failed", it) }
                runCatching { module.syncNotices() }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val SUGGEST = "app.mauri.sukrara.pen.SUGGEST"
        const val PRIMING = "app.mauri.sukrara.pen.PRIMING"
        const val SAME = "app.mauri.sukrara.pen.SAME"
        private const val EXTRA_QUESTION = "question"
        private const val EXTRA_KEYS = "keys"
        private const val EXTRA_ENTRY = "entry"

        fun intent(
            ctx: Context,
            a: PenAction,
        ): Intent {
            val i = Intent(ctx, PenActionReceiver::class.java)
            when (a) {
                is PenAction.Suggest -> {
                    i.setAction(SUGGEST).putExtra(EXTRA_QUESTION, a.question).putExtra(EXTRA_KEYS, a.keys.toTypedArray())
                }

                is PenAction.AllPriming -> {
                    i.setAction(PRIMING).putExtra(EXTRA_QUESTION, a.question).putExtra(EXTRA_KEYS, a.keys.toTypedArray())
                }

                is PenAction.Same -> {
                    i
                        .setAction(SAME)
                        .putExtra(EXTRA_QUESTION, a.question)
                        .putExtra(EXTRA_KEYS, a.keys.toTypedArray())
                        .putExtra(EXTRA_ENTRY, a.entry)
                }

                else -> {
                    Unit
                }
            }
            return i.setIdentifier("${i.action}:${(a as? PenAction.Suggest)?.question ?: ""}:${a.hashCode()}")
        }
    }
}
