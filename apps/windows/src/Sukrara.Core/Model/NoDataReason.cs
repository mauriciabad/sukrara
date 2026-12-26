// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Why there is no glucose value to show and what can be done about it (Android <c>NoDataReason</c>, #72): the
/// panel says it with a sentence of why and its action, the widgets with the reason and where to go. Never a bare "No
/// readings yet". The app decides it (its model) and hands it to the widgets in their snapshot, so the panel and the
/// widgets give the same reason; each words it in the person's language.</summary>
public abstract record NoDataReason
{
    NoDataReason() { }

    /// <summary>A dev or snapshot run: nothing is monitored on purpose.</summary>
    public sealed record OfflineBuild : NoDataReason;
    /// <summary>No source: this PC left a link (<i>Stop following</i>) and reads nothing until one is picked.</summary>
    public sealed record NoSource : NoDataReason;
    /// <summary>Nobody is followed (first run, after Stop following), or an invite is being looked up.</summary>
    public sealed record NotFollowing : NoDataReason;
    /// <summary>This PC asked to follow; the wearer allows it on their phone.</summary>
    public sealed record WaitingApproval : NoDataReason;
    /// <summary>The wearer said no.</summary>
    public sealed record Declined : NoDataReason;
    /// <summary>Another device used the invite first.</summary>
    public sealed record InviteUsed : NoDataReason;
    /// <summary>The invite expired before the wearer answered.</summary>
    public sealed record InviteExpired : NoDataReason;
    /// <summary>The wearer stopped sharing with this PC.</summary>
    public sealed record Revoked : NoDataReason;
    /// <summary>Following can't continue.</summary>
    public sealed record Broken(LinkProblem Problem) : NoDataReason;
    /// <summary>Following, but no readings: the wearer's phone isn't heard, or it is and its source says why (#265,
    /// contracts/sources/status.json <c>reasons</c>).</summary>
    public sealed record Wearer(WearerQuiet Quiet) : NoDataReason;
    /// <summary>Following, but the wearer's readings are of another version (THE VERSION RULE, docs/48):
    /// <paramref name="ThisApp"/> = this PC's Sukrara is the one to update, else the wearer's. Shown even while the
    /// last value shows: every new reading is being dropped.</summary>
    public sealed record UpdateToFollow(bool ThisApp) : NoDataReason;
    /// <summary>Juggluco on this network gives no reading.</summary>
    public sealed record Juggluco(JugglucoWait Wait) : NoDataReason;
    /// <summary>The Nightscout site gives no reading (contracts/sources/health.json in the panel's words).</summary>
    public sealed record Nightscout(NightscoutWait Wait) : NoDataReason;
    /// <summary>LibreLinkUp gives no reading.</summary>
    public sealed record LibreLinkUp(LibreLinkUpWait Wait) : NoDataReason;
    /// <summary>MiniMed's CareLink gives no reading (docs/51 "States and exits").</summary>
    public sealed record CareLink(CareLinkWait Wait) : NoDataReason;
    /// <summary>Dexcom Share gives no reading (docs/56 "States and exits").</summary>
    public sealed record DexcomShare(DexcomShareWait Wait) : NoDataReason;
    /// <summary>The PC's secret store won't give the account of an online source (its name, "LibreLinkUp") now: read
    /// again by itself (#353).</summary>
    public sealed record AccountUnreadable(string Service) : NoDataReason;
    /// <summary>The person didn't let Sukrara read that account when the system asked: it asks again only when they
    /// choose to (#353).</summary>
    public sealed record AccountRefused(string Service) : NoDataReason;
    /// <summary>Someone was being read, and their account is no longer kept or is damaged: sign in again
    /// (#353).</summary>
    public sealed record AccountLost(string Service) : NoDataReason;
    /// <summary>This PC's clock is behind the readings by <paramref name="Minutes"/>, so the new ones are dropped:
    /// they'd look fresh for too long (Android's <i>Phone clock is behind</i>, #50, #353). Shown even while the last
    /// value shows. </summary>
    public sealed record ClockBehind(int Minutes, bool Right = false) : NoDataReason;

    /// <summary>Why Juggluco gives no reading (<c>LanState</c> in words the widget can carry).</summary>
    public abstract record JugglucoWait
    {
        JugglucoWait() { }
        public sealed record Looking : JugglucoWait;
        public sealed record NotFound : JugglucoWait;
        /// <summary>Windows' own: a phone is read only once the person chose it, and none is chosen.</summary>
        public sealed record Unchosen : JugglucoWait;
        public sealed record FirstReading : JugglucoWait;
        public sealed record RefusedSecret : JugglucoWait;
        public sealed record LocalNetworkDenied : JugglucoWait;
        /// <summary>Another Juggluco answers, and nobody has said yet if it is the same person's (#323). Shown even
        /// while the last value shows: nothing of it is read.</summary>
        public sealed record Another : JugglucoWait;
        public sealed record Unreachable(string Host) : JugglucoWait;
        public sealed record NotHomeNetwork(string Typed) : JugglucoWait;
    }

