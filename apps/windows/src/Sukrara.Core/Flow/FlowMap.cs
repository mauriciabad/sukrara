// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The device the map is on: it names itself (<i>This PC</i>), and a computer uploads nothing.
/// <see cref="Mac"/> is the contract's word for any computer.</summary>
public enum FlowDevice { Phone, Mac }

/// <summary>Whose glucose shows: it words the sentences. <see cref="Unsaid"/> = a computer, which doesn't
/// ask.</summary>
public enum FlowWhose { Yours, Theirs, Unsaid }

/// <summary>Where the glucose comes from (sources.json ids, every app's).</summary>
public enum FlowSource
{
    Sensor, PhoneApp, DexcomApp, LanJuggluco, Nightscout, LibreLinkUp, DexcomShare, MiniMed, Sukrara,
}

public static class FlowSources
{
    extension(FlowSource)
    {
        public static FlowSource Of(SourceKind kind) => FlowSource.FromRawValue(kind.RawValue)
            ?? throw new ArgumentOutOfRangeException(nameof(kind), kind, "not on the map");
    }
}

/// <summary>The sensor, as far as the ways need it: who else hears it, and which clinic's site takes its glucose.
/// </summary>
public enum FlowSensor { Libre3, Libre2, DexcomG7, DexcomG6, Another }

/// <summary>The pump chosen (sources.json <c>pumpSystems</c>' ids); none = null.</summary>
public enum FlowPump { MiniMed, Nightscout, Sukrara, Omnipod5, Aaps, Medtrum, Tandem, Other }

/// <summary>A piece of the way the app knows about by itself: what it says of each goes in <c>FlowState.Links</c>.
/// </summary>
public enum FlowLink
{
    /// <summary>The sensor to Sukrara.</summary>
    Sensor,
    /// <summary>Juggluco to Sukrara.</summary>
    Juggluco,
    /// <summary>The Dexcom app's notification to Sukrara.</summary>
    DexcomApp,
    /// <summary>The pump to its app: MiniMed Mobile lost it.</summary>
    Pump,
    /// <summary>The pump's app to Sukrara.</summary>
    PumpApp,
    /// <summary>CareLink to Sukrara.</summary>
    CareLink,
    /// <summary>LibreLinkUp, Dexcom Share or the Nightscout site to Sukrara.</summary>
    Account,
    /// <summary>Into that account, when it is known to have only old data.</summary>
    Upload,
    /// <summary>The other Sukrara to this one.</summary>
    Other,
    /// <summary>Their glucose to the other Sukrara (sources/status.json).</summary>
    OtherSource,
}

/// <summary>One place of the person's clinic that Sukrara sends to (Android's alone).</summary>
public sealed record FlowSend(FlowPlace Place, bool Glucose = true, FlowNow Now = FlowNow.Works);

/// <summary>What the map is drawn from: what the app knows now, never what was chosen and hasn't connected. A
/// computer's, unless said otherwise (the contract's cases run Android's too).</summary>
public sealed record FlowState
{
    public FlowDevice Device { get; init; } = FlowDevice.Mac;
    public FlowWhose Whose { get; init; } = FlowWhose.Unsaid;
    /// <summary>Their name, when it is known.</summary>
    public string? Name { get; init; }
    public FlowSource? Source { get; init; }
    public FlowSensor? Sensor { get; init; }
    public FlowPump? Pump { get; init; }
    /// <summary>The pump hub withholds the pump.</summary>
    public bool PumpHeld { get; init; }
    /// <summary>Somebody said this pump is the person's whose glucose shows (<c>PumpPerson.Said</c>): what an EasyView
    /// account's needs.</summary>
    public bool PumpSaid { get; init; }
    /// <summary>Every link that doesn't simply work.</summary>
    public ValueMap<FlowLink, FlowNow> Links { get; init; } = ValueMap<FlowLink, FlowNow>.Empty;
    /// <summary>MiniMed Mobile's notification is read (never on a computer).</summary>
    public bool Notification { get; init; } = true;
    /// <summary>CareLink is signed in.</summary>
    public bool CareLink { get; init; } = true;
    /// <summary>What uploads to the Nightscout site, when the site says it: <i>Loop</i>, <i>Trio</i>.</summary>
    public string? Looper { get; init; }
    /// <summary>Where the other Sukrara gets the glucose (its source status); null = it hasn't said.</summary>
    public FlowSource? OtherSource { get; init; }
    /// <summary>Where Sukrara sends for the clinic: Android's, always empty on a computer.</summary>
    public ValueList<FlowSend> Sends { get; init; } = [];
    /// <summary>The map may suggest somewhere to send for the clinic (Android's).</summary>
    public bool Suggest { get; init; }
}

