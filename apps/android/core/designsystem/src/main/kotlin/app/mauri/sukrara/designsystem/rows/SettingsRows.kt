// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.rows

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import com.android.settingslib.spa.framework.compose.HighlightBox
import com.android.settingslib.spa.framework.compose.HighlightSurface
import com.android.settingslib.spa.framework.theme.SettingsDimension
import com.android.settingslib.spa.framework.theme.SettingsOpacity.alphaForEnabled
import com.android.settingslib.spa.framework.theme.SettingsShape
import com.android.settingslib.spa.framework.theme.SettingsSpace
import com.android.settingslib.spa.framework.theme.settingsBackground
import com.android.settingslib.spa.widget.button.ActionButton
import com.android.settingslib.spa.widget.button.ActionButtons
import com.android.settingslib.spa.widget.button.CategoryButton
import com.android.settingslib.spa.widget.preference.CheckboxPreference
import com.android.settingslib.spa.widget.preference.CheckboxPreferenceModel
import com.android.settingslib.spa.widget.preference.ListPreferenceOption
import com.android.settingslib.spa.widget.preference.LocalPreferenceBelow
import com.android.settingslib.spa.widget.preference.LocalPreferenceTitleMark
import com.android.settingslib.spa.widget.preference.MainSwitchPreference
import com.android.settingslib.spa.widget.preference.Preference
import com.android.settingslib.spa.widget.preference.PreferenceModel
import com.android.settingslib.spa.widget.preference.Radio2
import com.android.settingslib.spa.widget.preference.SwitchPreference
import com.android.settingslib.spa.widget.preference.SwitchPreferenceModel
import com.android.settingslib.spa.widget.preference.TwoTargetSwitchPreference
import com.android.settingslib.spa.widget.ui.Category
import com.android.settingslib.spa.widget.ui.CategoryTitle
import com.android.settingslib.spa.widget.ui.Footer
import com.android.settingslib.spa.widget.ui.SettingsBody

/*
 * The settings rows. Everything they draw is AOSP's own Compose settings library, SettingsLib SPA (:settingslib-spa,
 * android17-release), the code the stock Settings app draws its Compose pages with (the owner's rule, #168; the PoC's
 * docs/10-showcase.md "On AOSP's own settings library"):
 *
 *  - a group is SPA's Category (20 dp rounded card, 2 dp between rows, the title in primary above it);
 *  - rows are SPA's Preference / SwitchPreference / TwoTargetSwitchPreference (chevron, 40 dp line, switch with
 *    check / close thumb icons) / CheckboxPreference / RadioPreferences' Radio2, plus MainSwitchPreference, Footer,
 *    SettingsIntro and CategoryButton (SettingsLib's SectionButtonPreference) for the parts of a page around them.
 *
 * This file only adapts them to the app's calls (one function per kind of row) and adds what the app needs on top:
 * group titles that TalkBack reads as headings, a toggle haptic, read-only mirrored rows at full contrast, the error
 * colour for a row whose feature something outside the app blocks. Stock rows have no chevron. No row has an `enabled`:
 * what greys it is the reason it's greyed for ([Greyed], which every row says). Pages are drawn in SPA's SettingsTheme ([SettingsChrome]).
 */

/** The test tag of every row (the settings search index test reads each row's title, its first text, by it). */
const val ROW_TAG = "settings-row"

/** The test tag of a row's icon (tests check the rows that need one carry it). */
const val ROW_ICON_TAG = "settings-row-icon"

/**
 * Which drawable a row's icon is (no TalkBack effect): icons are there to tell rows apart, so tests check that no icon
 * repeats on a page.
 */
val RowIconRes = SemanticsPropertyKey<Int>("RowIconRes")

/**
 * The background a page of [SettingsGroup]s sits on (SPA's `settingsBackground`, as its scaffolds and its setup-wizard
 * `GlifScaffold` use): the groups' rows ([groupCard]) read as cards on it in both themes. On `surface` they didn't in
 * light (`surfaceBright` and `surface` are almost the same white), so setup's steps use this too.
 */
val ColorScheme.groupsBackground: Color get() = settingsBackground

