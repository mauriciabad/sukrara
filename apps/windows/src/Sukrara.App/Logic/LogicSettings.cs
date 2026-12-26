// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Reflection;
using System.Text.Json;
using System.Text.Json.Nodes;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The person's settings as they cross to the logic: every one this PC has by its schema id, a default too, so that
/// the logic is told all it goes by. The alert settings are one value, <see cref="Alerts"/>, contracts/alerts/SPEC.md §3's
/// JSON.</summary>
static class LogicSettings
{
    public const string Alerts = "alerts";
    /// <summary>Where a setting of this app's file is, in <see cref="SettingInfo.Windows"/>.</summary>
    const string InFile = "defaults:";

    /// <summary>What the logic keeps itself, changes only by <c>choose</c>, <c>signIn</c>, <c>patient</c>, <c>site</c> and
    /// <c>pumpIs</c>, and says in its states.</summary>
    static readonly ValueSet<string> kept =
    [
        "source.kind", "source.jugglucoAddress", "source.nightscoutUrl", "source.nightscoutTreatments",
        "source.libreLinkUpPatient", "source.careLinkCountry", "source.careLinkPatient", "source.dexcomShareAccount",
        "source.pumpWhose",
    ];

    /// <summary>How each setting is read, by its key in the file: <see cref="WindowsSettings"/> has its type and its
    /// default.</summary>
    static readonly Dictionary<string, Func<SettingsStoring, JsonElement>> readers =
        typeof(WindowsSettings).GetFields(BindingFlags.Public | BindingFlags.Static)
            .Select(f => f.GetValue(null) switch
            {
                WindowsSettings.Number n => (n.Spec.Key, s => Json(s.Number(n))),
                SettingSpec<bool> v => (v.Key, s => Json(s.Value(v))),
                SettingSpec<int> v => (v.Key, s => Json(s.Value(v))),
                SettingSpec<double> v => (v.Key, s => Json(s.Value(v))),
                SettingSpec<string> v => (v.Key, s => Json(s.Value(v))),
                SettingSpec<byte[]> v => (v.Key, s => LooseJson.Parse(s.Value(v)) ?? Json<string?>(null)),
                _ => ((string Key, Func<SettingsStoring, JsonElement> Read)?)null,
            })
            .OfType<(string Key, Func<SettingsStoring, JsonElement> Read)>().ToDictionary(r => r.Key, r => r.Read);

    static JsonElement Json<T>(T value) => JsonSerializer.SerializeToElement(value);

    /// <summary>The rows of the schema that cross as they are.</summary>
    internal static ValueList<SettingInfo> Rows { get; } =
    [
        .. SettingsSpec.Settings.Where(s =>
            s.Windows.StartsWith(InFile, StringComparison.Ordinal) && s.Path == null && !kept.Contains(s.Id)),
    ];

    static readonly Log log = new("logic");

    public static ValueMap<string, JsonElement> Of(SettingsStoring store) => Of(store, Rows);

    /// <summary>One that nothing here reads (the schema gives it to Windows, and the app doesn't know it yet) is left out, and the logic goes by
    /// its own default: no setting may keep it from monitoring. A test finds it before a release does.</summary>
    internal static ValueMap<string, JsonElement> Of(SettingsStoring store, IEnumerable<SettingInfo> rows)
    {
        var all = new Dictionary<string, JsonElement>();
        foreach (var row in rows)
            if (readers.TryGetValue(row.Windows[InFile.Length..], out var read)) all[row.Id] = read(store);
            else log.Error($"nothing here reads the setting {row.Id}: the logic isn't told");
        // read as everywhere else: damaged, they are the defaults, and alerts are on
        all[Alerts] = LooseJson.Parse(new AlertSettingsStore(store).Settings.Encoded())!.Value;
        return all.ToValueMap();
    }

    /// <summary>What is another value in <paramref name="now"/> than in <paramref name="before"/>.</summary>
    public static ValueMap<string, JsonElement> Changed(
        ValueMap<string, JsonElement> before, ValueMap<string, JsonElement> now) =>
        now.Where(p => !before.TryGetValue(p.Key, out var was) || !JsonElement.DeepEquals(was, p.Value))
            .ToValueMap(p => p.Key, p => p.Value);

    /// <summary>The settings of the followed phone, which cross in the same form, as the wearer's phone shares
    /// them.</summary>
    /// <param name="who">Their name.</param>
    public static WearerSettings? Wearer(ValueMap<string, JsonElement>? settings, string? who)
    {
        if (settings is null) return null;
        var root = new JsonObject();
        foreach (var (id, value) in settings)
        {
            if (id == Alerts) root[Alerts] = JsonNode.Parse(value.GetRawText());
            else if (SettingsSpec.Settings.FirstOrDefault(s => s.Id == id)?.Wire is { } wire)
            {
                var at = root;
                var path = wire.Split('.');
                foreach (var part in path[..^1]) at = (at[part] ??= new JsonObject()).AsObject();
                at[path[^1]] = JsonNode.Parse(value.GetRawText());
            }
        }
        return WearerSettings.Of(root.ToJsonString(), who);
    }
}
