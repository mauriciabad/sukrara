// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary><c>contracts/graph/status.json</c> through the PC's decision (Android: <c>GraphFixtureTest.status</c>): every
/// case runs the alert engine over its reading, treatments, notification mutes and Mute all, then
/// <see cref="CardAlertsMapping"/> turns the engine's state into the card's status and last-treatment slot. The mirroring
/// follower's path (the same rules over the latest reading) must decide the same. (The words of the badge and the pill:
/// Sukrara.Graph's tests.)</summary>
public sealed class StatusFixtureTests
{
    static readonly DateTimeOffset now = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
    static readonly double t = now.TimeIntervalSince1970;

    public static TheoryData<Json> Cases => [.. Contracts.Cases("graph/status.json")];

    [Fact]
    public void FileHasCases() => Assert.NotEmpty(Cases);

    /// <summary>The case's settings: the schema defaults, with its <c>muteAfterInsulin</c> /
    /// <c>muteAfterCarbs</c>.</summary>
    static AlertSettings Settings(Json c)
    {
        static QuietRule Rule(Json q, QuietRule d) => new(q.Bool("on") ?? d.On, q.Number("min") ?? d.Min);
        var (s, o) = (new AlertSettings(), c.Child("settings"));
        return s with
        {
            MuteAfterInsulin = Rule(o.Child("muteAfterInsulin"), s.MuteAfterInsulin),
            MuteAfterCarbs = Rule(o.Child("muteAfterCarbs"), s.MuteAfterCarbs),
        };
    }

    static ValueList<GraphMark> Marks(Json c) =>
    [
        .. c.Array("treatments").Select(m => new GraphMark(
            t + (m.Number("t") ?? 0), m.String("k") ?? "", m.Number("a") ?? 0, m.String("n") ?? "", m.String("id") ?? ""))
            .OrderBy(m => m.T),
    ];

    static GlucoseSample? Reading(Json c) => c.Child("reading") is var r && r.Number("sgv") is { } sgv
        ? new(now.AddSeconds(r.Number("t") ?? 0), sgv) : null;

    /// <summary>When a mute given as seconds from now (or "never") ends.</summary>
    static DateTimeOffset? End(Json o, string key) =>
        o.String(key) == "never" ? Mutes.MuteAllForever : o.Number(key) is { } s ? now.AddSeconds(s) : null;

    /// <summary>The notification mutes ending at the case's times: a side muted for whole minutes, started so it ends
    /// then.</summary>
    static List<(AlertSide Side, int Minutes, DateTimeOffset At)> SideMutes(Json c)
    {
        var paused = c.Child("paused");
        return
        [
            .. from key in paused.Keys
               let side = AlertSide.FromRawValue(key)
               let left = paused.Number(key)
               where side != null && left != null
               let minutes = Math.Max(1, (int)Math.Ceiling(left.Value / 60))
               select (side.Value, minutes, now.AddSeconds(left.Value - minutes * 60)),
        ];
    }

    /// <summary>The engine after the case's inputs, in time order, at <see cref="now"/>.</summary>
    static AlertEngine Engine(Json c)
    {
        var e = new AlertEngine(new AlertContext());
        var before = now.AddHours(-2);
        var inputs = new List<(DateTimeOffset At, AlertInput Input)>
        {
            (before, new AlertInput.Settings(Settings(c))),
            (before, new AlertInput.Treatments(
            [
                .. from m in Marks(c)
                   where m.K is "carbs" or "rapid"
                   select new AlertTreatment(
                       m.K == "carbs" ? TreatmentKind.Carbs : TreatmentKind.RapidInsulin,
                       DateTimeOffset.FromTimeIntervalSince1970(m.T)),
            ])),
        };
        if (Reading(c) is { } r) inputs.Add((r.At, new AlertInput.Reading(r)));
        inputs.AddRange(SideMutes(c).Select(m => (m.At, (AlertInput)new AlertInput.Mute(m.Side, m.Minutes))));
        if (End(c, "allMuted") is { } all) inputs.Add((now, new AlertInput.MuteAll(all)));
        foreach (var (at, input) in inputs.OrderBy(i => i.At)) e.Handle(input, at);
        e.Handle(new AlertInput.Tick(), now);
        return e;
    }

