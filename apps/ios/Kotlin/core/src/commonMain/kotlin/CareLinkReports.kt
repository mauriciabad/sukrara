// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package app.mauri.sukrara.core.data.carelink

import java.time.LocalDate

/** The days of one of CareLink's reports: an iPhone doesn't ask for them yet (the Mac's `CareLinkSource` reads the last day alone), so there are none here. */
data class ReportWindow(val first: LocalDate, val last: LocalDate)

object CareLinkReports {
    fun windows(first: LocalDate, last: LocalDate): List<ReportWindow> = emptyList()
}