/// <summary>The lists' sections, each with its own map (Settings › Source › <i>Choose source…</i>, <i>Choose
/// pump…</i>).</summary>
public enum FlowList { Sensor, App, Online, Other, PumpTogether, PumpApart, PumpNothing }

/// <summary>THE map of how the glucose and the pump reach Sukrara (#315, contracts/sources/flow.json; every app's the
/// same): the stops, the ways with their signs, and what a screen reader says. One pure function of what the app knows,
/// so a page can't draw something it doesn't. Where anything stands is <see cref="FlowLayout"/>'s.
///
/// The rules: a way Sukrara uses is always drawn; one it doesn't use only when the person must know it. A pump that
/// isn't on the card never reaches Sukrara here either, whatever the caller says (<see cref="Held"/>).</summary>
public static class FlowMap
{
    /// <summary>The map of <paramref name="s"/>.</summary>
    public static FlowPicture Of(FlowState s) => new Drawing(s).Draw();

    /// <summary>The map of a section of the lists: how it works in general, with the person's own source where it
    /// shows. </summary>
    public static FlowPicture List(FlowList section, FlowState? s = null) => new Drawing(s ?? new()).List(section);

    /// <summary>The pump isn't known to be the person's whose glucose shows (docs/44 "Whose pump", <c>PumpPerson</c>).
    /// </summary>
    public static bool Held(FlowState s) =>
        s.PumpHeld
        || !s.PumpSaid
            && (s.Pump == FlowPump.Medtrum
                || s.Whose != FlowWhose.Yours && s.Pump is FlowPump.Omnipod5 or FlowPump.Aaps);

    /// <summary>What to suggest for the clinic, best first (Android <c>FlowMap.suggested</c>; never on a computer).
    /// </summary>
    public static ValueList<FlowPlace> Suggested(FlowState s)
    {
        if (!s.Suggest || s.Sends.Count > 0 || s.Device == FlowDevice.Mac || s.Whose != FlowWhose.Yours) return [];
        return s.Source switch
        {
            FlowSource.Sensor => s.Sensor == FlowSensor.Libre3
                ? [FlowPlace.LibreView, FlowPlace.Tidepool] : [FlowPlace.Tidepool],
            FlowSource.PhoneApp => s.Sensor == FlowSensor.Libre2
                ? [FlowPlace.LibreView, FlowPlace.Tidepool] : [FlowPlace.Tidepool],
            _ => [],
        };
    }

    /// <summary>One map being drawn.</summary>
    sealed class Drawing(FlowState s)
    {
        readonly Dictionary<FlowPlace, FlowStop> stops = [];
        readonly List<FlowWay> ways = [];
        readonly List<FlowSaid> says = [];

        bool Mac => s.Device == FlowDevice.Mac;

        // MARK: words

        FlowName PersonsOwn(FlowWord yours, FlowWord named, FlowWord the) =>
            s.Whose == FlowWhose.Yours ? new(yours)
            : s.Whose == FlowWhose.Theirs && s.Name is { } name ? new(named, name)
            : new(the);

        FlowName Sensor => PersonsOwn(FlowWord.YourSensor, FlowWord.NamedSensor, FlowWord.TheSensor);

        /// <summary>This phone's own pump app while the glucose is someone else's: the pump is yours.</summary>
        bool Mine => !s.PumpSaid && s.Whose == FlowWhose.Theirs && s.Pump is FlowPump.Omnipod5 or FlowPump.Aaps;
        /// <summary>An EasyView account's beside someone else's glucose, and nobody said whose: neither yours nor
        /// theirs.</summary>
        bool Nobodys => !s.PumpSaid && s.Whose == FlowWhose.Theirs && s.Pump == FlowPump.Medtrum;
        FlowName Pump =>
            Mine ? new(FlowWord.YourPump)
            : Nobodys ? new(FlowWord.ThePump)
            : PersonsOwn(FlowWord.YourPump, FlowWord.NamedPump, FlowWord.ThePump);

        void Say(FlowSay what, params ReadOnlySpan<FlowName> args) => says.Add(new(what, ValueList.Create(args)));

        // MARK: stops and ways

