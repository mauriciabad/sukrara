// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Signing in, out and choosing whose glucose, for each service (the windows' half of the Mac's
/// <c>AppModel…Tests</c>): what is asked of the logic, what the page says, and that nothing changes person or is deleted without
/// its question.</summary>
public sealed class SourceSignInTests
{
    const string Secret = "S3CRET";

    static Task On(Func<Task> test) => MainThread.Run(test);

    static SourceWorld At(SourceKind kind, SourceKind? running = null)
    {
        var w = new SourceWorld(running ?? kind);
        w.Model.Go(running == null || running == kind ? $"source/{kind.RawValue}" : $"source/connect_{kind.RawValue}");
        return w;
    }

    static readonly ValueList<SourcePerson> two = [new("p1", "Ana"), new("p2", "Bea")];

    // MARK: LibreLinkUp

    /// <summary>The email, the password, <i>Sign in</i>; the password goes into one message and is forgotten.</summary>
    [Fact]
    public Task LibreLinkUpSignsInOnce() => On(async () =>
    {
        var w = At(SourceKind.LibreLinkUp);
        w.Done = _ => w.Say(SourceKind.LibreLinkUp, a => a with
        {
            Name = "ana@example.com",
            People = [two[0]],
            Reads = "p1",
            State = SourceHealth.State.Connecting,
        });
        Assert.Equal("Type your email and password", w.Acts.Single(a => a.Title == "Sign in").Greyed?.Reason);
        w.Type("name", " ana@example.com ");
        w.TypeSecret("password", Secret);
        Assert.Equal(Secret, w.All.LibreLinkUp.Password.Text);
        w.Gate = new();
        w.Press("Sign in");
        await w.WasAsked(1);
        // on its way: said, not pressed twice, nothing typed over it
        Assert.Equal("One moment…", w.Acts.Single(a => a.Title == "Sign in").Greyed?.Reason);
        Assert.True(w.Row<StatusRow>("busy").Busy && w.Row<SecretRow>("password").Locked);
        w.Row<SecretRow>("password").Submit!();
        await w.Rest();
        w.Gate.SetResult();
        await w.Rest();
        Assert.Equal(["signIn libreLinkUp ana@example.com"], w.Asked);
        Assert.Equal([Secret], w.Secrets);
        Assert.True(w.All.LibreLinkUp.Password.IsEmpty);
        Assert.Equal("Connecting…", w.Row<StatusRow>("status").Title);
        Assert.Equal("ana@example.com", w.Row<TextRow>("Account").Value);
        Assert.Equal("Ana", w.Row<TextRow>("Person").Value);
    });

    /// <summary>What LibreLinkUp says is said in its words; a refused password in red, and typing takes it away.</summary>
    [Theory]
    [InlineData("refused", "LibreLinkUp refused this email or password")]
    [InlineData("terms", "LibreLinkUp needs you first")]
    [InlineData("rateLimited", "Too many attempts")]
    [InlineData("offline", "No internet")]
    [InlineData("unreachable", "No answer from LibreLinkUp")]
    [InlineData("stopped", "LibreLinkUp stopped answering Sukrara")]
    [InlineData("maintenance", "LibreView maintenance")]
    [InlineData("failed", "Sukrara couldn't sign in now: nothing has changed.")]
    public Task WhyLibreLinkUpDidntSignIn(string answer, string says) => On(async () =>
    {
        var why = SourceRefusal.FromRawValue(answer)!.Value;
        var w = At(SourceKind.LibreLinkUp);
        w.Answers = _ => why;
        w.Type("name", "ana@example.com");
        w.TypeSecret("password", Secret);
        w.Press("Sign in");
        await w.WasAsked(1);
        var said = w.Row<NoticeRow>("problem").Content;
        Assert.StartsWith(says, said.Title);
        Assert.Equal(why == SourceRefusal.Refused ? NoticeTone.Error : NoticeTone.Warning, said.Tone);
        w.TypeSecret("password", "another");
        Assert.DoesNotContain(w.Form.Rows, r => r.Id == "problem");
    });

    /// <summary>Several people: one is picked; and one that isn't whom this PC holds readings of is asked about, by
    /// name.</summary>
    [Fact]
    public Task WhoseGlucoseIsPickedAndAskedAbout() => On(async () =>
    {
        var w = At(SourceKind.LibreLinkUp, running: SourceKind.Nightscout);
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", People = two });
        Assert.Contains("This account follows several people.", w.Words);
        Assert.Equal("Pick one first", w.Acts.Single(a => a.Title == "Choose").Greyed?.Reason);
        w.Row<OptionsRow>("Whose glucose?").Pick(1);
        w.Press("Choose");
        await w.WasAsked(1);
        Assert.Equal(["patient libreLinkUp p2"], w.Asked);

        // in use, with Bea's readings here: Ana is another person
        w = At(SourceKind.LibreLinkUp);
        w.Say(SourceKind.LibreLinkUp, a => a with
        {
            Name = "ana@example.com",
            People = two,
            Reads = "p2",
            Held = "p2",
            State = SourceHealth.State.Live,
            Last = w.Clock,
        });
        var person = w.Row<PickerRow>("Person");
        Assert.Equal(1, person.Selected);
        person.Pick(0);
        var asked = Assert.Single(w.Questions);
        Assert.Equal("Read Ana's glucose?", asked.Title);
        Assert.Equal(
            "This PC then shows Ana's glucose and alerts on it instead of Bea's. Bea's readings and treatments stay here, apart, and come back if Bea is read again.",
            asked.Text);
        w.Answer("Cancel");
        await w.Rest();
        Assert.Empty(w.Asked);
        person.Pick(0);
        w.Answer("Read Ana's glucose");
        await w.WasAsked(1);
        Assert.Equal(["patient libreLinkUp p1 another"], w.Asked);
        // the same one again changes nobody: no question
        person.Pick(1);
        await w.WasAsked(2);
        Assert.Equal("patient libreLinkUp p2", w.Asked[^1]);
    });

