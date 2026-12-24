// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.message

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion

/**
 * THE short message at the bottom of the screen (#373): what was just done, with its way back ([action], *Undo*) and a
 * close button. M3's snackbar, and a swipe to either side takes it away. [done] = something was done: a check pops in
 * before the words (at once with reduced motion). It only takes touches on itself.
 *
 * On a page it is in [MessageHost]; the quick dialog draws it over other apps by itself.
 */
@Composable
fun MessageBar(
    text: String,
    modifier: Modifier = Modifier,
    done: Boolean = false,
    action: String? = null,
    onAction: () -> Unit = {},
    onClose: (() -> Unit)? = null,
    onSwipe: () -> Unit = { onClose?.invoke() },
    /** False while it must stay to say how something went. */
    swipes: Boolean = true,
) {
    val reduced = LocalReducedMotion.current
    SwipeToDismissBox(
        state = rememberSwipeToDismissBoxState(),
        modifier = modifier,
        backgroundContent = {},
        gesturesEnabled = swipes,
        onDismiss = { onSwipe() },
    ) {
        Snackbar(
            modifier = Modifier.padding(12.dp),
            action =
                action?.let {
                    {
                        TextButton(
                            onClick = onAction,
                            colors = ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionColor),
                        ) { Text(it) }
                    }
                },
            dismissAction =
                onClose?.let {
                    {
                        IconButton(onClick = it) {
                            Icon(painterResource(R.drawable.ds_ic_close), stringResource(R.string.ds_dismiss))
                        }
                    }
                },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (done) Check(reduced)
                AnimatedContent(text, transitionSpec = { Motion.fadeThrough(reduced) }, label = "message") { Text(it) }
            }
        }
    }
}

@Composable
private fun Check(reduced: Boolean) {
    val pop = remember { Animatable(if (reduced) 1f else 0.4f) }
    LaunchedEffect(Unit) { if (!reduced) pop.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
    Icon(
        painterResource(R.drawable.ds_ic_check_circle),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.inversePrimary,
        modifier =
            Modifier.padding(end = 12.dp).size(20.dp).graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            },
    )
}

/** A page's messages: [state]'s snackbars as [MessageBar]s. Every page uses this, never M3's own host. */
@Composable
fun MessageHost(
    state: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(state, modifier) { data ->
        val v = data.visuals
        // each its own swipe: a new one never starts where the last was swiped to
        key(data) {
            MessageBar(
                text = v.message,
                done = v is DoneVisuals,
                action = v.actionLabel,
                onAction = data::performAction,
                onClose = if (v.withDismissAction) data::dismiss else null,
                onSwipe = data::dismiss,
            )
        }
    }
}

/** A message about something done: [MessageBar] with its check. */
internal data class DoneVisuals(
    override val message: String,
    override val actionLabel: String?,
    override val duration: SnackbarDuration,
) : SnackbarVisuals {
    override val withDismissAction = true
}
