// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Core;

namespace Sukrara.App;

sealed partial class FixtureModel
{
    /// <summary>How long (s) a made-up service takes to answer.</summary>
    const double Answers = 1.2;

    /// <summary>The made-up accounts. Every sign-in is taken, and whoever is asked for has the made-up glucose; what a real
    /// service would refuse is had by typing its name (<see cref="SourceRefusal"/>: "refused", "offline", "noOne") as the
    /// password. <c>SUKRARA_SOURCES=libreLinkUp,sukrara</c>: this version reads no others yet.</summary>
    ValueMap<AccountKind, SourceAccount> accounts = Core.SourceKind.OfferedCases
        .Where(k => Environment.GetEnvironmentVariable("SUKRARA_SOURCES") is not { Length: > 0 } some
            || some.Split(',').Contains(k.RawValue))
        .Select(k => (AccountKind)k).Append(PumpSystem.Medtrum).ToValueMap(k => k, k => new SourceAccount(k));
    ValueList<KeptPerson> kept = [];

    ValueList<SourceAccount> Known(bool pumps) =>
        [.. accounts.Values.Where(a => a.Kind.Source is null == pumps).Select(a => a.Reads is null ? a : a with
        {
            State = a.State ?? (Tried is null ? SourceHealth.State.Live : SourceHealth.State.NoNewReadings),
            Last = a.Last ?? NewestReading?.T,
        })];

    public override ValueList<SourceAccount> Sources => Known(pumps: false);
    public override ValueList<SourceAccount> PumpAccounts => Known(pumps: true);
    public override ValueList<KeptPerson> Kept => kept;
    public override bool KeepsApart => true;

    public override SensorLives.Sensor? SourceSensor =>
        new("fixture", (int)Sensor.Start, (int)Sensor.WarmupEnd, (int)Sensor.End, SensorLives.From.Source);

    void Set(AccountKind kind, Func<SourceAccount, SourceAccount> change)
    {
        accounts = accounts.With(kind, change(accounts[kind]));
        Touch();
    }

    public override Task<SourceAnswer> Choose(SourceKind kind, bool? same)
    {
        SourceSpec.Of(kind)!.Store(Settings);
        if (kind != Core.SourceKind.Sukrara) Tried = null;
        SettingsChanged();
        return Task.FromResult(SourceAnswer.Ok);
    }

    static SourceRefusal? Refused(string word) => SourceRefusal.FromRawValue(word);

    /// <summary>Counts the sign-ins taken back.</summary>
    int takenBack;

    public override Task<SourceAnswer> CancelSignIn(AccountKind kind)
    {
        takenBack++;
        return Task.FromResult(SourceAnswer.Ok);
    }

    public override async Task<SourceAnswer> SignIn(AccountKind kind, SignInWith with)
    {
        var mine = takenBack;
        await sleep(Answers, CancellationToken.None);
        if (mine != takenBack) return SourceRefusal.Cancelled;
        if (Refused(with.Password) is { } no)
        {
            if (no == SourceRefusal.Locked)
                Set(kind, a => a with { Locked = new(with.Account, with.Region, clock.Now.AddMinutes(2)) });
            // signed in, and nobody to show
            if (no == SourceRefusal.NoOne) Set(kind, _ => new(kind) { Name = with.Account, State = SourceHealth.State.NotShared });
            return no;
        }
        Set(kind, a =>
        {
            var next = a with { Name = with.Account, Region = with.Region, State = null, Locked = null };
            if (kind == Core.SourceKind.DexcomShare)
            {
                var id = $"{with.Region}:{with.Account}";
                var glucose = !with.Account.StartsWith("empty", StringComparison.Ordinal);
                return glucose && a.Reads is null || id == a.Reads ? next with { Reads = id, Held = id, Waits = null }
                    : next with { Waits = new(id, with.Account, glucose, Other: a.Reads != null) };
            }
            ValueList<SourcePerson> people = [new("p1", Name), new("p2", "Example")];
            if (kind == Core.SourceKind.MiniMed) return next with { Name = "made-up", Follows = true, People = people, Reads = null };
            return kind == PumpSystem.Medtrum ? next with { People = [people[1]], Reads = "p2" }
                : next with { People = people, Reads = a.Reads };
        });
        return SourceAnswer.Ok;
    }