/** A card of its own on [groupsBackground], in the colour of a group's rows (setup's choice and checklist cards). */
val ColorScheme.groupCard: Color get() = surfaceBright

/**
 * The title of a [SettingsGroup], on the semantics around its rows (no TalkBack effect): the settings search index test
 * checks each row's group against the index, which shows it in a result's breadcrumb ("Alerts › Quiet times").
 */
val SettingsGroupTitle = SemanticsPropertyKey<String>("SettingsGroupTitle")

/**
 * A group of rows: SPA's Category, with an optional [title] (announced as a heading by TalkBack) and [titleAction]
 * beside it (a section's Reset icon). Like SPA, the title shows only while the group has rows to show.
 */
@Composable
fun SettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    /** Beside the title (a section's Reset icon), end-aligned. */
    titleAction: (@Composable () -> Unit)? = null,
    /** Greys every row of the group; the reason stands once, under the title. */
    greyed: Greyed? = null,
    /** As [greyed], when the row above the group is the reason (its main switch): not written, as in [GreyedBelow]. */
    greyedAbove: Greyed? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val grey = rowGrey(greyed.takeIf { greyedAbove == null })
    // SPA's Category draws the card and gives its rows their surface; its own title has no heading semantics, so the
    // title is drawn above it in the same place (SPA: 4 dp above the title inside the category's padding, which then
    // pads the rows only: the title's bottom gives that 4 dp back). The rows are measured first and the title composed
    // only when they take space, in the same frame (no first frame without it).
    SubcomposeLayout(modifier.fillMaxWidth()) { constraints ->
        val loose = constraints.copy(minHeight = 0)
        // the group's title on the rows' semantics (no TalkBack effect): the search index test reads each row's group
        val rows =
            subcompose(GroupSlot.Rows) {
                Category(modifier = Modifier.semantics { if (title != null) this[SettingsGroupTitle] = title }) {
                    GreyedBelow(greyedAbove ?: greyed) { content() }
                }
            }.map { it.measure(loose) }
        val rowsHeight = rows.sumOf { it.height }
        val head =
            if ((title != null || grey.written) && rowsHeight > 0) {
                subcompose(GroupSlot.Title) {
                    Column {
                        title?.let { GroupTitle(it, titleAction) }
                        if (grey.written) GroupReason(grey.why!!)
                    }
                }.map { it.measure(loose) }
            } else {
                emptyList()
            }
        val headHeight = head.sumOf { it.height }
        val width = constraints.constrainWidth((rows + head).maxOfOrNull { it.width } ?: 0)
        layout(width, constraints.constrainHeight(headHeight + rowsHeight)) {
            var y = 0
            for (p in head + rows) {
                p.place(0, y)
                y += p.height
            }
        }
    }
}

private enum class GroupSlot { Title, Rows }

/** SPA's CategoryTitle where Category puts it, as a heading, with an optional end-aligned [action]. */
@Composable
private fun GroupTitle(
    title: String,
    action: (@Composable () -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = SettingsSpace.small1, end = if (action != null) SettingsSpace.extraSmall4 else SettingsSpace.small1)
            .padding(top = SettingsSpace.extraSmall4)
            .trimBottom(SettingsSpace.extraSmall4),
        verticalAlignment = Alignment.Bottom,
    ) {
        // a search result that names the group flashes its title (SPA's HighlightBox, as for a row)
        Box(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) { HighlightBox(title) { CategoryTitle(title) } }
        action?.invoke()
    }
}

/** Why the whole group is greyed, once, under its title. */
@Composable
private fun GroupReason(why: Greyed) {
    // under the title's words: CategoryTitle starts them 8 dp in
    Box(
        Modifier
            .padding(
                horizontal = SettingsSpace.small1 + SettingsSpace.extraSmall4,
            ).padding(top = SettingsSpace.extraSmall4)
            .saysWhy(why),
    ) {
        SettingsBody(why.reason)
    }
}

/** Reports [d] less height than the content takes (the content still draws there): a negative bottom padding. */
private fun Modifier.trimBottom(d: Dp) =
    layout { m, c ->
        val p = m.measure(c)
        layout(p.width, (p.height - d.roundToPx()).coerceAtLeast(0)) { p.place(0, 0) }
    }