        void Stop(
            FlowPlace place, FlowName? name = null, bool grey = false, FlowWord? note = null,
            ValueList<FlowPlace>? offer = null) =>
            stops.TryAdd(
                place,
                new(place, name ?? FlowName.Usual(place)) { Grey = grey, Note = note, Offer = offer ?? [] });

        /// <summary>A way between two places, each put on the map as itself when nothing else named it
        /// before.</summary>
        void Way(FlowPlace from, FlowPlace to, FlowVia via, FlowNow now = FlowNow.Works)
        {
            Stop(from);
            Stop(to);
            ways.Add(new(from, to, via, now));
        }

        FlowNow Now(FlowLink link) => s.Links.TryGetValue(link, out var now) ? now : FlowNow.Works;

        bool Works(FlowLink link) => Now(link) == FlowNow.Works;

        void Sukrara() => Stop(
            FlowPlace.Sukrara,
            new(!stops.ContainsKey(FlowPlace.Other) ? FlowWord.Sukrara : Mac ? FlowWord.ThisMac : FlowWord.ThisPhone));

        FlowName? Looper => s.Looper is { } app ? new(FlowWord.Given, app) : null;

        FlowPicture Done() => new([.. stops.Values.OrderBy(stop => stop.Place)], [.. ways], [.. says]);

        // MARK: what is in use

        public FlowPicture Draw()
        {
            // MiniMed's glucose comes out of its pump: they are one thing there
            var own = s.Source == FlowSource.MiniMed ? FlowPump.MiniMed
                : s.Pump == FlowPump.Sukrara && s.Source != FlowSource.Sukrara ? null : s.Pump;
            // an Omnipod 5 reads its own sensor, also before anything brings the glucose here
            var pumpsOwn = s.Source == null && own == FlowPump.Omnipod5 && !Held(s);
            switch (s.Source)
            {
                case null: if (!pumpsOwn) Stop(FlowPlace.Sensor, grey: true); break;
                case FlowSource.Sensor: Direct(own); break;
                case FlowSource.PhoneApp: Juggluco(FlowVia.Phone); break;
                case FlowSource.DexcomApp: Dexcom(own, share: false); break;
                case FlowSource.LanJuggluco: Juggluco(FlowVia.Network); break;
                case FlowSource.Nightscout: Site(withPump: own == FlowPump.Nightscout && !Held(s)); break;
                case FlowSource.LibreLinkUp:
                    if (own == FlowPump.Omnipod5 && !Held(s)) ThroughOmnipod();
                    else LibreLinkUp();
                    break;
                case FlowSource.DexcomShare: Dexcom(own, share: true); break;
                case FlowSource.MiniMed: MiniMed(); break;
                case FlowSource.Sukrara: Other(withPump: own == FlowPump.Sukrara); break;
            }
            if (!stops.ContainsKey(FlowPlace.Pump) && own is { } apart) PumpApart(apart);
            if (pumpsOwn) Way(FlowPlace.Sensor, FlowPlace.Pump, FlowVia.Bluetooth);
            if (s.Source == null) Say(says.Count == 0 ? FlowSay.Nothing : FlowSay.ChooseGlucose);
            Sukrara();
            if (s.Source != null) Clinic();
            return Done();
        }

        void Direct(FlowPump? own)
        {
            var app = s.Sensor == FlowSensor.DexcomG7;
            var heard = (app || s.Sensor == FlowSensor.DexcomG6) && TakesDexcom(own);
            if (app) Way(FlowPlace.Sensor, FlowPlace.DexcomApp, FlowVia.Bluetooth);
            Way(FlowPlace.Sensor, FlowPlace.Sukrara, FlowVia.Bluetooth, Now(FlowLink.Sensor));
            switch (Now(FlowLink.Sensor))
            {
                case FlowNow.Broken: Say(FlowSay.SensorLost, Sensor); break;
                case FlowNow.Waiting: Say(FlowSay.GlucoseWaiting); break;
                default:
                    if (app && heard) Say(FlowSay.DirectDexcomPump, Sensor, Pump);
                    else if (app) Say(FlowSay.DirectDexcom, Sensor);
                    else if (heard) Say(FlowSay.DirectPump, Sensor, Pump);
                    else Say(FlowSay.Direct, Sensor);
                    break;
            }
            if (heard) PumpBeside(own);
        }

        /// <summary>An Omnipod 5 and a Tandem take a Dexcom's glucose themselves, beside Sukrara.</summary>
        bool TakesDexcom(FlowPump? own) => own is FlowPump.Omnipod5 or FlowPump.Tandem && !Held(s);

