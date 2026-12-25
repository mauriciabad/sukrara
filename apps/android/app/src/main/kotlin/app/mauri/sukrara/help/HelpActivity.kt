// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.help

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.res.stringResource
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.MainActivity
import app.mauri.sukrara.OpenedByPersonActivity.Companion.byItself
import app.mauri.sukrara.Store
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.support.ReportKind
import app.mauri.sukrara.core.model.support.ReportPlace
import app.mauri.sukrara.designsystem.motion.ScreenHost
import app.mauri.sukrara.designsystem.motion.ScreenMotion
import app.mauri.sukrara.designsystem.open
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.SettingsChrome
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.help.AboutPhoneContent
import app.mauri.sukrara.feature.settings.help.ActivityContent
import app.mauri.sukrara.feature.settings.help.CannotOpenActions
import app.mauri.sukrara.feature.settings.help.CannotOpenContent
import app.mauri.sukrara.feature.settings.help.CheckSentContent
import app.mauri.sukrara.feature.settings.help.CoverContent
import app.mauri.sukrara.feature.settings.help.CrashPartContent
import app.mauri.sukrara.feature.settings.help.ReportActions
import app.mauri.sukrara.feature.settings.help.ReportContent
import app.mauri.sukrara.feature.settings.help.SupportContact
import app.mauri.sukrara.feature.settings.openUrl

/**
 * The report, the idea and *Sukrara can't open* (#312), in the help process ([HelpProcess]): the same pages whether
 * Sukrara works or not. It reads and writes only files, never the graph.
 *
 * - [ACTION_CANNOT_OPEN]: the crash page ([StartGuard], its notification).
 * - [NavTargets.ACTION_REPORT] / [NavTargets.ACTION_IDEA]: from Settings, a card, a widget's or the watch's page.
 * - The icon's shortcut and Android's App info (*Additional settings in the app*): the crash page while Sukrara keeps
 *   stopping, else Sukrara's own page.
 * - A picture shared to Sukrara (the manifest's `.help.SharePicture`): covered first, then the report.
 *
 * Other apps reach it only through the two exported aliases, and then only for what those are for: no app can make
 * Sukrara say that it can't open.
 */
class HelpActivity : ComponentActivity() {
    private val model: HelpViewModel by viewModels()