    /// <summary>Why the Nightscout site gives no reading.</summary>
    public abstract record NightscoutWait
    {
        NightscoutWait() { }
        /// <summary>Nightscout is the source, no site connected yet.</summary>
        public sealed record NoSite : NightscoutWait;
        /// <summary>The first call is on its way.</summary>
        public sealed record Connecting : NightscoutWait;
        /// <summary>The site answers but has no glucose at all.</summary>
        public sealed record NoGlucose : NightscoutWait;
        /// <summary>The site answers, nothing new since <paramref name="Since"/> (epoch s): the uploader is the place
        /// to look. </summary>
        public sealed record Silent(double Since) : NightscoutWait;
        /// <summary>No network on this PC: it catches up when it's back.</summary>
        public sealed record Offline : NightscoutWait;
        /// <summary>A network, but no answer from the site.</summary>
        public sealed record Unreachable(string Host) : NightscoutWait;
        /// <summary>The site refused the token or API secret.</summary>
        public sealed record SignedOut : NightscoutWait;
        /// <summary>The site asked to wait.</summary>
        public sealed record RateLimited : NightscoutWait;
    }

    /// <summary>Why LibreLinkUp gives no reading (contracts/sources/health.json with LibreLinkUp's own
    /// states).</summary>
    public abstract record LibreLinkUpWait
    {
        LibreLinkUpWait() { }
        /// <summary>No account signed in, or no one picked yet: Connect.</summary>
        public sealed record NotSignedIn : LibreLinkUpWait;
        /// <summary>The first call is on its way.</summary>
        public sealed record Connecting : LibreLinkUpWait;
        /// <summary>LibreLinkUp answers but has no glucose at all (the Libre app sends it once its sensor
        /// runs).</summary>
        public sealed record NoGlucose : LibreLinkUpWait;
        /// <summary>LibreLinkUp answers, nothing new since <paramref name="Since"/> (epoch s): the Libre app is the
        /// place to look.</summary>
        public sealed record Silent(double Since) : LibreLinkUpWait;
        /// <summary>No network on this PC: it catches up when it's back.</summary>
        public sealed record Offline : LibreLinkUpWait;
        /// <summary>A network, but no answer from LibreLinkUp: it tries again by itself.</summary>
        public sealed record Unreachable : LibreLinkUpWait;
        /// <summary>LibreLinkUp refused the password.</summary>
        public sealed record SignedOut : LibreLinkUpWait;
        /// <summary>LibreLinkUp asked to wait.</summary>
        public sealed record RateLimited : LibreLinkUpWait;
        /// <summary>New terms to accept in the LibreLinkUp app.</summary>
        public sealed record Terms : LibreLinkUpWait;
        /// <summary>No one shares with this account now.</summary>
        public sealed record NotShared : LibreLinkUpWait;
        /// <summary>The person picked stopped sharing with this account; others still do.</summary>
        public sealed record PickedGone : LibreLinkUpWait;
        /// <summary>LibreLinkUp stopped answering Sukrara: Abbott changed it.</summary>
        public sealed record Stopped : LibreLinkUpWait;
        /// <summary>LibreView is down for maintenance in the account's region (HTTP 911): an expected wait, not an
        /// error, until <paramref name="Until"/> (epoch s) when Abbott's status page says it (null = no end known). Its
        /// way out: change the source.</summary>
        public sealed record Maintenance(double? Until) : LibreLinkUpWait;
    }

    /// <summary>Why MiniMed's CareLink gives no reading (contracts/sources/health.json, the CareLink states of
    /// docs/51). </summary>
    public abstract record CareLinkWait
    {
        CareLinkWait() { }
        /// <summary>MiniMed is the source, nobody signed in to CareLink yet: sign in.</summary>
        public sealed record NotSignedIn : CareLinkWait;
        /// <summary>The first call is on its way.</summary>
        public sealed record Connecting : CareLinkWait;
        /// <summary>CareLink answers but has no glucose at all.</summary>
        public sealed record NoGlucose : CareLinkWait;
        /// <summary>Nothing new since <paramref name="Since"/> (epoch s): MiniMed Mobile hasn't uploaded (the phone
        /// offline, the pump or sensor out of range); it catches up when it's online.</summary>
        public sealed record Silent(double Since) : CareLinkWait;
        public sealed record Offline : CareLinkWait;
        /// <summary>A network, but no answer from CareLink (down, a release): it tries again by itself.</summary>
        public sealed record Unreachable : CareLinkWait;
        /// <summary>CareLink signed Sukrara out (another sign-in with the login, a CareLink release): sign in
        /// again.</summary>
        public sealed record SignedOut : CareLinkWait;
        public sealed record RateLimited : CareLinkWait;
        /// <summary>A care partner account no one shares with (yet, or any more).</summary>
        public sealed record NotShared : CareLinkWait;
        /// <summary>The person picked stopped sharing with the care partner account; others still do.</summary>
        public sealed record PickedGone : CareLinkWait;
        /// <summary>A care partner account that follows several people: whose glucose?</summary>
        public sealed record Choose : CareLinkWait;
        /// <summary>CareLink stopped answering Sukrara (<i>Upgrade application</i>): Medtronic changed it.</summary>
        public sealed record Stopped : CareLinkWait;
    }

