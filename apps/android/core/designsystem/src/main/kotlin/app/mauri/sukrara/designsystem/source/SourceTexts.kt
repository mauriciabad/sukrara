// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.rows.RowIcon

/**
 * THE words and icons of a source (docs/44 "Naming"), the same in setup's picker and Settings › Source: a source is
 * named by what happens (*Sukrara reads your sensor*), a stream by whose phone it is. [careLinkOnly]: your MiniMed with
 * no MiniMed Mobile on this phone reads CareLink alone, and is named so (*MiniMed CareLink*).
 */
@StringRes
fun SourceSpec.titleRes(careLinkOnly: Boolean = false): Int =
    when (kind) {
        SourceKind.Sensor -> R.string.ds_source_sensor
        SourceKind.PhoneApp -> R.string.ds_source_phone_app
        SourceKind.Nightscout -> R.string.ds_source_nightscout
        SourceKind.LibreLinkUp -> R.string.ds_source_librelinkup
        SourceKind.DexcomApp -> R.string.ds_source_dexcom_app
        SourceKind.DexcomShare -> R.string.ds_source_dexcom_share
        SourceKind.MiniMed -> if (readsMiniMedMobile(careLinkOnly)) R.string.ds_source_minimed else R.string.ds_source_carelink
        SourceKind.Sukrara -> if (person == Person.Yours) R.string.ds_source_sukrara_yours else R.string.ds_source_sukrara_theirs
    }

/**
 * Whether this MiniMed source is *MiniMed Mobile + CareLink* (your MiniMed, MiniMed Mobile's notification read) rather
 * than *MiniMed CareLink* (CareLink alone: [careLinkOnly], or someone else's). Its title, words and icon follow it.
 */
fun SourceSpec.readsMiniMedMobile(careLinkOnly: Boolean = false): Boolean =
    kind == SourceKind.MiniMed && person == Person.Yours && !careLinkOnly

/**
 * What the source brings and how: its delay, what it needs (with whether it works offline: [sourceMeans]); [careLinkOnly]
 * as [titleRes].
 */
@StringRes
fun SourceSpec.meansRes(careLinkOnly: Boolean = false): Int =
    when (kind) {
        SourceKind.Sensor -> {
            R.string.ds_source_sensor_means
        }

        SourceKind.PhoneApp -> {
            if (person == Person.Yours) R.string.ds_source_phone_app_means else R.string.ds_source_phone_app_means_theirs
        }

        SourceKind.Nightscout -> {
            if (person == Person.Yours) R.string.ds_source_nightscout_means else R.string.ds_source_nightscout_means_theirs
        }

        SourceKind.LibreLinkUp -> {
            if (person == Person.Yours) R.string.ds_source_librelinkup_means else R.string.ds_source_librelinkup_means_theirs
        }

        SourceKind.DexcomApp -> {
            R.string.ds_source_dexcom_app_means
        }

        SourceKind.DexcomShare -> {
            if (person == Person.Yours) R.string.ds_source_dexcom_share_means else R.string.ds_source_dexcom_share_means_theirs
        }

        SourceKind.MiniMed -> {
            if (readsMiniMedMobile(careLinkOnly)) R.string.ds_source_minimed_means else R.string.ds_source_carelink_means
        }

        SourceKind.Sukrara -> {
            if (person ==
                Person.Yours
            ) {
                R.string.ds_source_sukrara_yours_means
            } else {
                R.string.ds_source_sukrara_theirs_means
            }
        }
    }

/**
 * What [spec] brings, in words: [meansRes], plus what it needs when no group title above it says so ([grouped]:
 * setup's picker groups the sources under *On this phone · works offline* and *From another Sukrara · internet or
 * Bluetooth nearby*, so the rows don't say it twice): *works offline*, *internet or Bluetooth nearby*. [careLinkOnly] as
 * [titleRes] (CareLink alone needs internet).
 */
