// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Net;
using System.Text.RegularExpressions;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Every source as a person walks it: a wrong password, the right one, whose it is, another person, the service and the
/// network away and back, Sukrara opened again, signed out. Over the real logic, so only where there is one (GitHub's run of both
/// halves, or a PC with a test build).</summary>
public sealed partial class LogicSourceWalkTests
{
    const string Ana = "ana@example.com", Leo = "other@example.com";
    const string NoLogic = "SUKRARA_TEST_LOGIC names no logic";

    [Fact(Skip = NoLogic, SkipUnless = nameof(SourceWalk.CanWalk), SkipType = typeof(SourceWalk))]
    public async Task LibreLinkUp()
    {
        using var server = new MadeUp("librelinkup-probe/fake.py");
        await server.Answers();
        await SourceWalk.Over(new() { ["LIBRELINKUP"] = server.At() }, async w =>
        {
            const SourceKind kind = SourceKind.LibreLinkUp;
            Assert.Equal(SourceRefusal.Refused, (await w.Model.SignIn(kind, new(Ana, "wrong"))).Why);
            Assert.False(w.Of(kind)?.SignedIn == true);
            await w.Does("Sign in", w.Model.SignIn(kind, new(Ana, SourceWalk.Password)));
            await w.Does("Choose", w.Model.Choose(kind, null));
            await w.IsRead(kind);
            Assert.Equal(Ana, w.Of(kind)!.Name);
            await w.ReadsOnThrough(kind, () => server.Set("calls=down"), () => server.Set("calls=ok"));

            // several share with an account of its own: one is chosen, then the other
            await w.Does("Sign out", w.Model.SignOut(kind));
            await server.Set("people=several");
            await w.Does("Sign in", w.Model.SignIn(kind, new(Leo, SourceWalk.Password)));
            await w.Until("two to choose from", () => w.Of(kind)!.People.Count == 2);
            Assert.Null(w.Of(kind)!.Reads);
            await ChoosesEach(w, kind);
            await w.SignsOut(kind);
        });
    }

    [Fact(Skip = NoLogic, SkipUnless = nameof(SourceWalk.CanWalk), SkipType = typeof(SourceWalk))]
    public async Task DexcomShare()
    {
        using var server = new MadeUp("dexcom-share-fake/fake.py");
        await server.Answers();
        await SourceWalk.Over(new() { ["DEXCOM"] = server.At() }, async w =>
        {
            const SourceKind kind = SourceKind.DexcomShare;
            Assert.Equal(SourceRefusal.Refused, (await w.Model.SignIn(kind, new(Ana, "wrong", "ous"))).Why);
            await w.Does("Sign in", w.Model.SignIn(kind, new(Ana, SourceWalk.Password, "ous")));
            await w.Does("Choose", w.Model.Choose(kind, null));
            await w.IsRead(kind);
            await w.ReadsOnThrough(kind, () => server.Set("read=down&login=down"), () => server.Set("read=ok&login=ok"));

            // another account waits until it is said whose it is
            await server.Set("other=222");
            await w.Does("Sign out", w.Model.SignOut(kind));
            await w.Does("Sign in", w.Model.SignIn(kind, new(Leo, SourceWalk.Password, "ous")));
            await w.Until("it waits", () => w.Of(kind)!.Waits is { Other: true });
            Assert.NotEqual(222, w.Model.NewestReading?.Mgdl);
            await w.Does("Someone else's", w.Model.Pick(kind, w.Of(kind)!.Waits!.Id, false));
            await w.Until("Leo's", () => w.Model.NewestReading?.Mgdl == 222);
            await OnlyTheirs(w, 222);
            await w.SignsOut(kind);
        });
    }

