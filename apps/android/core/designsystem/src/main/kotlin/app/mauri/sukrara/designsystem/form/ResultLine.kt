// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What a form's choices mean, in words: [text] whole ("Next change: Tue 22 Dec"), and the [value] in it that moves. */
@Immutable
data class ResultText(
    val text: String,
    val value: String,
) {
    companion object {
        /** A set change's: the day the new set is [due]. */
        fun nextChange(
            res: Resources,
            due: LocalDate,
        ): ResultText =
            DayWords.of(due, res.configuration.locales[0]).full.let { ResultText(res.getString(R.string.ds_next_change, it), it) }

        /** When a reminder comes next: [at], whose clock time the form writes ([time], `ClockText.time`). */
        fun next(
            res: Resources,
            at: Instant,
            time: String,
            now: Instant,
            zone: ZoneId,
        ): ResultText = DayWords.time(res, at, time, now, zone).let { ResultText(res.getString(R.string.ds_next, it), it) }

        /** When a sensor started then ends. */
        fun ends(
            res: Resources,
            at: Instant,
            time: String,
            now: Instant,
            zone: ZoneId,
        ): ResultText = DayWords.time(res, at, time, now, zone).let { ResultText(res.getString(R.string.ds_ends, it), it) }
    }
}

/**
 * The line under a form's inputs that says what they mean, its value standing out and rolling to the next one; null =
 * nothing to say (what is chosen can't be saved), and the line goes. TalkBack says each new one.
 */
@Composable
fun ResultLine(
    result: ResultText?,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    AnimatedContent(
        result,
        modifier.fillMaxWidth(),
        transitionSpec = {
            val moves = !reduced && initialState != null && targetState != null
            val enter = fadeIn(Motion.defaultEffects(reduced))
            val exit = fadeOut(Motion.fastEffects(reduced))
            (if (moves) enter + slideInVertically(Motion.defaultSpatial()) { it / 2 } else enter) togetherWith
                (if (moves) exit + slideOutVertically(Motion.defaultSpatial()) { -it / 2 } else exit) using
                SizeTransform { _, _ -> Motion.defaultSpatial(reduced) }
        },
        label = "result",
    ) { r ->
        if (r == null) return@AnimatedContent
        val at = r.text.lastIndexOf(r.value)
        Text(
            buildAnnotatedString {
                // the value stays on one line ("Tue 22 Dec"): with large text it is the value that moves down, whole
                append(if (at < 0) r.text else r.text.replaceRange(at, at + r.value.length, r.value.replace(' ', NBSP)))
                if (at >= 0) {
                    addStyle(
                        SpanStyle(fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface),
                        at,
                        at + r.value.length,
                    )
                }
            },
            Modifier
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = r.text
                }.testTag("form-result"),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A space the line doesn't break at. */
private const val NBSP = '\u00A0'