/**
 * A section title outside a group (above free content such as the search's recent queries): SPA's CategoryTitle,
 * announced as a heading.
 */
@Composable
fun SettingsHeader(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier.semantics(mergeDescendants = true) { heading() }) { CategoryTitle(text) }
}

/** A row's icon as SPA draws it ([com.android.settingslib.spa.widget.ui.SettingsIcon]): 24 dp, onSurfaceVariant. */
@Composable
internal fun RowIcon(
    @DrawableRes icon: Int,
    warning: Boolean = false,
) {
    Icon(
        painterResource(icon),
        contentDescription = null,
        modifier = Modifier.size(SettingsDimension.itemIconSize).testTag(ROW_ICON_TAG).semantics { this[RowIconRes] = icon },
        tint = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun iconOf(
    @DrawableRes icon: Int?,
    leading: (@Composable () -> Unit)?,
    warning: Boolean = false,
): (@Composable () -> Unit)? = leading ?: icon?.let { { RowIcon(it, warning) } }

/**
 * Every row sits in a tagged box (the index test finds rows by it; it adds no layout and no TalkBack stop), inside
 * SPA's HighlightBox keyed by its [title]: the row a settings search result opened ([SettingsHighlight]) scrolls into
 * view and flashes, as stock Settings' search does.
 */
@Composable
private fun RowBox(
    title: String,
    modifier: Modifier = Modifier,
    /** Says why on a tap; its reason is under the summary or read by TalkBack. */
    grey: RowGrey? = null,
    /** The greyed row still opens its page: a tap does that. */
    opens: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(modifier.testTag(ROW_TAG).saysWhy(grey?.why.takeUnless { opens })) {
        if (grey?.why == null) HighlightBox(title, content) else WithReason(grey, opens) { HighlightBox(title, content) }
    }
}

/** A row showing a value this phone doesn't decide ([readOnly]), at full contrast: a tap says whose it is. */
@Composable
private fun theirs(why: String? = null) = RowGrey(why?.let(::Greyed) ?: greyedReadOnly(true), written = false)

private fun model(
    title: String,
    summary: CharSequence?,
    icon: (@Composable () -> Unit)?,
    enabled: Boolean,
    onClick: (() -> Unit)?,
    summaryDescription: String? = null,
) = object : PreferenceModel {
    override val title = title
    override val summary = { summary ?: "" }
    override val summaryContentDescription = { summaryDescription }
    override val icon = icon
    override val enabled = { enabled }
    override val onClick = onClick
}

private fun switchModel(
    title: String,
    summary: CharSequence?,
    icon: (@Composable () -> Unit)?,
    checked: Boolean,
    changeable: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
) = object : SwitchPreferenceModel {
    override val title = title
    override val summary = { summary ?: "" }
    override val icon = icon
    override val checked = { checked }
    override val changeable = { changeable }
    override val onCheckedChange = onCheckedChange
}

/** [text] in the error colour: a summary that says something outside the app stops the feature. */
@Composable
private fun warningText(text: CharSequence?): CharSequence? =
    text?.let {
        val error = MaterialTheme.colorScheme.error
        buildAnnotatedString { withStyle(SpanStyle(color = error)) { append(it) } }
    }

/**
 * SPA's SwitchPreference: the whole row toggles (TalkBack: "switch, on"). [greyed]: why it can't, under the [summary].
 * [readOnly]: a value this phone doesn't decide (a follower's mirrored setting): the switch shows it at full contrast
 * but can't be flipped (TalkBack: "switch, on, disabled"; the page says why and how to change it, a tap says it short).
 * [leading] replaces [icon] (an app's icon, [app.mauri.sukrara.designsystem.icons.ServiceIcon]): decorative.
 */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    greyed: Greyed? = null,
    readOnly: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    val i = iconOf(icon, leading)
    val grey = if (readOnly) theirs() else rowGrey(greyed)
    RowBox(title, modifier, grey) {
        if (readOnly) {
            SwitchPreference(switchModel(title, summary, i, checked, changeable = true, onCheckedChange = null), readOnlySwitch(checked))
        } else {
            SwitchPreference(
                switchModel(title, summary, i, checked, grey.usable) {
                    haptics.toggle(it)
                    onCheckedChange(it)
                },
            )
        }
    }
}

/**
 * Two targets in one row, SPA's TwoTargetSwitchPreference (AOSP's PrimarySwitchPreference): left of the chevron and
 * the line opens [onClick]'s page, the switch turns the thing on or off. TalkBack reads two nodes: the row and a
 * switch named [title]. [greyed]: the row and its switch, and the row still opens its page (people see what is there).
 * [switchGreyed]: only the switch; the row doesn't write that reason, so its [summary] or the page has to. [warning]: the thing is on but
 * something outside the app stops it (icon and summary in the error colour; the row opens the fix). [leading] replaces
 * [icon] as in [SwitchRow].
 */
@Composable
fun SplitSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    greyed: Greyed? = null,
    switchGreyed: Greyed? = null,
    warning: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    val shown = if (warning) warningText(summary) else summary
    val row = rowGrey(greyed)
    val grey = if (row.usable) RowGrey(switchGreyed, written = false, dims = false) else row
    // the row opens its page either way; the switch beside it says why
    RowBox(title, modifier, grey, opens = true) {
        TwoTargetSwitchPreference(
            switchModel(title, shown, iconOf(icon, leading, warning), checked, grey.usable) {
                haptics.toggle(it)
                onCheckedChange(it)
            },
            primaryEnabled = { row.usable },
            primaryClickable = { true },
            primaryOnClick = onClick,
            switchModifier = Modifier.saysWhy(grey.why),
        )
    }
}

