// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The sources over the real pipe (docs/67 <c>sources</c> and what is asked of them): each message as it is sent, and
/// what the logic says of it.</summary>
public sealed class LogicSourceTests
{
    static Task With(string script, Func<LogicRig, Task> test) => LogicRig.Run(LogicRig.Works + "\n" + script, async rig =>
    {
        await rig.IsReady();
        await test(rig);
    });

    /// <summary>Says a state that tells the test the messages before it came as the script waits for them.</summary>
    const string Came = """say {"m":"damaged","what":"readings"}""";

    static Task Came_(LogicRig rig) => MainThread.Until(() => rig.Model.Damaged != null);

    /// <summary>Each question with every field it has, one after the other.</summary>
    [Fact]
    public Task EachQuestionIsSentWhole() => With($$"""
        on signIn {"kind":"libreLinkUp","account":"ana@example.com","password":"made-up","region":null,"redirectedTo":null}
        on signIn {"kind":"dexcomShare","account":"ana","password":"made-up","region":"ous","redirectedTo":null}
        on signIn {"kind":"miniMed","account":null,"password":null,"region":null,"redirectedTo":"app:/x?code=made-up"}
        on cancelSignIn {"kind":"miniMed"}
        on patient {"kind":"libreLinkUp","id":"p2","same":false}
        on patient {"kind":"dexcomShare","id":null,"same":null}
        on site {"kind":"nightscout","url":"https://a.example","token":"made-up","treatments":true,"same":null}
        on site {"url":"https://b.example","token":null,"treatments":false,"same":true}
        on site {"kind":"lanJuggluco","url":"192.168.1.23","token":"","treatments":false,"same":null}
        on look {"kind":"lanJuggluco"}
        on patient {"kind":"lanJuggluco","id":"192.168.1.42","same":true}
        on bringBack {"kind":"nightscout","on":true}
        on retry {"kind":"medtrum"}
        on signOut {"kind":"medtrum"}
        on deleteKept {"id":"k1"}
        on choose {"person":"yours","kind":"nightscout","same":true}
        on choose {"person":"theirs","kind":"sukrara","same":null}
        {{Came}}
        """, async rig =>
    {
        AppModel m = rig.Model;
        SourceAnswer[] went =
        [
            await m.SignIn(SourceKind.LibreLinkUp, new("ana@example.com", "made-up")),
            await m.SignIn(SourceKind.DexcomShare, new("ana", "made-up", "ous")),
            await m.SignIn(SourceKind.MiniMed, new("", "") { RedirectedTo = "app:/x?code=made-up" }),
            await m.CancelSignIn(SourceKind.MiniMed),
            await m.Pick(SourceKind.LibreLinkUp, "p2", same: false),
            await m.Pick(SourceKind.DexcomShare, null, same: null),
            await m.UseSite(SourceKind.Nightscout, "https://a.example", "made-up", treatments: true, same: null),
            await m.UseSite(SourceKind.Nightscout, "https://b.example", null, treatments: false, same: true),
            await m.UseSite(SourceKind.LanJuggluco, "192.168.1.23", "", treatments: false, same: null),
            await m.LookAround(SourceKind.LanJuggluco),
            await m.Pick(SourceKind.LanJuggluco, "192.168.1.42", same: true),
            await m.BringBack(SourceKind.Nightscout, on: true),
            await m.Retry(PumpSystem.Medtrum),
            await m.SignOut(PumpSystem.Medtrum),
            await m.DeleteKept("k1"),
            await m.Choose(SourceKind.Nightscout, same: true),
            await m.Choose(SourceKind.Sukrara, same: null),
        ];
        Assert.All(went, a => Assert.True(a.Done));
        await Came_(rig);
    });

    [Fact]
    public Task ItSaysWhyNot() => With("""
        refuse signIn refused
        refuse choose whose
        refuse patient not_stored
        refuse signInPage noRegion
        """, async rig =>
    {
        AppModel m = rig.Model;
        await MainThread.Until(() => m.Sources.Count > 0);
        Assert.Equal(SourceRefusal.Refused, (await m.SignIn(SourceKind.LibreLinkUp, new("a", "b"))).Why);
        Assert.Equal(SourceRefusal.Whose, (await m.Choose(SourceKind.Nightscout, same: false)).Why);
        // a word no page has something of its own to say about
        Assert.Equal(SourceRefusal.Failed, (await m.Pick(SourceKind.LibreLinkUp, "p1", null)).Why);
        Assert.Equal((null, SourceRefusal.NoRegion), await PageOf(m));
    });

    static async Task<(SignInPage?, SourceRefusal?)> PageOf(AppModel m) =>
        await m.PageToSignIn(SourceKind.MiniMed, "ES") is var (page, answer) ? (page, answer.Why) : default;

    [Fact]
    public Task ThePageToSignInOn() => With("""
        reply signInPage {"url":"https://made-up.example.com/authorize","redirect":"made-up-app:/callback"}
        """, async rig =>
    {
        await Task.Delay(100);
        var (page, answer) = await rig.Model.PageToSignIn(SourceKind.MiniMed, "ES");
        Assert.True(answer.Done);
        Assert.Equal(new SignInPage("https://made-up.example.com/authorize", "made-up-app:/callback"), page);
    });

