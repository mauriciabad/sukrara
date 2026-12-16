// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.help

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.Store
import app.mauri.sukrara.core.data.diag.CrashRecord
import app.mauri.sukrara.core.data.support.RecentActivity
import app.mauri.sukrara.core.data.support.ReportDraft
import app.mauri.sukrara.core.data.support.ReportFiles
import app.mauri.sukrara.core.data.support.SupportFacts
import app.mauri.sukrara.core.model.support.ReportKind
import app.mauri.sukrara.core.model.support.ReportPlace
import app.mauri.sukrara.core.model.support.ReportText
import app.mauri.sukrara.designsystem.opensOneOf
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.help.AboutLine
import app.mauri.sukrara.feature.settings.help.AboutPhone
import app.mauri.sukrara.feature.settings.help.CoverBox
import app.mauri.sukrara.feature.settings.help.MAX_PICTURES
import app.mauri.sukrara.feature.settings.help.Pictures
import app.mauri.sukrara.feature.settings.help.ReportMail
import app.mauri.sukrara.feature.settings.help.ReportUi
import app.mauri.sukrara.feature.settings.help.whenWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration
import java.time.Instant

/** The pages of [HelpActivity]. */
enum class HelpScreen { CannotOpen, Report, About, Activity, Crash, Cover, Sent }

data class HelpUi(
    val stack: List<HelpScreen> = emptyList(),
    val facts: SupportFacts = SupportFacts(),
    /** The phone has next to no room left: why Sukrara may not open. */
    val full: Boolean = false,
    val report: ReportUi = ReportUi(ReportKind.Problem, ReportDraft(), ""),
    val aboutLines: List<AboutLine> = emptyList(),
    /** The log's lines as they will be sent; null = being read. */
    val activity: List<String>? = null,
    /** The crash record as it will be sent. */
    val crash: String = "",
    val covering: Bitmap? = null,
    val handedByEmail: Boolean = true,
    /** The draft was just deleted: *Undo* shows. */
    val deleted: Boolean = false,
)

/**
 * What [HelpActivity] shows, from files alone: the draft ([ReportFiles], kept at every change), the log
 * ([RecentActivity]), the crash record and what Sukrara last wrote down about this phone.
 */
