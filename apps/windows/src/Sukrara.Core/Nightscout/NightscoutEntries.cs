// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace Sukrara.Core;

/// <summary>A Nightscout site's glucose entries (<c>GET /api/v1/entries/sgv.json</c>, newest first) as readings
/// (contracts/sources/nightscout/entries.json): glucose entries only, time from <c>date</c>, <c>mills</c> or
/// <c>dateString</c>, a numeric or text <c>sgv</c> rounded half up, the rate from Nightscout's 5-minute <c>delta</c>.
/// Entries this install uploaded (<c>device</c> is this install's name, alone or before " · ") are never read back;
/// another Sukrara's are.</summary>
public static class NightscoutEntries
{
    /// <param name="T">Epoch seconds.</param>
    /// <param name="Rate">mg/dL per minute, null without a delta.</param>
    public sealed record Entry(double T, int Mgdl, double? Rate)
    {
        public Reading Reading => new(DateTimeOffset.FromTimeIntervalSince1970(T), Mgdl, Rate);
    }

    /// <summary>Below this an <c>sgv</c> is a sensor's error code (Nightscout's <c>errorcodes</c>: 1 to 12) or nothing,
    /// never a LO.</summary>
    const int FirstGlucose = 13;

    /// <summary><paramref name="body"/> (the decoded JSON array) → entries oldest first, one per time (the first in the
    /// body stays).</summary>
    public static ValueList<Entry> Parse(JsonElement body, string? device)
    {
        var seen = new HashSet<double>();
        var o = new List<Entry>();
        foreach (var e in body.AsObjects ?? [])
        {
            var type = e.String("type");
            if (type != "sgv" && (type != null || e.Get("sgv") == null)) continue;
            if (device != null && e.String("device") is { } d
                && (d == device || d.StartsWith(device + " · ", StringComparison.Ordinal))) continue;
            if (Time(e) is not { } t || Number(e.Get("sgv")) is not { } sgv) continue;
            // no reading is this large: the source drops it, it only has to fit
            var mgdl = (int)Math.Min(Num.Rounded(sgv), int.MaxValue);
            if (mgdl < FirstGlucose || !seen.Add(t)) continue;
            o.Add(new Entry(t, mgdl, e.Number("delta") / 5));
        }
        return [.. o.OrderBy(e => e.T)];
    }

    /// <summary>An entry's or treatment's time in epoch s: <c>date</c> (ms), else <c>mills</c> (ms), else
    /// <c>dateString</c> (ISO 8601).</summary>
    static double? Time(JsonElement e)
    {
        if ((Number(e.Get("date")) ?? Number(e.Get("mills"))) is { } ms) return NightscoutTime.Moment(ms / 1000);
        return e.String("dateString") is { } s ? NightscoutTime.Parse(s) : null;
    }

    /// <summary>A JSON number, or a numeric string ("142.6"); null for anything else (a bool too).</summary>
    internal static double? Number(JsonElement? v) =>
        v?.AsNumber ?? (v?.AsString is { } s ? LooseJson.NumberIn(s.Trim()) : null);
}

/// <summary>Nightscout's ISO 8601 times ("2026-10-14T17:46:40.000Z", "+02:00"), with or without
/// milliseconds.</summary>
public static partial class NightscoutTime
{
    [GeneratedRegex(@"^(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d)(\.\d+)?(Z|[+-]\d\d:?\d\d)\z", RegexOptions.CultureInvariant)]
    private static partial Regex Form();

    /// <summary>Epoch seconds; null when it isn't one.</summary>
    public static double? Parse(string s)
    {
        var m = Form().Match(s);
        if (!m.Success) return null;
        var zone = m.Groups[3].Value.Replace(":", "", StringComparison.Ordinal);
        if (!DateTime.TryParseExact(
                m.Groups[1].Value, "yyyy-MM-dd'T'HH:mm:ss", CultureInfo.InvariantCulture, DateTimeStyles.None, out var clock))
            return null;
        double offset = 0;
        if (zone != "Z")
        {
            var minutes = int.Parse(zone[1..3], CultureInfo.InvariantCulture) * 60
                + int.Parse(zone[3..5], CultureInfo.InvariantCulture);
            offset = (zone[0] == '-' ? -60 : 60) * minutes;
        }
        var fraction = m.Groups[2].Success ? LooseJson.NumberIn("0" + m.Groups[2].Value) ?? 0 : 0;
        return Moment((clock - DateTime.UnixEpoch).TotalSeconds - offset + fraction);
    }

    /// <summary>"2026-10-14T17:46:40.000Z" (UTC, milliseconds), as Nightscout stores <c>created_at</c>.</summary>
    public static string Iso(double t) =>
        DateTimeOffset.FromTimeIntervalSince1970(t).ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'", CultureInfo.InvariantCulture);

    /// <summary><paramref name="t"/> (epoch s) when it is a moment .NET can hold (years 1 to 9999); a site that sends
    /// another sends none.</summary>
    internal static double? Moment(double t) =>
        t > DateTimeOffset.MinValue.ToUnixTimeSeconds() && t < DateTimeOffset.MaxValue.ToUnixTimeSeconds() ? t : null;
}
