// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.rows

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion

/**
 * One step of a journey that ticks by itself as the app sees it done (the way back to the Libre app, *Keep it in
 * Sukrara*, *Read MiniMed Mobile*): a to-do ring, or the check that pops in (fade + scale, a snap with reduced motion)
 * with the confirm haptic when it ticks while shown. TalkBack reads the step with its state (*Done* / *To do* /
 * *Working* / *Failed*) and announces the change (a polite live region). [action]: the step's one button (*Open the
 * Libre app*), shown until it is done; [text] may carry spans (a language). [progress]: work running (done of total, total 0 = not known yet), drawn as a ring
 * that fills; [failed]: the step can't be done (the error mark, the reject haptic). [below]: help under the text.
 */
@Composable
fun StepRow(
    title: String,
    text: CharSequence?,
    done: Boolean,
    modifier: Modifier = Modifier,
    action: Pair<String, () -> Unit>? = null,
    progress: Pair<Int, Int>? = null,
    failed: Boolean = false,
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val haptics = rememberHaptics()
    val reduced = LocalReducedMotion.current
    var seen by remember { mutableStateOf(done) }
    var seenFailed by remember { mutableStateOf(failed) }
    LaunchedEffect(done) {
        if (done && !seen) haptics.confirm()
        seen = done
    }
    LaunchedEffect(failed) {
        if (failed && !seenFailed) haptics.reject()
        seenFailed = failed
    }
    val look =
        when {
            done -> StepLook.Done
            failed -> StepLook.Failed
            progress != null -> StepLook.Working
            else -> StepLook.ToDo
        }
    val state =
        stringResource(
            when (look) {
                StepLook.Done -> R.string.ds_step_done
                StepLook.Failed -> R.string.ds_step_failed
                StepLook.Working -> R.string.ds_step_working
                StepLook.ToDo -> R.string.ds_step_todo
            },
        )
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.groupCard),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .padding(16.dp)
                .semantics(mergeDescendants = true) {
                    stateDescription = state
                    liveRegion = LiveRegionMode.Polite
                },
            verticalAlignment = Alignment.Top,
        ) {
            AnimatedContent(look, transitionSpec = { Motion.fadeThrough(reduced) }, label = "step") { l ->
                when (l) {
                    StepLook.Working -> {
                        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            val (d, t) = progress ?: (0 to 0)
                            if (t > 0) {
                                CircularProgressIndicator(
                                    progress = { d.toFloat() / t },
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.5.dp,
                                )
                            } else {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                            }
                        }
                    }

                    else -> {
                        Icon(
                            painterResource(
                                when (l) {
                                    StepLook.Done -> R.drawable.ds_ic_check_circle
                                    StepLook.Failed -> R.drawable.ds_ic_error
                                    else -> R.drawable.ds_ic_step_todo
                                },
                            ),
                            contentDescription = null,
                            tint =
                                when (l) {
                                    StepLook.Done -> MaterialTheme.colorScheme.primary
                                    StepLook.Failed -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                // an AnnotatedString keeps its spans (MiniMed's quoted words in MiniMed's language)
                text?.let {
                    Text(
                        it as? AnnotatedString ?: AnnotatedString(it.toString()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (action != null && !done) {
                    OutlinedButton(onClick = action.second, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
                        Text(action.first)
                    }
                }
                below()
            }
        }
    }
}

private enum class StepLook { ToDo, Working, Done, Failed }
