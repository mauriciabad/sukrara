// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

// THE card's data (docs: "One graph everywhere"), put together in one place whichever logic runs.
abstract partial class AppModel
{
    /// <summary>The card over <paramref name="readings"/> at <see cref="Now"/>, with what this model says of the alerts, the
    /// treatments and the pump.</summary>
    protected CardData Card(ValueList<GraphReading> readings, SensorInfo? sensor, CardPause? pause = null)
    {
        var now = Now;
        var t = now.ToUnixTimeSeconds();
        var entries = TreatmentLog.Entries;
        var marks = CardAlertsMapping.Marks(entries);
        return new CardData
        {
            Readings = readings,
            Marks = marks,
            Sensor = sensor,
            Pause = pause,
            Alerts = CardAlerts(readings, marks, now),
            Now = now.TimeIntervalSince1970,
            Slots = readings.Count == 0 ? null : SlotNumbers.Of(readings, now.TimeIntervalSince1970, [Graph]),
            Pump = PumpCard.Of(
                Pump, t, PumpParams,
                // each unit once: the pump's own boluses, not the entries that repeat them
                PumpList.Given(
                    [.. entries.Where(e => e.K == Treatment.Kind.Rapid).Select(e => (e.T, e.A))], Pump.Boluses),
                SiteEntries),
        };
    }

    /// <summary>The badge under the value, the mute lines and the last treatment.</summary>
    CardAlerts CardAlerts(ValueList<GraphReading> readings, ValueList<GraphMark> marks, DateTimeOffset now)
    {
        var shown = DecidedAlerts(readings, marks, now);
        return PumpUnheard && shown.Status is AlertStatus.Needed { Side: AlertStatus.Side.High }
            ? shown with { Status = AlertStatus.None } : shown;
    }

    CardAlerts DecidedAlerts(ValueList<GraphReading> readings, ValueList<GraphMark> marks, DateTimeOffset now)
    {
        var alerts = Alerts;
        if (alerts is not { Mirroring: true })
            return CardAlertsMapping.Of(alerts?.Ui ?? AlertUIState.Idle, alerts?.Settings, marks, now, Graph.LastShown);
        // who repeats the wearer's alerts runs only no data: the same rules over the newest readings, more than any source
        // sends in the 5 min a fall is judged by
        return CardAlertsMapping.Mirrored(
            [
                .. readings.Skip(readings.Count - 20)
                    .Select(r => new GlucoseSample(DateTimeOffset.FromTimeIntervalSince1970(r.T), r.V, r.Rate, r.Band)),
            ],
            alerts.Settings, marks,
            alerts.Ui.Quiets.Where(q => q.Quiet is QuietReason.SideMuted).GroupBy(q => q.Side)
                .ToValueMap(g => g.Key, g => g.Max(q => ((QuietReason.SideMuted)q.Quiet!).Until)),
            alerts.Ui.MuteAllUntil, now, Graph.LastShown);
    }
}
