// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The sensor's life in Settings › Source for a source that doesn't say all of it (SensorLifeRows.swift; docs/44 decision
/// 10, contracts/sources/sensor-life.json): when it started (the source's, or set by hand for a source that may not say it), how
/// long it lasts and when it ends. The logic counts by them; a computer rings no sensor reminders (the card's warm-up and time
/// left, <i>Sensor ended</i> and when <i>No data</i> stays quiet follow them).</summary>
sealed class SensorLifeModel(SourceSettings all)
{
    /// <summary>The start being picked; null = the picker isn't open.</summary>
    public DateTimeOffset? Draft
    {
        get => draft;
        set
        {
            draft = value;
            all.Change();
        }
    }
    DateTimeOffset? draft;

    /// <summary>The page was left.</summary>
    public void Forget() => draft = null;

    double Now => all.Now.TimeIntervalSince1970;

    /// <summary><paramref name="kind"/>'s wear length in minutes.</summary>
    public double Wear(SourceKind kind) => kind.Wear is { } wear ? all.Store.Number(wear) : 0;

    public void SetWear(SourceKind kind, double minutes)
    {
        if (kind.Wear is { } wear && all.Store.SetNumber(minutes, wear)) all.Change();
    }

    /// <summary>The start set by hand (epoch s); null = none.</summary>
    public long? ManualStart => (long)all.Store.Value(WindowsSettings.ManualStart) is > 0 and var start ? start : null;

    /// <summary>The sensor of <paramref name="kind"/>: the running source's, else (nothing read yet) the start set by hand
    /// alone.</summary>
    public SensorLives.Sensor? Life(SourceKind kind) =>
        (all.Running == kind ? all.App.SourceSensor : null) ?? new SensorLifeSettings(all.Store).Life(kind, said: null, Now);

    /// <summary>Opens the picker on the start set by hand, else now (the usual case: the sensor was just applied).</summary>
    public void Pick() => Draft = ManualStart is { } start ? DateTimeOffset.FromUnixTimeSeconds(start) : all.Now;

    /// <summary>The earliest start the picker takes: one that leaves the sensor running now.</summary>
    public DateTimeOffset Earliest(SourceKind kind) =>
        DateTimeOffset.FromTimeIntervalSince1970(SensorLives.EarliestStart(Wear(kind), Now));

    /// <summary>The end the picked start gives.</summary>
    static DateTimeOffset End(DateTimeOffset start, double wear) => start.AddMinutes(Math.Max(wear, 0));

    /// <summary>Why the picked start can't be saved: later than now, or a sensor that would have ended already; null = it
    /// can.</summary>
    public string? Problem(SourceKind kind)
    {
        if (Draft is not { } start) return null;
        if (start > all.Now) return L10n.T("Later than now");
        var end = End(start, Wear(kind));
        return end <= all.Now ? L10n.F($"This sensor would have ended on {SourceDates.Moment(end)}") : null;
    }

    public void Save(SourceKind kind)
    {
        if (Draft is not { } start || Problem(kind) != null) return;
        all.Store.Set(Math.Floor(start.TimeIntervalSince1970), WindowsSettings.ManualStart);
        Draft = null;
    }

    public void RemoveStart()
    {
        all.Store.Set(0.0, WindowsSettings.ManualStart);
        Draft = null;
    }

    /// <summary>The <i>End</i> row: the day it ends. Past it the day stays (a wrong length is found by it), with how long ago
    /// that was while its readings still come (#343), else <i>Ended</i>. Its source has just started: the day alone, nobody knows
    /// yet.</summary>
    public string EndText(SourceKind kind)
    {
        if (Life(kind) is not { } s) return L10n.T("Not known");
        var day = SourceDates.Moment(DateTimeOffset.FromUnixTimeSeconds(s.End));
        if (s.End > Now) return day;
        var info = new SensorInfo(s.Start, s.End, s.WarmupEnd);
        var latest = all.App.NewestReading?.T.TimeIntervalSince1970;
        if (info.PastEnd(latest, Now) is { } ago) return L10n.F($"{day} · {ago} ago, still gives readings");
        var started = all.App.CardData.Sensor?.SourceStart;
        return (info with { SourceStart = started }).PastEnd(latest, Now) is null ? $"{day} · {L10n.T("Ended")}" : day;
    }