/**
 * Opens another screen: SPA's Preference (stock rows show no chevron). [leading] replaces [icon] with other content
 * (the start page's [CategoryIcon], a picture): decorative, the title says what the row is. [warning]: something outside
 * the app blocks what the row is about (icon and summary in the error colour; the row opens the fix). [onClickLabel]:
 * what a tap does, for TalkBack, when the title doesn't say it ("Fix"). [summary] may be styled text (one paragraph per
 * line); [summaryDescription] = what TalkBack says for it instead (values in full). [trailing]: a status at the row's
 * end, decorative (Material's trailing icon for a status; [summaryDescription] says it): a follower's Bluetooth mark.
 * [greyed]: what its page is about can't be used now, and why; the row still opens the page, so people see what is
 * there, unless [opensGreyed] is false (there is nothing to see).
 */
@Composable
fun NavigationRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: CharSequence? = null,
    @DrawableRes icon: Int? = null,
    greyed: Greyed? = null,
    opensGreyed: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    warning: Boolean = false,
    onClickLabel: String? = null,
    summaryDescription: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shown = if (warning) warningText(summary) else summary
    val grey = rowGrey(greyed)
    val opens = !grey.usable && opensGreyed
    RowBox(title, modifier, grey, opens) {
        Preference(
            // greyed and tappable: the look from the model, the tap from the row's own modifier
            model(title, shown, iconOf(icon, leading, warning), grey.usable, onClick.takeUnless { opens }, summaryDescription),
            rowModifier = if (opens) Modifier.clickable(onClickLabel = onClickLabel, onClick = onClick) else Modifier,
            onClickLabel = onClickLabel,
            widget = trailing ?: {},
        )
    }
}

/**
 * Opens another app or a website: its name alone, its own icon, and the open icon at the row's end, which says the verb
 * (docs/SETTINGS.md §7; TalkBack: "double tap to open").
 */
@Composable
fun OpenRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    greyed: Greyed? = null,
    leading: (@Composable () -> Unit)? = null,
) = NavigationRow(
    title,
    onClick,
    modifier,
    summary = summary,
    icon = icon,
    greyed = greyed,
    // nothing to see in an app that isn't there
    opensGreyed = false,
    leading = leading,
    onClickLabel = stringResource(R.string.ds_open),
    trailing = {
        Icon(
            painterResource(R.drawable.ds_ic_open_in_new),
            contentDescription = null,
            Modifier.padding(start = 8.dp).size(20.dp).alphaForEnabled(rowGrey(greyed).usable),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    },
)

/**
 * Does something right here (copy, show, bring back) instead of opening a screen: SPA's Preference. [onClickLabel] says
 * what a tap does when the title doesn't ("Copy", "Import": TalkBack "double tap to copy" instead of "to activate").
 * The caller confirms the result (a haptic, a changed summary). [warning] as in [NavigationRow] (a failed step whose
 * way on is this action).
 */
@Composable
fun ActionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    greyed: Greyed? = null,
    leading: (@Composable () -> Unit)? = null,
    onClickLabel: String? = null,
    warning: Boolean = false,
) {
    val shown = if (warning) warningText(summary) else summary
    val grey = rowGrey(greyed)
    RowBox(title, modifier, grey) {
        Preference(model(title, shown, iconOf(icon, leading, warning), grey.usable, onClick), onClickLabel = onClickLabel)
    }
}