        void PumpBeside(FlowPump? own)
        {
            Way(FlowPlace.Sensor, FlowPlace.Pump, FlowVia.Bluetooth);
            if (own == FlowPump.Omnipod5) PumpApp(FlowPlace.Omnipod5, FlowWord.TheOmnipod5App);
            else Say(FlowSay.PumpNotLive, Pump);
        }

        /// <summary>The Dexcom app has the sensor, and Sukrara reads the app's notification or, through the internet,
        /// what it shares.</summary>
        void Dexcom(FlowPump? own, bool share)
        {
            var heard = TakesDexcom(own);
            Way(FlowPlace.Sensor, FlowPlace.DexcomApp, FlowVia.Bluetooth);
            bool stopped;
            if (share)
            {
                Way(FlowPlace.DexcomApp, FlowPlace.DexcomShare, FlowVia.Internet, Now(FlowLink.Upload));
                Way(FlowPlace.DexcomShare, FlowPlace.Sukrara, FlowVia.Internet, Now(FlowLink.Account));
                stopped = AccountStopped(FlowWord.DexcomShare);
            }
            else
            {
                Way(FlowPlace.DexcomApp, FlowPlace.Sukrara, FlowVia.Phone, Now(FlowLink.DexcomApp));
                switch (Now(FlowLink.DexcomApp))
                {
                    case FlowNow.Broken: Say(FlowSay.GlucoseStopped, new FlowName(FlowWord.TheDexcomApp)); break;
                    case FlowNow.Waiting: Say(FlowSay.GlucoseWaiting); break;
                }
                stopped = !Works(FlowLink.DexcomApp);
            }
            if (!stopped)
            {
                if (heard) Say(share ? FlowSay.DexcomSharePump : FlowSay.DexcomOnPhonePump, Sensor, Pump);
                else Say(share ? FlowSay.DexcomShare : FlowSay.DexcomOnPhone, Sensor);
            }
            if (heard) PumpBeside(own);
        }

        void Juggluco(FlowVia via)
        {
            var phone = via == FlowVia.Phone;
            // someone else's glucose in this phone's Juggluco: how it got there isn't known
            var far = phone && s.Whose == FlowWhose.Theirs;
            Way(FlowPlace.Sensor, FlowPlace.Juggluco, far ? FlowVia.Either : FlowVia.Bluetooth);
            Way(FlowPlace.Juggluco, FlowPlace.Sukrara, via, Now(FlowLink.Juggluco));
            switch (Now(FlowLink.Juggluco))
            {
                case FlowNow.Broken: Say(FlowSay.GlucoseStopped, new FlowName(FlowWord.Juggluco)); break;
                case FlowNow.Waiting: Say(FlowSay.GlucoseWaiting); break;
                default:
                    if (far) Say(FlowSay.OnPhoneOnly);
                    else Say(phone ? FlowSay.OnPhone : FlowSay.OnNetwork, Sensor);
                    break;
            }
        }

        /// <summary>The glucose's online account: what it says when it stopped or hasn't brought any yet; false = it
        /// works.</summary>
        bool AccountStopped(FlowWord account, bool both = false)
        {
            if (Now(FlowLink.Account) == FlowNow.Broken || Now(FlowLink.Upload) == FlowNow.Broken)
            {
                Say(both ? FlowSay.BothStopped : FlowSay.GlucoseStopped, new FlowName(account));
                return true;
            }
            if (Now(FlowLink.Account) == FlowNow.Waiting || Now(FlowLink.Upload) == FlowNow.Waiting)
            {
                Say(FlowSay.GlucoseWaiting);
                return true;
            }
            return false;
        }

        void LibreLinkUp()
        {
            Way(FlowPlace.Sensor, FlowPlace.LibreApp, FlowVia.Bluetooth);
            Way(FlowPlace.LibreApp, FlowPlace.LibreLinkUp, FlowVia.Internet, Now(FlowLink.Upload));
            Way(FlowPlace.LibreLinkUp, FlowPlace.Sukrara, FlowVia.Internet, Now(FlowLink.Account));
            if (!AccountStopped(FlowWord.LibreLinkUp)) Say(FlowSay.LibreLinkUp, Sensor);
        }

