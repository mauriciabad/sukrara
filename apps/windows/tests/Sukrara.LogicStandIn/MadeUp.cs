// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Text.Json;
using Sukrara.Alerts;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.LogicStandIn;

/// <summary>The states of a made-up person who reads LibreLinkUp.</summary>
static class MadeUp
{
    public const int LineOfReadings = 2000;

    /// <summary>Each once, as before <c>ready</c>, but the readings and the plan.</summary>
    public static IEnumerable<FromLogic> States(long now, AlertSettings? rules = null)
    {
        yield return Glucose(now);
        yield return new FromLogic.Why("live", null, null, null, null, null, null);
        yield return new FromLogic.Sensor(
            "libre3", "MADEUP", now - 6 * 86_400, now + 8 * 86_400, now - 6 * 86_400 + 3600, "holds", null, false);
        yield return new FromLogic.Pump(PumpState.None);
        yield return new FromLogic.Treatments(new() { CanWrite = true });
        yield return Alerts(rules ?? new AlertSettings());
        yield return new FromLogic.Link("notFollowing", null, null, null, null, null, false, null, null, false, null, false);
        yield return new FromLogic.Wearer(null);
        yield return new FromLogic.Sources(
            new("yours", SourceKind.LibreLinkUp),
            [new(SourceKind.LibreLinkUp, "made-up@example.com", "live", [new("p1", "Ana")], now) { Reads = "p1", Held = "p1" }],
            [], [], KeepsApart: true);
        yield return new FromLogic.Flow("Ana", null, ValueMap<FlowLink, FlowNow>.Empty, null, null);
    }

    /// <summary>The link of Marta, who invited this PC, as it is said while LibreLinkUp is the source.</summary>
    public static IEnumerable<FromLogic> Follow(string state, long now)
    {
        var following = state == "following";
        if (following)
        {
            yield return new FromLogic.Sources(new("theirs", SourceKind.Sukrara),
                [new(SourceKind.LibreLinkUp, "made-up@example.com", "live", [new("p1", "Ana")], now) { Reads = "p1", Held = "p1" }],
                [], [], KeepsApart: true);
            yield return new FromLogic.Readings(2, [new(now - 60, 180, 0.1, 0)]);
            yield return Glucose(now - 60, 180) with { Whose = "theirs", Name = "Marta", OwnLog = false, SomeoneElse = true };
        }
        yield return new FromLogic.Link(
            state, state == "requested" ? "4821" : null, null, null, state == "notFollowing" ? null : "Marta", null,
            CanWrite: following, following ? LinkPath.Internet : null, null, Held: following, null, false);
    }

    public static FromLogic.Glucose Glucose(long t, int mgdl = 124) => new(
        new(t, mgdl, mgdl < 40 ? "lo" : mgdl > 400 ? "hi" : null, 0.2, 0, TrendFrom.Readings), "yours", "Ana", 300, t - 3600, t,
        Awaits: true, OwnLog: true, SomeoneElse: false, PumpArrows: false);

    public static FromLogic.Alerts Alerts(AlertSettings rules, AlertUIState? ui = null, bool mirroring = false)
    {
        ui ??= AlertUIState.Idle;
        return new(
            ui.Active.ToValueMap(
                p => p.Key, p => new LogicActive(p.Value.Kind, p.Value.FiredAt?.ToUnixTimeSeconds(), p.Value.N)),
            [.. ui.Quiets.Select(q => new LogicQuiet(q.Kind, q.IsOn, Reason(q.Quiet), q.RelaxMin, q.CanRelax))],
            ui.MuteAllUntil switch
            {
                null => 0,
                { } end when end >= Mutes.MuteAllForever => null,
                { } end => end.ToUnixTimeSeconds(),
            },
            ui.Lifted.ToValueMap(p => p.Key, p => p.Value.ToUnixTimeSeconds()), ui.NightUntil?.ToUnixTimeSeconds(),
            mirroring, JsonDocument.Parse(rules.Encoded()).RootElement);
    }

    static LogicReason? Reason(QuietReason? quiet) => quiet switch
    {
        QuietReason.Treatment q => new("treatment", q.Kind, q.At.ToUnixTimeSeconds(), q.Until.ToUnixTimeSeconds(), null),
        QuietReason.SideMuted q => new("muted", null, null, q.Until.ToUnixTimeSeconds(), null),
        QuietReason.FallingBack q => new("falling_back", null, null, null, q.InMinutes),
        QuietReason.RisingBack q => new("rising_back", null, null, null, q.InMinutes),
        _ => null,
    };

    /// <summary>One a minute for <paramref name="days"/> days up to <paramref name="now"/>, in lines as the logic sends
    /// them.</summary>
    public static IEnumerable<FromLogic.Readings> Readings(long now, int days)
    {
        var from = now - days * 86_400L + 60;
        return Enumerable.Range(0, days * 1440)
            .Select(i => (T: from + i * 60L, Mgdl: 124 + (int)(40 * Math.Sin(i / 90.0))))
            // a trend only as far back as the chart scrolls
            .Select(r => r.T > now - 31 * 86_400 ? new LogicRow(r.T, r.Mgdl, 0.1, 0) : new(r.T, r.Mgdl, null, null))
            .Chunk(LineOfReadings).Select(rows => new FromLogic.Readings(1, [.. rows]));
    }
}
#endif
