// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Alerts.Tests;

/// <summary>Invariants beyond the timelines: safety rules, effect order, the follower's local no-data, time jumps,
/// purity.</summary>
public sealed class EngineTests
{
    static DateTimeOffset At(double minute) => DateTimeOffset.FromUnixTimeSeconds(1_760_650_020).AddMinutes(minute);

    static AlertInput Reading(double minute, double mgdl, double? rate = 0) =>
        new AlertInput.Reading(new GlucoseSample(At(minute), mgdl, rate));

    static readonly AlertInput tick = new AlertInput.Tick();

    internal static List<string> Kinds(IEnumerable<AlertEffect> effects) =>
    [
        .. effects.Select(e => e switch
        {
            AlertEffect.Fire x => $"fire {x.Firing.Kind.RawValue}",
            AlertEffect.Clear x => $"clear {x.Firing.Kind.RawValue}",
            AlertEffect.Resume x => $"resume {x.Firing.Kind.RawValue}",
            AlertEffect.Show x => $"show {x.Firing.Kind.RawValue}",
            AlertEffect.Back x => $"back {x.Side.RawValue}",
            _ => null,
        }).OfType<string>(),
    ];

    static AlertEngine Heard()
    {
        var e = new AlertEngine(new AlertContext());
        e.Handle(Reading(0, 120), At(0));
        return e;
    }

    [Fact]
    public void InsulinQuietsExtremelyHighNothingQuietsNoData()
    {
        var s = new AlertSettings();
        Assert.Equal(TreatmentKind.RapidInsulin, s.QuietedBy(AlertKind.ExtremelyHigh));
        Assert.Null(s.QuietedBy(AlertKind.NoData));
        var e = new AlertEngine(new AlertContext { Treatments = [new(TreatmentKind.RapidInsulin, At(0))] });
        Assert.DoesNotContain("fire extremely_high", Kinds(e.Handle(Reading(1, 320), At(1))));
    }

    [Fact]
    public void ScheduleIsAlwaysTheLastEffect()
    {
        var e = new AlertEngine(new AlertContext());
        AlertInput[] inputs =
        [
            Reading(0, 60, -3), tick, new AlertInput.Mute(AlertSide.Low, 5), new AlertInput.Unmute(AlertSide.Low),
            new AlertInput.UnmuteAll(), new AlertInput.MuteAll(At(30)), new AlertInput.Settings(new()),
        ];
        foreach (var input in inputs)
        {
            var fx = e.Handle(input, At(0));
            Assert.IsType<AlertEffect.Schedule>(fx[^1]);
            Assert.Single(fx.OfType<AlertEffect.Schedule>());
        }
    }

    [Fact]
    public void EveryKindHasAHeadline()
    {
        Assert.Equal(
            ["Very low", "Low", "High", "Very high", "Extremely high", "Falling fast", "Rising fast", "No data"],
            AlertKind.AllCases.Select(k => k.Headline()));
        Assert.Equal("High · still after insulin", AlertKind.High.Headline(treated: 1));
        Assert.Equal("Low · eat more again", AlertKind.Low.Headline(treated: 2));
        Assert.Equal("Rising fast", AlertKind.RisingFast.Headline(treated: 2));
    }

    /// <summary>A follower mirroring the wearer runs only no data here; it carries the threshold and the last reading.
    /// </summary>
    [Fact]
    public void NoDataOnlyScope()
    {
        var e = new AlertEngine(new AlertContext { Scope = AlertScope.NoDataOnly });
        Assert.Empty(Kinds(e.Handle(Reading(0, 300, 3), At(0))));
        var fx = e.Handle(tick, At(25));
        Assert.Equal(["fire no_data"], Kinds(fx));
        var f = Assert.IsType<AlertEffect.Fire>(fx[0]).Firing;
        Assert.Equal(20, f.Threshold);
        Assert.Equal(300, f.Reading?.Mgdl);
        Assert.Matches("^[0-9a-f]{16}$", f.Id);
    }

    /// <summary>The PC slept 8 h without a timer: the first tick after wake judges the present (here: no data, once).
    /// </summary>
    [Fact]
    public void LongSleepThenTick()
    {
        var e = Heard();
        Assert.Equal(["fire no_data"], Kinds(e.Handle(tick, At(8 * 60))));
        Assert.Empty(Kinds(e.Handle(tick, At(8 * 60 + 1))));
    }

