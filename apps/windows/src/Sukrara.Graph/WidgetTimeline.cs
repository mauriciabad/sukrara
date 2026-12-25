// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>When the widget's picture changes without the app: the dates of its timeline's entries. The app reloads the
/// widget only when the shown value changes, so between readings the timeline alone has to age the card honestly: the
/// time appears at 90 s, the value is struck through at 5 min, hidden at 20 min, the graph goes at 3 h, the time gains
/// its day at 12 h (<see cref="Freshness"/>, contracts/graph/freshness), the time since a dose goes on (<i>6u 12m</i>), a
/// mute's countdown ticks and ends, a sensor's
/// warm-up or life ends, a pump card's data turns old or lost or one of its states ends (<c>PumpCard.NextChangeAt</c>).
/// Each entry redraws the same snapshot with <c>Now</c> = the entry's date (<see
/// cref="WidgetSnapshot.DataAt"/>).</summary>
public static class WidgetTimeline
{
    /// <summary>No timeline reaches further than this or holds more entries. Every entry is a full picture of the card,
    /// and the Mac's chronod refuses a timeline whose archive grows past a few MB (#277: a warm-up's entry a minute, 99
    /// entries, blanked every size). A longer run of changes is cut there and the rest is asked for just after
    /// (<see cref="ReloadAfter"/>).</summary>
    internal const double Horizon = 24 * 3600;
    internal const int MaxEntries = 30;

    /// <summary>The card counts a mute or a warm-up down in whole minutes: a tick each minute of its last 15 min, every
    /// 5 min before (each entry is a full picture; between ticks the count is at most 4 min high, never low). A mute's
    /// countdown shows in its last hour, a warm-up's for all of it (up to 2 h).</summary>
    internal static IReadOnlyList<int> CountdownTicks(int through)
    {
        List<int> ticks = [.. Enumerable.Range(1, 15)];
        for (var k = 20; k <= through; k += 5) ticks.Add(k);
        return ticks;
    }

    /// <summary>The entries that only move the doses' times on, from now.</summary>
    static readonly double[] doseTicks =
        [.. Enumerable.Range(1, 12).Select(k => k * 300.0), .. Enumerable.Range(7, 12).Select(k => k * 600.0)];

    /// <summary>The entry dates for <paramref name="snapshot"/> seen at <paramref name="now"/>: <paramref name="now"/>
    /// first, then every later moment the card's picture changes, ascending. Without a snapshot only
    /// <paramref name="now"/> (the "Open Sukrara" state, which nothing ages).</summary>
    public static IReadOnlyList<DateTimeOffset> Dates(WidgetSnapshot? snapshot, DateTimeOffset now)
    {
        if (snapshot is null) return [now];
        var t0 = now.TimeIntervalSince1970;
        var data = snapshot.Data;
        var changes = new List<double>();

        // the freshness steps of the latest reading
        var latest = data.Latest;
        for (var at = t0; Freshness.NextChangeAt(latest, at) is { } next && next <= t0 + Horizon; at = next)
            changes.Add(next);
        // the time since each dose (*6u 12m*): with the app asleep it would stand still, and an old dose look like one
        // just taken. The first hour every 5 min, then every 10, for as long as the graph shows
        if (latest is not null && data.Marks.Any(m => m.T > t0 - snapshot.Config.Hours * 3600))
            changes.AddRange(doseTicks.Select(k => t0 + k).Where(at => at <= latest.T + Freshness.GoneS));
        // mute ends, each with its countdown
        foreach (var end in MuteEnds(data.Alerts))
        {
            if (end <= t0 || end > t0 + Horizon) continue;
            changes.Add(end);
            changes.AddRange(CountdownTicks(60).Select(k => end - k * 60));
        }
        // the sensor's own states
        if (data.Sensor is { } sensor)
        {
            changes.AddRange([sensor.WarmupEnd, sensor.End]);
            // a warm-up without readings (#226): its figure counts down in whole minutes (rounded up), then the give-up
            if (SensorLife.Warming(sensor, latest: latest?.T, now: t0))
            {
                changes.AddRange(CountdownTicks(120).Select(k => sensor.WarmupEnd - k * 60));
                changes.Add(sensor.WarmupEnd + SensorTiming.WarmupGrace);
            }
            // past its end without a new reading (#343): the badge's minutes (each of the first 15, then every 5), then
            // ended
            if (sensor.Heard(latest?.T) is { } heard && heard + SensorTiming.StoppedAfter >= sensor.End)
            {
                changes.AddRange(CountdownTicks(60).Select(k => sensor.End + k * 60));
                changes.Add(heard + SensorTiming.StoppedAfter + 1);
            }
        }

        // a pump card's own steps: its data turning old, then lost, a state's end while fresh (`PumpCard.NextChangeAt`)
        for (var at = (long)t0; PumpCard.NextChangeAt(data.Pump, at) is { } next && next <= t0 + Horizon; at = next)
            changes.Add(next);

        return
        [
            now,
            .. changes.Where(t => t > t0 && t <= t0 + Horizon).Distinct().Order().Take(MaxEntries - 1)
                .Select(DateTimeOffset.FromTimeIntervalSince1970),
        ];
    }

    /// <summary>When a new timeline should be asked for: just after the last entry (nothing changes after it on its
    /// own), null = never (the app's next write reloads the widget).</summary>
    public static DateTimeOffset? ReloadAfter(IReadOnlyList<DateTimeOffset> dates) =>
        dates.Count > 1 ? dates[^1].AddingTimeInterval(1) : null;

    /// <summary>Every mute end the card draws: the badge's, the last treatment's (and its carbs'), each treatment's
    /// mute line.</summary>
    static List<double> MuteEnds(CardAlerts alerts)
    {
        List<double> ends = [.. alerts.MuteEnds.Values];
        if (alerts.Status.MuteEnd is { } u && u < AlertStatus.Never) ends.Add(u);
        if (alerts.Last?.Until is { } last) ends.Add(last);
        if (alerts.Last?.Carbs?.Until is { } carbs) ends.Add(carbs);
        return ends;
    }
}
