// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.LiveUpdateApp
import app.mauri.sukrara.core.model.LiveUpdatesNow
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.icons.PackageIcon
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.GreyedFix
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewFrame
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.graph.PumpHere
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * *Hide the chip* (#345, #281): whether it is [on], the apps it doesn't hide for ([stays]), what shows [now] and whether a
 * glucose [alert] goes on, which brings the chip back.
 */
data class ChipHidePrefs(
    val on: Boolean = false,
    val stays: Set<String> = emptySet(),
    val now: LiveUpdatesNow = LiveUpdatesNow(),
    val alert: Boolean = false,
) {
    /** The apps the chip is hidden for now. */
    val hiddenFor: List<LiveUpdateApp> get() = now.apps.filter { on && !alert && it.pkg in now.showing && it.pkg !in stays }
}

class ChipHideActions(
    val setOn: (Boolean) -> Unit = {},
    /** Whether the chip hides for an app (its package). */
    val setHides: (pkg: String, hides: Boolean) -> Unit = { _, _ -> },
    /** Android's page of Sukrara's notification access. */
    val openAccess: () -> Unit = {},
    /** Android's switch of Sukrara's Live Updates. */
    val allowLiveUpdates: () -> Unit = {},
)

/** Why there is no chip to hide, null = there is one: another choice in Status bar, or Android has Sukrara's Live Updates off. */
@Composable
private fun chipNeeds(
    chip: Boolean,
    liveUpdates: Boolean,
    allow: (() -> Unit)? = null,
): Greyed? =
    greyedUnless(chip, stringResource(R.string.st_chip_needs_chip))
        ?: greyedUnless(
            liveUpdates,
            stringResource(R.string.st_chip_needs_live_updates),
            allow?.let { GreyedFix(stringResource(R.string.st_taps_allow), it) },
        )

/** The way to *Hide the chip* from Settings › Status bar: what it is, and why the chip isn't there now. */
@Composable
internal fun ChipHideRow(
    prefs: ChipHidePrefs,
    chip: Boolean,
    liveUpdates: Boolean,
    onOpen: () -> Unit,
) = SettingsGroup {
    val needs = chipNeeds(chip, liveUpdates)
    val hidden = prefs.hiddenFor.takeIf { needs == null }.orEmpty()
    val blocked = needs == null && prefs.on && !prefs.now.allowed
    NavigationRow(
        stringResource(R.string.st_chip_title),
        onOpen,
        summary =
            when {
                blocked -> stringResource(R.string.st_chip_needs_access)
                hidden.isNotEmpty() -> stringResource(R.string.st_chip_hidden_now, hidden.joinToString { it.name })
                needs == null && prefs.on -> stringResource(R.string.st_chip_summary_on)
                else -> stringResource(R.string.st_chip_summary)
            },
        icon = DsR.drawable.ds_ic_visibility_off,
        warning = blocked,
        greyed = needs,
    )
}

/**
 * Settings › Status bar › *Hide the chip*: the status bar beside another app's Live Update as the switch leaves it (on: for
 * an app it hides for and for one it doesn't), the switch, Android's notification access (which says what other apps show;
 * asked here only) and the apps seen so far, each with its own switch. The chip is hidden for a new app too, until it is
 * turned off here. [liveUpdates]: Android lets Sukrara post them; without, as without *Chip*, all is greyed.
 */
@Composable
fun ChipHideContent(
    prefs: NotificationPagePrefs,
    pump: PumpHere,
    actions: ChipHideActions,
    preview: OwnPreview,
    liveUpdates: Boolean,
    onBack: () -> Unit,
) {
    val hide = prefs.chipHide
    val needs = chipNeeds(prefs.style == NotificationStyle.Chip, liveUpdates, actions.allowLiveUpdates)
    val turnOn = stringResource(R.string.st_chip_turn_on)
    val access = stringResource(R.string.st_chip_needs_access)
    SettingsPage(stringResource(R.string.st_chip_title), onBack) {
        PreviewFrame(preview) { own ->
            val scene = if (own) prefs.yours else BarScene.example(prefs.config, pump.sendsIob)
            BesidePicture(scene, prefs, hide.on)
        }
        MainSwitchRow(
            stringResource(R.string.st_chip_switch),
            hide.on,
            actions.setOn,
            greyed = needs,
            note = stringResource(if (hide.on) R.string.st_chip_on else R.string.st_chip_off),
        )
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_source_saved_access),
                actions.openAccess,
                summary = accessSays(hide),
                icon = if (hide.now.allowed) DsR.drawable.ds_ic_notifications else DsR.drawable.ds_ic_notifications_off,
                warning = hide.on && needs == null && !hide.now.allowed,
                trailing = { OpensAndroid(greyed = false) },
            )
        }
        GreyedBelow(needs ?: greyedUnless(hide.on, turnOn) ?: greyedUnless(hide.now.allowed, access)) {
            Apps(hide, actions.setHides)
        }
        FooterText(stringResource(R.string.st_chip_footer))
    }
}