    /// <summary>Every field of <c>sources</c> as the pages read it; a source this version doesn't know costs none of the
    /// others, and one the logic leaves out is one it can't read.</summary>
    [Fact]
    public Task WhatItSaysOfThem() => With("""
        say {"m":"sources","chosen":{"person":"yours","kind":"nightscout"},"list":[{"kind":"libreLinkUp","account":"ana@example.com","state":"maintenance","people":[{"id":"p1","name":"Ana"},{"id":"p2","name":null}],"last":1798135200,"reads":"p1","waits":{"id":"p2","name":"Bea","glucose":true,"other":true,"declined":true},"held":"p1","found":[{"address":"192.168.1.23","secret":true}],"trouble":"lost","until":1798135800,"ahead":{"start":1798192800,"end":1798196400},"region":null,"follows":true,"locked":{"account":"x","region":"us","until":1798136100},"token":true,"treatments":false,"readOnly":true,"fill":{"state":"running","to":1790000000}},{"kind":"nightscout"},{"kind":"another"}],"pumps":[{"kind":"medtrum","account":"made-up","reads":"u1"}],"kept":[{"id":"k1","kind":"dexcomShare","name":null,"at":1790000000},{"id":"k2","kind":"another","name":"Bea","at":1790000000}],"keepsApart":true}
        """, async rig =>
    {
        AppModel m = rig.Model;
        await MainThread.Until(() => m.Kept.Count > 0);
        static DateTimeOffset At(long t) => DateTimeOffset.FromUnixTimeSeconds(t);
        var a = m.Account(SourceKind.LibreLinkUp)!;
        Assert.Equal(("ana@example.com", SourceHealth.State.Maintenance, AccountTrouble.Lost), (a.Name, a.State, a.Trouble));
        Assert.Equal((At(1798135800), new MaintenanceWindow(At(1798192800), At(1798196400))), (a.Until, a.Ahead));
        Assert.Equal([new("p1", "Ana"), new SourcePerson("p2", "")], a.People);
        Assert.Equal(("p1", "Ana", "p1", new SourceWaits("p2", "Bea", true, true, Declined: true)), (a.Reads, a.ReadsName, a.Held, a.Waits));
        Assert.Equal((true, false, true, true), (a.Follows, a.Treatments, a.ReadOnly, a.Token));
        Assert.Equal(new LockedAccount("x", "us", At(1798136100)), a.Locked);
        Assert.Equal(new HistoryFill(FillStatus.Running, At(1790000000)), a.Fill);
        Assert.Equal([new FoundPhone("192.168.1.23", true)], a.Found);
        // listed and not set up (nobody has looked for phones); not listed
        Assert.Equal(new SourceAccount(SourceKind.Nightscout), m.Account(SourceKind.Nightscout));
        Assert.Null(m.Account(SourceKind.DexcomShare));
        Assert.True(m.Connected(SourceKind.LibreLinkUp));
        Assert.False(m.Connected(SourceKind.Nightscout));
        Assert.Equal(("made-up", "u1"), (m.Account(PumpSystem.Medtrum)!.Name, m.Account(PumpSystem.Medtrum)!.Reads));
        Assert.Equal([new("k1", SourceKind.DexcomShare, null, At(1790000000)), new KeptPerson("k2", null, "Bea", At(1790000000))], m.Kept);
        Assert.True(m.KeepsApart);
        Assert.Equal(SourceKind.Nightscout, m.SourceKind);
    });

    /// <summary>A logic that says nothing of histories apart deletes them, as far as this app knows; and another source chosen
    /// takes the start set by hand for the last one's sensor with it.</summary>
    [Fact]
    public Task WhatIsntSaidIsTheSafeSide() => With("""
        say {"m":"sources","chosen":{"person":"yours","kind":"nightscout"},"list":[{"kind":"nightscout","account":"https://a.example","state":"live"}]}
        """, async rig =>
    {
        AppModel m = rig.Model;
        rig.Settings.Set(1000.0, WindowsSettings.ManualStart);
        await MainThread.Until(() => m.SourceKind == SourceKind.Nightscout);
        Assert.False(m.KeepsApart);
        Assert.Empty(m.Kept);
        Assert.Null(m.Account(PumpSystem.Medtrum));
    });

    /// <summary>With the logic gone the accounts are still there to be read, and nothing says that glucose comes from
    /// them.</summary>
    [Fact]
    public Task AStoppedLogicSaysNothingOfHowTheyGo() => With("on opened\ndie 1", async rig =>
    {
        AppModel m = rig.Model;
        Assert.Equal(SourceHealth.State.Live, m.Account(SourceKind.LibreLinkUp)!.State);
        rig.Model.Opened();
        await rig.Is(LogicStanding.Stopped);
        Assert.Equal(("made-up@example.com", null), (m.Account(SourceKind.LibreLinkUp)!.Name, m.Account(SourceKind.LibreLinkUp)!.State));
        Assert.Equal(SourceRefusal.Failed, (await m.Choose(SourceKind.Nightscout, same: false)).Why);
    });
}
#endif
