// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.data.support.ReportDraft
import app.mauri.sukrara.core.model.support.ActivitySpan
import app.mauri.sukrara.core.model.support.ReportKind
import app.mauri.sukrara.core.model.support.ReportPlace
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeDefaults
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsHeader
import app.mauri.sukrara.designsystem.rows.SplitSwitchRow
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.showUndo
import app.mauri.sukrara.feature.settings.ProjectLinks
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import com.android.settingslib.spa.framework.theme.SettingsShape
import app.mauri.sukrara.core.designsystem.R as DsR

/** What the report's page shows; every text of it is what will be sent. */
data class ReportUi(
    val kind: ReportKind,
    val draft: ReportDraft,
    /** *About this phone* in one line (an idea: the version). */
    val about: String,
    /** The last crash and when ("Today at 3:12"); null = none to send. */
    val crashAt: String? = null,
    /** This phone follows someone: whose health a report speaks of, and where the readings come from. */
    val follower: Boolean = false,
    val followed: String? = null,
    /** An app on this phone writes emails. */
    val email: Boolean = true,
    /** The covered pictures, by name; a missing one is still being read. */
    val pictures: Map<String, ImageBitmap> = emptyMap(),
    /** The last picture couldn't be read. */
    val pictureFailed: Boolean = false,
    /** Changes when the draft is another one (opened, deleted, brought back), not when it is written in. */
    val fresh: Int = 0,
)

/** What the page can do. */
class ReportActions(
    val edit: (ReportDraft) -> Unit,
    val addPicture: () -> Unit,
    val coverPicture: (String) -> Unit,
    val removePicture: (String) -> Unit,
    val openAbout: () -> Unit,
    val openActivity: () -> Unit,
    val openCrash: () -> Unit,
    val sendEmail: () -> Unit,
    val sendOther: () -> Unit,
    val copyAddress: () -> Unit,
    val delete: () -> Unit,
    val back: () -> Unit,
)

/** At most this many pictures: five screenshots fit in an email. */
const val MAX_PICTURES = 5

/**
 * *Report a problem* and *Suggest an idea* (#312): the person's words, what goes with them (each part opens and shows
 * all of it, its switch leaves it out), what is never in it, what sending agrees to, and the two ways to send.
 */
@Composable
fun ReportContent(
    ui: ReportUi,
    actions: ReportActions,
    modifier: Modifier = Modifier,
    /** The draft was just deleted: *Undo* shows, here where it was. */
    deleted: Boolean = false,
    onUndoDelete: () -> Unit = {},
    onUndoEnd: () -> Unit = {},
) {
    val idea = ui.kind == ReportKind.Idea
    val draft = ui.draft
    val snackbar = remember { SnackbarHostState() }
    val gone = stringResource(R.string.st_help_draft_deleted)
    val undo = stringResource(R.string.st_help_undo)
    val undoDelete by rememberUpdatedState(onUndoDelete)
    val undoEnd by rememberUpdatedState(onUndoEnd)
    LaunchedEffect(deleted) {
        if (!deleted) return@LaunchedEffect
        if (snackbar.showUndo(gone, undo)) undoDelete() else undoEnd()
    }
    SettingsPage(
        stringResource(if (idea) R.string.st_help_idea else DsR.string.ds_report_problem),
        actions.back,
        modifier,
        snackbar = snackbar,
        actions = {
            if (draft.worthKeeping) {
                IconButton(actions.delete) {
                    Icon(painterResource(DsR.drawable.ds_ic_delete), contentDescription = stringResource(R.string.st_rep_delete))
                }
            }
        },
    ) {
        if (ui.follower && !idea) {
            NoticeCard(
                ui.followed?.let { stringResource(R.string.st_rep_following, it) } ?: stringResource(R.string.st_rep_following_unnamed),
                Modifier.padding(NoticeDefaults.PageMargins),
                icon = DsR.drawable.ds_ic_group,
            )
        }
        key(ui.fresh) {
            Words(
                draft.words,
                { actions.edit(draft.copy(words = it)) },
                stringResource(if (idea) R.string.st_idea_what else R.string.st_rep_what),
                stringResource(if (idea) R.string.st_idea_hint else R.string.st_rep_what_hint),
            )
        }
        if (!idea) Places(draft.place) { actions.edit(draft.copy(place = it)) }
        Parts(ui, actions)
        if (!idea) Paragraph(stringResource(R.string.st_rep_never), quiet = true)
        Consent(ui)
        Send(ui, actions)
        if (idea) {
            val uri = LocalUriHandler.current
            SettingsGroup {
                NavigationRow(
                    stringResource(R.string.st_idea_github),
                    { uri.openUri(ProjectLinks.ISSUES_URL) },
                    summary = stringResource(R.string.st_idea_github_summary),
                    icon = DsR.drawable.ds_ic_public,
                    trailing = { Trailing(DsR.drawable.ds_ic_open_in_new) },
                )
            }
        }
    }
}

