// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary><c>contracts/graph/status.json</c> through the PC's decision (Android: <c>GraphFixtureTest.status</c>): every
/// case runs the alert engine over its reading, treatments, notification mutes and Mute all, then
/// <see cref="CardAlertsMapping"/> turns the engine's state into the card's status and last-treatment slot. The mirroring
/// follower's path (the same rules over the readings) must decide the same. (The pill with a pump: Sukrara.Graph's
/// tests.)</summary>
public sealed class StatusFixtureTests
{
    static readonly DateTimeOffset now = DateTimeOffset.FromUnixTimeSeconds(1_800_000_000);
    static readonly double t = now.TimeIntervalSince1970;

    public static TheoryData<Json> Cases => [.. Contracts.Cases("graph/status.json")];

    [Fact]
    public void FileHasCases() => Assert.NotEmpty(Cases);

    /// <summary>The case's settings: the schema defaults, with its quiet rules.</summary>
    static AlertSettings Settings(Json c)
    {
        static QuietRule Rule(Json q, QuietRule d) => new(q.Bool("on") ?? d.On, q.Number("min") ?? d.Min);
        var (s, o) = (new AlertSettings(), c.Child("settings"));
        return s with
        {
            MuteAfterInsulin = Rule(o.Child("muteAfterInsulin"), s.MuteAfterInsulin),
            MuteAfterCarbs = Rule(o.Child("muteAfterCarbs"), s.MuteAfterCarbs),
            MuteFallingHigh = Rule(o.Child("muteFallingHigh"), s.MuteFallingHigh),
        };
    }

    static ValueList<GraphMark> Marks(Json c) =>
    [
        .. c.Array("treatments").Select(m => new GraphMark(
            t + (m.Number("t") ?? 0), m.String("k") ?? "", m.Number("a") ?? 0, m.String("n") ?? "", m.String("id") ?? ""))
            .OrderBy(m => m.T),
    ];

    /// <summary>The case's readings, oldest first: those <c>before</c>, then its <c>reading</c>.</summary>
    static ValueList<GlucoseSample> Readings(Json c) =>
    [
        .. from r in c.Array("before").Append(c.Child("reading"))
           where r.Number("sgv") != null
           select new GlucoseSample(now.AddSeconds(r.Number("t") ?? 0), r.Number("sgv")!.Value),
    ];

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
        inputs.AddRange(Readings(c).Select(r => (r.At, (AlertInput)new AlertInput.Reading(r))));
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
        // what the pill says of it: nothing once a fall is over, and never *Take insulin* before
        var badge = e.Child("badge");
        Assert.Equal(
            e["badge"] == null ? null : new StatusBadge.Look(
                badge.String("kind")!, badge.String("text")!, badge.String("short")!, badge.Bool("tonal")!.Value),
            StatusBadge.LookOf(card.Status, t, CardWords.En));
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

    /// <summary>The same when the rules run in their own process: what they say of the alerts crosses as a line, and the
    /// minutes of a trend count from the newest reading (docs/67).</summary>
    [Theory, MemberData(nameof(Cases), DisableDiscoveryEnumeration = true)]
    public void OverThePipeTheSame(Json c)
    {
        var e = Engine(c);
        var ui = e.UIState(now);
        static long? S(DateTimeOffset? at) => at?.ToUnixTimeSeconds();
        var said = new FromLogic.Alerts(
            ui.Active.ToValueMap(p => p.Key, p => new LogicActive(p.Value.Kind, S(p.Value.FiredAt), p.Value.N)),
            [
                .. ui.Quiets.Select(q => new LogicQuiet(q.Kind, q.IsOn, q.Quiet switch
                {
                    QuietReason.Treatment r => new("treatment", r.Kind, S(r.At), S(r.Until), null),
                    QuietReason.SideMuted r => new("muted", null, null, S(r.Until), null),
                    QuietReason.FallingBack r => new("falling_back", null, null, null, r.InMinutes),
                    QuietReason.RisingBack r => new("rising_back", null, null, null, r.InMinutes),
                    _ => null,
                }, q.RelaxMin, q.CanRelax)),
            ],
            ui.MuteAllUntil is not { } all ? 0 : all >= Mutes.MuteAllForever ? null : S(all),
            ValueMap<AlertSide, long>.Empty, null, Mirroring: false, JsonDocument.Parse("{}").RootElement);
        var heard = Assert.IsType<FromLogic.Alerts>(LogicJson.Of<FromLogic>(LogicJson.Line(said)).Message);
        Check(
            CardAlertsMapping.Of(LogicAlerts.Ui(heard, Readings(c).LastOrDefault()?.At), e.Settings, Marks(c), now),
            ui.Active.GetValueOrDefault(AlertGroup.Level)?.Kind, c);
    }