/**
 * A value that opens a choice or number dialog: the current [value] below the title (SPA ListPreference's summary).
 * [readOnly]: shown at full contrast but not opened (a follower's mirrored setting). [description]: what the thing is,
 * under its value, which is then in the text's colour. [leading] as in [NavigationRow].
 */
@Composable
fun ValueRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    greyed: Greyed? = null,
    readOnly: Boolean = false,
    description: String? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val grey = if (readOnly) theirs() else rowGrey(greyed)
    val shown = if (description == null) value else valueOver(value, description)
    RowBox(title, modifier, grey) {
        if (readOnly) {
            // full contrast, no click; TalkBack: "disabled" (as RestrictedSwitchPreference marks what can't change here)
            Preference(model(title, shown, iconOf(icon, leading), true, null), rowModifier = Modifier.semantics { disabled() })
        } else {
            Preference(model(title, shown, iconOf(icon, leading), grey.usable, onClick))
        }
    }
}

/** [value] in the text's colour over [description]; no value (*Period* of active insulin), the description alone. */
@Composable
private fun valueOver(
    value: String,
    description: String,
): CharSequence {
    if (value.isEmpty()) return description
    val ink = MaterialTheme.colorScheme.onSurface
    return buildAnnotatedString {
        withStyle(SpanStyle(color = ink)) { append(value) }
        append("\n")
        append(description)
    }
}

/** Not tappable: a fact (version, an address). [warning] as in [NavigationRow]: the [summary] says the way out. */
@Composable
fun InfoRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: CharSequence? = null,
    @DrawableRes icon: Int? = null,
    leading: (@Composable () -> Unit)? = null,
    warning: Boolean = false,
) {
    val shown = if (warning) warningText(summary) else summary
    RowBox(title, modifier) { Preference(model(title, shown, iconOf(icon, leading, warning), true, null)) }
}

/**
 * Free content (a slider, chips, a field) as one row of a group: the surface and corners SPA gives its own rows in a
 * category, with SPA's item padding. [title]: the row's name for the settings search, which flashes it like a row
 * ([SettingsHighlight]). [cover]: a picture above the content, from edge to edge.
 */
@Composable
fun CardRow(
    modifier: Modifier = Modifier,
    title: String? = null,
    cover: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = SettingsShape.CornerExtraSmall2
    val color = MaterialTheme.colorScheme.surfaceBright
    val column: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            cover?.invoke()
            Column(
                Modifier.fillMaxWidth().padding(SettingsDimension.itemPadding),
                verticalArrangement = Arrangement.spacedBy(SettingsSpace.extraSmall2),
                content = content,
            )
        }
    }
    if (title == null) {
        column(modifier.fillMaxWidth().clip(shape).background(color))
    } else {
        HighlightSurface(title, color, shape, modifier.fillMaxWidth().clip(shape)) { column(Modifier) }
    }
}

/**
 * Something that can't be undone (forget a sensor, start fresh): a plain row, like stock Settings' "Forget" / "Erase",
 * and a confirmation saying what happens ([confirmText]) before [onConfirm] runs, its action in the error colour.
 * Cancel leaves everything as it was.
 */
@Composable
fun DangerRow(
    title: String,
    confirmTitle: String,
    confirmText: String,
    confirmAction: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    greyed: Greyed? = null,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val grey = rowGrey(greyed)
    RowBox(title, modifier, grey) { Preference(model(title, summary, iconOf(icon, null), grey.usable, onClick = { asking = true })) }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(confirmTitle) },
            text = { Text(confirmText) },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    haptics.confirm()
                    onConfirm()
                }) { Text(confirmAction, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.ds_cancel)) } },
        )
    }
}

