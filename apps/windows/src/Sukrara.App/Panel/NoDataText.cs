// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;
using static Sukrara.Core.NoDataReason;

namespace Sukrara.App;

/// <summary>What is wrong on this PC with its own online source, whichever it is (#353), for the panel and Settings ›
/// Source (NoDataText.swift).</summary>
static class SourceTrouble
{
    public static string Secrets(string service) =>
        L10n.F($"Can't read your {service} account saved on this PC. Retrying…");

    public static string Refused(string service) => L10n.F($"Sukrara isn't allowed to read your {service} account");

    public static string RefusedWhy => L10n.T("Choose Try again and allow it when Windows asks.");

    public static string Lost(string service) => L10n.F($"Sukrara no longer has your {service} account");

    public static string LostWhy => L10n.T("It is missing from this PC or damaged. Sign in again.");

    /// <param name="right">The logic puts the clock right with the readings' time (#396): nothing is dropped.</param>
    public static string Clock(int minutes, bool right = false) => right
        ? L10n.F(
            $"It is {Durations.Text(minutes)} behind the readings. Sukrara goes by their time, so the glucose and the alerts are right. Set the date and time to automatic.")
        : L10n.F(
        $"Readings arrive {Durations.Text(minutes)} ahead of this PC's time, so Sukrara can't show them and alerts may say there is no data. Set the date and time to automatic.");

    /// <summary>What is wrong, from what the source of <paramref name="service"/> says; null = nothing on this PC.
    ///</summary>
    /// <param name="unreadable">Its account can't be read now, and is tried again.</param>
    /// <param name="refused">The person said no when the system asked.</param>
    /// <param name="lost">Its account is no longer kept, or damaged.</param>
    /// <param name="behind">How far this PC's clock is behind the readings (s).</param>
    public static NoDataReason? Of(string service, bool unreadable, bool refused, bool lost, double? behind)
    {
        if (refused) return new AccountRefused(service);
        if (unreadable) return new AccountUnreadable(service);
        if (lost) return new AccountLost(service);
        return behind is { } seconds ? new ClockBehind((int)(seconds / 60)) : null;
    }

    /// <summary>The status line of Settings › Source for <paramref name="trouble"/>, its symbol and whether <i>Try
    /// again</i> helps; null = nothing wrong on this PC.</summary>
    public static (string Text, string Glyph, bool TryAgain)? Status(NoDataReason? trouble) => trouble switch
    {
        AccountUnreadable(var service) => (Secrets(service), trouble.TroubleGlyph!, true),
        AccountRefused(var service) => (Refused(service) + ". " + RefusedWhy, trouble.TroubleGlyph!, true),
        AccountLost(var service) => (Lost(service) + ". " + LostWhy, trouble.TroubleGlyph!, false),
        ClockBehind(var minutes, var right) =>
            (L10n.T("This PC's clock is behind") + ". " + Clock(minutes, right), trouble.TroubleGlyph!, false),
        _ => null,
    };

    /// <summary>Windows' Settings › Time &amp; language › Date &amp; time.</summary>
    public const string ClockSettings = "ms-settings:dateandtime";
}

static class NoDataReasonGlyph
{
    extension(NoDataReason reason)
    {
        /// <summary>The symbol (Segoe Fluent Icons) of what is wrong on this PC, the same in the panel and in Settings
        /// › Source; null = another reason.</summary>
        public string? TroubleGlyph => reason switch
        {
            AccountUnreadable => "\uE895",             // two circling arrows
            AccountRefused or AccountLost => "\uE72E", // a lock
            ClockBehind => "\uE823",                   // a clock
            _ => null,
        };
    }
}

