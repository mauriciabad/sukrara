// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The map's words and sentences (contracts/sources/flow.json <c>words</c>, <c>sentences</c>;
/// <c>FlowLineTests</c> holds both languages to it). Only what a computer's map can say: the rest is
/// Android's.</summary>
static class FlowTexts
{
    /// <summary><paramref name="name"/> as the map writes it under a stop, or as it goes inside a sentence.</summary>
    public static string Name(FlowName name) =>
        name.Word.Brand ?? (English(name.Word) is { } key ? L10n.Fill(L10n.T(key), name.Arg) : name.Arg ?? "");

    /// <summary>What Narrator reads: every sentence, each with a capital whatever word goes first.</summary>
    public static string Says(FlowPicture picture) => string.Join(" ", picture.Says.Select(s =>
    {
        var text = L10n.Fill(L10n.T(English(s.Say)), [.. s.Args.Select(Name)]);
        return char.ToUpper(text[0], AppLanguage.Current.Locale) + text[1..];
    }));

    /// <summary>null = the name itself (<c>FlowWord.Given</c>), or a word of Android's alone.</summary>
    internal static string? English(FlowWord word) => word switch
    {
        FlowWord.AnApp => "an app",
        FlowWord.DexcomApp => "Dexcom app",
        FlowWord.ItsAccount => "Its account",
        FlowWord.ItsApp => "Its app",
        FlowWord.LibreApp => "Libre app",
        FlowWord.NamedSukrara => "%1$@'s Sukrara",
        FlowWord.OtherPhone => "Other phone",
        FlowWord.Pump => "Pump",
        FlowWord.Sensor => "Sensor",
        FlowWord.TheDexcomApp => "the Dexcom app",
        FlowWord.ThePump => "the pump",
        FlowWord.TheSensor => "the sensor",
        // the contract's word for any computer names the Mac
        FlowWord.ThisMac => "This PC",
        _ => null,
    };

    internal static string English(FlowSay say) => say switch
    {
        FlowSay.BothOnline => "Sukrara gets them through %1$@, on the internet.",
        FlowSay.BothStopped => "Nothing new arrives from %1$@: neither the glucose nor the pump.",
        FlowSay.ChooseGlucose => "Choose where your glucose comes from.",
        FlowSay.DexcomShare =>
            "%1$@ sends the glucose to the Dexcom app by Bluetooth. The app shares it with Dexcom Share, and Sukrara reads it through the internet.",
        FlowSay.DexcomSharePump =>
            "%1$@ sends the glucose to the Dexcom app and to %2$@, by Bluetooth. The app shares it with Dexcom Share, and Sukrara reads it through the internet.",
        FlowSay.GlucoseStopped => "Nothing new arrives from %1$@, so there is no glucose.",
        FlowSay.GlucoseWaiting => "No glucose has arrived yet.",
        FlowSay.LibreLinkUp =>
            "%1$@ sends the glucose to the Libre app by Bluetooth. The app shares it with LibreLinkUp, and Sukrara reads it through the internet.",
        FlowSay.ListApartOnline =>
            "The pump reaches Sukrara through its app and its online account. The glucose arrives by its own way.",
        FlowSay.ListGlucoseOnly => "Only the glucose reaches Sukrara. Nothing arrives from the pump.",
        FlowSay.ListNetwork =>
            "The sensor sends your glucose to Juggluco by Bluetooth, and Sukrara reads it on your network.",
        FlowSay.ListOnline =>
            "The sensor sends the glucose to its app, the app to an online account, and Sukrara reads that account through the internet.",
        FlowSay.ListOther =>
            "Sukrara on the other phone gets the glucose and sends it here, by Bluetooth or through the internet.",
        FlowSay.ListSensor => "The sensor sends your glucose to Sukrara by Bluetooth.",
        FlowSay.ListTogetherOnline =>
            "The sensor sends the glucose to the pump, and the pump sends both to its app. Sukrara gets them through its online account.",
        FlowSay.Nothing => "Nothing is connected yet. Choose where your glucose comes from.",
        FlowSay.OnNetwork => "%1$@ sends the glucose to Juggluco by Bluetooth, and Sukrara reads it on your network.",
        FlowSay.Other => "%1$@ gets the glucose and sends it here, by Bluetooth or through the internet.",
        FlowSay.OtherBoth =>
            "%1$@ gets the glucose and the pump, and sends both here, by Bluetooth or through the internet.",
        FlowSay.OtherNoGlucose => "%1$@ gets no glucose now.",
        FlowSay.OtherStopped => "%1$@ doesn't reach this device, so nothing arrives.",
        FlowSay.PumpHeld => "%1$@ isn't shown.",
        FlowSay.PumpLost => "%1$@ lost %2$@, so neither the glucose nor the pump arrive.",
        FlowSay.PumpNotLive => "Nothing arrives live from %1$@.",
        FlowSay.PumpNothing => "Nothing arrives from %1$@.",
        FlowSay.PumpOnline => "%1$@ sends its data to %2$@, and Sukrara reads it through %3$@.",
        FlowSay.PumpStopped => "%1$@ doesn't arrive: nothing comes from %2$@.",
        FlowSay.PumpWaiting => "Nothing has arrived from %1$@ yet.",
        FlowSay.Site => "%1$@ sends the glucose to the Nightscout site, and Sukrara reads it through the internet.",
        FlowSay.SiteBoth =>
            "%1$@ and %2$@ send their data to %3$@, which sends it to the Nightscout site. Sukrara reads the site through the internet.",
        FlowSay.ThroughPump => "%1$@ sends the glucose to %2$@, and the pump sends both to %3$@.",
        // a computer's map never says it (FlowLineTests)
        _ => say.RawValue,
    };
}
