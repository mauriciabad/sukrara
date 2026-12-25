// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.NightProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The settings a follower's alerts run with: [mirrored] = the values *Settings from* chooses for the mirrored rows (the
 * wearer's or the defaults; null = Custom, this phone's own). Only the schema's mirrored rows come from it (each kind's
 * on / threshold / repeat but no data's, the quiet-after rules, the waits near a threshold, the night set and its
 * hours); what belongs to this phone stays its own: alerts
 * on/off, no data, the sounds, the alarm volume per kind, the notification actions and where alerts come from — so a
 * wearer's payload can never silence this phone's no-data alarm.
 */
object AlertMirror {
    fun effective(own: AlertSettings, mirrored: AlertSettings?): AlertSettings {
        if (mirrored == null) return own
        return mirrored.copy(
            on = own.on,
            rules =
                AlertKind.entries.associateWith { k ->
                    if (k == AlertKind.NO_DATA) own.rule(k) else mirrored.rule(k).copy(alarm = own.rule(k).alarm)
                },
            night = night(own, mirrored),
            sounds = own.sounds,
            actions = own.actions,
            // whether this phone takes the wearer's escalations is its own choice (#39)
            escalation = own.escalation,
            // which of the wearer's pump alarms ring here is this phone's own (SPEC §8)
            pump = own.pump,
            source = own.source,
            // where her alarms ring and the checklist are each phone's own answers (SPEC §2, §9)
            rings = own.rings,
            ringsPump = own.ringsPump,
            highCheck = own.highCheck,
        )
    }

    /**
     * The night set the same way: no data's night rule and like an alarm stay this phone's (#38), and are as its day while its
     * night was never set here (#405). Never set on either: only the hours are the wearer's. What an earlier version stored is
     * as loud as it was there also in the moments before it is settled for good, which waits for the follow and the unlock.
     */
    private fun night(stored: AlertSettings, mirrored: AlertSettings): NightProfile {
        val own = stored.settleNight(inTheirs = mirrored.night.on)
        if (!mirrored.night.isSet && !own.night.isSet) return mirrored.night.copy(rules = own.night.rules, set = own.night.set)
        val mine = own.nightOrDay
        val theirs = mirrored.nightOrDay
        return theirs.copy(
            rules =
                AlertKind.entries.associateWith { k ->
                    if (k == AlertKind.NO_DATA) mine.rule(k) else theirs.rule(k).copy(alarm = mine.rule(k).alarm)
                },
            set = true,
        )
    }

    /**
     * The rules this phone's alerts run with: [own] with the [mirrored] rows over it ([effective]; [mirrored] is null on
     * the wearer's phone and for Custom). What the alert checklist judges, so a follower mirroring the wearer is asked
     * about the channels and alarms of the wearer's rules, not of the ones it stores.
     */
    fun inUse(own: Flow<AlertSettings>, mirrored: Flow<AlertSettings?>): Flow<AlertSettings> =
        combine(own, mirrored, ::effective).distinctUntilChanged()
}