@Composable
fun sourceMeans(
    spec: SourceSpec,
    grouped: Boolean = false,
    careLinkOnly: Boolean = false,
): String {
    val means = stringResource(spec.meansRes(careLinkOnly))
    val online = careLinkOnly && spec.kind == SourceKind.MiniMed
    return when {
        grouped -> means
        spec.kind.offline(spec.person) && !online -> stringResource(R.string.ds_source_means_offline, means)
        spec.kind == SourceKind.Sukrara -> stringResource(R.string.ds_source_means_sukrara, means)
        else -> means
    }
}

/** *Yours* / *Someone else's*. */
@StringRes
fun Person.labelRes(): Int = if (this == Person.Yours) R.string.ds_person_yours else R.string.ds_person_theirs

/** The source in one word, for summaries (*sensor*, *Juggluco*, *Sukrara*). */
@StringRes
fun SourceKind.shortRes(): Int =
    when (this) {
        SourceKind.Sensor -> R.string.ds_source_short_sensor
        SourceKind.PhoneApp -> R.string.ds_source_short_phone_app
        SourceKind.Nightscout -> R.string.ds_source_nightscout
        SourceKind.LibreLinkUp -> R.string.ds_source_librelinkup
        SourceKind.DexcomApp -> R.string.ds_source_dexcom_app
        SourceKind.DexcomShare -> R.string.ds_source_dexcom_share
        SourceKind.MiniMed -> R.string.ds_source_short_minimed
        SourceKind.Sukrara -> R.string.ds_source_short_sukrara
    }

/** The Settings start page's *Source* summary: whose (the person's [name] when known) · where from. */
@Composable
fun sourceSummary(
    spec: SourceSpec,
    name: String? = null,
): String {
    val whose = name?.takeIf { spec.person == Person.Theirs && it.isNotBlank() } ?: stringResource(spec.person.labelRes())
    return stringResource(R.string.ds_source_summary, whose, stringResource(spec.kind.shortRes()))
}

/** The source's icon as a monochrome glyph (rows that tint it). */
@DrawableRes
fun SourceKind.iconRes(): Int =
    when (this) {
        SourceKind.Sensor -> R.drawable.ds_ic_dia_sensor
        SourceKind.PhoneApp, SourceKind.DexcomApp -> R.drawable.ds_ic_smartphone
        SourceKind.Nightscout, SourceKind.LibreLinkUp, SourceKind.DexcomShare -> R.drawable.ds_ic_public
        SourceKind.MiniMed -> R.drawable.ds_ic_dia_pump
        SourceKind.Sukrara -> R.drawable.ds_ic_status_sukrara
    }

/**
 * The source's icon at a row's start: an app or a service shows its own icon (MiniMed: MiniMed Mobile's on *MiniMed
 * Mobile + CareLink*, CareLink's on *MiniMed CareLink*; [careLinkOnly] as [titleRes]), another Sukrara Sukrara's own
 * app icon, the sensor the tinted glyph.
 */
@Composable
fun SourceIcon(
    spec: SourceSpec,
    modifier: Modifier = Modifier,
    careLinkOnly: Boolean = false,
) {
    when (spec.kind) {
        SourceKind.PhoneApp -> ServiceIcon(Service.Juggluco, modifier)
        SourceKind.Nightscout -> ServiceIcon(Service.Nightscout, modifier)
        SourceKind.LibreLinkUp -> ServiceIcon(Service.LibreLinkUp, modifier)
        SourceKind.DexcomApp, SourceKind.DexcomShare -> ServiceIcon(Service.Dexcom, modifier)
        SourceKind.Sukrara -> ServiceIcon(Service.Sukrara, modifier)
        SourceKind.MiniMed -> ServiceIcon(if (spec.readsMiniMedMobile(careLinkOnly)) Service.MiniMed else Service.CareLink, modifier)
        SourceKind.Sensor -> RowIcon(spec.kind.iconRes())
    }
}
