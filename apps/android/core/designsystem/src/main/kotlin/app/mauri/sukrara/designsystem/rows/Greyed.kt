// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.rows

import android.view.View
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.Haptics
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import com.android.settingslib.spa.widget.preference.LocalPreferenceNote
import com.android.settingslib.spa.widget.ui.SettingsBody
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/*
 * Greyed means explained (docs/SETTINGS.md §2, #315): nothing is greyed without its reason, because what greys a row, a
 * group or a button IS its reason. It is written once (on the row, under the group's title, or nowhere when the main
 * switch above says it), TalkBack reads it on every greyed thing, and a tap on any of them says it. Android's own
 * Settings writes the reason in the summary and answers the tap on the rows an administrator greyed; here every row does.
 */

/**
 * Why something can't be used now, null = it can. [reason]: what it needs, short, no full stop (*Needs an insulin
 * pump*). [fix]: the way there when it is on another page. [written] false: what is greyed says it already in its own
 * words (*Signing in…*), so a row doesn't write it again.
 */
@Immutable
data class Greyed(
    val reason: String,
    val fix: GreyedFix? = null,
    val written: Boolean = true,
)

/**
 * The snackbar's button for a [Greyed] thing: [label] starts with a verb (*Choose pump*), [onClick] opens the page.
 * [atOnce]: the tap itself opens it, for a reason that needs a page to explain it (root).
 */
@Immutable
data class GreyedFix(
    val label: String,
    val onClick: () -> Unit,
    val atOnce: Boolean = false,
)

/** [Greyed] for [reason] while not [usable]. Two reasons: `greyedUnless(a, …) ?: greyedUnless(b, …)`, the outer first. */
fun greyedUnless(
    usable: Boolean,
    reason: String,
    fix: GreyedFix? = null,
): Greyed? = if (usable) null else Greyed(reason, fix)

/** Greyed while something runs (its spinner or text says what): a tap says *One moment…*. */
@Composable
fun greyedWhile(working: Boolean): Greyed? = if (working) Greyed(stringResource(R.string.ds_working), written = false) else null

/** Greyed by the switch above ([on] false): what a main switch or a parent turns off ([GreyedBelow]), or the row under it. */
@Composable
fun greyedBySwitch(on: Boolean): Greyed? = if (on) null else Greyed(stringResource(R.string.ds_needs_switch))

/** Whose the values are that this phone only shows (`readOnly` rows): the wearer's, unless [ReadOnlyBecause] says. */
private val LocalReadOnlyWhy = compositionLocalOf<String?> { null }

/** The read-only rows inside aren't the wearer's: a tap on one says [reason]. */
@Composable
fun ReadOnlyBecause(
    reason: String,
    content: @Composable () -> Unit,
) = CompositionLocalProvider(LocalReadOnlyWhy provides reason, content = content)

/** Greyed where a `readOnly` row can't be used (a choice, a switch beside a page): the same reason. */
@Composable
fun greyedReadOnly(readOnly: Boolean): Greyed? =
    if (readOnly) Greyed(LocalReadOnlyWhy.current ?: stringResource(R.string.ds_from_their_phone)) else null

/** What greys everything inside: a group ([SettingsGroup]) or the part of a page below a switch ([GreyedBelow]). */
private val LocalGreyed = compositionLocalOf<Greyed?> { null }

/**
 * The part of a page greyed by the row right above it (its main switch, *Same as your pump*, *Choose pump*): the rows
 * don't write the reason (the row above is it), a tap and TalkBack say it. An outer reason wins.
 */
@Composable
fun GreyedBelow(
    greyed: Greyed?,
    content: @Composable () -> Unit,
) = CompositionLocalProvider(LocalGreyed provides (LocalGreyed.current ?: greyed), content = content)

/** A row that works also inside a greyed group or part (a link out, *See also*). */
@Composable
fun UsableAnyway(content: @Composable () -> Unit) = CompositionLocalProvider(LocalGreyed provides null, content = content)

/**
 * Anything that isn't a settings row (a button, a field, a chip): [content] gets `usable` for its `enabled`, the one way
 * to grey it (tools/check `greyed`). A tap on it says why. Modifiers of the parent's scope (weight, align) go on
 * [modifier].
 *
 *     Greyable(greyedUnless(name.isNotBlank(), stringResource(R.string.type_a_name))) { usable ->
 *         Button(onClick = save, enabled = usable) { … }
 *     }
 */
