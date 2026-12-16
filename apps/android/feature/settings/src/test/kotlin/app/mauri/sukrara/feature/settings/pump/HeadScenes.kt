// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.groupsBackground
import app.mauri.sukrara.feature.settings.sensor.LifeRows
import app.mauri.sukrara.feature.settings.sensor.SensorFamily
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsActions
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsState
import app.mauri.sukrara.feature.settings.sensor.SensorSummary
import app.mauri.sukrara.feature.settings.sensor.SourceChoice
import app.mauri.sukrara.feature.settings.sensor.WornRow
import app.mauri.sukrara.feature.settings.sensor.WornSensor
import app.mauri.sukrara.feature.settings.sets.InfusionSetUi
import app.mauri.sukrara.feature.settings.sets.NoSetsYet
import app.mauri.sukrara.feature.settings.sets.Worn
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** The one top of Infusion set, Sensor and Insulin pump (`WornHeader`) in every state each can have (made up). */
object HeadScenes {
    private val now = Instant.ofEpochSecond(PumpScenes.NOW)
    private val extended = MySet("minimed-extended", 7)

    private fun set(
        daysAgo: Long?,
        lasts: Int? = 7,
        sets: List<MySet> = listOf(extended),
        id: String = extended.id,
    ): InfusionSetUi {
        val entry =
            daysAgo?.let {
                val at = now.minus(Duration.ofDays(it))
                Treatment(
                    "s1",
                    TreatmentKind.SiteChange,
                    0.0,
                    at,
                    modifiedAt = at,
                    origin = TreatmentOrigin.Phone,
                    site = SiteSet(id, lasts),
                )
            }
        return InfusionSetUi(
            now = now,
            pump = PumpState(status = PumpStatus(now.epochSecond, model = "minimed_780g")),
            treatments = listOfNotNull(entry),
            params = PumpParams(zone = ZoneOffset.UTC, sets = SetConfig(sets)),
            choice = SetChoice(sets, sets.firstOrNull()?.id),
        )
    }

    private fun sensor(
        state: SensorState,
        left: Duration? = null,
    ) = SensorSettingsState(
        SourceChoice.Libre3Direct,
        state,
        left?.let { SensorSummary("3MH00SYNTH1", now.minus(Duration.ofDays(5)), now.plus(it)) },
        null,
        family = SensorFamily("FreeStyle Libre 3 / 3 Plus", untested = false),
        worn = WornSensor.read("libre3", "FreeStyle Libre 3 / 3 Plus"),
    )

    private val nineDays = Duration.ofDays(9).plusHours(4)

    private val sensors: List<SensorSettingsState> =
        listOf(
            sensor(SensorState.Active(now.plus(nineDays)), nineDays),
            sensor(SensorState.Active(now.plus(Duration.ofHours(5))), Duration.ofHours(5)),
            sensor(SensorState.WarmingUp(now.plusSeconds(2_400)), Duration.ofDays(14)),
            sensor(SensorState.Ended, Duration.ofHours(-3)),
            sensor(SensorState.Active(now.plus(nineDays)), nineDays).copy(stopped = true),
            // a site that doesn't say its start: no length known
            SensorSettingsState(
                SourceChoice.Libre3Direct,
                SensorState.Active(null),
                null,
                null,
                spec = SourceSpec(Person.Yours, SourceKind.Nightscout),
                life = LifeRows(null, null, manual = false, canSetStart = true, wearMin = 14_400, wearSetting = "source.nightscoutWear"),
                worn = WornSensor(canChoose = true),
            ),
            // someone else's
            SensorSettingsState(
                SourceChoice.Libre3Direct,
                SensorState.Active(now.plus(nineDays)),
                null,
                null,
                spec = SourceSpec(Person.Theirs, SourceKind.Sukrara),
                worn = WornSensor(),
            ),
            SensorSettingsState(SourceChoice.Libre3Direct, SensorState.None, null, null),
        )

    @Composable
    private fun Page(content: @Composable () -> Unit) =
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.groupsBackground) {
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
        }

    @Composable
    fun Pumps() = Page { for (ui in PumpScenes.HEADS.values) PumpHeader(ui, {}, {}) }

    @Composable
    fun Sets() =
        Page {
            // 5 days left, the day it is due, late, one whose days nobody knows, none logged yet
            for (ui in listOf(set(2), set(7), set(9), set(2, lasts = null, id = "custom-old"), set(null))) {
                SettingsGroup { CardRow { Worn(ui, ui.worn, usable = true, ZoneOffset.UTC) } }
            }
            // without a pump; and no set chosen
            set(2).let { SettingsGroup { CardRow { Worn(it, null, usable = false, ZoneOffset.UTC) } } }
            SettingsGroup { CardRow { NoSetsYet({}) } }
        }

    @Composable
    fun Sensors() = Page { for (s in sensors) SettingsGroup { WornRow(s, now, ZoneOffset.UTC, SensorSettingsActions()) } }
}
