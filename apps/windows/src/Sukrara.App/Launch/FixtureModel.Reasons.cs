// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Core;
using static Sukrara.Core.NoDataReason;

namespace Sukrara.App;

// Every reason for having no value, to be tried one by one (FixtureModel.Tried).
sealed partial class FixtureModel
{
    /// <summary>A moment for the reasons that name one.</summary>
    const int At = 1_799_970_600;

    static readonly ValueList<NoDataReason> follow =
    [
        new OfflineBuild(), new NoSource(), new NotFollowing(), new WaitingApproval(), new Declined(), new InviteUsed(),
        new InviteExpired(), new Revoked(), .. LinkProblem.AllCases.Select(p => new Broken(p)),
        new Wearer(new WearerQuiet.Silent(At)),
        new Wearer(new WearerQuiet.Source(new WearerStatus("libreLinkUp", "signedOut", At), At)),
        new UpdateToFollow(ThisApp: true), new UpdateToFollow(ThisApp: false), new AccountUnreadable("LibreLinkUp"),
        new AccountRefused("LibreLinkUp"), new AccountLost("LibreLinkUp"), new ClockBehind(Minutes: 12),
    ];

    static readonly ValueList<JugglucoWait> juggluco =
    [
        new JugglucoWait.Looking(), new JugglucoWait.Unchosen(), new JugglucoWait.NotFound(), new JugglucoWait.FirstReading(),
        new JugglucoWait.RefusedSecret(), new JugglucoWait.LocalNetworkDenied(), new JugglucoWait.Another(),
        new JugglucoWait.Unreachable("192.168.1.23"), new JugglucoWait.NotHomeNetwork("8.8.8.8"),
    ];

    static readonly ValueList<NightscoutWait> nightscout =
    [
        new NightscoutWait.NoSite(), new NightscoutWait.Connecting(), new NightscoutWait.NoGlucose(),
        new NightscoutWait.Silent(At), new NightscoutWait.Offline(), new NightscoutWait.Unreachable("ns.example.org"),
        new NightscoutWait.SignedOut(), new NightscoutWait.RateLimited(),
    ];

    static readonly ValueList<LibreLinkUpWait> libreLinkUp =
    [
        new LibreLinkUpWait.NotSignedIn(), new LibreLinkUpWait.Connecting(), new LibreLinkUpWait.NoGlucose(),
        new LibreLinkUpWait.Silent(At), new LibreLinkUpWait.Offline(), new LibreLinkUpWait.Unreachable(),
        new LibreLinkUpWait.SignedOut(), new LibreLinkUpWait.RateLimited(), new LibreLinkUpWait.Terms(),
        new LibreLinkUpWait.NotShared(), new LibreLinkUpWait.PickedGone(), new LibreLinkUpWait.Stopped(),
        new LibreLinkUpWait.Maintenance(At),
    ];

    static readonly ValueList<CareLinkWait> careLink =
    [
        new CareLinkWait.NotSignedIn(), new CareLinkWait.Connecting(), new CareLinkWait.NoGlucose(),
        new CareLinkWait.Silent(At), new CareLinkWait.Offline(), new CareLinkWait.Unreachable(),
        new CareLinkWait.SignedOut(), new CareLinkWait.RateLimited(), new CareLinkWait.NotShared(),
        new CareLinkWait.PickedGone(), new CareLinkWait.Choose(), new CareLinkWait.Stopped(),
    ];

    static readonly ValueList<DexcomShareWait> dexcomShare =
    [
        new DexcomShareWait.NotSignedIn(), new DexcomShareWait.Connecting(), new DexcomShareWait.NoGlucose(),
        new DexcomShareWait.Silent(At), new DexcomShareWait.Offline(), new DexcomShareWait.Unreachable(),
        new DexcomShareWait.SignedOut(), new DexcomShareWait.RateLimited(), new DexcomShareWait.Stopped(),
    ];

    /// <summary>All of them, by whom they are about ("Following", or the source's name).</summary>
    public static readonly ValueList<(string Of, ValueList<NoDataReason> Reasons)> Reasons =
    [
        ("Following", follow),
        ("Juggluco", [.. juggluco.Select(w => new NoDataReason.Juggluco(w))]),
        ("Nightscout", [.. nightscout.Select(w => new NoDataReason.Nightscout(w))]),
        ("LibreLinkUp", [.. libreLinkUp.Select(w => new NoDataReason.LibreLinkUp(w))]),
        ("Dexcom Share", [.. dexcomShare.Select(w => new NoDataReason.DexcomShare(w))]),
        ("CareLink", [.. careLink.Select(w => new NoDataReason.CareLink(w))]),
    ];
}
#endif