    public string StartText(SourceKind kind) => Life(kind) is not { } s ? L10n.T("Not known")
        : $"{SourceDates.Moment(DateTimeOffset.FromUnixTimeSeconds(s.Start))} · "
            + (s.From == SensorLives.From.Manual ? L10n.T("set by you") : L10n.F($"from {SensorLifeRows.Name(kind)}"));

    /// <summary>What the picked start leads to.</summary>
    public string EndOfDraft(SourceKind kind) => L10n.F($"Ends {SourceDates.Moment(End(Draft ?? all.Now, Wear(kind)))}");
}

/// <summary>Settings › Source › <i>Sensor</i>: <i>Started</i> (the date, where it came from; where the source may not say it,
/// <i>Set start…</i>, bounded so that it can't be ahead of now or already over), <i>Lasts</i> and <i>End</i>.</summary>
static class SensorLifeRows
{
    /// <summary>The source's own name (brands, not translated).</summary>
    public static string Name(SourceKind kind) => kind switch
    {
        SourceKind.Nightscout => "Nightscout",
        SourceKind.LibreLinkUp => "LibreLinkUp",
        SourceKind.DexcomShare => "Dexcom Share",
        SourceKind.LanJuggluco => "Juggluco",
        SourceKind.MiniMed => "MiniMed",
        _ => "Sukrara",
    };

    public static SettingsSection Section(SourceSettings all, SourceKind kind)
    {
        var model = all.SensorLife;
        var problem = model.Problem(kind);
        var picking = model.Draft;
        return new SettingsSection(
        [
            picking is { } draft
                ? new MomentRow(L10n.T("Started"), draft, t => model.Draft = t)
                {
                    Id = "start-picker", Earliest = model.Earliest(kind), Latest = all.Now, Wrong = problem != null,
                    Note = problem ?? model.EndOfDraft(kind), Settings = ["sensor.manualStart"],
                }
                : Started(model, kind),
            .. picking != null ? [Closing(model, kind, problem)] : Array.Empty<SettingsRow>(),
            .. kind.Wear is { } wear
                ? [new NumberRow(L10n.T("Lasts"), wear.Format, model.Wear(kind), v => model.SetWear(kind, v)) { Settings = [WearId(kind)] }]
                : Array.Empty<SettingsRow>(),
            new TextRow(L10n.T("End")) { Id = "end", Value = model.EndText(kind) },
        ])
        {
            Id = "sensor",
            Title = L10n.T("Sensor"),
            Footer = kind == SourceKind.DexcomShare
                ? L10n.T("Dexcom Share doesn't say when a sensor started or how long it lasts.")
                : L10n.F($"{Name(kind)} doesn't say how long a sensor lasts."),
        };
    }

    static TextRow Started(SensorLifeModel model, SourceKind kind) => new(L10n.T("Started"))
    {
        Value = model.StartText(kind),
        Settings = kind.Life.TakesManualStart ? ["sensor.manualStart"] : [],
        Buttons = !kind.Life.TakesManualStart ? []
            : model.ManualStart is null ? [new Act(L10n.T("Set start…"), model.Pick)]
            :
            [
                new Act(L10n.T("Change…"), model.Pick) { Spoken = L10n.T("Change the sensor's start") },
                new Act(L10n.T("Remove start"), model.RemoveStart),
            ],
    };

    static TextRow Closing(SensorLifeModel model, SourceKind kind, string? problem) => new("")
    {
        Id = "start-closing",
        Buttons =
        [
            new Act(L10n.T("Save"), () => model.Save(kind)) { Greyed = problem is null ? null : new Greyed(problem) },
            new Act(L10n.T("Cancel"), () => model.Draft = null),
        ],
    };

    static string WearId(SourceKind kind) => kind switch
    {
        SourceKind.LanJuggluco => "source.jugglucoWear",
        SourceKind.Nightscout => "source.nightscoutWear",
        SourceKind.LibreLinkUp => "source.libreLinkUpWear",
        SourceKind.MiniMed => "source.miniMedWear",
        _ => "source.dexcomWear",
    };
}

static class SensorOfASource
{
    /// <summary>When the warm-up of the sensor of <paramref name="kind"/> ends, while it is the source in use.</summary>
    public static DateTimeOffset? WarmUntil(this SettingsHost host, SourceKind kind) =>
        host.Sources is { } all && all.Running == kind && all.App.SourceSensor is { } s
            ? DateTimeOffset.FromUnixTimeSeconds(s.WarmupEnd) : null;
}