        void Site(bool withPump)
        {
            if (Looper is { } looper) Stop(FlowPlace.App, looper);
            Way(FlowPlace.Sensor, FlowPlace.App, FlowVia.Bluetooth);
            if (withPump) Way(FlowPlace.Pump, FlowPlace.App, FlowVia.Bluetooth);
            Way(FlowPlace.App, FlowPlace.Nightscout, FlowVia.Internet, Now(FlowLink.Upload));
            Way(FlowPlace.Nightscout, FlowPlace.Sukrara, FlowVia.Internet, Now(FlowLink.Account));
            if (AccountStopped(FlowWord.Nightscout, both: withPump)) return;
            var app = Looper ?? new FlowName(FlowWord.AnApp);
            if (withPump) Say(FlowSay.SiteBoth, Sensor, Pump, app);
            else Say(FlowSay.Site, app);
        }

        /// <summary>An Omnipod 5 with a Libre 2 Plus or 3 Plus: the pod hears the sensor, its app sends the glucose to
        /// LibreLinkUp.</summary>
        void ThroughOmnipod()
        {
            Way(FlowPlace.Sensor, FlowPlace.Pump, FlowVia.Bluetooth);
            Way(FlowPlace.Pump, FlowPlace.Omnipod5, FlowVia.Bluetooth, Now(FlowLink.Pump));
            Way(FlowPlace.Omnipod5, FlowPlace.Sukrara, FlowVia.Phone, Now(FlowLink.PumpApp));
            Way(FlowPlace.Omnipod5, FlowPlace.LibreLinkUp, FlowVia.Internet, Now(FlowLink.Upload));
            Way(FlowPlace.LibreLinkUp, FlowPlace.Sukrara, FlowVia.Internet, Now(FlowLink.Account));
            FlowName app = new(FlowWord.TheOmnipod5App), account = new(FlowWord.LibreLinkUp);
            if (!Works(FlowLink.Pump))
            {
                Say(FlowSay.PumpLost, app, Pump);
                return;
            }
            if (Works(FlowLink.Account) && Works(FlowLink.Upload))
            {
                if (Works(FlowLink.PumpApp))
                {
                    Say(FlowSay.ThroughPump, Sensor, Pump, app);
                    Say(FlowSay.PumpThereGlucoseOnline, account);
                }
                else
                {
                    Say(FlowSay.GlucoseOnline, account);
                    PumpQuiet(app);
                }
            }
            else
            {
                AccountStopped(FlowWord.LibreLinkUp);
                if (Works(FlowLink.PumpApp)) Say(FlowSay.PumpOnPhone, Pump, app);
                else PumpQuiet(app);
            }
        }

        void MiniMed()
        {
            var phone = s.Notification && !Mac && s.Whose == FlowWhose.Yours;
            var online = s.CareLink || !phone;
            Way(FlowPlace.Sensor, FlowPlace.Pump, FlowVia.Bluetooth);
            Way(FlowPlace.Pump, FlowPlace.MiniMed, FlowVia.Bluetooth, Now(FlowLink.Pump));
            if (phone) Way(FlowPlace.MiniMed, FlowPlace.Sukrara, FlowVia.Phone, Now(FlowLink.PumpApp));
            if (online)
            {
                Way(FlowPlace.MiniMed, FlowPlace.CareLink, FlowVia.Internet);
                Way(FlowPlace.CareLink, FlowPlace.Sukrara, FlowVia.Internet, Now(FlowLink.CareLink));
            }
            FlowName app = new(FlowWord.MiniMed), account = new(FlowWord.CareLink);
            var here = phone && Works(FlowLink.PumpApp);
            var there = online && Works(FlowLink.CareLink);
            if (Now(FlowLink.Pump) == FlowNow.Broken) Say(FlowSay.PumpLost, app, Pump);
            else if (Now(FlowLink.Pump) == FlowNow.Waiting) Say(FlowSay.GlucoseWaiting);
            else if (here || there)
            {
                var all = (!phone || here) && (!online || there);
                if (all) Say(FlowSay.ThroughPump, Sensor, Pump, app);
                if (here && there) Say(FlowSay.BothWays, app, account);
                else if (here)
                {
                    Say(all ? FlowSay.BothOnPhone : FlowSay.BothArriveOnPhone, app);
                    if (!all) Say(FlowSay.NothingThrough, account);
                }
                else
                {
                    Say(all ? FlowSay.BothOnline : FlowSay.BothArriveOnline, account);
                    if (!all) Say(FlowSay.NothingThrough, app);
                }
            }
            else if ((!phone || Now(FlowLink.PumpApp) == FlowNow.Waiting)
                && (!online || Now(FlowLink.CareLink) == FlowNow.Waiting))
                Say(FlowSay.GlucoseWaiting);
            else if (phone && online) Say(FlowSay.BothStoppedTwice, app, account);
            else Say(FlowSay.BothStopped, phone ? app : account);
        }

