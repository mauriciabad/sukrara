// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.designsystem.form.Moment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * What the lock-screen countdown closed on (#100): the form as typed and when the entries happen, kept so a slow hand
 * during a low never loses the entry. Offered on the next unlock (a notification, *Treatment not saved*) and whenever
 * the quick dialog opens next, for [KEEP] after it was kept. Typed state `treatment-draft`; nothing kept = [EMPTY].
 */
@Serializable
data class TreatmentDraft(
    val rapid: String = "",
    val long: String = "",
    val carbs: String = "",
    val note: String = "",
    /** When the entries happen, epoch ms (the time was resolved when the countdown ended: "now" means then). */
    val atMs: Long = 0,
    /** When it was kept, epoch ms; 0 = no draft. */
    val keptMs: Long = 0,
    /** The kinds with a time of their own ([TreatmentFormState.own]), epoch ms. */
    val ownMs: Map<String, Long> = emptyMap(),
) {
    val at: Instant get() = Instant.ofEpochMilli(atMs)
    val keptAt: Instant get() = Instant.ofEpochMilli(keptMs)

    /** Still offered at [now]: kept, not longer ago than [KEEP], and every amount [exact] (one kept before that rule isn't). */
    fun offered(now: Instant): Boolean = keptMs > 0 && Duration.between(keptAt, now) < KEEP && exact(rapid, long, carbs)

    /** The form filled with it, at its time (Save stores it then; *Now* moves it to the moment of saving). */
    fun form(zone: ZoneId): TreatmentFormState =
        TreatmentFormState(rapid, long, carbs, note, Moment.of(at, zone)).also { form ->
            val own = ownMs.map { (kind, ms) -> TreatmentKind.valueOf(kind) to Moment.of(Instant.ofEpochMilli(ms), zone) }
            form.ownTimes(own.toMap())
            // hours old by now: not the time of what is added to it by voice
            form.saidMoment = form.moment
        }

    companion object {
        val EMPTY = TreatmentDraft()

        /** Every amount is exactly what Save stores ([TreatmentForm.exact]), so the draft is what was meant. */
        private fun exact(
            rapid: String,
            long: String,
            carbs: String,
        ): Boolean =
            TreatmentForm.exact(rapid, grams = false) && TreatmentForm.exact(long, grams = false) &&
                TreatmentForm.exact(carbs, grams = true)

        /** How long a draft is offered: an entry kept longer is rather typed again. */
        val KEEP: Duration = Duration.ofHours(12)

        /** [entries] that couldn't be stored, at [at], as a draft kept at [now]; null when none is an amount (a set change). */
        fun of(
            entries: List<NewEntry>,
            at: Instant,
            now: Instant,
        ): TreatmentDraft? {
            fun amount(kind: TreatmentKind) =
                entries
                    .firstOrNull { it.kind == kind }
                    ?.let {
                        java.math.BigDecimal
                            .valueOf(it.amount)
                            .stripTrailingZeros()
                            .toPlainString()
                    }.orEmpty()
            return TreatmentDraft(
                rapid = amount(TreatmentKind.RapidInsulin),
                long = amount(TreatmentKind.LongInsulin),
                carbs = amount(TreatmentKind.Carbs),
                note = entries.firstNotNullOfOrNull { it.note }.orEmpty(),
                atMs = at.toEpochMilli(),
                keptMs = now.toEpochMilli(),
                ownMs = entries.mapNotNull { e -> e.at?.let { e.kind.name to it.toEpochMilli() } }.toMap(),
            ).takeIf { it.rapid.isNotEmpty() || it.long.isNotEmpty() || it.carbs.isNotEmpty() }
        }

        /**
         * [form] as a draft kept at [now]; null when nothing was typed (nothing to keep) or an amount is not [exact]:
         * `.243` in Rapid is a thumb on the number pad over the lock screen, not a dose (the owner's 0.14.5 report: it
         * filled every Add treatment for 12 h), or its time is later than [now].
         */
        fun of(
            form: TreatmentFormState,
            now: Instant,
            zone: ZoneId,
        ): TreatmentDraft? {
            if (!form.hasInput || !exact(form.rapid, form.long, form.carbs)) return null
            val at = form.at(now, zone) ?: return null
            val own = form.own.keys.associate { it.name to (form.at(it, now, zone) ?: at).toEpochMilli() }
            return TreatmentDraft(form.rapid, form.long, form.carbs, form.note, at.toEpochMilli(), now.toEpochMilli(), own)
        }
    }
}

/** A draft store that lives as long as the process (tests, previews; the app gives the typed store). */
internal class MemoryDraftStore : StateStore<TreatmentDraft> {
    override val data = MutableStateFlow(TreatmentDraft.EMPTY)

    override suspend fun update(transform: (TreatmentDraft) -> TreatmentDraft) {
        data.value = transform(data.value)
    }
}

/** *Treatment not saved*: the notification that offers a kept draft after the unlock. */
interface DraftNotice {
    /** Shows it with [summary] (the entries as typed, e.g. *4.5u rapid insulin · 30g carbs*; empty = none valid). */
    fun show(summary: String)

    /** A treatment was being said when an alert came, and the dialog went with nothing of it in the form. Never what was said. */
    fun unsaid() = Unit

    fun clear()

    object None : DraftNotice {
        override fun show(summary: String) = Unit

        override fun clear() = Unit
    }
}

/**
 * Where the draft notification goes (`AppGraph` wires the `:monitor` channel and Sukrara's info group); [post] gets what
 * builds it: it is built again when the app's language changes.
 */
class DraftNotificationPorts(
    val channel: String,
    val group: String,
    val post: (() -> Notification.Builder) -> Unit,
    val cancel: () -> Unit,
)

/**
 * The Android notification: *Treatment not saved* · *4.5u rapid insulin · 30g carbs. Tap to finish saving it.*; a tap
 * opens the quick dialog with the draft (over the lock screen it counts down again, as from any lock-screen entry, and a
 * second timeout keeps it again). Silent (its channel), private on the lock screen (only the title shows there), gone
 * with the draft or after [TreatmentDraft.KEEP].
 */
class AndroidDraftNotice(
    private val ctx: Context,
    private val ports: DraftNotificationPorts,
) : DraftNotice {
    override fun show(summary: String) =
        ports.post {
            notice(
                if (summary.isEmpty()) {
                    ctx.getString(R.string.treatment_draft_tap)
                } else {
                    ctx.getString(R.string.treatment_draft_text, summary)
                },
            )
        }

    override fun unsaid() = ports.post { notice(ctx.getString(R.string.voice_unsaid)) }

    private fun notice(text: String): Notification.Builder {
        val title = ctx.getString(R.string.treatment_draft_title)
        val open =
            PendingIntent.getActivity(
                ctx,
                REQUEST,
                QuickTreatmentIntents.open(ctx, QuickSource.Draft),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val public =
            Notification
                .Builder(ctx, ports.channel)
                .setSmallIcon(DsR.drawable.ds_ic_status_sukrara)
                .setContentTitle(title)
                .build()
        return Notification
            .Builder(ctx, ports.channel)
            .setSmallIcon(DsR.drawable.ds_ic_status_sukrara)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setTimeoutAfter(TreatmentDraft.KEEP.toMillis())
            .setGroup(ports.group)
    }

    override fun clear() = ports.cancel()

    private companion object {
        const val REQUEST = 430
    }
}