static class LinkProblemText
{
    extension(LinkProblem problem)
    {
        /// <summary>Why following stopped, in words (Settings › Following, the panel; the Mac's
        /// <c>LinkProblem.text</c>, FollowController.swift).</summary>
        public string Text => problem switch
        {
            LinkProblem.KeyUnreadable => L10n.T("Can't read the key to follow them saved on this PC"),
            LinkProblem.StateDamaged => L10n.T("The data to follow them is damaged; stop following and join again"),
            _ => L10n.T("Can't remove the key to follow them from this PC"),
        };
    }
}

/// <summary>A <see cref="NoDataReason"/> in the panel's words (Android's <c>reason_*</c> strings): the reason in a
/// line, why in a sentence, and the action's title. The widgets say the same reason in fewer words.</summary>
sealed record NoDataText(string Title, string? Body = null, string? Action = null)
{
    /// <summary>"LibreView maintenance until 23:00" (the end from Abbott's status page), or without an end when none is
    /// known.</summary>
    public static string MaintenanceTitle(double? until) => until is { } t
        ? L10n.F($"LibreView maintenance until {ClockText(t)}") : L10n.T("LibreView maintenance");

    static string ClockText(double t) => Core.Clock.Time(DateTimeOffset.FromTimeIntervalSince1970(t));

    /// <summary>The words for <paramref name="reason"/> at <paramref name="now"/>. <paramref name="lastData"/>: the
    /// follow's key is being read again while the alerts go on over the stored readings
    /// (<c>AppModel.AlertingOnLastData</c>).</summary>
    public static NoDataText Of(NoDataReason reason, double now, bool lastData = false, string? wearer = null)
    {
        var follow = L10n.T("Follow someone…");
        var following = L10n.T("Following settings…");
        var ask = L10n.T("Ask them for a new invite to follow again.");
        switch (reason)
        {
            case OfflineBuild:
                return new(L10n.T("Not monitoring: offline development build (no sensor, internet or alerts)"));
            case NoSource:
                return new(
                    L10n.T("Not monitoring: no source"),
                    L10n.T("Follow Sukrara on a phone, or read Juggluco, Nightscout, LibreLinkUp, Dexcom Share or MiniMed CareLink on this PC. No alerts ring until a reading arrives."),
                    L10n.T("Pick a source…"));
            case NotFollowing:
                return new(
                    L10n.T("Not monitoring: not following anyone yet"),
                    L10n.T("Open the invite link from the person you follow, or follow their phone nearby. No alerts ring until their first reading arrives."),
                    follow);
            case WaitingApproval:
                return new(
                    L10n.T("Not monitoring: waiting for them to allow this PC"),
                    L10n.T("They allow it on their phone. No alerts ring until their first reading arrives."), following);
            case Declined:
                return new(L10n.T("Not monitoring: they declined"), ask, follow);
            case InviteExpired:
                return new(
                    L10n.T("Not monitoring: the invite expired before they answered"),
                    L10n.T("Each invite works for 24 hours. Ask them for a new one."), follow);
            case InviteUsed:
                return new(
                    L10n.T("Not monitoring: the invite was used by another device"),
                    L10n.T("Each invite works once. Ask them for a new one."), follow);
            case Revoked:
                return new(
                    L10n.T("Not monitoring: they stopped sharing"),
                    L10n.F($"They removed this PC from their followers. {ask}"), follow);
            case Broken { Problem: LinkProblem.KeyUnreadable }:
                // #109: retrying, and with stored readings still alerting on them (the card stays)
                return new(
                    lastData
                        ? L10n.T("Can't read the key to follow them saved on this PC. Retrying; alerting on the last data.")
                        : L10n.T("Not monitoring: can't read the key to follow them saved on this PC. Retrying…"),
                    L10n.T("Sukrara keeps trying."), following);
            case Broken(var problem):
                return new(L10n.F($"Not monitoring: {problem.Text}"), Action: following);
            case AccountUnreadable(var service):
                return new(SourceTrouble.Secrets(service), L10n.T("Sukrara keeps trying."));
            case AccountRefused(var service):
                return new(SourceTrouble.Refused(service), SourceTrouble.RefusedWhy, L10n.T("Try again"));
            case AccountLost(var service):
                return new(SourceTrouble.Lost(service), SourceTrouble.LostWhy, L10n.T("Sign in again…"));
            case ClockBehind(var minutes, var right):
                return new(
                    L10n.T("This PC's clock is behind"), SourceTrouble.Clock(minutes, right),
                    L10n.T("Date and time settings…"));
            case UpdateToFollow { ThisApp: true }:
                return new(
                    L10n.T("Update Sukrara"),
                    wearer != null ? L10n.F($"Until then, {wearer}'s new readings can't be shown here.")
                        : L10n.T("Until then, new readings can't be shown here."),
                    L10n.T("Update…"));
            case UpdateToFollow:
                return new(
                    wearer != null ? L10n.F($"{wearer} needs to update Sukrara")
                        : L10n.T("Their phone needs to update Sukrara"),
                    L10n.T("Their Sukrara is older than this one. New readings come once they update it."));
            case Wearer(var quiet):
                // which side is quiet: the wearer's phone, or its source (#265, contracts/sources/status.json
                // `reasons`); nothing on this PC fixes either, so no action
                var words = WearerQuietText.Reason(quiet, now);
                return new(words.Title, words.Body);
            case NoDataReason.Juggluco(var wait): return Of(wait);
            case NoDataReason.Nightscout(var wait): return Of(wait, now);
            case NoDataReason.LibreLinkUp(var wait): return Of(wait, now);
            case NoDataReason.DexcomShare(var wait): return Of(wait, now);
            case NoDataReason.CareLink(var wait): return Of(wait);
            default: throw new ArgumentOutOfRangeException(nameof(reason), reason, "a reason without words");
        }
    }