        void Other(bool withPump)
        {
            var name = s.Whose == FlowWhose.Yours ? new(FlowWord.YourPhone)
                : s.Name is { } theirs ? new FlowName(FlowWord.NamedSukrara, theirs) : new(FlowWord.OtherPhone);
            Stop(FlowPlace.Other, name);
            Sukrara();
            // the other phone reads the sensor or an app on it: by Bluetooth. Any other source: it may come by the
            // internet
            var near = s.OtherSource is FlowSource.Sensor or FlowSource.PhoneApp or FlowSource.DexcomApp;
            var via = near ? FlowVia.Bluetooth : FlowVia.Either;
            Way(FlowPlace.Sensor, FlowPlace.Other, via, Now(FlowLink.OtherSource));
            if (withPump) Way(FlowPlace.Pump, FlowPlace.Other, via);
            Way(FlowPlace.Other, FlowPlace.Sukrara, FlowVia.Either, Now(FlowLink.Other));
            if (Now(FlowLink.Other) == FlowNow.Broken) Say(FlowSay.OtherStopped, name);
            else if (Now(FlowLink.Other) == FlowNow.Waiting || Now(FlowLink.OtherSource) == FlowNow.Waiting)
                Say(FlowSay.GlucoseWaiting);
            else if (Now(FlowLink.OtherSource) == FlowNow.Broken) Say(FlowSay.OtherNoGlucose, name);
            else Say(withPump ? FlowSay.OtherBoth : FlowSay.Other, name);
        }

        // MARK: a pump with a way of its own

        void PumpQuiet(FlowName app)
        {
            if (Now(FlowLink.PumpApp) == FlowNow.Waiting || Now(FlowLink.Pump) == FlowNow.Waiting)
                Say(FlowSay.PumpWaiting, Pump);
            else Say(FlowSay.PumpStopped, Pump, app);
        }

        /// <summary>The pump, its <paramref name="app"/> on this phone and Sukrara.</summary>
        void PumpApp(FlowPlace app, FlowWord called)
        {
            var held = Held(s);
            Way(FlowPlace.Pump, app, FlowVia.Bluetooth, Now(FlowLink.Pump));
            Way(app, FlowPlace.Sukrara, FlowVia.Phone, held ? FlowNow.Held : Now(FlowLink.PumpApp));
            if (held) Say(FlowSay.PumpHeld, Pump);
            else if (Works(FlowLink.Pump) && Works(FlowLink.PumpApp))
                Say(FlowSay.PumpOnPhone, Pump, new FlowName(called));
            else PumpQuiet(new(called));
        }

        void PumpApart(FlowPump which)
        {
            var held = Held(s);
            if (Mine) Stop(FlowPlace.Pump, new(FlowWord.YourPumpName));
            switch (which)
            {
                case FlowPump.Omnipod5: PumpApp(FlowPlace.Omnipod5, FlowWord.TheOmnipod5App); break;
                case FlowPump.Aaps: PumpApp(FlowPlace.Aaps, FlowWord.Aaps); break;
                case FlowPump.Medtrum:
                    Way(FlowPlace.Pump, FlowPlace.EasyPatch, FlowVia.Bluetooth);
                    Way(FlowPlace.EasyPatch, FlowPlace.EasyView, FlowVia.Internet);
                    Way(
                        FlowPlace.EasyView, FlowPlace.Sukrara, FlowVia.Internet,
                        held ? FlowNow.Held : Now(FlowLink.PumpApp));
                    if (held) Say(FlowSay.PumpHeld, Pump);
                    else if (Works(FlowLink.PumpApp))
                        Say(
                            FlowSay.PumpOnline, Pump, new FlowName(FlowWord.EasyPatch),
                            new FlowName(FlowWord.EasyView));
                    else PumpQuiet(new(FlowWord.EasyView));
                    break;
                case FlowPump.MiniMed: MiniMedPump(held); break;
                case FlowPump.Nightscout: SitePump(held); break;
                default:
                    // nothing arrives from it, and nothing more is known: grey, before the first stop
                    Stop(FlowPlace.Pump, grey: true);
                    if (s.Source != null) Say(FlowSay.PumpNothing, Pump);
                    break;
            }
        }

