// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.support

import android.content.Context
import app.mauri.sukrara.core.model.support.ReportKind
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The files of *Help and feedback* (`files/support/`): a draft per [ReportKind] with its pictures, what is being handed
 * to the email app, and the [SupportFacts]. Plain files, so the help process and the app read the same ones without a
 * database. A write that fails (a full phone) returns false: the page goes on from memory.
 */
class ReportFiles(
    context: Context,
) {
    private val root = File(context.filesDir, "support")
    private val facts = File(root, "facts.json")

    /** What the email app may read (`res/xml/report_files.xml`), emptied before each time and when the draft goes. */
    val sending = File(root, "send")

    private fun dir(kind: ReportKind) = File(root, "draft-${kind.name.lowercase()}")

    fun picture(
        kind: ReportKind,
        name: String,
    ) = File(dir(kind), name)

    fun draft(kind: ReportKind): ReportDraft? =
        runCatching { json.decodeFromString(ReportDraft.serializer(), File(dir(kind), DRAFT).readText()) }
            .getOrNull()
            ?.let { d -> d.copy(pictures = d.pictures.filter { picture(kind, it).exists() }) }
            ?.takeIf { it.worthKeeping }

    /** Keeps [draft]; one with nothing of the person's in it leaves no file. */
    fun save(
        kind: ReportKind,
        draft: ReportDraft,
    ): Boolean =
        if (!draft.worthKeeping) {
            delete(kind)
            true
        } else {
            write(File(dir(kind), DRAFT), json.encodeToString(ReportDraft.serializer(), draft))
        }

    fun delete(kind: ReportKind) {
        dir(kind).deleteRecursively()
        sending.deleteRecursively()
    }

    /** Puts the draft aside, so that deleting it can be undone ([restore]) until the next one is deleted. */
    fun putAside(kind: ReportKind): Boolean {
        aside(kind).deleteRecursively()
        sending.deleteRecursively()
        return dir(kind).exists() && dir(kind).renameTo(aside(kind))
    }

    fun restore(kind: ReportKind): Boolean {
        if (!aside(kind).exists()) return false
        dir(kind).deleteRecursively()
        return aside(kind).renameTo(dir(kind))
    }

    /** *Undo* is over: what was put aside is gone. */
    fun forgetAside() = ReportKind.entries.forEach { aside(it).deleteRecursively() }

    private fun aside(kind: ReportKind) = File(root, "deleted-${kind.name.lowercase()}")

    fun facts(): SupportFacts =
        runCatching { json.decodeFromString(SupportFacts.serializer(), facts.readText()) }.getOrDefault(SupportFacts())

    fun saveFacts(now: SupportFacts): Boolean =
        (facts.exists() && now == facts()) || write(facts, json.encodeToString(SupportFacts.serializer(), now))

    private fun write(
        file: File,
        text: String,
    ): Boolean =
        runCatching {
            file.parentFile?.mkdirs()
            val next = File(file.parentFile, file.name + ".new")
            next.writeText(text)
            next.renameTo(file)
        }.getOrDefault(false)

    private companion object {
        const val DRAFT = "draft.json"
        val json = Json { ignoreUnknownKeys = true }
    }
}
