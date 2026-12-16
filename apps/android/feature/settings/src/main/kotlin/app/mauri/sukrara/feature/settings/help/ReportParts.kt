// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.support.ActivitySpan
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage

/** *About this phone* (an idea: only its version), opened: every detail that goes, and the switch that leaves them out. */
@Composable
fun AboutPhoneContent(
    title: String,
    lines: List<AboutLine>,
    on: Boolean,
    onChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) = SettingsPage(title, onBack) {
    MainSwitchRow(stringResource(R.string.st_rep_about_send), on, onChange)
    SettingsGroup { for (line in lines) InfoRow(line.title, summary = line.value) }
}

/** *Recent activity*, opened: how far back, and every line that goes ([lines] null = being read). */
@Composable
fun ActivityContent(
    lines: List<String>?,
    span: ActivitySpan,
    onSpan: (ActivitySpan) -> Unit,
    on: Boolean,
    onChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) = SettingsPage(stringResource(R.string.st_rep_activity), onBack, modifier, scroll = false) {
    // a list of its own: two days of lines are thousands
    SelectionContainer {
        LazyColumn {
            item { MainSwitchRow(stringResource(R.string.st_rep_activity_send), on, onChange) }
            item {
                Chips(ActivitySpan.entries, span, { stringResource(it.label) }, onSpan)
            }
            item { Paragraph(stringResource(R.string.st_rep_activity_text), quiet = true) }
            if (lines?.isEmpty() == true) item { Paragraph(stringResource(R.string.st_rep_activity_empty)) }
            itemsIndexed(lines.orEmpty()) { i, line -> LogLine(line, first = i == 0, last = i == lines?.lastIndex) }
        }
    }
}

private val ActivitySpan.label
    get() =
        when (this) {
            ActivitySpan.Day -> R.string.st_rep_span_day
            ActivitySpan.TwoDays -> R.string.st_rep_span_two
            ActivitySpan.All -> R.string.st_rep_span_all
        }

/** One line of the card the lines make together. */
@Composable
private fun LogLine(
    text: String,
    first: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
) {
    val top = if (first) ROUND else 0.dp
    val bottom = if (last) ROUND else 0.dp
    Text(
        text,
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(top, top, bottom, bottom))
            .background(MaterialTheme.colorScheme.surfaceBright)
            .padding(start = 16.dp, end = 16.dp, top = if (first) 14.dp else 2.dp, bottom = if (last) 14.dp else 2.dp),
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
    )
}

/** The corners of the groups beside it. */
private val ROUND = 20.dp

/** *Last crash*, opened: the record as it goes. */
@Composable
fun CrashPartContent(
    text: String,
    on: Boolean,
    onChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) = SettingsPage(stringResource(R.string.st_rep_crash), onBack, modifier) {
    MainSwitchRow(stringResource(R.string.st_rep_crash_send), on, onChange)
    Paragraph(stringResource(R.string.st_rep_crash_text), quiet = true)
    SettingsGroup {
        CardRow {
            SelectionContainer {
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}