    /// <summary>SPEC §1 "A source that must be asked", 2 minutes: the ring that fell due in a sleep, one due a moment
    /// after it, and the repeat of one that is up.</summary>
    [Fact]
    public void ASleepWaitsForTheSource()
    {
        static List<string> Wake(AlertEngine e, int asleep, int to)
        {
            e.Slept((to - asleep) * 60, At(to));
            return Kinds(e.Handle(tick, At(to)));
        }
        AlertEngine e;
        foreach (var woke in new[] { 480, 20, 19 })
        {
            e = Heard();
            Assert.Empty(Wake(e, asleep: 5, woke));
            Assert.Empty(Kinds(e.Handle(tick, At(woke + 1))));
            Assert.Equal(["fire no_data"], Kinds(e.Handle(tick, At(woke + 2))));
            // up: its repeat falls due in the next sleep, and it stays up meanwhile
            Assert.Empty(Wake(e, asleep: woke + 3, woke + 300));
            Assert.NotNull(e.Showing(AlertGroup.NoData));
            Assert.Contains("fire no_data", Kinds(e.Handle(tick, At(woke + 302))));
        }
        // not due yet: a short sleep changes nothing
        e = Heard();
        Assert.Empty(Wake(e, asleep: 5, 10));
        Assert.Equal(["fire no_data"], Kinds(e.Handle(tick, At(20))));
        // the minutes awake add up, also over a restart in between
        e = Heard();
        Assert.Empty(Wake(e, asleep: 1, 60));
        Assert.Empty(Kinds(e.Handle(tick, At(61))));
        Assert.NotNull(e.TakeSnapshot().Asking);
        var saved = AlertEngine.Snapshot.Decode(e.TakeSnapshot().Encoded());
        Assert.Equal(e.TakeSnapshot().Asking, saved?.Asking);
        (e, _) = AlertEngine.Restore(saved, new AlertContext(), At(120));
        e.Slept(59 * 60, At(120));
        Assert.Empty(Kinds(e.Handle(new AlertInput.Source(At(0)), At(120))));
        Assert.Equal(["fire no_data"], Kinds(e.Handle(tick, At(121))));
        // an answer, and the next sleep starts anew
        e = Heard();
        Assert.Empty(Wake(e, asleep: 1, 60));
        Assert.Empty(Kinds(e.Handle(Reading(61, 118), At(61))));
        Assert.Null(e.TakeSnapshot().Asking);
        Assert.Empty(Wake(e, asleep: 62, 600));
        Assert.Empty(Kinds(e.Handle(tick, At(601))));
        Assert.Equal(["fire no_data"], Kinds(e.Handle(tick, At(602))));
    }

    /// <summary>A PC asleep wakes by itself for some seconds, many times a night: too short to ask, so they never add
    /// up to a ring, not at the real waking either. What was counted before leaves the source its half minute at every
    /// waking. </summary>
    [Theory, InlineData(0), InlineData(110)]
    public void TheShortWakesOfTheNightDoNotCount(int counted)
    {
        static DateTimeOffset Sec(int s) => At(0).AddSeconds(s);
        var e = Heard();
        var t = 3600;
        List<int> Wakes(int slept, int awake)
        {
            t += slept;
            e.Slept(slept, Sec(t));
            var rang = Enumerable.Range(0, awake + 1)
                .Where(x => Kinds(e.Handle(tick, Sec(t + x))).Contains("fire no_data")).ToList();
            t += awake;
            return rang;
        }
        Assert.Empty(Wakes(600, awake: counted));
        for (var i = 0; i < 40; i++) Assert.Empty(Wakes(900, awake: 7));
        Assert.Equal([counted == 0 ? 120 : 30], Wakes(900, awake: 200));
    }

    /// <summary>SPEC §1, a sensor's end that is the source's to say: each answer counts as a reading, its silence never
    /// as "no sensor"; the phone's own sensor needs nobody's word.</summary>
    [Fact]
    public void ASensorsEndMustBeSaid()
    {
        static List<int> Rings(Func<int, SensorWindow.Word> says)
        {
            var e = Heard();
            return
            [
                .. Enumerable.Range(1, 60).Where(m =>
                {
                    var w = new SensorWindow(At(-15 * 1440), At(10), At(-14 * 1440), says(m));
                    return Kinds(e.Handle(new AlertInput.Sensor(w), At(m))).Contains("fire no_data");
                }),
            ];
        }
        Assert.Empty(Rings(_ => new SensorWindow.Word.Holds()));
        Assert.Empty(Rings(m => new SensorWindow.Word.Asked(At(m))));
        Assert.Equal([20], Rings(_ => new SensorWindow.Word.Asked(null)));
        Assert.Equal([20], Rings(_ => new SensorWindow.Word.Asked(At(9))));
        Assert.Equal([45], Rings(m => new SensorWindow.Word.Asked(At(Math.Min(m, 25)))));
    }

    /// <summary>The end the source knows is an older sensor's (one Sensor Start typed into the site, the later ones
    /// not): once a reading came a day after it, the source's answers keep nothing quiet, over a restart and a sleep
    /// too. </summary>
    [Theory, InlineData(true), InlineData(false)]
    public void AnEndThatReadingsHaveOutlivedQuietsNothing(bool holds)
    {
        foreach (var (past, expected) in new (int, int[])[] { (23 * 60, []), (25 * 60, [20]) })
        {
            var e = new AlertEngine(new AlertContext());
            var end = At(-past);
            AlertInput Said(int m) => new AlertInput.Sensor(new SensorWindow(
                end.AddDays(-15), end, end.AddDays(-14),
                holds ? new SensorWindow.Word.Holds() : new SensorWindow.Word.Asked(At(m))));
            e.Handle(Said(0), At(0));
            e.Handle(Reading(0, 120), At(0));
            Assert.Equal(
                expected, Enumerable.Range(1, 50).Where(m => Kinds(e.Handle(Said(m), At(m))).Contains("fire no_data")));
        }
    }

