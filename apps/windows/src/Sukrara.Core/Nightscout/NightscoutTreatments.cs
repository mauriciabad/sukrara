// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;
using System.Text.RegularExpressions;

namespace Sukrara.Core;

/// <summary>Treatments both ways with a Nightscout source (contracts/sources/nightscout/treatments.json; docs/44 "Data",
/// Treatments): one sync over a window just read in full → what to write here, delete here, push there, remove there.
/// The site's treatments arrive read-only under ids derived from theirs (UUID v5), so reading them again never copies
/// them; this PC's own go up under their own id (<c>identifier</c>) and are recognised on the way back. Android
/// <c>NsTreatmentSync</c>.</summary>
public static partial class NightscoutTreatments
{
    /// <summary>One entry a site document stands for.</summary>
    /// <param name="T">Epoch seconds.</param>
    public sealed record Entry(string Id, Treatment.Kind K, double A, long T, string N)
    {
        internal bool Same(Treatment t) => K == t.K && Math.Abs(A - t.A) < 1e-6 && T == t.T && N == t.N;
    }

    /// <summary>What this PC took from the site and sent there (persisted with the log).</summary>
    /// <param name="Pulled">The ids this PC took from the site (read-only here, never pushed).</param>
    /// <param name="Pushed">Own id → the <c>u</c> that went up.</param>
    [method: JsonConstructor]
    public sealed record Ledger(ValueSet<string> Pulled, ValueMap<string, long> Pushed)
    {
        public Ledger() : this([], ValueMap<string, long>.Empty) { }
    }

    /// <param name="Upsert">Entries to write here (read-only when pulled), by time then id.</param>
    /// <param name="Delete">Ids to delete here.</param>
    /// <param name="Push">Own entries to create or replace on the site.</param>
    /// <param name="Remove">Own entries to delete there.</param>
    public sealed record Plan(
        ValueList<Entry> Upsert, ValueList<string> Delete, ValueList<string> Push, ValueList<string> Remove);

    /// <summary>The Mac's <c>plan(site:…)</c>.</summary>
    /// <param name="site">The documents read (created_at from <paramref name="from"/> to <paramref name="to"/>, epoch
    /// s).</param>
    /// <param name="local">This PC's entries (tombstones included).</param>
    public static Plan PlanOf(
        IEnumerable<JsonElement> site, IEnumerable<Treatment> local, Ledger ledger, string device, long from, long to)
    {
        var byId = new Dictionary<string, Treatment>();
        foreach (var t in local) byId.TryAdd(t.Id, t);
        bool Own(string id) => ledger.Pushed.ContainsKey(id) || byId.ContainsKey(id) && !ledger.Pulled.Contains(id);
        List<Entry> upsert = [];
        List<string> delete = [], push = [], remove = [];
        var foreign = new Dictionary<string, Entry>();
        var ownSeen = new Dictionary<string, Entry>();
        foreach (var doc in site)
        {
            if (doc.Bool("isValid") == false) continue;
            if (doc.String("identifier") is { } identifier && Own(identifier))
            {
                if (Entries(doc) is [var e, ..]) ownSeen[identifier] = e with { Id = identifier };
                continue;
            }
            // this install's, its identifier lost: never pulled
            if (doc.String("app") == App && doc.String("device") == device) continue;
            foreach (var e in Entries(doc)) foreign.TryAdd(e.Id, e);
        }
        foreach (var e in foreign.Values)
            if (byId.GetValueOrDefault(e.Id) is not { Del: false } have || !e.Same(have)) upsert.Add(e);
        foreach (var t in byId.Values.Where(t => t.T >= from && t.T <= to))
        {
            if (ledger.Pulled.Contains(t.Id))
            {
                if (!foreign.ContainsKey(t.Id) && !t.Del) delete.Add(t.Id);
                continue;
            }
            long? sent = ledger.Pushed.TryGetValue(t.Id, out var u) ? u : null;
            if (t.Del)
            {
                if (sent != null) remove.Add(t.Id);
                continue;
            }
            if (sent is not { } went || t.U > went)
            {
                push.Add(t.Id);
                continue;
            }
            // unchanged here since it went up: the site's version holds
            if (!ownSeen.TryGetValue(t.Id, out var there)) delete.Add(t.Id);
            else if (!there.Same(t)) upsert.Add(there);
        }
        static ValueList<string> Sorted(List<string> ids) => [.. ids.Order(StringComparer.Ordinal)];
        return new Plan(
            [.. upsert.OrderBy(e => e.T).ThenBy(e => e.Id, StringComparer.Ordinal)], Sorted(delete), Sorted(push),
            Sorted(remove));
    }