@Composable
fun Greyable(
    greyed: Greyed?,
    modifier: Modifier = Modifier,
    content: @Composable (usable: Boolean) -> Unit,
) {
    val why = LocalGreyed.current ?: greyed
    val read = if (why != null) Modifier.semantics { text = AnnotatedString(why.reason) } else Modifier
    Box(modifier.saysWhy(why).then(read), propagateMinConstraints = true) { content(why == null) }
}

/**
 * What greys a row ([why]) and whether the row writes it ([written]: not when its group or the switch above does).
 * [dims] false: only the switch beside the row is greyed.
 */
internal class RowGrey(
    val why: Greyed?,
    val written: Boolean,
    val dims: Boolean = true,
) {
    val usable get() = why == null
}

/** A row's own [greyed], or what greys everything around it. */
@Composable
internal fun rowGrey(greyed: Greyed?): RowGrey {
    val outer = LocalGreyed.current
    return RowGrey(outer ?: greyed, written = outer == null && greyed?.written == true)
}

/**
 * The reason inside a row (SPA's layouts draw it under the summary, at full contrast, through [LocalPreferenceNote]):
 * written, or only read by TalkBack. [opens]: the row still opens its page, so TalkBack says *not available* where a
 * dead row says *disabled*.
 */
@Composable
internal fun WithReason(
    grey: RowGrey,
    opens: Boolean = false,
    content: @Composable () -> Unit,
) {
    val why = grey.why
    val state = stringResource(R.string.ds_not_available)
    val note: (@Composable () -> Unit)? =
        why?.let {
            {
                Box(
                    Modifier.semantics {
                        if (!grey.written) text = AnnotatedString(it.reason)
                        if (opens && grey.dims) stateDescription = state
                    },
                ) { if (grey.written) SettingsBody(it.reason) }
            }
        }
    CompositionLocalProvider(LocalPreferenceNote provides note, content = content)
}

/**
 * A tap on it says [why]; only around what is greyed whole (the tap is seen before what is inside). TalkBack still reads
 * the control as disabled; its double tap falls back to a touch, which lands here too.
 */
@Composable
internal fun Modifier.saysWhy(why: Greyed?): Modifier {
    val current by rememberUpdatedState(why)
    val say by rememberUpdatedState(rememberGreyedAnswer())
    // there also while nothing is greyed: taken away during a tap (an amount typed, then Save), Compose would drop the tap
    return pointerInput(Unit) {
        awaitEachGesture {
            // on the way in: a disabled clickable takes the tap and does nothing with it (Compose 1.12). A scroll cancels
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (waitForUpOrCancellation(PointerEventPass.Initial) != null) current?.let(say)
        }
    }
}

/** The page's snackbar, for the reasons ([SettingsScaffoldPage] provides it); elsewhere, a toast. */
internal val LocalGreyedSnackbar = staticCompositionLocalOf<GreyedSnackbar?> { null }

internal class GreyedSnackbar(
    private val host: SnackbarHostState,
    private val view: View,
    private val scope: CoroutineScope,
) {
    private var showing: String? = null

    /** False where a snackbar wouldn't be seen (a dialog or a sheet is over the page) or would push out an *Undo*. */
    fun show(
        why: Greyed,
        from: View,
    ): Boolean {
        if (from.rootView !== view.rootView) return false
        val now = host.currentSnackbarData
        if (now != null && now.visuals.message == why.reason) return true
        if (now?.visuals?.actionLabel != null && now.visuals.message != showing) return false
        showing = why.reason
        scope.launch {
            now?.dismiss()
            val duration = if (why.fix == null) SnackbarDuration.Short else SnackbarDuration.Long
            if (host.showSnackbar(why.reason, why.fix?.label, duration = duration) ==
                SnackbarResult.ActionPerformed
            ) {
                why.fix?.onClick?.invoke()
            }
        }
        return true
    }
}

/** Says why something is greyed, with the haptic of a refused action. */
@Composable
internal fun rememberGreyedAnswer(): (Greyed) -> Unit {
    val view = LocalView.current
    val snackbar = LocalGreyedSnackbar.current
    val haptics = rememberHaptics()
    return remember(view, snackbar, haptics) { { why -> say(why, view, snackbar, haptics) } }
}

private var toast: Toast? = null

private fun say(
    why: Greyed,
    view: View,
    snackbar: GreyedSnackbar?,
    haptics: Haptics,
) {
    why.fix?.takeIf { it.atOnce }?.let { return it.onClick() }
    haptics.reject()
    if (snackbar?.show(why, view) == true) return
    // taps in a row show one toast, not a queue of them
    toast?.cancel()
    toast = Toast.makeText(view.context.applicationContext, why.reason, Toast.LENGTH_SHORT).also { it.show() }
}