    /// <summary>The clock was set back after an alert: repeats keep coming instead of stalling until the clock catches
    /// up. </summary>
    [Fact]
    public void ClockSetBackDoesNotStallRepeats()
    {
        var e = new AlertEngine(new AlertContext());
        Assert.Equal(["fire low"], Kinds(e.Handle(Reading(60, 60), At(60))));
        // this PC's clock jumps 60 min back; the wearer's readings (their own timestamps) keep coming every minute
        Assert.Equal(
            [6, 11],
            Enumerable.Range(1, 12).Where(m => Kinds(e.Handle(Reading(60 + m, 60), At(m))).Contains("fire low")));
    }

    /// <summary>A PC's clock counts in ticks of 100 ns: one set back while Sukrara was closed lands every kept time
    /// exactly where it was, so the low that was up is still up (not one that ended a moment from now).</summary>
    [Theory, InlineData(0), InlineData(1), InlineData(4), InlineData(5), InlineData(9)]
    public void AClockSetBackMovesKeptTimesToTheTick(int ticks)
    {
        var before = new AlertEngine(new AlertContext());
        var at = At(60).AddTicks(1_234_560 + ticks);
        Assert.Equal(["fire low"], Kinds(before.Handle(new AlertInput.Reading(new(at, 60)), at)));
        var saved = AlertEngine.Snapshot.Decode(before.TakeSnapshot().Encoded());
        Assert.Equal(before.TakeSnapshot(), saved);
        var (after, effects) = AlertEngine.Restore(saved, new AlertContext(), At(0));
        Assert.Equal(["resume low"], Kinds(effects));
        Assert.Equal(At(0), Assert.Single(after.Recent).At);
    }

    /// <summary>Firing ids come from the injected generator: a replay is deterministic.</summary>
    [Fact]
    public void IdsComeFromTheInjectedGenerator()
    {
        static string FirstId()
        {
            var state = 1ul;
            ulong Fixed() => unchecked(state += 0x9E37_79B9_7F4A_7C15);
            var e = new AlertEngine(new AlertContext());
            return Assert.IsType<AlertEffect.Fire>(e.Handle(Reading(0, 60, null), At(0), rng: Fixed)[0]).Firing.Id;
        }
        Assert.Equal("9e3779b97f4a7c16", FirstId());
        Assert.Equal(FirstId(), FirstId());
    }

    /// <summary>The UI state lists every quiet side with its way out (SPEC §2 "States and exits").</summary>
    [Fact]
    public void UIStateListsQuietSides()
    {
        var e = new AlertEngine(new AlertContext());
        e.Handle(Reading(0, 60), At(0));
        Assert.False(AlertUIState.Idle.IsAlerting);
        Assert.True(e.UIState(At(0)).IsAlerting);
        e.Handle(new AlertInput.Mute(AlertSide.Low, 30), At(1));
        e.Handle(new AlertInput.RemindLess(AlertSide.High), At(1));
        var ui = e.UIState(At(2));
        Assert.False(ui.IsAlerting);
        Assert.Equal(AlertKind.Low, ui.Active[AlertGroup.Level].Kind);
        Assert.Equal(new QuietReason.SideMuted(At(31)), ui.Active[AlertGroup.Level].Quiet);
        Assert.Equal([AlertSide.Low, AlertSide.High], ui.Quiets.Select(q => q.Side));
        Assert.Equal(new QuietReason.SideMuted(At(31)), ui.Quiets[0].Quiet);
        Assert.True(ui.Quiets[^1] is { IsOn: false, RelaxMin: 30, CanRelax: false });
        e.Handle(new AlertInput.MuteAll(Mutes.MuteAllForever), At(2));
        Assert.Equal(Mutes.MuteAllForever, e.UIState(At(3)).MuteAllUntil);
        e.Handle(new AlertInput.UnmuteAll(), At(3));
        Assert.Null(e.UIState(At(3)).MuteAllUntil);
    }

    /// <summary>#181: a Mute and carbs together name the one whose end the line counts down to ("muted after carbs · 25
    /// min left" when the 25 min came from the Mute was the wrong reason).</summary>
    [Fact]
    public void MuteAndCarbsTogetherNameTheLongerOne()
    {
        var e = new AlertEngine(new AlertContext());
        e.Handle(Reading(0, 60), At(0));
        e.Handle(new AlertInput.Treatments([new(TreatmentKind.Carbs, At(1))]), At(1));
        // carbs quiet until 16 min; a 30 min Mute from 2 min ends later
        e.Handle(new AlertInput.Mute(AlertSide.Low, 30), At(2));
        Assert.Equal(new QuietReason.SideMuted(At(32)), e.UIState(At(3)).Quiets[0].Quiet);
        // a 5 min Mute ends before the carbs' window: the carbs are what's quieting it
        e.Handle(new AlertInput.Mute(AlertSide.Low, 5), At(4));
        Assert.Equal(new QuietReason.Treatment(TreatmentKind.Carbs, At(1), At(16)), e.UIState(At(5)).Quiets[0].Quiet);
    }
}
