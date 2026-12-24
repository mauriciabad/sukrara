// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;
using static Sukrara.Graph.Tests.GraphFixtures;

namespace Sukrara.Graph.Tests;

/// <summary>The card's drawn words in both languages (#77) against contracts/graph/words/words.json, the file Android's
/// CardWordsFixtureTest checks its strings.xml against and the Mac's CardWordsFixtureTests its words: every app draws
/// the same ones.</summary>
public class CardWordsFixtureTests
{
    static readonly Json root = GraphFixtures.Object("words/words.json");
    static readonly (string Language, CardWords Words)[] languages = [("en", CardWords.En), ("es", CardWords.Es)];

    /// <summary>A word or format of the fixture with the sample arguments filled in.</summary>
    static string? Filled(string? format) =>
        format?.Replace("%1$s", "X").Replace("%1$d", "7").Replace("%2$d", "5").Replace("%%", "%");

    /// <summary>What the card draws for each Android string name, with the same sample arguments.</summary>
    static Dictionary<string, string> Drawn(CardWords w, DrawnWords d) => new()
    {
        ["badge_eat_carbs"] = d.EatCarbs,
        ["badge_carbs_short"] = d.CarbsShort,
        ["badge_take_insulin"] = d.TakeInsulin,
        ["badge_insulin_short"] = d.InsulinShort,
        ["badge_muted_short"] = d.Muted,
        ["badge_muted_for"] = d.MutedFor("X"),
        ["badge_replace_sensor"] = d.ReplaceSensor,
        ["badge_replace_sensor_short"] = d.ReplaceSensorShort,
        ["badge_sensor_ended"] = d.SensorEndedPill,
        ["badge_sensor_ended_short"] = d.SensorEndedPillShort,
        ["badge_replace_in"] = d.ReplaceInApp("X"),
        ["badge_sensor_ended_in"] = d.SensorEndedInApp("X"),
        ["card_app_libre"] = d.AppLibre,
        ["card_app_juggluco"] = d.AppJuggluco,
        ["card_app_its"] = d.AppIts,
        ["chart_back_to_now"] = d.BackToNow,
        ["duration_now"] = d.Now,
        ["duration_minutes"] = d.Durations.Minutes(7),
        ["duration_hours"] = d.Durations.Hours(7),
        ["duration_hours_minutes"] = d.Durations.HoursMinutes(7, 5),
        ["duration_days"] = d.Durations.Days(7),
        ["period_days"] = d.PeriodDays(7),
        ["period_hours"] = d.PeriodHours(7),
        ["slot_average_short"] = d.Average,
        ["slot_gmi_short"] = d.Gmi,
        ["slot_cv_short"] = d.Cv,
        ["card_no_readings_yet"] = d.NoReadingsYet,
        ["card_no_reading_since"] = d.NoReadingSince,
        ["card_sensor_ended"] = d.SensorEnded,
        ["card_warming_up"] = d.WarmingUp,
        ["card_ready_at"] = d.ReadyAt("X"),
        ["card_almost_ready"] = d.AlmostReady,
        ["card_waiting_reading"] = d.WaitingReading,
        ["card_maintenance"] = d.Maintenance,
        ["card_maintenance_until"] = d.Until("X"),
        ["pump_stopped"] = d.PumpStopped,
        ["pump_no_data"] = d.PumpNoData,
        ["pump_bolus_of"] = d.PumpOf("X"),
        ["pump_ago"] = d.PumpAgo("X"),
        ["pump_slot_paused"] = d.Pump.Paused,
        ["pump_slot_limited"] = d.Pump.Limited,
        ["pump_slot_manual"] = d.Pump.Manual,
        ["pump_slot_extended"] = d.Pump.Extended,
        ["pump_mode_boost"] = d.Pump.Modes["boost"],
        ["pump_mode_pre_meal"] = d.Pump.Modes["premeal"],
        ["pump_mode_temp_target"] = d.Pump.Modes["temptarget"],
        ["pump_mode_activity"] = d.Pump.Modes["activity"],
        ["pump_mode_exercise"] = d.Pump.Modes["exercise"],
        ["pump_mode_ease_off"] = d.Pump.Modes["easeoff"],
        ["pump_mode_sleep"] = d.Pump.Modes["sleep"],
        ["pump_mode_more"] = d.Pump.Modes["more"],
        ["pump_mode_less"] = d.Pump.Modes["less"],
        ["pump_pill_delivery_stopped"] = d.Pump.DeliveryStopped,
        ["pump_pill_flow_blocked"] = d.Pump.FlowBlocked,
        ["pump_pill_insulin_stopped"] = d.Pump.InsulinStopped,
        ["pump_pill_stopped_short"] = d.Pump.StoppedShort,
        ["pump_pill_blocked_short"] = d.Pump.BlockedShort,
        ["pump_pill_enter_bg"] = d.Pump.EnterBg,
        ["pump_pill_enter_bg_short"] = d.Pump.EnterBgShort,
        ["pump_pill_limited"] = d.Pump.LimitedPill,
        ["pump_pill_limited_short"] = d.Pump.LimitedShort,
        ["pump_percent"] = w.Floor.Percent("X"),
        ["meal_less"] = w.Marks.Less,
        ["meal_usual"] = w.Marks.Usual,
        ["meal_more"] = w.Marks.More,
        ["card_range_very_low"] = w.RangeWord(RangeState.VeryLow),
        ["card_range_low"] = w.RangeWord(RangeState.Low),
        ["card_range_high"] = w.RangeWord(RangeState.High),
        ["card_range_very_high"] = w.RangeWord(RangeState.VeryHigh),
        ["card_range_extremely_high"] = w.RangeWord(RangeState.ExtremelyHigh),
    };