    static NoDataText Of(JugglucoWait wait)
    {
        var settings = L10n.T("Juggluco settings…");
        return wait switch
        {
            JugglucoWait.Looking => new(L10n.T("Not monitoring: looking for Juggluco on this network")),
            JugglucoWait.NotFound => new(
                L10n.T("Not monitoring: Juggluco wasn't found on this network"),
                L10n.T("Turn on Juggluco's web server on the phone, on this network, or enter its address."), settings),
            JugglucoWait.Unchosen => new(
                L10n.T("Not monitoring: no phone with Juggluco is chosen"),
                L10n.T("Turn on Juggluco's web server on the phone, on this network, or enter its address."), settings),
            JugglucoWait.FirstReading => new(L10n.T("Waiting for the first reading from Juggluco")),
            JugglucoWait.Another => new(
                L10n.T("Another Juggluco answers on this network"),
                L10n.T("It has none of the sensors this PC has read. Say if it's the same person's."), L10n.T("Answer…")),
            JugglucoWait.Unreachable(var host) => new(
                L10n.F($"Not monitoring: can't reach Juggluco at {host}"),
                L10n.T("The phone may be asleep, off or on another network."), settings),
            JugglucoWait.RefusedSecret => new(
                L10n.T("Not monitoring: Juggluco refused the API secret"),
                L10n.T("Enter the API secret set in Juggluco."), settings),
            JugglucoWait.LocalNetworkDenied => new(
                L10n.T("Not monitoring: Windows doesn't let Sukrara use the local network"), Action: settings),
            JugglucoWait.NotHomeNetwork(var typed) => new(
                L10n.F($"Not monitoring: {typed} isn't an address on your home network"), Action: settings),
            _ => throw new ArgumentOutOfRangeException(nameof(wait), wait, "a wait without words"),
        };
    }

    static string CatchesUp => L10n.T("Sukrara catches up when you're back.");
    static string ByItself => L10n.T("It tries again by itself.");

    /// <summary>"Its last reading was 12 min ago."</summary>
    static string LastReading(double since, double now) =>
        L10n.F($"Its last reading was {Ago(Math.Max(1, (int)(now - since) / 60))}.");