    /// <summary><c>none</c>, <c>needed:&lt;kind></c>, <c>taken:&lt;kind>:&lt;id></c>, <c>paused:&lt;kind></c> or
    /// <c>muted</c>, as the fixture writes it.</summary>
    static string Name(AlertStatus s, AlertKind? kind) => s switch
    {
        AlertStatus.Needed => $"needed:{kind?.RawValue}",
        AlertStatus.Taken { Treatment.Id: var id } => $"taken:{kind?.RawValue}:{id}",
        AlertStatus.Paused => $"paused:{kind?.RawValue}",
        AlertStatus.Muted => "muted",
        _ => "none",
    };

    static double? Until(AlertStatus s) => s switch
    {
        AlertStatus.Taken x => x.Until,
        AlertStatus.Paused x => x.Until,
        AlertStatus.Muted x => x.Until,
        _ => null,
    };

    static void Check(CardAlerts card, AlertKind? kind, Json c)
    {
        var e = c.Expect;
        Assert.Equal(e.String("status"), Name(card.Status, kind));
        if (e["until"] != null) Assert.Equal(End(e, "until")?.TimeIntervalSince1970, Until(card.Status));
        if (e["last"] == null)
        {
            Assert.Null(card.Last);
            return;
        }
        var last = e.Child("last");
        Assert.Equal(last.String("id"), card.Last?.Tr.Id);
        Assert.Equal(t + last.Number("until"), card.Last?.Until);
        var with = last.Child("with");
        Assert.Equal(with.String("id"), card.Last?.Carbs?.Tr.Id);
        if (last["with"] != null) Assert.Equal(t + with.Number("until"), card.Last?.Carbs?.Until);
    }

    /// <summary>The PC with rules of its own: the engine's state.</summary>
    [Theory, MemberData(nameof(Cases), DisableDiscoveryEnumeration = true)]
    public void EngineDecides(Json c)
    {
        var e = Engine(c);
        var ui = e.UIState(now);
        Check(
            CardAlertsMapping.Of(ui, e.Settings, Marks(c), now), ui.Active.GetValueOrDefault(AlertGroup.Level)?.Kind, c);
    }

    /// <summary>A follower mirroring the wearer's alerts: the same rules over the latest reading, this PC's
    /// mutes.</summary>
    [Theory, MemberData(nameof(Cases), DisableDiscoveryEnumeration = true)]
    public void MirroringDecidesTheSame(Json c)
    {
        var s = Settings(c);
        var mutes = SideMutes(c).Select(m => (m.Side, Until: m.At.AddMinutes(m.Minutes))).Where(m => m.Until > now)
            .ToValueMap(m => m.Side, m => m.Until);
        Check(
            CardAlertsMapping.Mirrored(Reading(c), s, Marks(c), mutes, End(c, "allMuted"), now),
            AlertEngine.Level(Reading(c), s, now), c);
    }

    /// <summary>A deleted entry and a <i>Set changed</i> are no marks.</summary>
    [Fact]
    public void TheMarksAreTheLiveTreatmentsOldestFirst()
    {
        static Treatment Of(Treatment.Kind k, long at, bool deleted = false) =>
            new(k, 1, at, at * 1000, Treatment.Origin.Phone, Del: deleted, Id: $"{k}{at}");
        Assert.Equal(
            ["Carbs10", "Rapid20"],
            CardAlertsMapping.Marks(
            [
                Of(Treatment.Kind.Rapid, 20), Of(Treatment.Kind.Site, 15), Of(Treatment.Kind.Carbs, 10),
                Of(Treatment.Kind.Carbs, 12, deleted: true),
            ]).Select(m => m.Id));
    }
}
