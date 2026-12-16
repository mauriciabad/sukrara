// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.support

import app.mauri.sukrara.core.model.support.ActivitySpan
import app.mauri.sukrara.core.model.support.ReportKind
import app.mauri.sukrara.core.model.support.ReportPlace
import kotlinx.serialization.Serializable

/**
 * A report or an idea as the person left it: kept until it is sent or deleted, one per [ReportKind]. [pictures] are
 * files beside it, already covered (the originals are never kept).
 */
@Serializable
data class ReportDraft(
    val words: String = "",
    val place: ReportPlace = ReportPlace.App,
    val about: Boolean = true,
    val activity: Boolean = true,
    val crash: Boolean = true,
    val span: ActivitySpan = ActivitySpan.TwoDays,
    val pictures: List<String> = emptyList(),
    /** When it was last changed (epoch seconds). */
    val at: Long = 0,
    /** Handed to another app to send: what is left is *Check that it was sent*. */
    val handed: Boolean = false,
    /** Handed to an email app (else to another one). */
    val byEmail: Boolean = true,
) {
    /** Something of the person's that would be lost. */
    val worthKeeping: Boolean get() = words.isNotBlank() || pictures.isNotEmpty() || handed
}

/**
 * What *About this phone* says beyond the phone itself, written by the app whenever it changes so that it is known also
 * when the app can't open. Kinds only, never a serial number or an amount; [followed] (a name) is for the page's own
 * words and never goes in a report.
 */
@Serializable
data class SupportFacts(
    /** `SourceKind`'s id; null = not set up. */
    val source: String? = null,
    /** The sensor's brand and model ("Libre 3"). */
    val sensor: String? = null,
    /** The pump's brand and model, when one is linked. */
    val pump: String? = null,
    /** This phone follows someone. */
    val follower: Boolean = false,
    val followed: String? = null,
    val alertsOn: Boolean = true,
    /** `AlertRequirement` names the checklist misses. */
    val missing: List<String> = emptyList(),
    /** The alert steps that failed last, as the checklist knows them ("Show:level NotFoundException"). */
    val failedSteps: List<String> = emptyList(),
    /** The watches with Sukrara on them, by model. */
    val watches: List<String> = emptyList(),
)
