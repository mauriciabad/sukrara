// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.mauri.sukrara.core.designsystem.R as DsR

/** Same version matrix as the Android download page and the app module's dependency selection. */
@Composable
internal fun androidEditions(): JsonObject {
    val assets = LocalContext.current.assets
    return remember(assets) {
        assets.open("editions.json").bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }
    }
}

private val Distribution.key get() = if (this == Distribution.GitHub) "github" else "play"

internal fun JsonObject.available(feature: String, distribution: Distribution): Boolean =
    getValue(feature)
        .jsonObject
        .getValue(distribution.key)
        .jsonPrimitive.boolean

internal fun JsonObject.differences() =
    keys.filter { key ->
        val row = getValue(key).jsonObject
        row.getValue("github") != row.getValue("play")
    }

@Composable
internal fun EditionTable(installed: Distribution) {
    val editions = androidEditions()
    val differences = editions.differences()
    if (differences.isEmpty()) return
    val lang =
        if (LocalResources.current.configuration.locales[0]
                .language == "es"
        ) {
            "es"
        } else {
            "en"
        }
    val channels = Distribution.entries
    SettingsGroup(title = stringResource(R.string.st_editions)) {
        CardRow {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.st_edition_feature), Modifier.weight(1.6f), style = MaterialTheme.typography.titleSmall)
                for (channel in channels) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(channel.title, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                        if (channel == installed) {
                            Text(
                                stringResource(R.string.st_edition_here),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
            for (key in differences) {
                val feature = editions.getValue(key)
                val name =
                    feature.jsonObject
                        .getValue(lang)
                        .jsonPrimitive.content
                val cells =
                    channels.map { channel ->
                        when (
                            feature.jsonObject
                                .getValue(channel.key)
                                .jsonPrimitive.content
                        ) {
                            "inApp" -> Cell(DsR.drawable.ds_ic_update, stringResource(R.string.st_update_in_app))
                            "googlePlay" -> Cell(DsR.drawable.ds_ic_google_play, "Google Play")
                            "true" -> Cell(DsR.drawable.ds_ic_check_circle, stringResource(R.string.st_edition_yes))
                            else -> Cell(DsR.drawable.ds_ic_close, stringResource(R.string.st_edition_no))
                        }
                    }
                val spoken = channels.zip(cells).joinToString(", ") { (channel, cell) -> "${channel.title} ${cell.label}" }
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp).clearAndSetSemantics { contentDescription = "$name. $spoken" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name, Modifier.weight(1.6f), style = MaterialTheme.typography.bodyMedium)
                    for (cell in cells) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(painterResource(cell.icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            if (key == "updates") {
                                Text(cell.label, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }
    if ("launcher" in differences || "fullArea" in differences) FooterText(stringResource(R.string.st_editions_auto))
}

private data class Cell(
    @DrawableRes val icon: Int,
    val label: String,
)

private val Distribution.title: String get() = if (this == Distribution.GitHub) "GitHub" else "Google Play"
