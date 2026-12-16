// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.sheet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.rows.Greyed

/**
 * A form in THE bottom sheet (#315: a set change, a sensor's start, a reminder): its [title] names the task, an entry that
 * exists has its bin beside it ([onDelete]), the inputs ([content]) scroll between the title and *Cancel* · *Save* when
 * they don't fit (a small phone, large text, the keyboard). Everything that ends it slides it away, then [onClose]; a
 * swipe down, back and a tap outside leave without saving. [confirmGreyed]: why it can't be saved yet, said by a tap on *Save*.
 */
@Composable
fun FormSheet(
    title: String,
    onSave: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    confirmGreyed: Greyed? = null,
    onDelete: (() -> Unit)? = null,
    deleteLabel: String = stringResource(R.string.ds_delete),
    content: @Composable ColumnScope.() -> Unit,
) {
    var leaving by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()

    // one answer: a second tap while it slides away does nothing
    fun leave(with: () -> Unit = {}) {
        if (leaving) return
        leaving = true
        with()
    }
    SukraraSheet(onClose, modifier, leaving = leaving, onLeft = onClose) {
        SheetTitle(
            title,
            onDelete =
                onDelete?.let { delete ->
                    {
                        leave {
                            haptics.confirm()
                            delete()
                        }
                    }
                },
            deleteLabel = deleteLabel,
        )
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
        SheetActions(
            confirm = stringResource(R.string.ds_save),
            onConfirm = {
                leave {
                    haptics.confirm()
                    onSave()
                }
            },
            confirmGreyed = confirmGreyed,
            dismiss = stringResource(R.string.ds_cancel),
            onDismiss = { leave() },
        )
    }
}