    [Fact(Skip = NoLogic, SkipUnless = nameof(SourceWalk.CanWalk), SkipType = typeof(SourceWalk))]
    public async Task Nightscout()
    {
        using var server = new MadeUp("nightscout-fake/sites.py");
        await server.Answers();
        await SourceWalk.Over(new() { ["NIGHTSCOUT"] = server.At() }, async w =>
        {
            const SourceKind kind = SourceKind.Nightscout;
            const string token = SourceWalk.Token;
            Assert.Equal(SourceRefusal.Refused, (await w.Model.UseSite(kind, "https://loop.example.com", "wrong", true, null)).Why);
            await w.Does("Connect", w.Model.UseSite(kind, "https://loop.example.com", token, true, null));
            await w.Does("Choose", w.Model.Choose(kind, null));
            await w.IsRead(kind);
            await w.Until("its loop's pump", () => w.Model.Pump.Status != null);
            await w.ReadsOnThrough(kind, () => server.Set("state=down"), () => server.Set("state=ok"));

            await server.Set("site=other.example.com&value=222");
            await w.Does("Someone else's site", w.Model.UseSite(kind, "https://other.example.com", token, true, false));
            await w.Until("theirs", () => w.Model.NewestReading?.Mgdl == 222);
            await OnlyTheirs(w, 222);
            await w.SignsOut(kind);
        });
    }

    [Fact(Skip = NoLogic, SkipUnless = nameof(SourceWalk.CanWalk), SkipType = typeof(SourceWalk))]
    public async Task CareLink()
    {
        using var server = new MadeUp("carelink-probe/fake.py");
        await server.Answers();
        await SourceWalk.Over(new() { ["CARELINK"] = server.At() }, async w =>
        {
            const SourceKind kind = SourceKind.MiniMed;
            // the page is closed, then signed in to
            Assert.NotNull((await w.Model.PageToSignIn(kind, "ES")).Page);
            await w.Does("Cancel", w.Model.CancelSignIn(kind));
            await SignsInOnThePage(w, server, "SYNTHETIC-ana");
            await w.Does("Choose", w.Model.Choose(kind, null));
            await w.IsRead(kind);
            await w.Until("its pump", () => w.Model.Pump.Status != null);
            await w.ReadsOnThrough(kind, () => server.Set("down=1"), () => server.Set("down=0"));

            // a care partner follows two
            await w.Does("Sign out", w.Model.SignOut(kind));
            await server.Set("role=carepartner");
            await SignsInOnThePage(w, server, "SYNTHETIC-partner");
            await w.Until("two to choose from", () => w.Of(kind)!.People.Count == 2);
            await ChoosesEach(w, kind);
            await w.Until("their pump", () => w.Model.Pump.Status != null);
            await w.SignsOut(kind);
            await w.Until("no pump", () => w.Model.Pump.Status == null);
        });
    }

    [Fact(Skip = NoLogic, SkipUnless = nameof(SourceWalk.CanWalk), SkipType = typeof(SourceWalk))]
    public async Task EasyViewsPump()
    {
        using var glucose = new MadeUp("librelinkup-probe/fake.py");
        using var server = new MadeUp("easyview-fake/fake.py");
        await glucose.Answers();
        await server.Answers();
        await SourceWalk.Over(new() { ["LIBRELINKUP"] = glucose.At(), ["EASYVIEW"] = server.At() }, async w =>
        {
            AccountKind kind = PumpSystem.Medtrum;
            await w.Does("Sign in", w.Model.SignIn(SourceKind.LibreLinkUp, new(Ana, SourceWalk.Password)));
            await w.Does("Choose", w.Model.Choose(SourceKind.LibreLinkUp, null));
            await w.IsRead(SourceKind.LibreLinkUp);
            w.Model.Settings.Set(PumpSystem.Medtrum.RawValue, WindowsSettings.SourcePump);
            Assert.Equal(SourceRefusal.Refused, (await w.Model.SignIn(kind, new(Ana, "wrong", "eu"))).Why);
            await server.Set("people=several");
            await w.Does("Sign in", w.Model.SignIn(kind, new(Ana, SourceWalk.Password, "eu")));
            await w.Until("whose pump to read", () => w.Of(kind)!.People.Count > 1);
            await w.Does("Lucía", w.Model.Pick(kind, w.Of(kind)!.People.First(p => p.Name.StartsWith("Luc", StringComparison.Ordinal)).Id, null));
            // beside a glucose that doesn't name her, it doesn't show until it is said once whose it is
            await w.Until("asked whose it is", () => w.Model.SourceNow.Account is { Asks: true });
            Assert.Null(w.Model.Pump.Status);
            Assert.True(await w.Model.AnswerPump(w.Model.SourceNow.Account!, same: true));
            await w.Until("her active insulin", () => w.Model.Pump.Iob.Any(p => p.Units == 0.5));
            await w.ReadsOnThrough(kind, () => server.Set("status=down&login=down"), () => server.Set("status=ok&login=ok"));
            await w.Until("her pump, and nobody asked again", () => w.Model.Pump.Status != null);
            await w.SignsOut(kind);
            await w.Until("no pump", () => w.Model.Pump.Status == null);
            await w.IsRead(SourceKind.LibreLinkUp);
        });
    }

