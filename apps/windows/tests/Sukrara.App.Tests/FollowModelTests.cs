// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What the follow step asks of the app, written down, and answered as a test says.</summary>
sealed class FakeFollow : FollowActions
{
    public const string Link32 = "sukrara:join#AAECAwQFBgcICQoLDA0ODxAREhMUFRYX";
    public static readonly InviteFound Marta = new("Marta", Avatar.V1(6, "dots", 45, 11), CanWrite: true);

    public LinkState Link { get; set; } = new LinkState.NotFollowing();
    public Profile? Me { get; set; }
    public string? CantFollow { get; set; }
    public ValueList<NearbyOffer> Nearby { get; set; } = [];

    public List<string> Did { get; } = [];
    /// <summary>What a lookup waits for; null = nothing.</summary>
    public TaskCompletionSource? Hold { get; set; }
    public FollowFailure? Fails { get; set; }
    /// <summary>Whose invite a link is; null = Marta's, every one.</summary>
    public Func<string, InviteFound>? Invites { get; set; }
    public bool Cancels { get; set; } = true;

    public async Task<(InviteFound? Found, FollowFailure? Why)> LookUp(string link)
    {
        Did.Add($"look up {link}");
        if (Hold is { } hold) await hold.Task;
        return Fails is { } why ? (null, why) : (Invites?.Invoke(link) ?? Marta, null);
    }

    async Task<FollowFailure?> Asked(string what)
    {
        Did.Add(what);
        if (Hold is { } hold) await hold.Task;
        return Fails;
    }

    static string Said(bool? same) => same switch { null => "", true => ", the same person", _ => ", someone else" };
    public Task<FollowFailure?> Join(Profile me, bool? same) => Asked($"join as {me.Name}{Said(same)}");
    public Task<FollowFailure?> JoinNearby(NearbyOffer phone, Profile me, bool? same) =>
        Asked($"join {phone.Id} as {me.Name}{Said(same)}");
    public Task<FollowFailure?> ConfirmNearby(string code, bool same) => Asked($"{code} {(same ? "same" : "different")}");
    public void SearchNearby(bool on) => Did.Add(on ? "search" : "search no more");

    public Task<bool> CancelJoin()
    {
        Did.Add("cancel");
        return Task.FromResult(Cancels);
    }

    public Task<bool> Reconnect()
    {
        Did.Add("reconnect");
        return Task.FromResult(Cancels);
    }
}

/// <summary>The follow step's rules (the Mac's InviteConfirmTests, NearbyPairing and FollowScanTests).</summary>
public class FollowModelTests
{
    static FollowModel Model(FakeFollow app) => new(app, "Test PC", (_, _) => Task.CompletedTask);

    /// <summary>A link opened on this PC shows who invites, and never follows by itself.</summary>
    [Fact]
    public Task AnOpenedLinkNeverFollowsByItself() => MainThread.Run(async () =>
    {
        var app = new FakeFollow();
        var m = Model(app);
        await m.Open(FakeFollow.Link32);
        Assert.Equal([$"look up {FakeFollow.Link32}"], app.Did);
        Assert.Equal(FakeFollow.Marta, m.Invite);
        // Cancel: nothing was sent, and the opened link leaves the field
        m.CancelInvite();
        Assert.Equal((null, ""), (m.Invite, m.LinkText));
        await m.ConfirmInvite(m.Invite ?? FakeFollow.Marta, null);
        Assert.Single(app.Did);
    });

    [Fact]
    public Task FollowAsksWithTheNameChosen() => MainThread.Run(async () =>
    {
        var app = new FakeFollow();
        var m = Model(app);
        m.Type($"  {FakeFollow.Link32}\n");
        await m.LookUp();
        Assert.Equal("Test PC", m.Draft.Name);
        // without a name nobody is asked
        m.Draft.Type("  ");
        await m.ConfirmInvite(m.Invite ?? FakeFollow.Marta, null);
        Assert.NotNull(m.Invite);
        m.Draft.Type("Kitchen PC");
        await m.ConfirmInvite(m.Invite ?? FakeFollow.Marta, null);
        Assert.Equal([$"look up {FakeFollow.Link32}", "join as Kitchen PC"], app.Did);
        // the link is used: it doesn't stay in sight
        Assert.Equal((null, ""), (m.Invite, m.LinkText));
    });

    /// <summary>The logic holds a history that nobody was asked about: nothing was sent, the invite is there again, and its
    /// <i>Follow</i> asks.</summary>
    [Fact]
    public Task AHistoryNobodyWasAskedAbout() => MainThread.Run(async () =>
    {
        var app = new FakeFollow();
        var m = Model(app);
        await m.Open(FakeFollow.Link32);
        app.Fails = FollowFailure.Whose;
        await m.ConfirmInvite(m.Invite ?? FakeFollow.Marta, null);
        Assert.Equal((FakeFollow.Marta, true, FakeFollow.Link32), (m.Invite, m.MustSayWhose, m.LinkText));
        app.Fails = null;
        await m.ConfirmInvite(m.Invite!, same: false);
        Assert.Equal((null, false, null), (m.Invite, m.MustSayWhose, m.Failure));
        Assert.Equal(["join as Test PC", "join as Test PC, someone else"], app.Did.Skip(1));
    });