    /// <summary>A page that asks the network for nothing and ends as a real one does, at another app's address.</summary>
    const string MadeUpPage = """
        data:text/html,<body style="font:16px sans-serif;margin:32px"><h1>Made-up sign-in</h1><p><input aria-label="Password"
        type="password"><p><a href="made-up-app:/callback?code=made-up">Sign in</a>
        """;

    public override Task<(SignInPage? Page, SourceAnswer Answer)> PageToSignIn(AccountKind kind, string? region) =>
        Task.FromResult<(SignInPage?, SourceAnswer)>((new(MadeUpPage, "made-up-app:/callback"), SourceAnswer.Ok));

    public override Task<SourceAnswer> SignOut(AccountKind kind)
    {
        Set(kind, _ => new(kind));
        return Task.FromResult(SourceAnswer.Ok);
    }

    public override async Task<SourceAnswer> Retry(AccountKind kind)
    {
        await sleep(Answers, CancellationToken.None);
        Tried = null;
        Set(kind, a => a with { State = null, Waits = a.Waits is { } w ? w with { Glucose = true } : null });
        return SourceAnswer.Ok;
    }

    public override Task<SourceAnswer> Pick(AccountKind kind, string? id, bool? same)
    {
        Set(kind, a => kind == Core.SourceKind.LanJuggluco && a.Waits is { } other
            ? id is null ? a with { Waits = other with { Declined = true } } : a with { Name = id, Waits = null, People = [] }
            : a with { Reads = id ?? a.Reads, Held = id ?? a.Held, Waits = null, State = null });
        return Task.FromResult(SourceAnswer.Ok);
    }

    /// <summary>Three phones: one as it comes, one that asks for a secret, and at .77 another person's.</summary>
    public override async Task<SourceAnswer> LookAround(AccountKind kind)
    {
        await sleep(2 * Answers, CancellationToken.None);
        Set(kind, a => a with { Found = [new("192.168.1.23", false), new("192.168.1.42", true), new("192.168.1.77", false)] });
        return SourceAnswer.Ok;
    }

    /// <summary>The first phone reads two sensors.</summary>
    SourceAnswer UsePhone(string address, string? token)
    {
        if (address.EndsWith(".42", StringComparison.Ordinal) && string.IsNullOrEmpty(token)) return SourceRefusal.Refused;
        if (address.EndsWith(".99", StringComparison.Ordinal)) return SourceRefusal.Unreachable;
        Set(Core.SourceKind.LanJuggluco, a => address.EndsWith(".77", StringComparison.Ordinal) && a.Held != null
            ? a with { Waits = new(address, address, true, true) }
            : a with
            {
                Name = address,
                Token = !string.IsNullOrEmpty(token) || token is null && a.Token,
                Reads = "3MH00MADE1",
                Held = "network",
                Waits = null,
                State = null,
                Fill = new(FillStatus.Fills),
                People = address.EndsWith(".23", StringComparison.Ordinal)
                    ? [new("3MH00MADE1", "3MH00MADE1"), new("3MH00MADE2", "3MH00MADE2")] : [],
            });
        return SourceAnswer.Ok;
    }

    public override async Task<SourceAnswer> UseSite(
        AccountKind kind, string url, string? token, bool treatments, bool? same)
    {
        await sleep(Answers, CancellationToken.None);
        if (Refused(token ?? "") is { } no) return no;
        if (kind == Core.SourceKind.LanJuggluco) return UsePhone(url, token);
        AccountKind site = Core.SourceKind.Nightscout;
        Set(site, a => a with
        {
            Name = url,
            Reads = url,
            Token = token != null || a.Token,
            Treatments = treatments,
            State = null,
            Held = url,
            Fill = new(FillStatus.Fills),
        });
        return SourceAnswer.Ok;
    }

    public override Task<SourceAnswer> BringBack(AccountKind kind, bool on)
    {
        Set(kind, a => a with { Fill = on ? new(FillStatus.Running, clock.Now.AddDays(-40)) : new(FillStatus.Stopped) });
        return Task.FromResult(SourceAnswer.Ok);
    }

    public override Task<SourceAnswer> DeleteKept(string id)
    {
        kept = [.. kept.Where(k => k.Id != id)];
        Touch();
        return Task.FromResult(SourceAnswer.Ok);
    }
}
#endif
