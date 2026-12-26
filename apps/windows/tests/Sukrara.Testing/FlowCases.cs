// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.Testing;

/// <summary>contracts/sources/flow.json: the maps of how the glucose arrives, for the tests and
/// <c>sukrara-snap flow</c>.</summary>
public static class FlowCases
{
    static readonly Json file = Contracts.Object("sources/flow.json");

    /// <summary>The contract's <c>words</c>, <c>sentences</c>, <c>beat</c> and <c>pace</c>.</summary>
    public static Json Words => file.Child("words");
    public static Json Sentences => file.Child("sentences");
    public static Json Beat => file.Child("beat");
    public static Json Pace => file.Child("pace");

    public static readonly ValueList<Case> Cases = [.. file.Array("cases").Select(c => new Case(c))];

    /// <summary>One case: a state (or a section of the lists), and the map every app makes of it.</summary>
    public sealed record Case(Json Json)
    {
        public string Name => Json.Name;

        /// <summary>What <see cref="FlowMap"/> makes of the case's state.</summary>
        public FlowPicture Picture => Of(StateOf(Json.Child("state")));

        /// <summary>The same on a computer; null = it can't have it (a sensor or a pump app on the phone).</summary>
        public FlowPicture? OnAComputer
        {
            get
            {
                var s = StateOf(Json.Child("state")) with { Device = FlowDevice.Mac, Whose = FlowWhose.Unsaid };
                if (Json.String("list") is { } list) return list == "sensor" ? null : Of(s);
                return s.Source is FlowSource.Sensor or FlowSource.PhoneApp or FlowSource.DexcomApp
                    || s.Pump is FlowPump.Omnipod5 or FlowPump.Aaps ? null : Of(s);
            }
        }

        FlowPicture Of(FlowState s) =>
            Json.String("list") is { } list ? FlowMap.List(Known<FlowList>(list), s) : FlowMap.Of(s);
    }

    static FlowState StateOf(Json s) => new()
    {
        Device = Raw<FlowDevice>(s, "device") ?? FlowDevice.Phone,
        Whose = Raw<FlowWhose>(s, "whose") ?? FlowWhose.Yours,
        Name = s.String("name"),
        Source = Raw<FlowSource>(s, "source"),
        Sensor = Raw<FlowSensor>(s, "sensor"),
        Pump = Raw<FlowPump>(s, "pump"),
        PumpHeld = s.Bool("pumpHeld") ?? false,
        PumpSaid = s.Bool("pumpSaid") ?? false,
        Links = s.Child("links").Keys.ToValueMap(
            Known<FlowLink>, k => Known<FlowNow>(s.Child("links").String(k)!)),
        Notification = s.Bool("notification") ?? true,
        CareLink = s.Bool("careLink") ?? true,
        Looper = s.String("looper"),
        OtherSource = Raw<FlowSource>(s, "otherSource"),
        Sends =
        [
            .. s.Child("clinic").Array("sends").Select(send => new FlowSend(
                Known<FlowPlace>(send.String("place")!), send.Bool("glucose") ?? true,
                Raw<FlowNow>(send, "now") ?? FlowNow.Works)),
        ],
        Suggest = s.Child("clinic").Bool("suggest") ?? false,
    };

    static T? Raw<T>(Json j, string key) where T : struct, Enum => j.String(key) is { } raw ? Known<T>(raw) : null;

    static T Known<T>(string raw) where T : struct, Enum =>
        RawValues.FromRawValue<T>(raw) ?? throw new KeyNotFoundException($"no {typeof(T).Name} {raw}");

    /// <summary>Every map a computer can show, each once.</summary>
    public static IEnumerable<(string Name, FlowPicture Picture)> OnAComputer =>
        Cases.Select(c => (c.Name, Picture: c.OnAComputer)).Where(c => c.Picture != null)
            .Select(c => (c.Name, c.Picture!)).DistinctBy(c => c.Item2);

    public static FlowPicture Picture(string name) => Cases.First(c => c.Name == name).Picture;

    /// <summary><paramref name="n"/> as the contract writes it.</summary>
    public static string Word(FlowName n, string lang) =>
        Words.Child(n.Word.RawValue).String(lang)!.Replace("%1$s", n.Arg ?? "", StringComparison.Ordinal);
}