    /// <summary>"12 min ago" (the Mac's <c>NightscoutStatus.ago</c>).</summary>
    internal static string Ago(int minutes) => L10n.F($"{Durations.Text(minutes)} ago");

    static NoDataText Of(NightscoutWait wait, double now)
    {
        var upload = L10n.T("Check the app that uploads to it.");
        return wait switch
        {
            NightscoutWait.NoSite => new(
                L10n.T("Not monitoring: no Nightscout site yet"),
                L10n.T("Connect the site the glucose is uploaded to."), L10n.T("Connect Nightscout…")),
            NightscoutWait.Connecting => new(L10n.T("Connecting to Nightscout…")),
            NightscoutWait.NoGlucose => new(L10n.T("Nightscout has no glucose yet"), upload),
            NightscoutWait.Silent(var since) =>
                new(L10n.T("Nothing new from Nightscout"), LastReading(since, now) + " " + upload),
            NightscoutWait.Offline => new(L10n.T("No internet"), CatchesUp),
            NightscoutWait.Unreachable(var host) => new(
                L10n.F($"No answer from {host}"), L10n.T("Check the address."), L10n.T("Nightscout settings…")),
            NightscoutWait.SignedOut => new(L10n.T("Nightscout refused the token"), Action: L10n.T("Sign in again…")),
            NightscoutWait.RateLimited => new(L10n.T("Nightscout asked Sukrara to wait"), ByItself),
            _ => throw new ArgumentOutOfRangeException(nameof(wait), wait, "a wait without words"),
        };
    }

    static NoDataText Of(LibreLinkUpWait wait, double now)
    {
        var settings = L10n.T("LibreLinkUp settings…");
        return wait switch
        {
            LibreLinkUpWait.NotSignedIn => new(L10n.T("Not signed in to LibreLinkUp"), Action: L10n.T("Sign in…")),
            LibreLinkUpWait.Connecting => new(L10n.T("Connecting to LibreLinkUp…")),
            LibreLinkUpWait.NoGlucose => new(
                L10n.T("LibreLinkUp has no glucose yet"), L10n.T("The Libre app sends it once its sensor runs.")),
            LibreLinkUpWait.Silent(var since) => new(
                L10n.T("Nothing new from LibreLinkUp"),
                LastReading(since, now) + " " + L10n.T("Open the Libre app: it may have stopped uploading.")),
            LibreLinkUpWait.Offline => new(L10n.T("No internet"), CatchesUp),
            LibreLinkUpWait.Unreachable => new(L10n.T("No answer from LibreLinkUp"), ByItself),
            LibreLinkUpWait.SignedOut => new(
                L10n.T("LibreLinkUp refused the password"), Action: L10n.T("Sign in again…")),
            LibreLinkUpWait.RateLimited => new(L10n.T("LibreLinkUp asked Sukrara to wait"), ByItself),
            LibreLinkUpWait.Terms => new(
                L10n.T("LibreLinkUp needs you"),
                L10n.T("Open the LibreLinkUp app, sign in and accept the new terms."), settings),
            LibreLinkUpWait.NotShared => new(
                L10n.T("No one shares glucose with this account now"),
                L10n.T("In the Libre app: Menu › Connected apps › LibreLinkUp, invite this email."), settings),
            LibreLinkUpWait.PickedGone => new(
                L10n.T("The person picked stopped sharing glucose"),
                L10n.T("Others still share with this account: pick again."), settings),
            LibreLinkUpWait.Stopped => new(
                L10n.T("LibreLinkUp stopped answering Sukrara"),
                L10n.T("Abbott changed it. An update of Sukrara may bring it back."), settings),
            // an expected wait, not an error: what is happening, when it ends, and the other way (another source)
            LibreLinkUpWait.Maintenance(var until) => new(
                MaintenanceTitle(until),
                L10n.T("Abbott is servicing LibreView, so LibreLinkUp sends no glucose. It comes back by itself when that ends. To get glucose meanwhile, change the source."),
                L10n.T("Change source…")),
            _ => throw new ArgumentOutOfRangeException(nameof(wait), wait, "a wait without words"),
        };
    }