/**
 * The person's words, from [words] on: the label and the hint under it are both there before a tap. It grows with them and
 * never scrolls inside (Material's multi-line field for phones, m3.material.io/components/text-fields/guidelines): the
 * page scrolls, and keeps the line being written above the keyboard.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Words(
    words: String,
    onChange: (String) -> Unit,
    label: String,
    hint: String,
) {
    val state = rememberTextFieldState(words)
    val changed by rememberUpdatedState(onChange)
    val kept by rememberUpdatedState(words)
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect { if (it != kept) changed(it) } }
    OutlinedTextField(
        state,
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        labelPosition = TextFieldLabelPosition.Inside(true),
        label = { Text(label) },
        placeholder = { Text(hint) },
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5),
        shape = SettingsShape.CornerExtraLarge1,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceBright,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceBright,
            ),
    )
}

@Composable
private fun Places(
    place: ReportPlace,
    onPick: (ReportPlace) -> Unit,
) = Column {
    SettingsHeader(stringResource(R.string.st_rep_where), Modifier.padding(start = 16.dp))
    Chips(ReportPlace.entries, place, { stringResource(it.label) }, onPick)
}

private val ReportPlace.label
    get() =
        when (this) {
            ReportPlace.App -> R.string.st_rep_where_app
            ReportPlace.Widget -> R.string.st_rep_where_widget
            ReportPlace.Notification -> R.string.st_rep_where_notification
            ReportPlace.Watch -> R.string.st_rep_where_watch
        }

/** One of a few, side by side: Material's filter chips as a radio group. */
@Composable
internal fun <T> Chips(
    all: List<T>,
    chosen: T,
    label: @Composable (T) -> String,
    onPick: (T) -> Unit,
) {
    val haptics =
        app.mauri.sukrara.designsystem.haptics
            .rememberHaptics()
    FlowRow(
        Modifier.padding(horizontal = 16.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (one in all) {
            FilterChip(
                selected = one == chosen,
                onClick = {
                    haptics.tick()
                    onPick(one)
                },
                label = { Text(label(one)) },
                leadingIcon =
                    if (one == chosen) {
                        { Icon(painterResource(DsR.drawable.ds_ic_check), contentDescription = null, Modifier.size(18.dp)) }
                    } else {
                        null
                    },
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
    }
}

@Composable
private fun Parts(
    ui: ReportUi,
    actions: ReportActions,
) {
    val draft = ui.draft
    val idea = ui.kind == ReportKind.Idea
    SettingsGroup(title = stringResource(R.string.st_rep_parts)) {
        NavigationRow(
            stringResource(R.string.st_rep_picture),
            actions.addPicture,
            summary = stringResource(if (ui.pictureFailed) R.string.st_rep_picture_failed else R.string.st_rep_picture_summary),
            icon = DsR.drawable.ds_ic_image,
            greyed = greyedUnless(draft.pictures.size < MAX_PICTURES, stringResource(R.string.st_rep_picture_most, MAX_PICTURES)),
            onClickLabel = stringResource(R.string.st_rep_picture_add),
            trailing = { Trailing(DsR.drawable.ds_ic_add) },
        )
        if (draft.pictures.isNotEmpty()) CardRow { Thumbnails(ui, actions) }
        if (ui.crashAt != null && !idea) {
            SplitSwitchRow(
                stringResource(R.string.st_rep_crash),
                draft.crash,
                { actions.edit(draft.copy(crash = it)) },
                actions.openCrash,
                summary = ui.crashAt,
                icon = DsR.drawable.ds_ic_error,
            )
        }
        SplitSwitchRow(
            stringResource(if (idea) R.string.st_idea_version else R.string.st_rep_about),
            draft.about,
            { actions.edit(draft.copy(about = it)) },
            actions.openAbout,
            summary = ui.about,
            icon = DsR.drawable.ds_ic_smartphone,
        )
        if (!idea) {
            SplitSwitchRow(
                stringResource(R.string.st_rep_activity),
                draft.activity,
                { actions.edit(draft.copy(activity = it)) },
                actions.openActivity,
                summary = stringResource(draft.span.summary),
                icon = DsR.drawable.ds_ic_receipt_long,
            )
        }
    }
}

internal val ActivitySpan.summary
    get() =
        when (this) {
            ActivitySpan.Day -> R.string.st_rep_activity_day
            ActivitySpan.TwoDays -> R.string.st_rep_activity_two
            ActivitySpan.All -> R.string.st_rep_activity_all
        }

@Composable
private fun Trailing(icon: Int) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
}

/** The pictures as they will be sent: a tap covers more of one, its × takes it out. */
@Composable
private fun Thumbnails(
    ui: ReportUi,
    actions: ReportActions,
) {
    FlowRow(
        Modifier.padding(start = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ui.draft.pictures.forEachIndexed { i, name ->
            val cover = stringResource(R.string.st_rep_picture_cover, i + 1)
            Box {
                Surface(
                    Modifier
                        .size(width = 84.dp, height = 124.dp)
                        .clip(SettingsShape.CornerMedium)
                        .clickable(role = Role.Button) { actions.coverPicture(name) }
                        .semantics { contentDescription = cover },
                    shape = SettingsShape.CornerMedium,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    ui.pictures[name]?.let {
                        Image(it, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                    }
                }
                IconButton(
                    { actions.removePicture(name) },
                    Modifier.align(Alignment.TopEnd),
                    colors =
                        IconButtonDefaults.iconButtonColors(
                            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        ),
                ) {
                    Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.inverseSurface) {
                        Icon(
                            painterResource(DsR.drawable.ds_ic_close),
                            contentDescription = stringResource(R.string.st_rep_picture_remove, i + 1),
                            Modifier.padding(4.dp).size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

/** A paragraph of the page between its groups, aligned with their titles. */
@Composable
internal fun Paragraph(
    text: String,
    quiet: Boolean = false,
) = Text(
    text,
    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
    style = MaterialTheme.typography.bodyMedium,
    color = if (quiet) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
)

/** What sending agrees to, right above the buttons, with the link to how reports are handled. */
@Composable
private fun Consent(ui: ReportUi) {
    val words =
        stringResource(
            when {
                ui.kind == ReportKind.Idea -> R.string.st_rep_consent_idea
                ui.follower -> R.string.st_rep_consent_follower
                else -> R.string.st_rep_consent
            },
        )
    val link = stringResource(R.string.st_rep_handled)
    val style = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    Text(
        buildAnnotatedString {
            append(words)
            append(' ')
            withLink(LinkAnnotation.Url(SupportContact.HANDLED_URL, style)) { append(link) }
        },
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun Send(
    ui: ReportUi,
    actions: ReportActions,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SelectionContainer {
            Text(
                stringResource(R.string.st_rep_to, SupportContact.EMAIL),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Greyable(greyedUnless(ui.email, stringResource(R.string.st_rep_email_none))) { usable ->
                Button(actions.sendEmail, enabled = usable) { Text(stringResource(R.string.st_rep_email)) }
            }
            val other: @Composable () -> Unit = {
                Icon(painterResource(DsR.drawable.ds_ic_share), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                Box(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.st_rep_other))
            }
            if (ui.email) FilledTonalButton(actions.sendOther) { other() } else Button(actions.sendOther) { other() }
        }
        AnimatedVisibility(!ui.email) {
            Column {
                Text(
                    stringResource(R.string.st_rep_no_email),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(actions.copyAddress) { Text(stringResource(R.string.st_rep_copy_address)) }
            }
        }
    }
}

/**
 * Back from the app the report was handed to: Android doesn't say whether it was sent, so the page says so and asks to
 * check. *Done* ends it, *Open again* hands it over once more; leaving keeps it as a draft.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CheckSentContent(
    kind: ReportKind,
    /** Handed to an email app (else to another one: an answer needs a way back). */
    email: Boolean,
    onDone: () -> Unit,
    onAgain: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsPage(stringResource(if (kind == ReportKind.Idea) R.string.st_help_idea else DsR.string.ds_report_problem), onBack, modifier) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = SettingsShape.CornerExtraLarge1, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(
                    painterResource(if (email) DsR.drawable.ds_ic_mail else DsR.drawable.ds_ic_share),
                    contentDescription = null,
                    Modifier.padding(20.dp).size(32.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Box(Modifier.height(4.dp))
            Text(stringResource(R.string.st_help_sent), style = MaterialTheme.typography.titleLargeEmphasized)
            Text(
                stringResource(if (email) R.string.st_rep_check_text else R.string.st_rep_check_other),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onDone) { Text(stringResource(R.string.st_rep_done)) }
                FilledTonalButton(onAgain) { Text(stringResource(R.string.st_rep_again)) }
            }
            Text(
                stringResource(R.string.st_rep_done_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