    private val picker =
        registerForActivityResult(PickVisualMedia()) { uri -> uri?.let(model::cover) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // also after Android ended this process meanwhile: the draft is on disk, the page opens with it again
        if (model.ui.value.stack
                .isEmpty() && !open(intent)
        ) {
            return finish()
        }
        setContent { SukraraTheme { Pages() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    /** The crash page seen again later, with Sukrara working meanwhile: Sukrara, not a warning that is no longer true. */
    override fun onRestart() {
        super.onRestart()
        if (model.ui.value.stack == listOf(HelpScreen.CannotOpen) && StartGuard.mended(this)) {
            // on a phone without a screen lock the screen that wakes is enough for it
            openPage(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).byItself())
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        model.back(this)
    }

    override fun onStop() {
        model.keepNow()
        super.onStop()
    }

    /** Shows what [i] asks for; false = it was for Sukrara itself, which opens. */
    private fun open(i: Intent): Boolean {
        val stopping = StartGuard.stopping(this)
        val own = i.component?.className == HelpActivity::class.java.name
        when (i.action.takeIf { own || it == Intent.ACTION_SEND || it == Intent.ACTION_APPLICATION_PREFERENCES }) {
            ACTION_CANNOT_OPEN -> {
                model.start(HelpScreen.CannotOpen)
            }

            NavTargets.ACTION_REPORT -> {
                val place = i.getStringExtra(NavTargets.EXTRA_REPORT_PLACE)?.let { p -> ReportPlace.entries.firstOrNull { it.name == p } }
                model.report(ReportKind.Problem, place, i.getBooleanExtra(NavTargets.EXTRA_REPORT_CRASH, false))
            }

            NavTargets.ACTION_IDEA -> {
                model.report(ReportKind.Idea)
            }

            Intent.ACTION_SEND -> {
                // only what Android's share sheet gives with it: a picture, read once
                val picture = IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)?.takeIf { it.scheme == "content" }
                model.report(ReportKind.Problem)
                picture?.let(model::cover)
            }

            // the icon's shortcut, App info's Additional settings in the app
            else -> {
                if (!stopping) {
                    val to = if (i.action == Intent.ACTION_APPLICATION_PREFERENCES) NavTargets.ACTION_SETTINGS else NavTargets.ACTION_HELP
                    openPage(Intent(this, MainActivity::class.java).setAction(to).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return false
                }
                model.start(HelpScreen.CannotOpen)
            }
        }
        return true
    }

    @Composable
    private fun Pages() {
        val ui by model.ui.collectAsStateWithLifecycle()
        LaunchedEffect(ui.stack.isEmpty()) { if (ui.stack.isEmpty()) finish() }
        if (ui.stack.isEmpty()) return
        // Back from a part returns to where the report was scrolled; a page that left starts anew
        val places = rememberSaveableStateHolder()
        LaunchedEffect(ui.stack) { (HelpScreen.entries - ui.stack.toSet()).forEach(places::removeState) }
        SettingsChrome {
            ScreenHost(ui.stack, { it }, { ScreenMotion.Page }, { model.pop() }) { screen ->
                places.SaveableStateProvider(screen) { Page(screen, ui) }
            }
        }
    }

    @Composable
    private fun Page(
        screen: HelpScreen,
        ui: HelpUi,
    ) {
        when (screen) {
            HelpScreen.CannotOpen -> {
                CannotOpenContent(
                    ui.facts.follower,
                    ui.full,
                    CannotOpenActions(
                        tryAgain = ::tryAgain,
                        report = { model.report(ReportKind.Problem, crash = true, over = true) },
                        update = { openUrl(Store.UPDATES_URL) },
                        freeSpace = { openPage(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS), Intent(Settings.ACTION_SETTINGS)) },
                    ),
                )
            }

            HelpScreen.Report -> {
                ReportContent(
                    ui.report,
                    ReportActions(
                        edit = model::edit,
                        addPicture = { picker.open(this, PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                        coverPicture = model::coverAgain,
                        removePicture = model::removePicture,
                        openAbout = { model.push(HelpScreen.About) },
                        openActivity = { model.push(HelpScreen.Activity) },
                        openCrash = { model.push(HelpScreen.Crash) },
                        sendEmail = { model.send(this, email = true) },
                        sendOther = { model.send(this, email = false) },
                        copyAddress = ::copyAddress,
                        delete = model::delete,
                        back = ::leave,
                    ),
                    deleted = ui.deleted,
                    onUndoDelete = model::undoDelete,
                    onUndoEnd = model::deletedSeen,
                )
            }

            HelpScreen.About -> {
                val idea = ui.report.kind == ReportKind.Idea
                AboutPhoneContent(
                    stringResource(if (idea) R.string.st_idea_version else R.string.st_rep_about),
                    ui.aboutLines,
                    ui.report.draft.about,
                    { model.edit(ui.report.draft.copy(about = it)) },
                    model::pop,
                )
            }

            HelpScreen.Activity -> {
                ActivityContent(
                    ui.activity,
                    ui.report.draft.span,
                    { model.edit(ui.report.draft.copy(span = it)) },
                    ui.report.draft.activity,
                    { model.edit(ui.report.draft.copy(activity = it)) },
                    model::pop,
                )
            }

            HelpScreen.Crash -> {
                CrashPartContent(
                    ui.crash,
                    ui.report.draft.crash,
                    { model.edit(ui.report.draft.copy(crash = it)) },
                    model::pop,
                )
            }

            HelpScreen.Cover -> {
                ui.covering?.let { CoverContent(it, model::pop, model::covered) }
            }

            HelpScreen.Sent -> {
                CheckSentContent(
                    ui.report.kind,
                    ui.handedByEmail,
                    onDone = {
                        model.done()
                        finish()
                    },
                    onAgain = { model.send(this, ui.handedByEmail) },
                    onBack = ::leave,
                )
            }
        }
    }

    /** Back from the report: to the page under it, or out (the draft stays). */
    private fun leave() {
        if (model.ui.value.stack.size > 1) model.pop() else finish()
    }

    /** Sukrara opens the normal way; if it crashes again, [StartGuard] brings this page back. */
    private fun tryAgain() {
        openPage(
            Intent(this, MainActivity::class.java)
                .putExtra(NavTargets.EXTRA_BY_PERSON, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }

    private fun copyAddress() =
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Sukrara", SupportContact.EMAIL))

    companion object {
        const val ACTION_CANNOT_OPEN = "app.mauri.sukrara.action.CANNOT_OPEN"

        fun cannotOpen(context: Context): Intent =
            Intent(ACTION_CANNOT_OPEN)
                .setClass(context, HelpActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