    [Fact(Skip = NoLogic, SkipUnless = nameof(SourceWalk.CanWalk), SkipType = typeof(SourceWalk))]
    public async Task JugglucoOnThisNetwork()
    {
        const string ana = "192.168.1.23", leo = "192.168.1.77", other = "192.168.1.50";
        using var server = new MadeUp("juggluco-fake/fake.py", ports: 3);
        await server.Answers();
        var phones = $"{ana}={server.At()},{leo}={server.At(1)},{other}={server.At(2)}";
        await SourceWalk.Over(new() { ["JUGGLUCO"] = phones }, async w =>
        {
            const SourceKind kind = SourceKind.LanJuggluco;
            await w.Does("Look", w.Model.LookAround(kind));
            await w.Until("the two found", () => w.Of(kind)?.Found?.Count == 2);
            Assert.Equal(SourceRefusal.NotJuggluco, (await w.Model.UseSite(kind, other, null, false, null)).Why);
            Assert.Equal(SourceRefusal.NotHome, (await w.Model.UseSite(kind, "example.com", null, false, null)).Why);
            await w.Does("Ana's phone", w.Model.UseSite(kind, ana, null, false, null));
            await w.Does("Choose", w.Model.Choose(kind, null));
            await w.IsRead(kind);
            await w.ReadsOnThrough(kind, () => server.Set("silent=1"), () => server.Set("silent=0"));

            // another phone waits until it is said whose it is; hers is read meanwhile
            await server.Set("mgdl=222", port: 1);
            await w.Does("Leo's phone", w.Model.UseSite(kind, leo, null, false, null));
            await w.Until("it waits", () => w.Of(kind)!.Waits is { Other: true });
            await w.Does("Someone else's", w.Model.Pick(kind, w.Of(kind)!.Waits!.Id, false));
            await w.Until("Leo's", () => w.Model.NewestReading?.Mgdl == 222);
            Assert.Single(w.Model.Kept);
        });
    }