    static NoDataText Of(DexcomShareWait wait, double now)
    {
        var settings = L10n.T("Dexcom Share settings…");
        return wait switch
        {
            DexcomShareWait.NotSignedIn => new(L10n.T("Not signed in to Dexcom Share"), Action: L10n.T("Sign in…")),
            DexcomShareWait.Connecting => new(L10n.T("Connecting to Dexcom Share…")),
            DexcomShareWait.NoGlucose => new(
                L10n.T("Dexcom Share has no glucose"),
                L10n.T("In the Dexcom app, Connections › Share must be on with at least one follower."), settings),
            DexcomShareWait.Silent(var since) => new(
                L10n.T("Nothing new from Dexcom Share"),
                LastReading(since, now) + " "
                    + L10n.T("Check that the phone with the Dexcom app is on and has internet.")),
            DexcomShareWait.Offline => new(L10n.T("No internet"), CatchesUp),
            DexcomShareWait.Unreachable => new(L10n.T("Dexcom doesn't answer"), ByItself),
            DexcomShareWait.SignedOut => new(L10n.T("Dexcom refused the password"), Action: L10n.T("Sign in again…")),
            DexcomShareWait.RateLimited => new(
                L10n.T("Dexcom asked Sukrara to wait after too many sign-ins"), ByItself),
            DexcomShareWait.Stopped => new(
                L10n.T("Dexcom Share stopped answering Sukrara"),
                L10n.T("Dexcom changed it. An update of Sukrara may bring it back."), settings),
            _ => throw new ArgumentOutOfRangeException(nameof(wait), wait, "a wait without words"),
        };
    }

    static NoDataText Of(CareLinkWait wait)
    {
        var settings = L10n.T("CareLink settings…");
        return wait switch
        {
            CareLinkWait.NotSignedIn => new(L10n.T("Not signed in to CareLink"), Action: L10n.T("Sign in…")),
            CareLinkWait.Connecting => new(L10n.T("Connecting to CareLink…")),
            CareLinkWait.NoGlucose => new(
                L10n.T("CareLink has no glucose yet"),
                L10n.T("MiniMed Mobile sends it once the pump's sensor runs.")),
            CareLinkWait.Silent(var since) => new(
                L10n.F($"Nothing new from CareLink since {ClockText(since)}"),
                L10n.T("MiniMed Mobile hasn't uploaded. It catches up when it's online.")),
            CareLinkWait.Offline => new(L10n.T("No internet"), CatchesUp),
            CareLinkWait.Unreachable => new(L10n.T("No answer from CareLink"), ByItself),
            CareLinkWait.SignedOut => new(
                L10n.T("CareLink signed Sukrara out"),
                L10n.T("Another device may have signed in with this login."), L10n.T("Sign in again…")),
            CareLinkWait.RateLimited => new(L10n.T("CareLink asked Sukrara to wait"), ByItself),
            CareLinkWait.NotShared => new(
                L10n.T("No one shares glucose with this care partner account"),
                L10n.T("In MiniMed Mobile: Sync to CareLink › Manage Care Partners, accept it."), settings),
            CareLinkWait.PickedGone => new(
                L10n.T("The person picked stopped sharing glucose"),
                L10n.T("Others still share with this account: pick again."), settings),
            CareLinkWait.Choose => new(
                L10n.T("Whose glucose?"),
                L10n.T("This care partner account follows several people: pick one."), settings),
            CareLinkWait.Stopped => new(
                L10n.T("CareLink stopped answering Sukrara"),
                L10n.T("Medtronic changed it. An update of Sukrara may bring it back."), settings),
            _ => throw new ArgumentOutOfRangeException(nameof(wait), wait, "a wait without words"),
        };
    }
}