    /// <summary>A logic that keeps no history apart deletes it: then the question says so, never that it stays.</summary>
    [Fact]
    public Task WhatIsDeletedIsSaid() => On(() =>
    {
        var w = At(SourceKind.LibreLinkUp);
        w.Apart = false;
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "x", People = two, Reads = "p2", Held = "p2" });
        w.Row<PickerRow>("Person").Pick(0);
        var asked = Assert.Single(w.Questions);
        Assert.Equal(
            "Bea's readings on this PC and the treatments logged here are deleted: two people's glucose never mix.", asked.Text);
        Assert.True(asked.Answers.Single().Destructive);
        Assert.DoesNotContain("stay here", asked.Text);
        return Task.CompletedTask;
    });

    /// <summary>A sign-in that finds somebody else reads nobody until the person says so, and the page keeps saying it.</summary>
    [Fact]
    public Task SomebodyElseFoundByASignInWaits() => On(async () =>
    {
        var w = At(SourceKind.LibreLinkUp);
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", People = [two[0]], Reads = "p1", Held = "p1" });
        w.Press("Change account…");
        Assert.Contains(w.Acts, a => a.Title == "Keep this account");
        w.Type("name", "bea@example.com");
        w.TypeSecret("password", Secret);
        w.Done = what =>
        {
            if (what.StartsWith("signIn", StringComparison.Ordinal))
                w.Say(SourceKind.LibreLinkUp, a => a with { Name = "bea@example.com", People = [two[1]], Waits = new("p2", "Bea", true, true) });
        };
        w.Press("Sign in");
        await w.WasAsked(1);
        Assert.Equal("Read Bea's glucose?", Assert.Single(w.Questions).Title);
        // nobody answered (the window was closed): still there
        w.Questions.Clear();
        Assert.Equal("Read Bea's glucose?", w.Row<NoticeRow>("waits").Title);
        w.Press("Answer…");
        w.Answer("Cancel");
        await w.WasAsked(2);
        Assert.Equal("patient libreLinkUp none", w.Asked[^1]);
        w.Press("Answer…");
        w.Answer("Read Bea's glucose");
        await w.WasAsked(3);
        Assert.Equal("patient libreLinkUp p2 another", w.Asked[^1]);
    });

    /// <summary><i>Change account</i> has its way back, <i>Sign in again</i> puts the cursor in the password, and leaving the page
    /// forgets what was typed.</summary>
    [Fact]
    public Task WhatIsTypedIsForgottenWithThePage() => On(() =>
    {
        var w = At(SourceKind.LibreLinkUp);
        w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", People = [two[0]], Reads = "p1", State = SourceHealth.State.Live, Last = w.Clock });
        w.Press("Change account…");
        Assert.Equal("ana@example.com", w.Row<FieldRow>("name").Text);
        w.TypeSecret("password", Secret);
        w.Press("Keep this account");
        Assert.True(w.All.LibreLinkUp.Password.IsEmpty);
        Assert.Equal("ana@example.com", w.Row<TextRow>("Account").Value);

        w.Press("Change account…");
        w.Type("name", "somebody");
        w.TypeSecret("password", Secret);
        w.Model.Back();
        Assert.True(w.All.LibreLinkUp.Password.IsEmpty);
        w.Model.Go("source/libreLinkUp");
        Assert.Equal("ana@example.com", w.Row<TextRow>("Account").Value);

        // refused later: the form, with the reason, the email it had and no way to an account that doesn't work
        w.Say(SourceKind.LibreLinkUp, a => a with { State = SourceHealth.State.SignedOut });
        Assert.Contains("LibreLinkUp refused the password. Sign in again.", w.Words);
        Assert.DoesNotContain(w.Acts, a => a.Title == "Keep this account");
        // the window closes over a password that was typed
        w.TypeSecret("password", Secret);
        w.All.Shown = null;
        Assert.True(w.All.LibreLinkUp.Password.IsEmpty);
        return Task.CompletedTask;
    });

    /// <summary>A password is in no text a form or a message says of itself.</summary>
    [Fact]
    public Task APasswordIsNeverWrittenDown() => On(() =>
    {
        var w = At(SourceKind.LibreLinkUp);
        w.Type("name", "ana@example.com");
        w.TypeSecret("password", Secret);
        Assert.DoesNotContain(Secret, w.Form.ToString());
        Assert.DoesNotContain(Secret, string.Join("\n", w.Form.Rows));
        Assert.DoesNotContain(Secret, new SignInWith("ana", Secret).ToString());
        Assert.DoesNotContain(Secret, new SignInEnd.At(Secret).ToString());
        Assert.DoesNotContain(Secret, new SignInPage(Secret, "").ToString());
        Assert.All(
            SettingsSpec.Settings.Where(s => s.Type != "secret"), s => Assert.DoesNotContain("assword", s.Id));
        return Task.CompletedTask;
    });

    /// <summary>Signing out is asked first, says what stops and what stays, and is one message.</summary>
    [Theory]
    [InlineData(SourceKind.LibreLinkUp, "Sign out of LibreLinkUp…")]
    [InlineData(SourceKind.DexcomShare, "Sign out of Dexcom Share…")]
    [InlineData(SourceKind.MiniMed, "Sign out of CareLink…")]
    public Task SigningOutIsAskedFirst(SourceKind kind, string button) => On(async () =>
    {
        var w = At(kind);
        Assert.DoesNotContain(w.Acts, a => a.Title == button);
        w.Say(kind, a => a with { Name = "made-up", Reads = "p1", State = SourceHealth.State.Live, Last = w.Clock });
        w.Press(button);
        Assert.Contains("gets no glucose until you sign in again", w.Questions.Single().Text);
        Assert.Contains("The readings already here stay.", w.Questions.Single().Text);
        await w.Rest();
        Assert.Empty(w.Asked);
        w.Answer("Sign out");
        await w.WasAsked(1);
        Assert.Equal([$"signOut {kind.RawValue}"], w.Asked);
    });

    // MARK: how each goes

    static IEnumerable<(SourceKind Kind, Func<SourceAccount, DateTimeOffset, SourceStatus> Of)> Statuses =>
    [
        (SourceKind.LibreLinkUp, (a, t) => LibreLinkUpStatus.Of(a, t)),
        (SourceKind.DexcomShare, (a, t) => DexcomShareStatus.Of(a, t)),
        (SourceKind.Nightscout, (a, t) => NightscoutStatus.Of(a, t)),
        (SourceKind.MiniMed, (a, t) => CareLinkStatus.Of(a, t)),
    ];

    /// <summary>A pump that was said to be someone else's isn't read: never "no pump data", which would send the person to look
    /// for a fault.</summary>
    [Theory, InlineData(false, "Not read"), InlineData(null, "no pump data"), InlineData(true, "no pump data")]
    public void SomeoneElsesPumpIsSaidNotToBeRead(bool? said, string words)
    {
        var noon = new DateTimeOffset(2026, 12, 25, 12, 0, 0, TimeSpan.Zero);
        var account = new SourceAccount(PumpSystem.Medtrum) { Name = "x", State = SourceHealth.State.Live };
        Assert.Contains(words, EasyViewStatus.Of(account, noon, new AccountPump("easyview:1", Shown: "p1", Said: said)).Text);
    }

    /// <summary>Every state a source can be in has its words and what helps, never an error of this app; what waits by itself
    /// offers nothing to press.</summary>
    [Fact]
    public void EveryStateHasItsWords()
    {
        var now = new DateTimeOffset(2026, 12, 24, 12, 0, 0, TimeSpan.Zero);
        foreach (var (kind, of) in Statuses)
        {
            var account = new SourceAccount(kind) { Name = "https://made-up.example.com", Last = now.AddMinutes(-20) };
            foreach (var state in SourceHealth.State.AllCases)
            {
                var status = of(account with { State = state }, now);
                Assert.False(string.IsNullOrWhiteSpace(status.Text));
                Assert.NotEmpty(status.Symbol);
                var fix = state switch
                {
                    SourceHealth.State.SignedOut => SourceFix.SignIn,
                    SourceHealth.State.NoNewReadings or SourceHealth.State.Unreachable or SourceHealth.State.Stopped => SourceFix.TryAgain,
                    SourceHealth.State.Connecting or SourceHealth.State.Live or SourceHealth.State.Late or SourceHealth.State.Offline
                        or SourceHealth.State.RateLimited or SourceHealth.State.WarmingUp => SourceFix.None,
                    _ => status.Fix,
                };
                Assert.Equal(fix, status.Fix);
            }
            Assert.Equal(
                SourceFix.SignIn, of(account with { State = SourceHealth.State.Live, Trouble = AccountTrouble.Lost }, now).Fix);
            Assert.StartsWith(
                "Windows doesn't give back", of(account with { Trouble = AccountTrouble.Unreadable }, now).Text);
        }
        var llu = new SourceAccount(SourceKind.LibreLinkUp) { Name = "x", State = SourceHealth.State.Maintenance, Until = now.AddHours(1) };
        Assert.Equal(SourceFix.None, LibreLinkUpStatus.Of(llu, now).Fix);
        Assert.Contains($"until {Clock.Time(now.AddHours(1))}", LibreLinkUpStatus.Of(llu, now).Text);
        var gone = llu with { State = SourceHealth.State.NotShared, Reads = "p9", People = two };
        Assert.Equal(SourceFix.PickAgain, LibreLinkUpStatus.Of(gone, now).Fix);
        // the page of outages only where nothing else is known
        Assert.NotNull(DexcomShareStatus.Of(llu with { State = SourceHealth.State.Unreachable }, now).Page);
        Assert.Null(DexcomShareStatus.Of(llu with { State = SourceHealth.State.Offline }, now).Page);
    }

    [Fact]
    public Task TryingAgainAsksTheSource() => On(async () =>
    {
        var w = At(SourceKind.LibreLinkUp);
        w.Say(SourceKind.LibreLinkUp, a => a with
        {
            Name = "x",
            People = [two[0]],
            Reads = "p1",
            State = SourceHealth.State.NoNewReadings,
            Last = w.Clock.AddHours(-2),
            Ahead = new(w.Clock.AddHours(5), w.Clock.AddHours(6)),
        });
        Assert.Contains("Nothing new from LibreLinkUp: its last reading was 2 h ago.", w.Words);
        Assert.Contains("LibreView maintenance today", w.Words);
        w.Press("Try again");
        await w.WasAsked(1);
        Assert.Equal(["retry libreLinkUp"], w.Asked);
        // nobody shares: what to do, and the same way on
        w.Say(SourceKind.LibreLinkUp, a => a with { People = [], Reads = null, State = SourceHealth.State.NotShared });
        Assert.Contains("No one shares glucose with this account yet.", w.Words);
        w.Press("Try again");
        await w.WasAsked(2);
    });

    // MARK: Dexcom Share

    /// <summary>Another account is taken only once somebody said whose it is, and <i>Keep this account</i> forgets it.</summary>
    [Fact]
    public Task AnotherDexcomAccountIsAskedAbout() => On(async () =>
    {
        var w = At(SourceKind.DexcomShare);
        w.Say(SourceKind.DexcomShare, a => a with { Name = "ana", Region = "ous", Reads = "ous:1", Held = "ous:1", State = SourceHealth.State.Live, Last = w.Clock });
        w.Settings.Set(1000.0, WindowsSettings.ManualStart);
        w.Press("Change account…");
        w.Row<PickerRow>("country").Pick(0);
        w.Type("name", "bea");
        w.TypeSecret("password", Secret);
        w.Done = what =>
        {
            if (what.StartsWith("signIn", StringComparison.Ordinal))
                w.Say(SourceKind.DexcomShare, a => a with { Waits = new("us:2", "bea", Glucose: true, Other: true) });
        };
        w.Press("Sign in");
        await w.WasAsked(1);
        Assert.Equal("signIn dexcomShare bea us", w.Asked[0]);
        Assert.Contains("came from another Dexcom account", w.Questions.Single().Text);
        w.Answer("Same person");
        await w.WasAsked(2);
        Assert.Equal("patient dexcomShare us:2 same", w.Asked[^1]);
        Assert.Equal(1000, w.Settings.Value(WindowsSettings.ManualStart));

        w.Press("Answer…");
        w.Answer("Someone else");
        await w.WasAsked(3);
        Assert.Equal("patient dexcomShare us:2 another", w.Asked[^1]);
        // somebody else's sensor started some other time
        Assert.Equal(0, w.Settings.Value(WindowsSettings.ManualStart));

        w.Press("Keep this account");
        await w.WasAsked(4);
        Assert.Equal("patient dexcomShare none", w.Asked[^1]);
    });

    [Fact]
    public Task ADexcomAccountWithoutGlucoseHasItsWaysOut() => On(async () =>
    {
        var w = At(SourceKind.DexcomShare);
        w.Say(SourceKind.DexcomShare, a => a with { Name = "ana", Waits = new("ous:1", "ana", Glucose: false, Other: false) });
        Assert.Contains("Signed in, but no glucose yet", w.Words);
        Assert.Contains("Connections › Share is on with at least one follower", w.Words);
        // glucose came meanwhile: it is read without another click
        w.Done = _ => w.Say(SourceKind.DexcomShare, a => a.Waits is { } waits ? a with { Waits = waits with { Glucose = true } } : a);
        w.Press("Try again");
        await w.WasAsked(2);
        Assert.Equal(["retry dexcomShare", "patient dexcomShare ous:1"], w.Asked);
        w.Say(SourceKind.DexcomShare, a => a with { Waits = new("ous:1", "ana", Glucose: false, Other: false) });
        w.Press("Use it anyway");
        await w.WasAsked(3);
        Assert.Equal("patient dexcomShare ous:1", w.Asked[^1]);
    });

    /// <summary>A locked account can't be tried before its time, by Enter neither: each try makes it longer. A second refusal
    /// warns of it.</summary>
    [Fact]
    public Task ALockedDexcomAccountWaits() => On(async () =>
    {
        var w = At(SourceKind.DexcomShare);
        w.Answers = _ => SourceRefusal.Refused;
        w.Type("name", "ana");
        w.TypeSecret("password", Secret);
        w.Press("Sign in");
        await w.WasAsked(1);
        Assert.DoesNotContain("More wrong tries lock the account", w.Words);
        w.TypeSecret("password", "x");
        w.Press("Sign in");
        await w.WasAsked(2);
        Assert.Contains("More wrong tries lock the account", w.Words);

        w.Answers = _ => SourceRefusal.Locked;
        w.TypeSecret("password", "y");
        w.Press("Sign in");
        await w.WasAsked(3);
        w.Say(SourceKind.DexcomShare, a => a with { Locked = new("ANA", w.All.DexcomShare.Region.RawValue, w.Clock.AddMinutes(10)) });
        Assert.Equal($"Wait until {Clock.Time(w.Clock.AddMinutes(10))}", w.Acts.Single(a => a.Title == "Sign in").Greyed?.Reason);
        Assert.Contains("Dexcom locked this account", w.Words);
        w.Row<SecretRow>("password").Submit!();
        await w.Rest();
        Assert.Equal(3, w.Asked.Count);
        // another name isn't locked, and the lock ends by itself
        w.Type("name", "bea");
        Assert.Null(w.Acts.Single(a => a.Title == "Sign in").Greyed);
        w.Type("name", "ana");
        w.Clock = w.Clock.AddMinutes(11);
        Assert.Null(w.Acts.Single(a => a.Title == "Sign in").Greyed);
    });

    /// <summary><i>Cancel</i> while it signs in: the fields stay, and the answer that comes late changes nothing.</summary>
    [Fact]
    public Task ACancelledSignInAnswersToNobody() => On(async () =>
    {
        var w = At(SourceKind.DexcomShare);
        w.Answers = _ => SourceRefusal.Refused;
        w.Gate = new();
        w.Type("name", "ana");
        w.TypeSecret("password", Secret);
        w.Press("Sign in");
        await w.WasAsked(1);
        w.Press("Cancel");
        Assert.Equal("ana", w.Row<FieldRow>("name").Text);
        w.Gate.SetResult();
        await w.Rest();
        Assert.DoesNotContain(w.Form.Rows, r => r.Id == "problem");
        Assert.Null(w.Acts.Single(a => a.Title == "Sign in").Greyed);
    });

    /// <summary>After <i>Cancel</i> nothing takes over, whatever answer comes: another person's glucose and alerts could replace
    /// theirs without a question.</summary>
    [Fact]
    public Task AfterCancelNothingTakesOver() => On(async () =>
    {
        var w = At(SourceKind.LibreLinkUp, running: SourceKind.Nightscout);
        w.Gate = new();
        w.Done = what =>
        {
            if (what.StartsWith("signIn", StringComparison.Ordinal))
                w.Say(SourceKind.LibreLinkUp, a => a with { Name = "bea@example.com", People = [two[1]], Reads = "p2", State = SourceHealth.State.Live });
        };
        w.Type("name", "bea@example.com");
        w.TypeSecret("password", Secret);
        w.Press("Sign in");
        await w.WasAsked(1);
        w.Press("Cancel");
        w.Gate.SetResult();
        await w.Rest();
        await w.Rest();
        Assert.DoesNotContain(w.Asked, a => a.StartsWith("choose", StringComparison.Ordinal));
        Assert.Equal(SourceKind.Nightscout, w.SourceKind);
        Assert.Equal(["signIn libreLinkUp bea@example.com", "cancelSignIn libreLinkUp"], w.Asked);
    });

    /// <summary>A logic that can't take a try back, and it went through: without an account before it is signed out again, else the
    /// page says that the account changed. A new try after it isn't touched.</summary>
    [Theory, InlineData(false), InlineData(true)]
    public Task ACancelledSignInThatWentThrough(bool had) => On(async () =>
    {
        var w = At(SourceKind.LibreLinkUp, running: SourceKind.Nightscout);
        w.TakesBack = false;
        if (had)
        {
            w.Say(SourceKind.LibreLinkUp, a => a with { Name = "ana@example.com", People = two });
            w.Press("Change account");
        }
        w.Gate = new();
        w.Done = what =>
        {
            if (what.StartsWith("signIn", StringComparison.Ordinal))
                w.Say(SourceKind.LibreLinkUp, a => a with { Name = "bea@example.com", People = [two[1]], Reads = "p2" });
        };
        w.Type("name", "bea@example.com");
        w.TypeSecret("password", Secret);
        w.Press("Sign in");
        await w.WasAsked(1);
        w.Press("Cancel");
        w.Gate.SetResult();
        await w.WasAsked(had ? 2 : 3);
        Assert.Equal(had ? "cancelSignIn libreLinkUp" : "signOut libreLinkUp", w.Asked[^1]);
        Assert.Equal(
            had, w.Words.Contains("It had already signed in: the account is now bea@example.com.", StringComparison.Ordinal));
        Assert.Equal(SourceKind.Nightscout, w.SourceKind);
        // chosen again on purpose, it takes over
        if (!had) return;
        w.All.PickSource(SourceKind.LibreLinkUp);
        await w.WasAsked(3);
        Assert.Equal("choose libreLinkUp", w.Asked[^1]);
    });

    /// <summary>Signing in anew right after a <i>Cancel</i>: the cancelled try ends first, so its account is never taken for the new
    /// one's, also when the new one is refused.</summary>
    [Fact]
    public Task ANewTryWaitsForTheCancelledOne() => On(async () =>
    {
        var w = At(SourceKind.LibreLinkUp, running: SourceKind.Nightscout);
        w.TakesBack = false;
        w.Gate = new();
        w.Done = what => w.Say(SourceKind.LibreLinkUp, a => what.StartsWith("signIn", StringComparison.Ordinal)
            ? a with { Name = "bea@example.com", Reads = "p2" } : a with { Name = null, Reads = null });
        w.Answers = what => what.EndsWith("ana@example.com", StringComparison.Ordinal) ? SourceRefusal.Refused : SourceAnswer.Ok;
        w.Type("name", "bea@example.com");
        w.TypeSecret("password", Secret);
        w.Press("Sign in");
        await w.WasAsked(1);
        w.Press("Cancel");
        w.Type("name", "ana@example.com");
        w.Press("Sign in");
        await w.Rest();
        Assert.Equal(["signIn libreLinkUp bea@example.com", "cancelSignIn libreLinkUp"], w.Asked);
        w.Gate.SetResult();
        await w.WasAsked(4);
        Assert.Equal(["signOut libreLinkUp", "signIn libreLinkUp ana@example.com"], w.Asked[2..]);
        Assert.Contains("LibreLinkUp refused this email or password", w.Words);
        Assert.Equal(SourceKind.Nightscout, w.SourceKind);
    });

    // MARK: Nightscout

    /// <summary>The start set by hand goes only with a site that was accepted: one that doesn't answer changes nothing.</summary>
    [Fact]
    public Task ASiteThatDoesntAnswerErasesNothing() => On(async () =>
    {
        var w = At(SourceKind.Nightscout);
        w.Say(SourceKind.Nightscout, a => a with { Name = "https://a.example", Reads = "https://a.example", Held = "https://a.example" });
        w.Settings.Set(1000.0, WindowsSettings.ManualStart);
        w.Answers = _ => SourceRefusal.Unreachable;
        w.Type("address", "https://b.example");
        w.Press("Connect");
        w.Answer("Someone else");
        await w.WasAsked(1);
        Assert.Equal(1000, w.Settings.Value(WindowsSettings.ManualStart));
        // the same for a Dexcom account
        w = At(SourceKind.DexcomShare);
        w.Say(SourceKind.DexcomShare, a => a with { Name = "ana", Reads = "ous:1", Held = "ous:1", Waits = new("us:2", "bea", true, true) });
        w.Settings.Set(1000.0, WindowsSettings.ManualStart);
        w.Answers = _ => SourceRefusal.Failed;
        w.Press("Answer…");
        w.Answer("Someone else");
        await w.WasAsked(1);
        Assert.Equal(1000, w.Settings.Value(WindowsSettings.ManualStart));
    });

    [Fact]
    public Task ANightscoutSiteIsCheckedConnectedAndMoved() => On(async () =>
    {
        var w = At(SourceKind.Nightscout);
        w.Type("address", "http://ana.example.com");
        w.Press("Connect");
        Assert.Contains("Use https://", w.Row<NoticeRow>("problem").Title);
        w.Type("address", "not a site");
        w.Press("Connect");
        Assert.Equal("Not a web address", w.Row<NoticeRow>("problem").Title);
        // a pasted address with its token fills both
        w.Type("address", $"https://Ana.example.com/?token={Secret}");
        Assert.Equal("https://ana.example.com", w.Row<FieldRow>("address").Text);
        Assert.DoesNotContain(Secret, w.Form.ToString());
        // typed key by key, the token isn't cut at its first one
        var typed = $"https://ana.example.com/?token={Secret}";
        w.Type("address", "");
        w.All.Nightscout.Token.Forget();
        foreach (var end in Enumerable.Range(1, typed.Length)) w.Type("address", typed[..end]);
        Assert.Equal(typed, w.Row<FieldRow>("address").Text);
        Assert.DoesNotContain(Secret, w.Form.ToString());
        w.Press("Connect");
        await w.WasAsked(1);
        Assert.Equal(["site https://ana.example.com token both"], w.Asked);
        Assert.Equal([Secret], w.Secrets);
        Assert.True(w.All.Nightscout.Token.IsEmpty);

        w.Say(SourceKind.Nightscout, a => a with
        {
            Name = "https://ana.example.com",
            Reads = "https://ana.example.com",
            Held = "https://ana.example.com",
            Token = true,
            State = SourceHealth.State.Live,
            Last = w.Clock,
            Fill = new(FillStatus.Fills),
        });
        Assert.Equal("Saved. Leave it empty to keep it.", w.Row<SecretRow>("token").Detail);
        Assert.Equal("This is the site Sukrara reads", w.Acts.Single(a => a.Title == "Connect").Greyed?.Reason);
        w.Row<SwitchRow>("Treatments both ways").Set(false);
        await w.WasAsked(2);
        Assert.Equal("site https://ana.example.com - read", w.Asked[^1]);
        w.Press("Open Nightscout");
        Assert.Equal(["https://ana.example.com"], w.Links);
        w.Press("Bring back your history");
        await w.WasAsked(3);
        w.Say(SourceKind.Nightscout, a => a with { Fill = new(FillStatus.Running, w.Clock) });
        w.Press("Stop");
        await w.WasAsked(4);
        Assert.Equal(["bringBack nightscout True", "bringBack nightscout False"], w.Asked.Skip(2));

        // another address: it can't say whether the site moved
        w.Settings.Set(1000.0, WindowsSettings.ManualStart);
        w.Type("address", "bea.example.com");
        w.Press("Connect");
        Assert.Contains("This PC reads ana.example.com now. If bea.example.com is the same person's", w.Questions.Single().Text);
        w.Answer("Cancel");
        Assert.Equal("https://ana.example.com", w.Row<FieldRow>("address").Text);
        w.Type("address", "bea.example.com");
        w.Press("Connect");
        w.Answer("Same person");
        await w.WasAsked(5);
        Assert.Equal("site https://bea.example.com - both same", w.Asked[^1]);
        Assert.Equal(1000, w.Settings.Value(WindowsSettings.ManualStart));
        w.Type("address", "bea.example.com");
        w.Press("Connect");
        w.Answer("Someone else");
        await w.WasAsked(6);
        Assert.Equal("site https://bea.example.com - both another", w.Asked[^1]);
        Assert.Equal(0, w.Settings.Value(WindowsSettings.ManualStart));
    });

    // MARK: MiniMed

    /// <param name="end">How it ends at once; null = it stays open.</param>
    sealed class Page(SignInEnd? end) : SignInBrowsing
    {
        public List<SignInPage> Opened { get; } = [];

        public async Task<SignInEnd> Open(SignInPage page, string service, CancellationToken left)
        {
            Opened.Add(page);
            if (end != null) return end;
            // open until it is closed from outside
            var closed = new TaskCompletionSource();
            left.Register(closed.SetResult);
            await closed.Task;
            return new SignInEnd.Closed();
        }
    }

    /// <summary>Medtronic's page, then the logic goes on with the address it ended at; no password is asked for here.</summary>
    [Fact]
    public Task MiniMedSignsInOnItsOwnPage() => On(async () =>
    {
        var w = At(SourceKind.MiniMed);
        Assert.DoesNotContain(w.Form.Rows, r => r is SecretRow);
        var page = new Page(new SignInEnd.At($"made-up-app:/callback?code={Secret}"));
        w.SignInPages = page;
        w.Row<PickerRow>("Region").Pick(1);
        w.Done = what =>
        {
            if (what.StartsWith("signIn ", StringComparison.Ordinal))
                w.Say(SourceKind.MiniMed, a => a with { Name = "carer", Follows = true, People = two });
        };
        w.Press("Sign in to CareLink…");
        await w.WasAsked(2);
        Assert.Equal(["signInPage miniMed US", "signIn miniMed "], w.Asked);
        Assert.Equal([$"made-up-app:/callback?code={Secret}"], w.Secrets);
        Assert.Single(page.Opened);
        Assert.Equal("Care partner", w.Row<TextRow>("Account").Detail);
        w.Row<PickerRow>("Person").Pick(0);
        await w.WasAsked(3);
        Assert.Equal("patient miniMed p1", w.Asked[^1]);
    });

    /// <summary><i>Cancel</i> before the page is there: it doesn't open any more.</summary>
    [Fact]
    public Task CancelledBeforeThePageItDoesntOpen() => On(async () =>
    {
        var w = At(SourceKind.MiniMed);
        var page = new Page(null);
        w.SignInPages = page;
        w.Gate = new();
        w.Press("Sign in to CareLink…");
        await w.WasAsked(1);
        w.Press("Cancel");
        w.Gate.SetResult();
        await w.Rest();
        Assert.Empty(page.Opened);
        Assert.Null(w.Acts.Single(a => a.Title == "Sign in to CareLink…").Greyed);
    });

    [Fact]
    public Task APageThatIsClosedOrMissing() => On(async () =>
    {
        var w = At(SourceKind.MiniMed);
        w.SignInPages = new Page(new SignInEnd.Closed());
        w.Press("Sign in to CareLink…");
        await w.WasAsked(1);
        Assert.DoesNotContain(w.Form.Rows, r => r.Id == "problem");
        // it may be behind another window: it can be closed from here
        w.SignInPages = new Page(null);
        w.Press("Sign in to CareLink…");
        await w.WasAsked(2);
        Assert.Equal("Sign in on Medtronic's page…", w.Row<StatusRow>("busy").Title);
        w.Press("Cancel");
        await w.Rest();
        // nothing was asked of the service yet, so there is nothing to take back
        Assert.Equal(2, w.Asked.Count);
        Assert.DoesNotContain(w.Form.Rows, r => r.Id is "busy" or "problem");
        w.SignInPages = new Page(new SignInEnd.Missing());
        w.Press("Sign in to CareLink…");
        await w.WasAsked(3);
        Assert.Contains("it needs Microsoft's WebView2", w.Words);
        w.Press("Get WebView2");
        Assert.Equal([CareLinkModel.WebView2], w.Links);
        w.Answers = _ => SourceRefusal.NoRegion;
        w.Press("Sign in to CareLink…");
        await w.WasAsked(4);
        Assert.Contains("CareLink doesn't serve this region", w.Words);
        Assert.Empty(w.Secrets);
    });

    // MARK: the pump's account

    [Fact]
    public Task EasyViewSignsInAndIsThePump() => On(async () =>
    {
        var w = new SourceWorld(SourceKind.LibreLinkUp);
        w.All.PickPump(PumpSystem.Medtrum);
        w.Row<PickerRow>("Server").Pick(1);
        w.Type("name", "ana@example.com");
        w.TypeSecret("password", Secret);
        w.Done = _ => w.Say(PumpSystem.Medtrum, a => a with { Name = "ana@example.com", Region = "fr", People = [two[0]], Reads = "p1" });
        w.Press("Sign in");
        await w.WasAsked(1);
        Assert.Equal(["signIn medtrum ana@example.com fr"], w.Asked);
        Assert.Equal(PumpSystem.Medtrum, w.Chosen());
        Assert.Equal("France", w.Row<TextRow>("Server").Value);
        w.Press("Sign out of EasyView…");
        w.Answer("Sign out");
        await w.WasAsked(2);
        Assert.Equal("signOut medtrum", w.Asked[^1]);
    });

    // MARK: the sensor's life

    [Fact]
    public Task TheSensorsStartIsSetByHandWhereNothingSaysIt() => On(() =>
    {
        var w = At(SourceKind.DexcomShare);
        Assert.Equal("Not known", w.Row<TextRow>("Started").Value);
        Assert.Equal("Not known", w.Row<TextRow>("end").Value);
        w.Press("Set start…");
        var picker = w.Row<MomentRow>("start-picker");
        Assert.Equal(w.Clock, picker.Moment);
        picker.Set(w.Clock.AddMinutes(5));
        Assert.Equal(("Later than now", true), (w.Row<MomentRow>("start-picker").Note, w.Row<MomentRow>("start-picker").Wrong));
        Assert.Equal("Later than now", w.Acts.Single(a => a.Title == "Save").Greyed?.Reason);
        picker.Set(w.Clock.AddDays(-60));
        Assert.StartsWith("This sensor would have ended on", w.Row<MomentRow>("start-picker").Note);
        picker.Set(w.Clock.AddDays(-2));
        w.Press("Save");
        Assert.Equal(w.Clock.AddDays(-2).ToUnixTimeSeconds(), w.Settings.Value(WindowsSettings.ManualStart));
        Assert.EndsWith("set by you", w.Row<TextRow>("Started").Value);
        w.Press("Change…");
        w.Press("Cancel");
        w.Press("Remove start");
        Assert.Equal(0, w.Settings.Value(WindowsSettings.ManualStart));

        // LibreLinkUp says the start: nothing to set
        w = At(SourceKind.LibreLinkUp);
        var start = (int)w.Clock.AddDays(-20).ToUnixTimeSeconds();
        w.Sensor = new("x", start, start + 3600, start + 14 * 86_400, SensorLives.From.Source);
        Assert.EndsWith("from LibreLinkUp", w.Row<TextRow>("Started").Value);
        Assert.Empty(w.Row<TextRow>("Started").Buttons);
        Assert.EndsWith("· Ended", w.Row<TextRow>("end").Value);
        w.Newest = new Reading(w.Clock, 120);
        Assert.EndsWith("ago, still gives readings", w.Row<TextRow>("end").Value);
        return Task.CompletedTask;
    });

    // MARK: the setup's

    /// <summary>The same Connect in both places: in the setup without what only Settings has to say.</summary>
    [Fact]
    public Task TheSetupHasTheSameConnect() => On(() =>
    {
        var w = new SourceWorld(SourceKind.LibreLinkUp);
        foreach (var kind in Enum.GetValues<SourceKind>().Where(k => k != SourceKind.Sukrara))
        {
            Assert.False(w.Connected(kind));
            Assert.NotEmpty(ConnectForm.Of(kind, ConnectPlace.Setup, w.Host).Rows);
            w.Say(kind, a => a with { Name = "https://made-up.example.com", Reads = "p1", State = SourceHealth.State.Connecting });
            Assert.True(w.Connected(kind));
            var waits = ConnectForm.Of(kind, ConnectPlace.Setup, w.Host).Rows.OfType<StatusRow>().Single(r => r.Id == "status");
            Assert.True(waits.Busy);
            w.Say(kind, a => a with { State = SourceHealth.State.Live, Last = w.Clock });
            Assert.Contains(ConnectForm.Of(kind, ConnectPlace.Setup, w.Host).Rows, r => r.Title == "Reading received");
            // the old sensor's before a warm-up isn't it
            w.Say(kind, a => a with { State = SourceHealth.State.WarmingUp });
            Assert.DoesNotContain(ConnectForm.Of(kind, ConnectPlace.Setup, w.Host).Rows, r => r.Title == "Reading received");
        }
        Assert.True(w.Connected(SourceKind.Sukrara));
        Assert.NotEmpty(ConnectForm.Of(PumpSystem.Medtrum, ConnectPlace.Setup, w.Host).Rows);
        Assert.Empty(ConnectForm.Of(PumpSystem.Tandem, ConnectPlace.Setup, w.Host).Rows);
        return Task.CompletedTask;
    });
}