    /// <summary>The entries one site document stands for: its insulin (> 0; long-acting when <c>insulinType</c> says
    /// long), its carbs (> 0) and, with neither, a Note / Announcement's text; a Note with insulinType long-acting and
    /// "Long-acting insulin N U[ · note]" (how Sukrara writes one) is that dose. Ids from <c>identifier</c>, else
    /// <c>_id</c>. The loop's own insulin (the automatic-dose guard, <see cref="AutomaticDose.Nightscout"/>), other
    /// events and a document without a time stand for none.</summary>
    public static ValueList<Entry> Entries(JsonElement doc)
    {
        if ((doc.String("identifier") ?? doc.String("_id")) is not { } key || Time(doc) is not { } t) return [];
        var name = doc.String("eventType") ?? "";
        var notes = doc.String("notes") ?? "";
        var auto = AutomaticDose.Nightscout(name, doc.Bool("isSMB"), doc.String("type"), doc.Bool("automatic"), notes);
        if (auto || skipped.Contains(name)) return [];
        var isLong = doc.String("insulinType")?.Contains("long", StringComparison.OrdinalIgnoreCase) == true;
        var o = new List<Entry>();
        if (NightscoutEntries.Number(doc.Get("insulin")) is { } u and > 0)
            o.Add(new Entry(Id(key, Field.Insulin), isLong ? Treatment.Kind.Long : Treatment.Kind.Rapid, u, t, notes));
        if (NightscoutEntries.Number(doc.Get("carbs")) is { } g and > 0)
            o.Add(new Entry(Id(key, Field.Carbs), Treatment.Kind.Carbs, g, t, notes));
        if (o.Count > 0 || name is not ("Note" or "Announcement") || notes.Length == 0) return [.. o];
        if (isLong && LongActing(notes) is var (units, note))
            return [new Entry(Id(key, Field.Insulin), Treatment.Kind.Long, units, t, note)];
        return [new Entry(Id(key, Field.Note), Treatment.Kind.Note, 0, t, notes)];
    }

    /// <summary>Whether the site's document <paramref name="doc"/> already says this PC's <paramref name="t"/> as it
    /// is.</summary>
    public static bool Says(JsonElement doc, Treatment t) =>
        t.K == Treatment.Kind.Site ? (doc.String("notes") ?? "") == t.N : Entries(doc) is [var e, ..] && e.Same(t);

    /// <summary>Events that are not a treatment the person gave: the loop's own insulin and the site's other records
    /// (sensor life from the site is step 2's).</summary>
    static readonly ValueSet<string> skipped =
    [
        "SMB", "Temp Basal", "Temporary Basal", "Temporary Target", "Profile Switch", "Site Change", "Sensor Start",
        "Sensor Change", "Sensor Stop", "Insulin Change", "Pump Battery Change", "OpenAPS Offline", "Exercise",
    ];

    [GeneratedRegex(@"^Long-acting insulin ([0-9]+(?:[.,][0-9]+)?) U(?: · (.*))?\z", RegexOptions.CultureInvariant)]
    private static partial Regex LongActingForm();

