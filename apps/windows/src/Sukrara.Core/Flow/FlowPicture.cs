// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>What a stop of the map is: a device has its sign in a grey disc, an app its icon, an account its icon with a
/// cloud.</summary>
public enum FlowKind { Device, App, Account }

/// <summary>Everything that can stand on the map (contracts/sources/flow.json), in the order the map reads them;
/// Android's <c>FlowPlace</c>.</summary>
public enum FlowPlace
{
    Sensor, DexcomApp, Juggluco, LibreApp, Pump, MiniMed, Omnipod5, Aaps, EasyPatch,
    /// <summary>An app Sukrara can't name, or whose name only the site says (Loop, Trio…).</summary>
    App,
    CareLink, LibreLinkUp, DexcomShare, Nightscout, EasyView,
    /// <summary>An account in general (the lists).</summary>
    Account,
    /// <summary>Sukrara on another device.</summary>
    Other,
    /// <summary>This Sukrara: where the ways meet.</summary>
    Sukrara,
    LibreView, Tidepool,
}

public static class FlowPlaces
{
    extension(FlowPlace place)
    {
        public FlowKind Kind => place switch
        {
            FlowPlace.Sensor or FlowPlace.Pump => FlowKind.Device,
            FlowPlace.CareLink or FlowPlace.LibreLinkUp or FlowPlace.DexcomShare or FlowPlace.Nightscout
                or FlowPlace.EasyView or FlowPlace.Account or FlowPlace.LibreView or FlowPlace.Tidepool
                => FlowKind.Account,
            _ => FlowKind.App,
        };
    }
}

/// <summary>How a way goes, and so its sign and its line (dashed = it needs the internet).</summary>
public enum FlowVia
{
    Bluetooth,
    /// <summary>From one app to another on this phone (Android's).</summary>
    Phone,
    /// <summary>The home network.</summary>
    Network,
    Internet,
    /// <summary>Bluetooth, the internet or both: it can go either way, or this device can't tell.</summary>
    Either,
}

public static class FlowVias
{
    extension(FlowVia via)
    {
        public bool Dashed => via is FlowVia.Internet or FlowVia.Either;
    }
}

/// <summary>What goes on in a way. Only <see cref="Works"/> is drawn whole: nothing else may look as if data came.
/// </summary>
public enum FlowNow
{
    Works,
    /// <summary>Nothing has come yet, and nothing is wrong: faint.</summary>
    Waiting,
    /// <summary>It stopped: red up to the broken link, faint after it.</summary>
    Broken,
    /// <summary>It comes, and Sukrara doesn't show it (docs/44 "Whose pump"): it ends at the crossed-out eye.</summary>
    Held,
    /// <summary>Not set up; the person could: faint.</summary>
    Offered,
}

/// <summary>A word with what goes in it (a person's name, an app's).</summary>
public sealed record FlowName(FlowWord Word, string? Arg = null)
{
    /// <summary>What <paramref name="place"/> is called when nothing says another name.</summary>
    public static FlowName Usual(FlowPlace place) => new(place switch
    {
        FlowPlace.App => FlowWord.ItsApp,
        FlowPlace.Account => FlowWord.ItsAccount,
        FlowPlace.Other => FlowWord.OtherPhone,
        _ => FlowWord.FromRawValue(place.RawValue)
            ?? throw new ArgumentOutOfRangeException(nameof(place), place, "no word of its own"),
    });
}

/// <summary>One circle of the map.</summary>
public sealed record FlowStop(FlowPlace Place, FlowName Name)
{
    /// <summary>Not connected, or nothing arrives from it.</summary>
    public bool Grey { get; init; }
    public FlowWord? Note { get; init; }
    /// <summary>What the person could set up here (the clinic; Android's alone, a computer sends nothing), the first one
    /// drawn.</summary>
    public ValueList<FlowPlace> Offer { get; init; } = [];
}

/// <summary>One way between two stops.</summary>
public sealed record FlowWay(FlowPlace From, FlowPlace To, FlowVia Via, FlowNow Now = FlowNow.Works);

/// <summary>A sentence of what a screen reader says (flow.json <c>sentences</c>).</summary>
public sealed record FlowSaid(FlowSay Say, ValueList<FlowName> Args);

/// <summary>The map, before any place or size: what <see cref="FlowMap"/> makes and <see cref="FlowLayout"/> puts on the
/// page.</summary>
public sealed record FlowPicture
{
    public ValueList<FlowStop> Stops { get; }
    public ValueList<FlowWay> Ways { get; }
    public ValueList<FlowSaid> Says { get; }
    /// <summary>The stops that have nothing to send: no device, and nothing comes to them. Their ways are faint, so what
    /// still arrives is what is still dark.</summary>
    public ValueSet<FlowPlace> Idle { get; }

    public FlowPicture(ValueList<FlowStop> stops, ValueList<FlowWay> ways, ValueList<FlowSaid> says)
    {
        (Stops, Ways, Says) = (stops, ways, says);
        var idle = new HashSet<FlowPlace>();
        // once a stop: a way can't pass more of them than there are
        for (var i = 0; i < stops.Count; i++)
            foreach (var s in stops)
            {
                if (s.Place.Kind == FlowKind.Device) continue;
                var into = ways.Where(w => w.To == s.Place).ToList();
                if (into.Count > 0 && into.All(w => w.Now != FlowNow.Works || idle.Contains(w.From))) idle.Add(s.Place);
            }
        Idle = idle.ToValueSet();
    }

    /// <summary><paramref name="w"/> is drawn faint: nothing goes through it.</summary>
    public bool Faint(FlowWay w) => Idle.Contains(w.From) || w.Now is FlowNow.Waiting or FlowNow.Offered;
}
