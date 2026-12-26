// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using System.Text.Json.Serialization;
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What the logic, Android's Kotlin in its own process, says to this app. docs/67-windows-logic.md is THE
/// interface and contracts/windows/logic.json has an example of each message: its <c>m</c> is the record's name, its fields
/// the record's members (one called as a message is has another name here). Times are epoch seconds, glucose mg/dL, and a
/// null means that there is none. The states stand in <c>FromLogic.States.cs</c>.</summary>
abstract partial record FromLogic
{
    FromLogic() { }

    // MARK: a run

    /// <summary>The first line, before any file is read. <paramref name="V"/> is <see cref="LogicJson.Version"/>, or the
    /// installation is broken.</summary>
    public sealed record Hello(int V, string Build) : FromLogic;

    /// <summary>It lives. <paramref name="Starting"/>: what the start is doing (<c>files</c>, <c>readings</c>,
    /// <c>alerts</c>); null once it is ready. <paramref name="Ran"/>: when the alert rules last ran; null before
    /// that.</summary>
    public sealed record Beat(string? Starting, long? Ran) : FromLogic;

    /// <summary>Every state was sent once: from here on it alerts.</summary>
    public sealed record Ready : FromLogic;

    /// <summary>A file it keeps couldn't be read and was set aside: what is in it (<c>treatments</c>…).</summary>
    /// <param name="By">Not damaged but of another version of Sukrara's: <c>anew</c> = this version begins a new one,
    /// <c>back</c> = the one it had left is here again.</param>
    public sealed record Damaged(string What, string? By = null) : FromLogic;

    // MARK: answers

    /// <summary>The question <paramref name="Q"/> was done.</summary>
    public sealed record Ok(int Q) : FromLogic
    {
        /// <summary>The line, with what was asked for (<see cref="LogicAnswer"/>).</summary>
        [JsonIgnore]
        public ReadOnlyMemory<byte> Line { get; init; }
    }

    /// <summary>It wasn't, and why: a word for the program (<c>not_stored</c>, <c>offline</c>…). <paramref name="Q"/>
    /// null = what it is about had no number.</summary>
    public sealed record Failed(int? Q, [property: JsonPropertyName("why")] string Reason) : FromLogic;

    // MARK: rings

    /// <summary>A notification in the place <paramref name="Slot"/> (<see cref="LogicSlot"/>), in the last one's
    /// stead.</summary>
    /// <param name="Q">With a sound it is a question, answered with <see cref="ToLogic.Rang"/>; else null.</param>
    /// <param name="Id">The firing's: it stays while the alert is shown again or changed.</param>
    /// <param name="Kind">An <see cref="AlertKind"/>'s name; for a pump's alarm, which of its own it is
    /// (<see cref="AlarmKind"/>); else the slot's.</param>
    /// <param name="Side">null for a pump's alarm, <i>Sensor ended</i> and the checklist.</param>
    /// <param name="Sound">False = shown or changed without one.</param>
    /// <param name="Alarm">Like an alarm: until it is answered.</param>
    /// <param name="Escalated">The wearer's, and nobody answered it on their phone (#39).</param>
    /// <param name="Treated">Treatments logged against it: 0, 1, or 2 for more.</param>
    /// <param name="N">1 for the first ring of the episode.</param>
    /// <param name="Threshold">The alert level it passed; null when it has none.</param>
    /// <param name="Who">Whose glucose, when it is someone else's.</param>
    /// <param name="Relaxed">Minutes between repeats after <i>Repeat less</i>; 0 = as set.</param>
    /// <param name="Because">For <i>No data</i>: why none comes when that is no error.</param>
    /// <param name="Sure">For <i>Sensor ended</i>: false = only that nothing comes past its end.</param>
    public sealed record Ring(
        int? Q, string Id, string Slot, string Kind, AlertSide? Side, bool Sound, bool Alarm, bool Escalated, int Treated,
        int N, long At, double? Threshold, LogicReading? Reading, string? Who, int Relaxed, bool CanRelax,
        LogicBecause? Because, bool? Sure) : FromLogic;