    /// <summary>Following someone by the link of an invite, over the internet: a no, a yes, her glucose, her alert and her log here, her phone
    /// silent, Sukrara opened again, and the end.</summary>
    [Fact(Skip = NoPhone, SkipUnless = nameof(MadeUpWearer.CanWalk), SkipType = typeof(MadeUpWearer))]
    public Task FollowingByInvite() => MainThread.Run(async () =>
    {
        using var relay = new LocalRelay();
        await relay.Answers();
        using var ana = new MadeUpWearer("Ana", relay.Url);
        await ana.Ready();
        await ana.Does("reads 118");
        await SourceWalk.Over(new() { ["RELAY"] = relay.Url }, near: null, async w =>
        {
            Assert.Equal(FollowFailure.InvalidLink, (await w.Model.LookUp("https://example.com/join#nobody")).Why);
            await Asks(w, ana);
            await ana.Does("deny");
            await w.Until("her no", () => w.Model.Link is LinkState.Declined);
            Assert.True(await w.Model.CancelJoin());

            await Asks(w, ana);
            await ana.Does("allow");
            await Follows(w, ana);

            await w.StartsAgain();
            await w.Until("following still", () => w.Model.Link.IsFollowing && w.Model.NewestReading?.Mgdl == 118);
            await w.SleepsWhile(ana.Id, async () =>
            {
                await ana.Does("logs 33");
                await Task.Delay(3_000);
            });
            await w.Until("what she logged meanwhile", () => w.Model.TreatmentLog.Entries.Any(t => t.K == Treatment.Kind.Carbs && t.A == 33));
            Assert.True(await w.Model.LeaveLink(keepHistory: false));
            await w.Until("nobody followed", () => w.Model.Link is LinkState.NotFollowing);
            await w.Until("told", () => w.Model.UntoldLeave == null);
            Assert.Equal("0", await ana.Tell("followers"));
        });
    });

    /// <summary>The same by Bluetooth, with no internet on either side: this PC's radio is a stand-in, the rest is what runs.</summary>
    [Fact(Skip = NoPhone, SkipUnless = nameof(MadeUpWearer.CanWalk), SkipType = typeof(MadeUpWearer))]
    public Task FollowingNearby() => MainThread.Run(async () =>
    {
        using var ana = new MadeUpWearer("Ana", nearby: true);
        await ana.Ready();
        await ana.Does("reads 118");
        await SourceWalk.Over([], ana, async w =>
        {
            w.Model.SearchNearby(true);
            await ana.Does("pairs");
            await w.Until("her phone", () => w.Model.Nearby.Any(o => o.Wearer == "Ana" && o.Update == null));
            Assert.Null(await w.Model.JoinNearby(w.Model.Nearby[0], me, null));
            w.Model.SearchNearby(false);
            await w.Until("six digits", () => w.Model.Link is LinkState.Requested { Pairing.Code: not null });
            var code = ((LinkState.Requested)w.Model.Link).Pairing!.Code!;
            Assert.Equal(await ana.Tell("code"), code);
            Assert.Null(await w.Model.ConfirmNearby(code, same: true));
            await ana.Does("allow");
            await w.Until("over Bluetooth", () => w.Model.Path?.Path == LinkPath.Nearby);
            await Follows(w, ana);

            // out of reach, and back
            await ana.Does("range off");
            await w.Until("out of reach", () => w.Model.Path?.Path != LinkPath.Nearby);
            await ana.Does("reads 131");
            await ana.Does("range on");
            await w.Until("what came meanwhile", () => w.Model.Path?.Path == LinkPath.Nearby && w.Model.NewestReading?.Mgdl == 131);

            Assert.True(await w.Model.LeaveLink(keepHistory: true));
            await w.Until("told", () => w.Model.UntoldLeave == null);
            Assert.Equal("0", await ana.Tell("followers"));
        });
    });

    const string NoPhone = "SUKRARA_TEST_LOGIC names no logic with a made-up phone (./gradlew kit phone)";
    static readonly Profile me = new("Test PC", null);

    static async Task Asks(SourceWalk w, MadeUpWearer ana)
    {
        var (found, why) = await w.Model.LookUp(await ana.Tell("invite"));
        Assert.Null(why);
        Assert.Equal("Ana", found!.By);
        Assert.Null(await w.Model.Join(me, null));
        await w.Until("asked", () => w.Model.Link is LinkState.Requested);
    }