/** What the notification access is for now, and what else stops with it: a pump app is read through the same one. */
@Composable
private fun accessSays(hide: ChipHidePrefs): String {
    val now = hide.now
    val sees = stringResource(R.string.st_chip_access_on)
    return when {
        !now.allowed && now.restricted -> stringResource(R.string.st_chip_access_restricted)
        !now.allowed -> stringResource(R.string.st_chip_access_off)
        now.pump == PumpSystem.MiniMed && hide.on -> stringResource(R.string.st_chip_access_minimed_too, sees)
        now.pump == PumpSystem.MiniMed -> stringResource(R.string.st_chip_access_minimed)
        now.pump == PumpSystem.Omnipod5 && hide.on -> stringResource(R.string.st_chip_access_omnipod_too, sees)
        now.pump == PumpSystem.Omnipod5 -> stringResource(R.string.st_chip_access_omnipod)
        hide.on -> sees
        else -> stringResource(R.string.st_source_saved_access_summary)
    }
}

@Composable
private fun Apps(
    hide: ChipHidePrefs,
    onHides: (String, Boolean) -> Unit,
) = SettingsGroup(title = stringResource(R.string.st_chip_apps)) {
    if (hide.now.apps.isEmpty()) {
        InfoRow(
            stringResource(R.string.st_chip_no_apps),
            summary = stringResource(R.string.st_chip_no_apps_summary),
            icon = DsR.drawable.ds_ic_apps,
        )
    }
    for (app in hide.now.apps) {
        val hides = app.pkg !in hide.stays
        val what = stringResource(if (hides) R.string.st_chip_app_hides else R.string.st_chip_app_stays)
        SwitchRow(
            app.name,
            hides,
            { onHides(app.pkg, it) },
            summary = if (app.pkg in hide.now.showing) stringResource(R.string.st_chip_app_now, what) else what,
            leading = { PackageIcon(app.pkg) },
        )
    }
}

/**
 * The status bar while another app shows directions, as the page's switches leave it: [on], first for an app the chip hides
 * for, then for one it stays for, in the words of the apps' rows. As tall either way, so the switch never moves the page.
 */
@Composable
private fun BesidePicture(
    scene: BarScene,
    prefs: NotificationPagePrefs,
    on: Boolean,
) {
    val reduced = LocalReducedMotion.current
    AnimatedContent(on, transitionSpec = { Motion.fadeThrough(reduced) }, label = "chip-beside") { hides ->
        if (hides) {
            Column(Modifier.fillMaxWidth().heightIn(min = PICTURE), verticalArrangement = Arrangement.SpaceEvenly) {
                Bar(scene, prefs, ChipBeside.HIDES)
                Caption(R.string.st_chip_app_hides)
                Spacer(Modifier.height(4.dp))
                Bar(scene, prefs, ChipBeside.SHARES)
                Caption(R.string.st_chip_app_stays)
            }
        } else {
            Box(Modifier.fillMaxWidth().heightIn(min = PICTURE), contentAlignment = Alignment.Center) {
                Bar(scene, prefs, ChipBeside.ALONE)
            }
        }
    }
}

private val PICTURE = 116.dp

/** Its texts don't follow the text size: it is a picture. */
@Composable
private fun Bar(
    scene: BarScene,
    prefs: NotificationPagePrefs,
    beside: ChipBeside,
) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, 1f)) {
        StatusBarStrip(BarChoice(NotificationStyle.Chip, prefs.shows), scene, other = beside)
    }
}

@Composable
private fun Caption(
    @StringRes text: Int,
) = Text(
    stringResource(text),
    Modifier.padding(horizontal = 16.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodySmall,
)
