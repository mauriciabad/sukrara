// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Net;
using System.Text.RegularExpressions;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;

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
            await w.Does("Sign in", w.Model.SignIn(kind, new(Ana, "right")));
            await w.Does("Choose", w.Model.Choose(kind, null));
            await w.IsRead(kind);
            Assert.Equal(Ana, w.Of(kind)!.Name);
            await w.ReadsOnThrough(kind, () => server.Set("calls=down"), () => server.Set("calls=ok"));

            // several share with an account of its own: one is chosen, then the other
            await w.Does("Sign out", w.Model.SignOut(kind));
            await server.Set("people=several");
            await w.Does("Sign in", w.Model.SignIn(kind, new(Leo, "right")));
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
            await w.Does("Sign in", w.Model.SignIn(kind, new(Ana, "right", "ous")));
            await w.Does("Choose", w.Model.Choose(kind, null));
            await w.IsRead(kind);
            await w.ReadsOnThrough(kind, () => server.Set("read=down&login=down"), () => server.Set("read=ok&login=ok"));

            // another account waits until it is said whose it is
            await server.Set("other=222");
            await w.Does("Sign out", w.Model.SignOut(kind));
            await w.Does("Sign in", w.Model.SignIn(kind, new(Leo, "right", "ous")));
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
        using var server = new MadeUp("nightscout-fake/fake.py");
        await server.Answers();
        await SourceWalk.Over(new() { ["NIGHTSCOUT"] = server.At() }, async w =>
        {
            const SourceKind kind = SourceKind.Nightscout;
            const string token = "sukrara-0123456789abcdef";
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
            await w.Does("Sign in", w.Model.SignIn(SourceKind.LibreLinkUp, new(Ana, "right")));
            await w.Does("Choose", w.Model.Choose(SourceKind.LibreLinkUp, null));
            await w.IsRead(SourceKind.LibreLinkUp);
            w.Model.Settings.Set(PumpSystem.Medtrum.RawValue, WindowsSettings.SourcePump);
            Assert.Equal(SourceRefusal.Refused, (await w.Model.SignIn(kind, new(Ana, "wrong", "eu"))).Why);
            await server.Set("people=several");
            await w.Does("Sign in", w.Model.SignIn(kind, new(Ana, "right", "eu")));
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
            await w.Does("Sign in", w.Model.SignIn(kind, new(Ana, "right", "ous")));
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
            await w.Does("Sign in", w.Model.SignIn(kind, new(Leo, "right", "ous")));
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
        (form["username"], form["password"]) = (who, "made-up");
        using var ends = await browser.PostAsync($"{server.At()}/u/login", new FormUrlEncodedContent(form));
        var at = ends.Headers.Location!.OriginalString;
        Assert.StartsWith(page.Redirect, at);
        await w.Does("Sign in", w.Model.SignIn(SourceKind.MiniMed, new("", "") { RedirectedTo = at }));
    }

    [GeneratedRegex("""<input type="hidden" name="([^"]*)" value="([^"]*)">""")]
    private static partial Regex Hidden();
}
#endif