    /// <summary>Whoever is followed is allowed by now.</summary>
    static async Task Follows(SourceWalk w, MadeUpWearer ana)
    {
        await w.Until("following", () => w.Model.Link is LinkState.Following { Wearer: "Ana" });
        await w.Until("her glucose", () => w.Model.NewestReading?.Mgdl == 118);
        Assert.Equal("1", await ana.Tell("followers"));

        // her phone rings: so does this PC, until hers is over
        await ana.Does("alert very_low 52");
        await w.Until("her alert here", () => w.Player.Rings.Count > 0 && w.Center.Up.Count > 0);
        await ana.Does("clear very_low 75");
        await w.Until("quiet again", () => w.Player.Going.Count == 0);

        // she lets this PC write: what is logged here is in her log
        Assert.False(w.Model.TreatmentLog.CanWrite);
        await ana.Does("writers on");
        await w.Until("leave to write", () => w.Model.TreatmentLog.CanWrite);
        var now = DateTimeOffset.UtcNow;
        Assert.True(await w.Model.Send(new Treatment(Treatment.Kind.Carbs, 15, now.ToUnixTimeSeconds(), now.ToUnixTimeMilliseconds(),
            Treatment.Origin.Mac, Id: Guid.NewGuid().ToString())));
        for (var tries = 0; !(await ana.Tell("treatments")).Contains("15", StringComparison.Ordinal); tries++)
        {
            Assert.True(tries < 60, "the meal isn't in her log");
            await Task.Delay(500);
        }
        // and what she logs is here
        await ana.Does("logs 22");
        await w.Until("her meal here", () => w.Model.TreatmentLog.Entries.Any(t => t.K == Treatment.Kind.Carbs && t.A == 22));
    }

    /// <summary>What the pages ask besides a source: one of them had no answer until it was asked for real.</summary>
    [Fact(Skip = NoLogic, SkipUnless = nameof(SourceWalk.CanWalk), SkipType = typeof(SourceWalk))]
    public async Task WhatElseThePagesAsk()
    {
        using var server = new MadeUp("dexcom-share-fake/fake.py");
        await server.Answers();
        await server.Set("value=60");
        await SourceWalk.Over(new() { ["DEXCOM"] = server.At() }, async w =>
        {
            const SourceKind kind = SourceKind.DexcomShare;
            await w.Does("Sign in", w.Model.SignIn(kind, new(Ana, SourceWalk.Password, "ous")));
            await w.Does("Choose", w.Model.Choose(kind, null));
            await w.IsRead(kind);

            // a low rings, and is muted
            await w.Until("a low that rings", () => w.Player.Rings.Count > 0 && w.Center.Up.Count > 0);
            Assert.True(await w.Model.Perform(new AlertAction.Mute(AlertSide.Low, 30)));
            await w.Until("nothing sounding", () => w.Player.Going.Count == 0);
            await w.Until("a low that is quiet", () => w.Model.Alerts!.Ui.Quiets.Any(q => q.Side == AlertSide.Low && q.Quiet != null));
            Assert.True(await w.Model.Perform(new AlertAction.MuteAll(DateTimeOffset.UtcNow.AddHours(1))));
            await w.Until("all muted", () => w.Model.Alerts!.Ui.MuteAllUntil != null);
            Assert.True(await w.Model.Perform(new AlertAction.UnmuteAll()));
            await w.Until("not all muted", () => w.Model.Alerts!.Ui.MuteAllUntil == null);

            // a meal is logged, corrected and deleted
            var now = DateTimeOffset.UtcNow;
            var meal = new Treatment(Treatment.Kind.Carbs, 15, now.ToUnixTimeSeconds(), now.ToUnixTimeMilliseconds(), Treatment.Origin.Mac,
                Id: Guid.NewGuid().ToString());
            Assert.True(await w.Model.Send(meal));
            await w.Until("it in the log", () => w.Model.TreatmentLog.Entries.Any(t => t.Id == meal.Id && t.A == 15));
            Assert.True(await w.Model.Send(meal with { A = 20, U = meal.U + 1_000 }));
            await w.Until("it corrected", () => w.Model.TreatmentLog.Entries.Any(t => t.Id == meal.Id && t.A == 20));
            Assert.True(await w.Model.Send(meal with { A = 20, U = meal.U + 2_000, Del = true }));
            await w.Until("it gone", () => w.Model.TreatmentLog.Entries.All(t => t.Id != meal.Id));

            // the export of everything, and how this PC is called
            var stored = await w.Model.StoredReadings(DateTimeOffset.MinValue);
            Assert.InRange(stored.Count, 200, 300);
            Assert.Equal([.. stored.OrderBy(r => r.T)], stored);
            Assert.True(await w.Model.SetProfile(new Profile("Test PC", Avatar.Random())));

            // a history that is kept apart is deleted for good
            await w.Does("Sign out", w.Model.SignOut(kind));
            await w.Does("Sign in", w.Model.SignIn(kind, new(Leo, SourceWalk.Password, "ous")));
            await w.Until("it waits", () => w.Of(kind)!.Waits != null);
            await w.Does("Someone else's", w.Model.Pick(kind, w.Of(kind)!.Waits!.Id, false));
            await w.Until("hers kept apart", () => w.Model.Kept.Count == 1);
            await w.Does("Delete", w.Model.DeleteKept(w.Model.Kept[0].Id));
            await w.Until("nobody's kept", () => w.Model.Kept.Count == 0);
            await w.StartsAgain();
            Assert.Empty(w.Model.Kept);
        });
    }

