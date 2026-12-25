// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The words of the map (contracts/sources/flow.json <c>words</c>; Android's <c>FlowWord</c>). <c>%1$s</c>
/// there = <c>FlowName.Arg</c>. <see cref="ThisMac"/> is any computer: the app writes it as <i>This PC</i>.</summary>
public enum FlowWord
{
    Sensor, Pump, Juggluco, DexcomApp, LibreApp, MiniMed, Omnipod5, Aaps, EasyPatch, ItsApp, ItsAccount, CareLink,
    LibreLinkUp, DexcomShare, Nightscout, EasyView, LibreView, Tidepool, Sukrara, ThisPhone, ThisMac, YourPhone,
    OtherPhone,
    TheirPhone, NamedSukrara, Given, YourPumpName, LibreOptional, Libre2Optional, LibreOnly, Libre2Only, SetUp,
    YourSensor, NamedSensor, TheSensor, YourPump, NamedPump, ThePump, AnApp, TheDexcomApp, TheOmnipod5App,
}

public static class FlowWords
{
    extension(FlowWord word)
    {
        /// <summary>A brand's name, the same in every language; null = a word, in the String Catalog.</summary>
        public string? Brand => word switch
        {
            FlowWord.Juggluco => "Juggluco",
            FlowWord.MiniMed => "MiniMed Mobile",
            FlowWord.Aaps => "AAPS",
            FlowWord.EasyPatch => "EasyPatch",
            FlowWord.CareLink => "CareLink",
            FlowWord.LibreLinkUp => "LibreLinkUp",
            FlowWord.DexcomShare => "Dexcom Share",
            FlowWord.Nightscout => "Nightscout",
            FlowWord.EasyView => "EasyView",
            FlowWord.LibreView => "LibreView",
            FlowWord.Tidepool => "Tidepool",
            FlowWord.Sukrara => "Sukrara",
            _ => null,
        };
    }
}

/// <summary>The sentences of the map (flow.json <c>sentences</c>; Android's <c>FlowSay</c>).</summary>
public enum FlowSay
{
    Nothing, ChooseGlucose, Direct, DirectDexcom, DirectPump, DirectDexcomPump, SensorLost, OnPhone, OnPhoneOnly,
    OnNetwork, DexcomOnPhone, DexcomOnPhonePump, LibreLinkUp, DexcomShare, DexcomSharePump, Site, SiteBoth,
    GlucoseWaiting, GlucoseStopped, ThroughPump, BothOnPhone, BothOnline,
    BothWays, BothArriveOnPhone, BothArriveOnline, PumpThereGlucoseOnline, GlucoseOnline, BothStopped,
    BothStoppedTwice, PumpLost, Other, OtherBoth, OtherStopped, OtherNoGlucose, PumpOnPhone, PumpOnline,
    PumpBothWays, PumpStopped, PumpWaiting, PumpNotLive, PumpNothing, PumpHeld, NothingThrough, ClinicGlucose,
    ClinicTreatments, ClinicStopped, ClinicWaiting, ClinicOffer, ListSensor, ListPhone, ListNetwork, ListOnline,
    ListOther,
    ListTogether, ListTogetherOnline, ListApart, ListApartOnline, ListGlucoseOnly, ListLibreView, ListLibreViewOn,
    ListTidepool,
}