/**
 * One option of a choice that stays on the page (two or three options that shouldn't hide behind a dialog): SPA
 * RadioPreferences' row (Radio2); the whole row selects (TalkBack: "radio button, selected"). Put the options of one
 * choice in one [SettingsGroup] with `Modifier.selectableGroup()`. [icon] / [leading] after the radio button, as SPA
 * draws an option's icon. [tag]: what the option needs, as a label at the row's end ([RowTag], e.g. *Root*). [mark]: a
 * label that judges it (*Recommended*), right after the title, so it never takes the room of [below]: what the option
 * looks like, under its texts (decorative: the texts say it).
 */
@Composable
fun RadioRow(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    greyed: Greyed? = null,
    @DrawableRes icon: Int? = null,
    leading: (@Composable () -> Unit)? = null,
    tag: String? = null,
    mark: String? = null,
    below: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    val grey = rowGrey(greyed)
    // SPA greys an option's texts, not its icon
    val picture = iconOf(icon, leading)
    val i: (@Composable () -> Unit)? =
        if (picture == null || grey.usable) picture else ({ Box(Modifier.alphaForEnabled(false)) { picture() } })
    RowBox(title, modifier, grey) {
        CompositionLocalProvider(
            LocalPreferenceTitleMark provides mark?.let { { Box(Modifier.alphaForEnabled(grey.usable)) { RowTag(it) } } },
            LocalPreferenceBelow provides below,
        ) {
            Radio2(
                ListPreferenceOption(id = 1, text = title, summary = summary.orEmpty(), icon = i),
                if (selected) 1 else 0,
                grey.usable,
                trailing =
                    when {
                        tag != null -> ({ Box(Modifier.alphaForEnabled(grey.usable)) { RowTag(tag) } })
                        trailing != null -> ({ Box(Modifier.alphaForEnabled(grey.usable)) { trailing() } })
                        else -> null
                    },
            ) {
                if (!selected) haptics.tick()
                onSelect()
            }
        }
    }
}

/**
 * One option of a single choice that acts on tap (#267: no *Continue*): the tap does what picking it means (the next
 * step slides in, or a dialog says what it would change), so it is a button, not a radio button (WCAG 3.2.2: a control
 * that changes context says so). [inUse] marks the option in effect with [ChoiceMark] (a check and *In use*, in the
 * text's colour, that pops in); TalkBack: "[title], In use, [summary], button". A tick confirms the tap. Put the options
 * in one [SettingsGroup]. [leading] / [icon] as in [NavigationRow]; [tag] as in [RadioRow].
 */
@Composable
fun ChoiceRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    inUse: Boolean = false,
    greyed: Greyed? = null,
    @DrawableRes icon: Int? = null,
    leading: (@Composable () -> Unit)? = null,
    tag: String? = null,
) {
    val haptics = rememberHaptics()
    val state = if (inUse) stringResource(R.string.ds_in_use) else null
    val grey = rowGrey(greyed)
    RowBox(title, modifier, grey) {
        Preference(
            model(title, summary, iconOf(icon, leading), grey.usable, {
                haptics.tick()
                onClick()
            }),
            rowModifier =
                Modifier.semantics {
                    role = Role.Button
                    state?.let { stateDescription = it }
                },
            widget = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tag?.let { RowTag(it) }
                    ChoiceMark(inUse, Modifier.padding(start = 8.dp))
                }
            },
        )
    }
}

/**
 * THE mark of the option in effect in a choice that acts on tap ([ChoiceRow], setup's person cards): a check and *In
 * use* in the text's colour (a status, not an accent: the owner's rule for status marks). It pops in on the app's
 * spatial spring when [on] becomes true (reduced motion: at once) and takes no room while off. Decorative for TalkBack:
 * the row says its state.
 */