    [Fact]
    public void EveryDrawnWordIsAndroidsInBothLanguages()
    {
        var words = root.Child("words");
        Assert.True(words.Keys.Count() >= 30);
        foreach (var (language, w) in languages)
        {
            var drawn = Drawn(w, w.Drawn);
            Assert.Equal(
                words.Keys.Order().Select(k => $"{k}: {Filled(words.Child(k).String(language))}"),
                words.Keys.Order().Select(k => $"{k}: {drawn.GetValueOrDefault(k)}"));
        }
    }

    [Fact]
    public void TimeLeftAgreesWithItsDuration()
    {
        var left = root.Child("plurals").Child("badge_time_left");
        foreach (var (language, w) in languages)
        {
            Assert.Equal(Filled(left.Child(language).String("one")), w.Drawn.TimeLeft("X", true));
            Assert.Equal(Filled(left.Child(language).String("other")), w.Drawn.TimeLeft("X", false));
        }
        Assert.Equal(
            ["queda 1 min", "quedan 45 min", "queda 1 h", "quedan 1 h 5 min"],
            new[] { 1, 45, 60, 65 }.Select(CardWords.Es.TimeLeft));
        Assert.Equal("45m left", CardWords.En.TimeLeft(45));
    }

    /// <summary>The card's Mute all pill: contracts/alerts/copy.json <c>pill</c> / <c>pill_forever</c>, both languages.
    /// </summary>
    [Fact]
    public void MutePillIsTheCopyFiles()
    {
        var pills = Contracts.Object("alerts/copy.json").Array("cases")
            .Where(c => c.String("state")?.StartsWith("pill", StringComparison.Ordinal) == true).ToList();
        Assert.Equal(2, pills.Count);
        foreach (var c in pills)
            foreach (var (language, w) in languages)
                Assert.Equal(
                    c.String(language),
                    c.String("state") == "pill" ? BadgeCopy.Pill((int)c.Number("leftMin")!.Value, w) : w.Drawn.Muted);
    }

    /// <summary>Every pill the badge draws is in the card's language.</summary>
    [Fact]
    public void ThePillSpeaksTheCardsLanguage()
    {
        var es = CardWords.Es;
        StatusBadge.Look? Pill(AlertStatus s) => StatusBadge.LookOf(s, Now, es);
        Assert.Equal("Come hidratos", Pill(new AlertStatus.Needed(AlertStatus.Side.Low))?.Text);
        Assert.Equal("Insulina", Pill(new AlertStatus.Needed(AlertStatus.Side.High))?.Short);
        var paused = Pill(new AlertStatus.Paused(AlertStatus.Side.High, Now + 45 * 60));
        Assert.Equal(("quedan 45 min", "45 min"), (paused?.Text, paused?.Short));
        Assert.Equal("Silenciadas · 1 h 20 min", Pill(new AlertStatus.Muted(Now + 80 * 60))?.Text);
        Assert.Equal("Cambiar sensor", StatusBadge.ReplaceSensor(es).Text);
        Assert.Equal("Ahora", StatusBadge.BackToNow(es).Text);
    }

    /// <summary>A fresh value shows no time and no "now", in either language (#181: the owner prefers the PoC's card
    /// without it; #83 once had "now" drawn in English on the Spanish card).</summary>
    [Fact]
    public void AFreshValueShowsNoTime()
    {
        foreach (var (_, w) in languages)
        {
            var style = new CardStyle { Graph = null, Rings = [], SensorTime = false, Bands = new Bands() }.Speaking(w);
            var lay = Card(
                340, 120, [new GraphReading(Now - 30, 112, Rate: 0.4)], style, surface: CardSurface.WidgetValue);
            Assert.NotNull(lay.First("value.number"));
            Assert.Null(lay.First("value.time"));
        }
    }
}