    /// <summary>The alert in <paramref name="Slot"/> is over.</summary>
    public sealed record Clear(string Slot) : FromLogic;

    /// <summary>The note that a side is muted, and its end (<paramref name="Until"/> null).</summary>
    public sealed record Muted(AlertSide Side, long? Until) : FromLogic;

    // MARK: the phone nearby

    /// <summary>Whether a phone is to be looked for over Bluetooth (<see cref="NearbyRadio"/>). Off until it says
    /// so.</summary>
    public sealed record Radio(bool On) : FromLogic;

    /// <summary>A frame for <paramref name="Phone"/>, answered with <see cref="ToLogic.Wrote"/>.</summary>
    public sealed record Send(string Phone, byte[] Frame) : FromLogic;

    /// <summary>Leaves <paramref name="Phone"/>, another person's, and avoids it for so long (s).</summary>
    public sealed record Leave(string Phone, int For) : FromLogic;
}

/// <summary>A reading in a message.</summary>
/// <param name="Flag"><c>lo</c> / <c>hi</c>: the sensor said no number.</param>
/// <param name="Rate">THE trend's, mg/dL a minute; null = no trend.</param>
/// <param name="Band">-3 … 3 (contracts/trend).</param>
/// <param name="From">Where the trend came from.</param>
sealed record LogicReading(long T, int Mgdl, string? Flag, double? Rate, int? Band, TrendFrom? From)
{
    public Reading Reading
    {
        get
        {
            var mgdl = Flag switch { "lo" => GlucoseRange.Lo, "hi" => GlucoseRange.Hi, _ => Mgdl };
            return new Reading(DateTimeOffset.FromUnixTimeSeconds(T), mgdl)
                .WithTrend(Rate, Band, From ?? TrendFrom.Readings);
        }
    }
}

/// <summary>Why no data comes when it is no error (contracts/alerts/copy.json <c>why</c>): <paramref name="What"/> =
/// <c>maintenance</c> (<paramref name="Until"/>), <c>update</c> (<paramref name="Who"/>: <c>this</c> or <c>wearer</c>) or
/// <c>wearer</c> (<paramref name="Side"/>: <c>phone</c>, or their source).</summary>
sealed record LogicBecause(string What, long? Until, string? Who, string? Side)
{
    /// <summary>For <i>No data</i>'s words; null = one this version doesn't know, which changes none.</summary>
    public AlertText.Why? Why => What switch
    {
        "maintenance" => new AlertText.Why.Maintenance(
            Until is { } end ? Clock.Time(DateTimeOffset.FromUnixTimeSeconds(end)) : null),
        "update" => new AlertText.Why.Update(ThisApp: Who == "this"),
        "wearer" when Side != null => new AlertText.Why.Wearer(Side),
        _ => null,
    };
}

/// <summary>The places of <see cref="FromLogic.Ring"/> on screen that aren't an <see cref="AlertGroup"/>'s or a
/// <see cref="PumpAlertKind"/>'s, whose names the others are.</summary>
static class LogicSlot
{
    public const string SensorEnded = "sensor_ended";
    public const string HighCheck = "high_check";
}

/// <summary>What <see cref="FromLogic.Ok"/> brings for a question that asked for something.</summary>
static class LogicAnswer
{
    /// <summary>To <see cref="ToLogic.Stored"/>: the oldest readings since then, the sensor's own rate with each.</summary>
    /// <param name="Next">Since when to ask for the rest; null = that is all.</param>
    public sealed record Stored(ValueList<LogicRow> List, long? Next);

    /// <summary>To <see cref="ToLogic.Invite"/>: who invites, to see or to add treatments too, until when, and the sharing
    /// format they speak.</summary>
    /// <param name="Avatar">Their picture.</param>
    public sealed record Invite(string? By, string Scope, long? Expires, int Version, JsonElement? Avatar = null)
    {
        public override string ToString() => nameof(Invite);
    }

    /// <summary>To <see cref="ToLogic.SignInPage"/>: the page to open, and the beginning of the address it ends at.</summary>
    public sealed record SignInPage(string Url, string Redirect);
}