    /// <summary>Why Dexcom Share gives no reading (contracts/sources/health.json, docs/56).</summary>
    public abstract record DexcomShareWait
    {
        DexcomShareWait() { }
        /// <summary>Dexcom Share is the source, no account signed in: sign in.</summary>
        public sealed record NotSignedIn : DexcomShareWait;
        /// <summary>The first call is on its way.</summary>
        public sealed record Connecting : DexcomShareWait;
        /// <summary>Signed in, and the account has no glucose at all: Share is off or has no follower, another account,
        /// no sensor.</summary>
        public sealed record NoGlucose : DexcomShareWait;
        /// <summary>Nothing new since <paramref name="Since"/> (epoch s): the phone with the Dexcom app is the place to
        /// look. </summary>
        public sealed record Silent(double Since) : DexcomShareWait;
        public sealed record Offline : DexcomShareWait;
        /// <summary>A network, but no answer from Dexcom: it tries again by itself.</summary>
        public sealed record Unreachable : DexcomShareWait;
        /// <summary>Dexcom refused the password.</summary>
        public sealed record SignedOut : DexcomShareWait;
        /// <summary>Dexcom asked to wait, or locked the account for a while: it tries again by itself.</summary>
        public sealed record RateLimited : DexcomShareWait;
        /// <summary>Dexcom Share stopped answering Sukrara: Dexcom changed it.</summary>
        public sealed record Stopped : DexcomShareWait;
    }

    /// <summary>What the panel offers for it (<see cref="Action"/>; the Mac's <c>NoDataReason.Action</c>): follow
    /// someone (a new invite), the Following settings (cancel a request, stop following), Juggluco's settings (address,
    /// secret), the Nightscout source's (site, token) or LibreLinkUp's (sign in, whose glucose), this PC's date and
    /// time, or the source asked again.</summary>
    public enum Offer
    {
        Follow, Following, Source, Juggluco, Nightscout, LibreLinkUp, CareLink, DexcomShare, Update, Clock, Retry,
    }

    /// <summary>LibreView's maintenance: an expected wait (the clock symbol, never the "no readings" or an error mark).
    /// </summary>
    public bool IsMaintenance => this is LibreLinkUp { Wait: LibreLinkUpWait.Maintenance };

    public Offer? Action => this switch
    {
        NotFollowing or Declined or InviteUsed or InviteExpired or Revoked => Offer.Follow,
        WaitingApproval or Broken => Offer.Following,
        NoSource or AccountLost => Offer.Source,
        ClockBehind => Offer.Clock,
        AccountRefused => Offer.Retry,
        Juggluco { Wait: JugglucoWait.Looking or JugglucoWait.FirstReading } => null,
        Juggluco => Offer.Juggluco,
        Nightscout { Wait: NightscoutWait.Unreachable or NightscoutWait.SignedOut or NightscoutWait.NoSite } =>
            Offer.Nightscout,
        LibreLinkUp
        {
            Wait: LibreLinkUpWait.NotSignedIn or LibreLinkUpWait.SignedOut or LibreLinkUpWait.NotShared
                or LibreLinkUpWait.PickedGone or LibreLinkUpWait.Terms or LibreLinkUpWait.Stopped
                or LibreLinkUpWait.Maintenance
        } => Offer.LibreLinkUp,
        CareLink
        {
            Wait: CareLinkWait.NotSignedIn or CareLinkWait.SignedOut or CareLinkWait.NotShared or CareLinkWait.PickedGone
                or CareLinkWait.Choose or CareLinkWait.Stopped
        } => Offer.CareLink,
        DexcomShare
        {
            Wait: DexcomShareWait.NotSignedIn or DexcomShareWait.NoGlucose or DexcomShareWait.SignedOut
                or DexcomShareWait.Stopped
        } => Offer.DexcomShare,
        UpdateToFollow { ThisApp: true } => Offer.Update,
        // the others wait, or come back by themselves
        _ => null,
    };
}