internal class HelpViewModel(
    private val app: Application,
) : AndroidViewModel(app) {
    private val files = ReportFiles(app)
    private val state = MutableStateFlow(HelpUi())
    val ui: StateFlow<HelpUi> = state.asStateFlow()
    private var keeping: Job? = null
    private var reading: Job? = null

    /** The covered picture being covered again; null = a new one. */
    private var again: String? = null

    /** One page alone ([HelpScreen.CannotOpen]), read again each time it is asked for. */
    fun start(screen: HelpScreen) = state.update { it.copy(stack = listOf(screen), facts = files.facts(), full = full()) }

    fun push(screen: HelpScreen) = state.update { it.copy(stack = it.stack + screen) }

    fun pop() {
        if (state.value.stack.lastOrNull() == HelpScreen.Cover) again = null
        state.update { s ->
            s.copy(stack = s.stack.dropLast(1), covering = if (s.stack.lastOrNull() == HelpScreen.Cover) null else s.covering)
        }
    }

    /**
     * The report's page: the draft left last time, else a new one. [place]: where the person came from; [crash]: from a
     * crash, which goes with it; [over]: on top of the page shown (the crash page), else alone.
     */
    fun report(
        kind: ReportKind,
        place: ReportPlace? = null,
        crash: Boolean = false,
        over: Boolean = false,
    ) {
        // a crash after an earlier report went out is another report; just after, it's the way back to that one
        val kept = files.draft(kind)?.takeUnless { crash && it.handed && Instant.now().epochSecond - it.at > SENT_LONG_AGO_S }
        val draft = (kept ?: ReportDraft()).let { d -> d.copy(place = place ?: d.place, crash = d.crash || crash) }
        val facts = files.facts()
        state.update {
            it.copy(
                stack = (if (over) it.stack.take(1) else emptyList()) + (if (draft.handed) HelpScreen.Sent else HelpScreen.Report),
                facts = facts,
                handedByEmail = draft.byEmail,
                report =
                    ReportUi(
                        kind,
                        draft,
                        about = "",
                        crashAt = crashAt(),
                        follower = facts.follower,
                        followed = facts.followed,
                        email = ReportMail.emailApp(app),
                        fresh = it.report.fresh + 1,
                    ),
            )
        }
        describe()
        read()
        viewModelScope.launch { draft.pictures.forEach { name -> show(name) } }
    }

    fun edit(draft: ReportDraft) {
        val before = state.value.report.draft
        val next = draft.copy(at = Instant.now().epochSecond)
        state.update { it.copy(report = it.report.copy(draft = next), deleted = false) }
        if (next.place != before.place) describe()
        if (next.span != before.span || next.about != before.about) read()
        keep()
    }

    /** Back in front: what was handed over is checked, and an email app installed meanwhile counts. */
    fun back(activity: Activity) {
        if (state.value.stack.lastOrNull() == HelpScreen.Report && state.value.report.draft.handed) {
            state.update { it.copy(stack = it.stack.dropLast(1) + HelpScreen.Sent) }
        }
        state.update { it.copy(full = full(), report = it.report.copy(email = ReportMail.emailApp(activity))) }
    }

    /** The draft after a pause in the typing, off the main thread, in order. */
    private fun keep() {
        val (kind, draft) = state.value.report.let { it.kind to it.draft }
        keeping?.cancel()
        keeping =
            viewModelScope.launch {
                delay(KEEP_MS)
                withContext(Dispatchers.IO) { files.save(kind, draft) }
            }
    }

    /** The page goes away (left, or the app in the background): nothing typed is lost. */
    fun keepNow() {
        val r = state.value.report
        if (keeping?.isActive != true) return
        keeping?.cancel()
        files.save(r.kind, r.draft)
    }

    fun delete() {
        keeping?.cancel()
        val kind = state.value.report.kind
        files.putAside(kind)
        state.update {
            val empty = ReportDraft(place = it.report.draft.place)
            it.copy(report = it.report.copy(draft = empty, pictures = emptyMap(), fresh = it.report.fresh + 1), deleted = true)
        }
        read()
    }

    fun undoDelete() {
        val kind = state.value.report.kind
        if (files.restore(kind)) report(kind, over = state.value.stack.firstOrNull() == HelpScreen.CannotOpen)
        state.update { it.copy(deleted = false) }
    }

    fun deletedSeen() {
        files.forgetAside()
        state.update { it.copy(deleted = false) }
    }

    /** *Done* on *Check that it was sent*: what was prepared is gone from this phone. */
    fun done() {
        keeping?.cancel()
        files.delete(state.value.report.kind)
    }

    // MARK: pictures

    /** A picture chosen or shared: the cover page opens with it; the person's own file isn't kept. */
    fun cover(uri: Uri) {
        viewModelScope.launch {
            val picture = withContext(Dispatchers.IO) { Pictures.read(app, uri) }
            again = null
            state.update {
                if (picture == null || it.report.draft.pictures.size >= MAX_PICTURES) {
                    it.copy(report = it.report.copy(pictureFailed = picture == null))
                } else {
                    it.copy(covering = picture, stack = it.stack + HelpScreen.Cover, report = it.report.copy(pictureFailed = false))
                }
            }
        }
    }

    /** More boxes over a picture already in the report (the ones it has are part of it). */
    fun coverAgain(name: String) {
        viewModelScope.launch {
            val picture = withContext(Dispatchers.IO) { Pictures.read(files.picture(state.value.report.kind, name)) } ?: return@launch
            again = name
            state.update { it.copy(covering = picture, stack = it.stack + HelpScreen.Cover) }
        }
    }

    fun covered(boxes: List<CoverBox>) {
        val picture = state.value.covering ?: return
        val kind = state.value.report.kind
        val replaced = again
        viewModelScope.launch {
            val file =
                withContext(Dispatchers.IO) {
                    val name = "picture-${System.currentTimeMillis()}"
                    Pictures.write(Pictures.covered(picture, boxes), files.picture(kind, name).parentFile!!, name)
                }
            pop()
            if (file == null) {
                state.update { it.copy(report = it.report.copy(pictureFailed = true)) }
                return@launch
            }
            val d = state.value.report.draft
            val pictures = if (replaced == null) d.pictures + file.name else d.pictures.map { if (it == replaced) file.name else it }
            edit(d.copy(pictures = pictures))
            show(file.name)
            if (replaced != null) withContext(Dispatchers.IO) { files.picture(kind, replaced).delete() }
        }
    }

    fun removePicture(name: String) {
        val r = state.value.report
        edit(r.draft.copy(pictures = r.draft.pictures - name))
        files.picture(r.kind, name).delete()
    }

    private suspend fun show(name: String) {
        val file = files.picture(state.value.report.kind, name)
        val image: ImageBitmap = withContext(Dispatchers.IO) { Pictures.read(file)?.asImageBitmap() } ?: return
        state.update { it.copy(report = it.report.copy(pictures = it.report.pictures + (name to image))) }
    }

    // MARK: what goes

    private fun about() = AboutPhone(app, state.value.facts, Store.distribution, state.value.report.draft.place)

    private fun describe() {
        val about = about()
        val idea = state.value.report.kind == ReportKind.Idea
        val version = app.getString(R.string.st_idea_version_android, about.app)
        state.update {
            it.copy(
                report = it.report.copy(about = if (idea) version else about.summary),
                aboutLines = if (idea) listOf(AboutLine(app.getString(R.string.st_idea_version), version)) else about.lines,
            )
        }
    }

    private fun read() {
        reading?.cancel()
        val draft = state.value.report.draft
        state.update { it.copy(activity = null) }
        reading =
            viewModelScope.launch {
                val lines = withContext(Dispatchers.IO) { activity(draft) }
                val crash = withContext(Dispatchers.IO) { ReportText.crash(CrashRecord.read(app), draft.about) }
                state.update { it.copy(activity = lines, crash = crash) }
            }
    }

    private fun activity(draft: ReportDraft) = RecentActivity.read(app, draft.span.hours?.let { Instant.now().minus(Duration.ofHours(it)) })

    private fun crashAt(): String? {
        val now = Instant.now()
        return CrashRecord.lastCrash(app)?.takeIf { Duration.between(it, now) < CRASH_NEWS }?.let { whenWords(app, it, now, start = true) }
    }

    /** Less room than this and Sukrara can't write what it needs to open. */
    private fun full() = app.filesDir.usableSpace in 0 until ROOM

    // MARK: sending

    /** Hands the report to an email app or Android's share sheet; the draft stays until the person says it was sent. */
    fun send(
        activity: Activity,
        email: Boolean,
    ) {
        keepNow()
        viewModelScope.launch {
            val r = state.value.report
            val mail = withContext(Dispatchers.IO) { mail(r) }
            if (activity.opensOneOf(if (email) mail.email() else mail.other())) {
                val handed = r.draft.copy(handed = true, byEmail = email, at = Instant.now().epochSecond)
                state.update { it.copy(report = it.report.copy(draft = handed), handedByEmail = email) }
                withContext(Dispatchers.IO) { files.save(r.kind, handed) }
            } else {
                // said on the page itself, with what is left to do
                state.update { it.copy(report = it.report.copy(email = false)) }
            }
        }
    }

    /** The message of [r]: its words and the phone's details, and the files beside it, freshly written. */
    private fun mail(r: ReportUi): ReportMail {
        val about = about()
        val draft = r.draft
        val problem = r.kind == ReportKind.Problem
        val where = "${app.getString(R.string.st_rep_where)}: ${draft.place.name}"
        val lines =
            when {
                problem -> listOf(where) + if (draft.about) about.text() else emptyList()
                draft.about -> listOf(app.getString(R.string.st_idea_version_android, about.app))
                else -> emptyList()
            }
        files.sending.deleteRecursively()
        files.sending.mkdirs()
        val crash = if (problem && draft.crash && r.crashAt != null) ReportText.crash(CrashRecord.read(app), draft.about) else ""
        val activity = if (problem && draft.activity) activity(draft).joinToString("\n") else ""
        val text =
            ReportText.file(
                listOf(
                    app.getString(R.string.st_rep_crash) to crash,
                    "${app.getString(R.string.st_rep_activity)} (${RecentActivity.zone()})" to activity,
                ),
            )
        val attached = ArrayList<File>()
        var body = ReportText.body(draft.words, lines)
        if (text.isNotBlank()) {
            val file = File(files.sending, app.getString(R.string.st_rep_file) + ".txt")
            // a full phone can't keep the file: its newest part goes in the message itself
            if (runCatching { file.writeText(text) }.isSuccess) attached += file else body += "\n\n" + text.takeLast(IN_BODY)
        }
        draft.pictures.forEachIndexed { i, name ->
            val from = files.picture(r.kind, name)
            val to = File(files.sending, app.getString(R.string.st_rep_picture_n, i + 1) + "." + from.extension)
            if (runCatching { from.copyTo(to, overwrite = true) }.isSuccess) attached += to
        }
        return ReportMail(app, r.kind, body, attached)
    }

    private companion object {
        const val KEEP_MS = 400L
        const val SENT_LONG_AGO_S = 3_600L

        /** A message's text travels through Android's binder, which takes about a megabyte in all. */
        const val IN_BODY = 60_000

        /** A crash older than this says nothing about today's problem. */
        val CRASH_NEWS: Duration = Duration.ofDays(7)
        const val ROOM = 16L * 1024 * 1024
    }
}