    [Fact]
    public Task WhatIsNoInviteStaysOnThisPC() => MainThread.Run(async () =>
    {
        var app = new FakeFollow();
        var m = Model(app);
        foreach (var text in new[]
        {
            "", "hello", "https://example.com/join#AAECAwQFBgcICQoLDA0ODxAREhMUFRYX", "sukrara:join#short",
            FakeFollow.Link32 + "x", "sukrara:join#AAECAwQFBgcICQoLDA0ODxAREhMUFR Y",
        })
        {
            m.Type(text);
            await m.LookUp();
            Assert.Equal(FollowFailure.InvalidLink, m.Failure);
        }
        await m.Read(null);
        Assert.Equal(FollowFailure.NoQRCode, m.Failure);
        Assert.Empty(app.Did);
    });

    /// <summary>A pasted link stays after <i>Cancel</i> and after an error, to try it again.</summary>
    [Fact]
    public Task APastedLinkStays() => MainThread.Run(async () =>
    {
        var app = new FakeFollow { Fails = FollowFailure.Expired };
        var m = Model(app);
        m.Type(FakeFollow.Link32);
        await m.LookUp();
        Assert.Equal((null, FollowFailure.Expired, FakeFollow.Link32), (m.Invite, m.Failure, m.LinkText));
        app.Fails = null;
        await m.LookUp();
        Assert.Null(m.Failure);
        m.CancelInvite();
        Assert.Equal(FakeFollow.Link32, m.LinkText);
    });

    /// <summary>The answer to a lookup that was called off, or that another link took the place of, is nobody's: only the last
    /// link's inviter is ever shown.</summary>
    [Fact]
    public Task AnAnswerCalledOffIsNobodys() => MainThread.Run(async () =>
    {
        var first = new TaskCompletionSource();
        var app = new FakeFollow { Hold = first };
        var m = Model(app);
        var one = m.Open(FakeFollow.Link32);
        Assert.True(m.LookingUp);
        // the logic says so too meanwhile
        app.Link = new LinkState.Joining();
        m.Update();
        (app.Hold, app.Fails) = (null, FollowFailure.Used);
        await m.Open(FakeFollow.Link32);
        Assert.Equal((null, FollowFailure.Used), (m.Invite, m.Failure));
        app.Fails = null;
        first.SetResult();
        await one;
        Assert.Equal((null, FollowFailure.Used, false), (m.Invite, m.Failure, m.LookingUp));

        app.Link = new LinkState.NotFollowing();
        app.Hold = new TaskCompletionSource();
        var off = m.Open(FakeFollow.Link32);
        await m.Cancel();
        app.Hold.SetResult();
        await off;
        Assert.Equal((null, null, false), (m.Invite, m.Failure, m.LookingUp));
        Assert.Equal("cancel", app.Did[^1]);
    });

    /// <summary>Whoever follows or waits keeps it: another link changes nothing.</summary>
    [Fact]
    public Task ALinkWhileFollowingChangesNothing() => MainThread.Run(async () =>
    {
        foreach (var link in new LinkState[]
        {
            new LinkState.Following("Ana", true), new LinkState.Requested("4821", "Ana", null), new LinkState.Joining(),
        })
        {
            var app = new FakeFollow { Link = link };
            var m = Model(app);
            await m.Open(FakeFollow.Link32);
            Assert.Equal((FollowFailure.AlreadyFollowing, false), (m.Failure, m.CanFollow));
            Assert.Empty(app.Did);
        }
        // one that ended is no follow any more
        var again = new FakeFollow { Link = new LinkState.Revoked() };
        var after = Model(again);
        await after.Open(FakeFollow.Link32);
        Assert.NotNull(after.Invite);
    });

    /// <summary>A link that starts Sukrara comes before the logic can look it up: it waits, and <i>Cancel</i> forgets it.
    /// </summary>
    [Fact]
    public Task ALinkThatStartsSukraraWaits() => MainThread.Run(async () =>
    {
        var app = new FakeFollow { CantFollow = "Starting…" };
        var m = Model(app);
        await m.Open(FakeFollow.Link32);
        Assert.Equal((true, null), (m.LookingUp, m.Failure));
        m.Update();
        Assert.Empty(app.Did);
        app.CantFollow = null;
        m.Update();
        await MainThread.Until(() => m.Invite != null);
        Assert.Equal([$"look up {FakeFollow.Link32}"], app.Did);

        var other = new FakeFollow { CantFollow = "Starting…" };
        var off = Model(other);
        await off.Open(FakeFollow.Link32);
        await off.Cancel();
        other.CantFollow = null;
        off.Update();
        await Task.Yield();
        Assert.Empty(other.Did);
    });

    /// <summary>A request that couldn't be taken back is said: the wearer can still allow it.</summary>
    [Fact]
    public Task ACancelThatDidntHappenIsSaid() => MainThread.Run(async () =>
    {
        var app = new FakeFollow { Link = new LinkState.Requested("4821", "Ana", null), Cancels = false };
        var m = Model(app);
        await m.Cancel();
        Assert.Equal(FollowFailure.NotCancelled, m.Failure);
        app.Cancels = true;
        await m.Cancel();
        Assert.Null(m.Failure);
    });