    /// <summary>One of the two, then the other as someone else: whoever was read is kept apart, and comes back.</summary>
    static async Task ChoosesEach(SourceWalk w, SourceKind kind)
    {
        var kept = w.Model.Kept.Count;
        var (one, two) = (w.Of(kind)!.People[0].Id, w.Of(kind)!.People[1].Id);
        await w.Does("The first", w.Model.Pick(kind, one, false));
        await w.IsRead(kind);
        Assert.Equal(one, w.Of(kind)!.Reads);
        await w.Does("The other", w.Model.Pick(kind, two, false));
        await w.Until("the other", () => w.Of(kind)!.Reads == two);
        await w.IsRead(kind);
        Assert.Equal(kept + 2, w.Model.Kept.Count);
        await w.Does("The first again", w.Model.Pick(kind, one, null));
        await w.Until("the first again", () => w.Of(kind)!.Reads == one);
        await w.IsRead(kind);
        Assert.Equal(kept + 2, w.Model.Kept.Count);
    }

    /// <summary>Nothing of the person before is in the history that is here.</summary>
    static async Task OnlyTheirs(SourceWalk w, int mgdl)
    {
        await Task.Delay(2_000);
        Assert.All(await w.Model.StoredReadings(DateTimeOffset.UnixEpoch), r => Assert.Equal(mgdl, r.Mgdl));
        Assert.Single(w.Model.Kept);
    }

    /// <summary>As the person does in the service's own page: the address it ends at is all that Sukrara gets.</summary>
    static async Task SignsInOnThePage(SourceWalk w, MadeUp server, string who)
    {
        var (page, answer) = await w.Model.PageToSignIn(SourceKind.MiniMed, "ES");
        Assert.True(answer.Done, $"{answer.Why}");
        Assert.StartsWith(server.At(), page!.Url);
        using var browser = new HttpClient(new HttpClientHandler { AllowAutoRedirect = false });
        var form = Hidden().Matches(await browser.GetStringAsync(page.Url)).ToDictionary(m => m.Groups[1].Value, m => WebUtility.HtmlDecode(m.Groups[2].Value));
        (form["username"], form["password"]) = (who, SourceWalk.Password);
        using var ends = await browser.PostAsync($"{server.At()}/u/login", new FormUrlEncodedContent(form));
        var at = ends.Headers.Location!.OriginalString;
        Assert.StartsWith(page.Redirect, at);
        await w.Does("Sign in", w.Model.SignIn(SourceKind.MiniMed, new("", "") { RedirectedTo = at }));
    }

    [GeneratedRegex("""<input type="hidden" name="([^"]*)" value="([^"]*)">""")]
    private static partial Regex Hidden();
}
#endif