        void SitePump(bool held)
        {
            // another site's pump than the one read now: it has no way here
            if (s.Source == FlowSource.Nightscout)
            {
                Stop(FlowPlace.Pump, grey: true);
                Say(FlowSay.PumpHeld, Pump);
                return;
            }
            if (Looper is { } looper) Stop(FlowPlace.App, looper);
            Way(FlowPlace.Pump, FlowPlace.App, FlowVia.Bluetooth);
            Way(FlowPlace.App, FlowPlace.Nightscout, FlowVia.Internet, held ? FlowNow.Works : Now(FlowLink.Upload));
            Way(FlowPlace.Nightscout, FlowPlace.Sukrara, FlowVia.Internet, held ? FlowNow.Held : Now(FlowLink.Account));
            var site = new FlowName(FlowWord.Nightscout);
            if (held) Say(FlowSay.PumpHeld, Pump);
            else if (Works(FlowLink.Upload) && Works(FlowLink.Account))
                Say(FlowSay.PumpOnline, Pump, Looper ?? new FlowName(FlowWord.AnApp), site);
            else Say(FlowSay.PumpStopped, Pump, site);
        }

        /// <summary>A 780G beside another sensor: the pump by MiniMed Mobile's notification and CareLink, as far as
        /// each is on.</summary>
        void MiniMedPump(bool held)
        {
            var phone = s.Notification && !Mac && s.Whose == FlowWhose.Yours;
            var online = s.CareLink || !phone;
            FlowName app = new(FlowWord.MiniMed), account = new(FlowWord.CareLink);
            Way(FlowPlace.Pump, FlowPlace.MiniMed, FlowVia.Bluetooth, Now(FlowLink.Pump));
            if (phone)
                Way(FlowPlace.MiniMed, FlowPlace.Sukrara, FlowVia.Phone, held ? FlowNow.Held : Now(FlowLink.PumpApp));
            if (online)
            {
                Way(FlowPlace.MiniMed, FlowPlace.CareLink, FlowVia.Internet);
                Way(
                    FlowPlace.CareLink, FlowPlace.Sukrara, FlowVia.Internet,
                    held ? FlowNow.Held : Now(FlowLink.CareLink));
            }
            var here = phone && Works(FlowLink.PumpApp);
            var there = online && Works(FlowLink.CareLink);
            if (held) Say(FlowSay.PumpHeld, Pump);
            else if (!Works(FlowLink.Pump) || !here && !there)
                PumpQuiet(phone || !Works(FlowLink.Pump) ? app : account);
            else if (here && there) Say(FlowSay.PumpBothWays, Pump, app, account);
            else if (here)
            {
                Say(FlowSay.PumpOnPhone, Pump, app);
                if (online) Say(FlowSay.NothingThrough, account);
            }
            else
            {
                Say(FlowSay.PumpOnline, Pump, app, account);
                if (phone) Say(FlowSay.NothingThrough, app);
            }
        }

        // MARK: the clinic

        void Clinic()
        {
            if (Mac) return;
            var arrives = ways.Any(w => w.To == FlowPlace.Sukrara && w.Now == FlowNow.Works);
            foreach (var send in s.Sends)
            {
                Way(FlowPlace.Sukrara, send.Place, FlowVia.Internet, send.Now);
                var name = FlowName.Usual(send.Place);
                if (send.Now == FlowNow.Broken) Say(FlowSay.ClinicStopped, name);
                else if (send.Now == FlowNow.Waiting) Say(FlowSay.ClinicWaiting, name);
                else if (arrives && send.Now == FlowNow.Works)
                    Say(send.Glucose ? FlowSay.ClinicGlucose : FlowSay.ClinicTreatments, name);
            }
            var offer = Suggested(s);
            if (offer.Count == 0) return;
            var first = offer[0];
            Stop(first, grey: true, note: FlowWord.SetUp, offer: offer);
            Way(FlowPlace.Sukrara, first, FlowVia.Internet, FlowNow.Offered);
            Say(FlowSay.ClinicOffer, FlowName.Usual(first));
        }

        // MARK: the lists