    /// <summary>Phones nearby are looked for only while the step is on screen and nobody is followed; one put off doesn't come
    /// back, another one does.</summary>
    [Fact]
    public Task PhonesNearby() => MainThread.Run(async () =>
    {
        var app = new FakeFollow();
        var m = Model(app);
        m.Update();
        Assert.Empty(app.Did);
        m.OnScreen(true);
        app.Nearby = [new("1", "Marta", null, null), new("2", "Joan", null, NearbyUpdate.Wearer)];
        m.Update();
        Assert.Equal("Marta", m.Nearby?.Wearer);
        m.PutOff(m.Nearby!);
        m.Update();
        Assert.Equal("Joan", m.Nearby?.Wearer);
        // of another version: there is nothing to ask
        await m.AskNearby(m.Nearby!, null);
        Assert.Equal(["search"], app.Did);
        app.Nearby = [new("3", "Marta", null, null)];
        m.Update();
        await m.AskNearby(m.Nearby!, null);
        app.Link = new LinkState.Requested("", "Marta", new LinkState.PairingCheck("482913", false));
        m.Update();
        Assert.Equal(["search", "join 3 as Test PC", "search no more"], app.Did);
        Assert.Null(m.Nearby);
    });

    /// <summary>The codes: what is answered is about the one on screen, once, and different ones say that nothing was shared.
    /// </summary>
    [Fact]
    public Task ComparingTheCodes() => MainThread.Run(async () =>
    {
        var app = new FakeFollow
        {
            Link = new LinkState.Requested("", "Marta", new LinkState.PairingCheck("482913", false)),
            Hold = new TaskCompletionSource(),
        };
        var m = Model(app);
        var first = m.ConfirmNearby("482913", same: true);
        await m.ConfirmNearby("482913", same: false);
        app.Hold.SetResult();
        await first;
        Assert.Equal(["482913 same"], app.Did);
        Assert.Null(m.Failure);
        await m.ConfirmNearby("482913", same: false);
        Assert.Equal(FollowFailure.CodesDiffered, m.Failure);
        // it didn't arrive: then it isn't said that nothing was shared
        app.Fails = FollowFailure.Unanswered;
        await m.ConfirmNearby("482913", same: false);
        Assert.Equal(FollowFailure.Unanswered, m.Failure);
    });

    // MARK: the scanner's way in and out (FollowScanTests)

    [Fact]
    public Task ScanningEndsInWhoInvites() => MainThread.Run(async () =>
    {
        var (app, camera) = (new FakeFollow(), new FakeCamera());
        var m = Model(app);
        m.MakeCamera = () => camera;
        m.StartScanning();
        m.Scanner!.Appear();
        Assert.True(camera.Running);
        m.StopScanning();
        Assert.Equal((null, false), (m.Scanner, camera.Running));

        m.StartScanning();
        m.Scanner!.Appear();
        camera.Sees("https://example.com/menu");
        Assert.True(m.Scanner.WrongCode);
        camera.Sees("https://example.com/menu", FakeFollow.Link32);
        await MainThread.Until(() => m.Invite != null);
        Assert.Equal((null, false, FakeFollow.Link32), (m.Scanner, camera.Running, m.LinkText));
        Assert.Equal([$"look up {FakeFollow.Link32}"], app.Did);
        // with an invite shown there is nothing to scan
        m.StartScanning();
        Assert.Null(m.Scanner);
    });

    /// <summary>Leaving the page, a link opened, or a follow that begins turn the camera off.</summary>
    [Fact]
    public Task TheCameraGoesOffWithThePage() => MainThread.Run(async () =>
    {
        foreach (var leave in new Func<FollowModel, FakeFollow, Task>[]
        {
            (m, _) => { m.OnScreen(false); return Task.CompletedTask; },
            (m, _) => m.Open(FakeFollow.Link32),
            (m, app) => { app.Link = new LinkState.Following("Ana", false); m.Update(); return Task.CompletedTask; },
        })
        {
            var (app, camera) = (new FakeFollow(), new FakeCamera());
            var m = Model(app);
            m.MakeCamera = () => camera;
            m.OnScreen(true);
            m.StartScanning();
            m.Scanner!.Appear();
            await leave(m, app);
            Assert.Equal((null, false), (m.Scanner, camera.Running));
        }
    });

    [Fact]
    public Task AScanCancelledLooksNothingUp() => MainThread.Run(async () =>
    {
        var (app, camera, hold) = (new FakeFollow(), new FakeCamera(), new TaskCompletionSource());
        var m = new FollowModel(app, "Test PC", (_, _) => hold.Task) { MakeCamera = () => camera };
        m.StartScanning();
        m.Scanner!.Appear();
        camera.Sees(FakeFollow.Link32);
        await Task.Yield();
        m.StopScanning();
        hold.SetResult();
        await Task.Delay(20);
        Assert.Empty(app.Did);
    });
}