@Composable
fun ChoiceMark(
    on: Boolean,
    modifier: Modifier = Modifier,
    label: Boolean = true,
) {
    val reduced = LocalReducedMotion.current
    val scale = remember { Animatable(if (on) 1f else 0f) }
    LaunchedEffect(on) {
        if (on && !reduced) {
            scale.snapTo(0.4f)
            scale.animateTo(1f, Motion.fastSpatial())
        } else {
            scale.snapTo(if (on) 1f else 0f)
        }
    }
    if (!on) return
    Row(
        modifier
            .clearAndSetSemantics {}
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painterResource(R.drawable.ds_ic_check),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurface,
        )
        if (label) {
            Text(
                stringResource(R.string.ds_in_use),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * THE label for what an option needs (*Root*), at a row's end: a small tonal pill in the label style, as Material 3
 * draws a status that isn't an action (not a chip: it can't be tapped). TalkBack reads it with the row.
 */
@Composable
fun RowTag(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier
            .testTag(ROW_TAG_TAG)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
    )
}

/** [RowTag]'s test tag. */
const val ROW_TAG_TAG = "row-tag"

/** SPA's CheckboxPreference: the whole row toggles a check box at its end (an option, not a feature switch). */
@Composable
fun CheckboxRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    greyed: Greyed? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    val i = iconOf(icon, leading)
    val grey = rowGrey(greyed)
    RowBox(title, modifier, grey) {
        CheckboxPreference(
            object : CheckboxPreferenceModel {
                override val title = title
                override val summary = { summary.orEmpty() }
                override val icon = i
                override val checked = { checked }
                override val changeable = { grey.usable }
                override val onCheckedChange: (Boolean) -> Unit = {
                    haptics.toggle(it)
                    onCheckedChange(it)
                }
            },
        )
    }
}

/**
 * A feature's own switch at the top of its page, SPA's MainSwitchPreference ("Using the main setting to disable the
 * feature disables all other related settings"): a primaryContainer pill, title only. [note]: one line under the pill,
 * aligned with its title, in SPA's body style: what the state means ("All alerts are off"). [greyed]: why the switch
 * can't be used ("Sign in first"), in the note's place. [readOnly] as in [SwitchRow]; [readOnlyWhy] when it isn't the
 * wearer's choice. What the switch turns off goes in a [GreyedBelow].
 */
@Composable
fun MainSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    greyed: Greyed? = null,
    readOnly: Boolean = false,
    readOnlyWhy: String? = null,
    note: String? = null,
) {
    val haptics = rememberHaptics()
    val grey = if (readOnly) theirs(readOnlyWhy) else rowGrey(greyed)
    val line = grey.why?.reason?.takeIf { grey.written } ?: note
    // written under the pill, not in it
    RowBox(title, modifier, RowGrey(grey.why, written = false)) {
        Column {
            if (readOnly) {
                MainSwitchPreference(
                    switchModel(title, null, null, checked, changeable = true, onCheckedChange = null),
                    readOnlySwitch(checked),
                )
            } else {
                MainSwitchPreference(
                    switchModel(title, null, null, checked, grey.usable) {
                        haptics.toggle(it)
                        onCheckedChange(it)
                    },
                )
            }
            if (line != null) {
                // the pill's title starts 16 dp (its margin) + 32 dp (its padding) in
                Box(
                    Modifier.padding(
                        start = SettingsSpace.small1 + SettingsSpace.medium1,
                        end = SettingsSpace.medium1,
                        bottom = SettingsSpace.extraSmall4,
                    ),
                ) {
                    SettingsBody(line)
                }
            }
        }
    }
}

/**
 * One of [ActionButtonsRow]'s buttons: what it does ([text], short: "Send"), its symbol and its action. [spoken]: the whole
 * action for TalkBack where the symbol says the verb ("Open Garmin Connect" beside *Garmin Connect*).
 */
data class RowButton(
    val text: String,
    @DrawableRes val icon: Int,
    val spoken: String? = null,
    val onClick: () -> Unit,
)

/**
 * The actions on the thing a page is about, at its top (stock Settings' ActionButtonsPreference: App info's *Open /
 * Uninstall / Force stop*, a Bluetooth device's *Disconnect / Forget*), drawn by SPA's ActionButtons: a tonal icon
 * button with its label under it, side by side (stacked when a label would take four lines). Up to three or four; a tap
 * confirms with a haptic, and the page shows the result. TalkBack reads each as a button named by its label.
 */