        public FlowPicture List(FlowList section)
        {
            switch (section)
            {
                case FlowList.Sensor:
                    Way(FlowPlace.Sensor, FlowPlace.Sukrara, FlowVia.Bluetooth);
                    Say(FlowSay.ListSensor);
                    ListClinic(FlowWord.LibreOptional, FlowWord.LibreOnly, "Libre");
                    break;
                case FlowList.App:
                    Way(FlowPlace.Sensor, FlowPlace.Juggluco, FlowVia.Bluetooth);
                    Way(FlowPlace.Juggluco, FlowPlace.Sukrara, Mac ? FlowVia.Network : FlowVia.Phone);
                    Say(Mac ? FlowSay.ListNetwork : FlowSay.ListPhone);
                    ListClinic(FlowWord.Libre2Optional, FlowWord.Libre2Only, "Libre\u00A02");
                    break;
                case FlowList.Online:
                    Way(FlowPlace.Sensor, FlowPlace.App, FlowVia.Bluetooth);
                    Way(FlowPlace.App, FlowPlace.Account, FlowVia.Internet);
                    Way(FlowPlace.Account, FlowPlace.Sukrara, FlowVia.Internet);
                    Say(FlowSay.ListOnline);
                    break;
                case FlowList.Other:
                    Stop(
                        FlowPlace.Other, new(s.Whose == FlowWhose.Theirs ? FlowWord.TheirPhone : FlowWord.OtherPhone));
                    Way(FlowPlace.Sensor, FlowPlace.Other, FlowVia.Either);
                    Sukrara();
                    Way(FlowPlace.Other, FlowPlace.Sukrara, FlowVia.Either);
                    Say(FlowSay.ListOther);
                    break;
                case FlowList.PumpTogether:
                    Way(FlowPlace.Sensor, FlowPlace.Pump, FlowVia.Bluetooth);
                    Way(FlowPlace.Pump, FlowPlace.App, FlowVia.Bluetooth);
                    if (!Mac) Way(FlowPlace.App, FlowPlace.Sukrara, FlowVia.Phone);
                    Way(FlowPlace.App, FlowPlace.Account, FlowVia.Internet);
                    Way(FlowPlace.Account, FlowPlace.Sukrara, FlowVia.Internet);
                    Say(Mac ? FlowSay.ListTogetherOnline : FlowSay.ListTogether);
                    break;
                case FlowList.PumpApart:
                    OwnWay();
                    Way(FlowPlace.Pump, FlowPlace.App, FlowVia.Bluetooth);
                    if (Mac)
                    {
                        Way(FlowPlace.App, FlowPlace.Account, FlowVia.Internet);
                        Way(FlowPlace.Account, FlowPlace.Sukrara, FlowVia.Internet);
                    }
                    else Way(FlowPlace.App, FlowPlace.Sukrara, FlowVia.Phone);
                    Say(Mac ? FlowSay.ListApartOnline : FlowSay.ListApart);
                    break;
                case FlowList.PumpNothing:
                    Stop(FlowPlace.Pump, grey: true);
                    OwnWay();
                    Say(FlowSay.ListGlucoseOnly);
                    break;
            }
            Sukrara();
            return Done();
        }

        /// <summary>The glucose's own way in the pump's list, one line for whatever stands on it: by Bluetooth when
        /// today's source is on this phone, else Bluetooth or the internet.</summary>
        void OwnWay() => Way(FlowPlace.Sensor, FlowPlace.Sukrara, s.Source switch
        {
            FlowSource.Sensor or FlowSource.PhoneApp or FlowSource.DexcomApp => FlowVia.Bluetooth,
            FlowSource.LanJuggluco => FlowVia.Network,
            _ => FlowVia.Either,
        });

        /// <summary>LibreView in the lists: what the section can do, so said with its condition and never a button.
        /// </summary>
        void ListClinic(FlowWord optional, FlowWord only, string sensor)
        {
            if (Mac || s.Whose != FlowWhose.Yours) return;
            var libre = new FlowName(FlowWord.Given, sensor);
            foreach (var send in s.Sends)
            {
                if (send.Place == FlowPlace.LibreView) Stop(FlowPlace.LibreView, note: only);
                Way(FlowPlace.Sukrara, send.Place, FlowVia.Internet);
                if (send.Place == FlowPlace.LibreView) Say(FlowSay.ListLibreViewOn, libre);
                else Say(FlowSay.ListTidepool);
            }
            if (s.Sends.Count > 0 || !s.Suggest) return;
            Stop(FlowPlace.LibreView, grey: true, note: optional);
            Way(FlowPlace.Sukrara, FlowPlace.LibreView, FlowVia.Internet, FlowNow.Offered);
            Say(FlowSay.ListLibreView, libre);
        }
    }
}