    /// <summary>A follower mirroring the wearer's alerts: the same rules over the readings, this PC's mutes.</summary>
    [Theory, MemberData(nameof(Cases), DisableDiscoveryEnumeration = true)]
    public void MirroringDecidesTheSame(Json c)
    {
        var s = Settings(c);
        var mutes = SideMutes(c).Select(m => (m.Side, Until: m.At.AddMinutes(m.Minutes))).Where(m => m.Until > now)
            .ToValueMap(m => m.Side, m => m.Until);
        Check(
            CardAlertsMapping.Mirrored(Readings(c), s, Marks(c), mutes, End(c, "allMuted"), now),
            AlertEngine.Level(Readings(c).LastOrDefault(), s, now), c);
    }

    /// <summary>Between two readings the pill counts down; a Mute has an end of its own.</summary>
    [Fact]
    public void ATrendsMinutesCountFromItsReading()
    {
        static AlertUIState High(int? minutes, AlertUIState.QuietSide? muted = null, DateTimeOffset? all = null) => new(
            ValueMap<AlertGroup, AlertUIState.ActiveAlert>.Empty.With(
                AlertGroup.Level, new(AlertKind.High, new QuietReason.FallingBack(minutes), null, 0)
                {
                    TrendAt = now.AddSeconds(-60),
                }),
            muted == null ? [] : [muted], all);
        static (AlertStatus, bool) Card(AlertUIState ui) =>
            CardAlertsMapping.Of(ui, settings: null, [], now) is var c ? (c.Status, c.ByTrend) : default;
        static AlertStatus Paused(double until) => new AlertStatus.Paused(AlertStatus.Side.High, until);
        Assert.Equal((Paused(t + 660), true), Card(High(12)));
        Assert.Equal((Paused(t + 1800), false), Card(High(12, all: now.AddSeconds(1800))));
        // a Mute that runs under the trend: the pill counts the Mute, as the line does
        var mute = new AlertUIState.QuietSide(
            AlertKind.High, IsOn: true, new QuietReason.SideMuted(now.AddSeconds(900)), RelaxMin: 0, CanRelax: true);
        Assert.Equal((Paused(t + 900), false), Card(High(12, mute)));
        // nobody said how long: paused all the same, never *Take insulin*
        Assert.Equal((Paused(AlertStatus.Never), true), Card(High(null)));
    }

    /// <summary>#388: a widget is drawn anew when the badge comes and goes, or a Mute changes; not for a trend's end, which
    /// moves with every reading.</summary>
    [Fact]
    public void ATrendsEndIsNoNewsToAWidget()
    {
        static CardAlerts Until(double end, bool byTrend) =>
            new(new AlertStatus.Paused(AlertStatus.Side.High, end)) { ByTrend = byTrend };
        Assert.Equal(WidgetShown.Badge(Until(t + 60, true)), WidgetShown.Badge(Until(t + 120, true)));
        Assert.NotEqual(WidgetShown.Badge(Until(t + 60, false)), WidgetShown.Badge(Until(t + 120, false)));
        Assert.NotEqual(
            WidgetShown.Badge(Until(t + 60, true)), WidgetShown.Badge(new(new AlertStatus.Needed(AlertStatus.Side.High))));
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