@Composable
fun ActionButtonsRow(
    buttons: List<RowButton>,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val vectors = buttons.map { ImageVector.vectorResource(it.icon) }
    // SPA draws the labels in the content colour: the page's text colour, whatever surface is around
    Box(modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            ActionButtons(
                buttons.mapIndexed { i, b ->
                    ActionButton(b.text, vectors[i], spoken = b.spoken) {
                        haptics.confirm()
                        b.onClick()
                    }
                },
            )
        }
    }
}

/** RestrictedSwitchPreference's way for a switch this phone doesn't decide: no toggle, its state and role on the row. */
private fun readOnlySwitch(checked: Boolean) =
    Modifier.semantics {
        role = Role.Switch
        toggleableState = ToggleableState(checked)
        disabled()
    }

/**
 * A button under a group that adds to it or acts on the whole list ("Add reminder"): SettingsLib's
 * SectionButtonPreference, drawn by SPA's CategoryButton (a medium button in surfaceBright, the icon and text in the
 * text colour), start-aligned under the group.
 */
@Composable
fun SectionButton(
    @DrawableRes icon: Int,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    greyed: Greyed? = null,
    /** The whole action for TalkBack and the settings search where the icon says the verb: "Add reminder" beside a +. */
    spoken: String? = null,
) {
    val grey = rowGrey(greyed)
    val say = rememberGreyedAnswer()
    val act by rememberUpdatedState(onClick)
    val state: SemanticsPropertyReceiver.() -> Unit = {
        grey.why?.let {
            disabled()
            stateDescription = it.reason
        }
    }
    Box(
        modifier.padding(vertical = SettingsSpace.extraSmall4).then(
            if (spoken == null) {
                Modifier.semantics { state() }
            } else {
                Modifier.clearAndSetSemantics {
                    contentDescription = spoken
                    role = Role.Button
                    state()
                    if (grey.usable) {
                        onClick(label = null) {
                            act()
                            true
                        }
                    }
                }
            },
        ),
    ) {
        // a search result that names the button flashes it, as a row
        HighlightBox(spoken ?: text) {
            CategoryButton(
                ImageVector.vectorResource(icon),
                text,
                contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (grey.usable) 1f else DISABLED_ALPHA),
                onClick = { grey.why?.let(say) ?: onClick() },
            )
        }
    }
}

private const val DISABLED_ALPHA = 0.38f

/**
 * The pill that shows the hidden rest of a list: SettingsLib's NumberButtonPreference (what BannerMessagePreferenceGroup
 * puts under a list to expand its dismissed items): the [count] in a secondaryContainer circle, then [text], on a
 * surfaceBright pill, start-aligned with the list. [count] null: the pill without the number (*See less*).
 */
@Composable
fun NumberButton(
    count: Int?,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.padding(horizontal = SettingsSpace.small1, vertical = SettingsSpace.extraSmall4)) {
        Row(
            Modifier
                .clip(RoundedCornerShape(32.dp))
                .background(MaterialTheme.colorScheme.surfaceBright)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = SettingsSpace.small1, horizontal = SettingsSpace.small4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (count != null) {
                Box(
                    Modifier
                        .padding(end = SettingsSpace.extraSmall4)
                        .defaultMinSize(SettingsSpace.small4, SettingsSpace.small4)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = SettingsSpace.extraSmall2),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$count", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/**
 * The top of a page, AOSP TopIntroPreference: one or two sentences on what the page is for, in body large, on the
 * page background (SPA's SettingsIntro text with TopIntro's padding).
 */
@Composable
fun SettingsIntro(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.padding(
            start = SettingsSpace.small4,
            end = SettingsSpace.small4,
            top = SettingsSpace.extraSmall4,
            bottom = SettingsSpace.small1,
        ),
    ) {
        com.android.settingslib.spa.widget.ui
            .SettingsIntro(text)
    }
}

/** Explanations at the end of a page: SPA's Footer (an info icon, then the text below it); a search result flashes it. */
@Composable
fun FooterText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier) { HighlightBox(text) { Footer(text) } }
}