    /// <summary>"Long-acting insulin 12 U · morning" → (12, "morning").</summary>
    static (double Units, string Note)? LongActing(string notes) =>
        LongActingForm().Match(notes) is { Success: true } m
        && LooseJson.NumberIn(m.Groups[1].Value.Replace(',', '.')) is { } units ? (units, m.Groups[2].Value) : null;

    /// <summary>A treatment's time (epoch s): <c>created_at</c>, else <c>date</c> / <c>mills</c> (ms).</summary>
    internal static long? Time(JsonElement doc)
    {
        if (doc.String("created_at") is { } s && NightscoutTime.Parse(s) is { } t) return Num.Long(t);
        return (NightscoutEntries.Number(doc.Get("date")) ?? NightscoutEntries.Number(doc.Get("mills"))) is { } ms
            && NightscoutTime.Moment(ms / 1000) is { } at ? Num.Long(at) : null;
    }

    /// <summary>What of a site document an entry is, in its id.</summary>
    public enum Field { Insulin, Carbs, Note }

    /// <summary>The Sukrara id of a site treatment's entry: UUID v5 (Nightscout's namespace "NightscoutRocks!") of
    /// <c>sukrara-ns_&lt;key>_&lt;field></c>.</summary>
    public static string Id(string key, Field field) =>
        UuidV5("NightscoutRocks!"u8, $"sukrara-ns_{key}_{field.RawValue}");

    /// <summary>RFC 4122 v5 UUID, lowercase (as node's <c>uuid.v5</c>).</summary>
    static string UuidV5(ReadOnlySpan<byte> scope, string name)
    {
        var b = SHA1.HashData([.. scope, .. Encoding.UTF8.GetBytes(name)]).AsSpan(0, 16);
        b[6] = (byte)(b[6] & 0x0F | 0x50);
        b[8] = (byte)(b[8] & 0x3F | 0x80);
        return new Guid(b, bigEndian: true).ToString();
    }

    /// <summary>The site document for one of this PC's entries (as Android's upload writes one,
    /// <c>NsDocs.treatment</c>): identifier = its id, Correction Bolus / Carb Correction / Note, a long-acting dose as a
    /// Note with insulinType long-acting and "Long-acting insulin N U[ · note]".</summary>
    public static JsonObject Document(Treatment t, string device, TimeZoneInfo? zone = null)
    {
        var d = new JsonObject
        {
            ["identifier"] = t.Id,
            ["created_at"] = NightscoutTime.Iso(t.T),
            ["date"] = t.T * 1000,
            ["utcOffset"] = (zone ?? TimeZoneInfo.Local).SecondsFromGMT(DateTimeOffset.FromUnixTimeSeconds(t.T)) / 60,
            ["enteredBy"] = App,
            ["app"] = App,
            ["device"] = device,
        };
        switch (t.K)
        {
            case Treatment.Kind.Rapid:
                d["eventType"] = "Correction Bolus";
                d["insulin"] = t.A;
                d["insulinType"] = "rapid-acting";
                break;
            case Treatment.Kind.Long:
                d["eventType"] = "Note";
                d["insulinType"] = "long-acting";
                break;
            case Treatment.Kind.Carbs:
                d["eventType"] = "Carb Correction";
                d["carbs"] = t.A;
                break;
            case Treatment.Kind.Note:
                d["eventType"] = "Note";
                break;
            case Treatment.Kind.Site:
                d["eventType"] = "Site Change";
                break;
        }
        // "12", "4.5", "1.725": as dosed
        var dose = t.K == Treatment.Kind.Long ? $"Long-acting insulin {AmountText.Exact(t.A)} U" : "";
        var notes = string.Join(" · ", new[] { dose, t.N }.Where(s => s.Length > 0));
        if (notes.Length > 0) d["notes"] = notes;
        return d;
    }

    public const string App = "Sukrara";

    /// <summary>This install's name on a site (<c>Sukrara-&lt;6 hex></c>), made once and kept with the log.</summary>
    public static string NewDevice() => "Sukrara-" + Convert.ToHexStringLower(RandomNumberGenerator.GetBytes(3));
}
