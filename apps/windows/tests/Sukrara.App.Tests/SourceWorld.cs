// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;

namespace Sukrara.App.Tests;

/// <summary>The sources as a test says them, with what was asked of them and of the person: Settings › Source over its real
/// settings, and a logic that does as it is told. On a <c>MainThread</c>.</summary>
sealed class SourceWorld : UnconnectedModel
{
    static LaunchPlan Made => new(
        new LaunchMode.Test(), ServicesPlan.None, DataScope.Isolated(System.IO.Path.Combine(System.IO.Path.GetTempPath(), "sukrara-sources")));

    readonly Dictionary<AccountKind, SourceAccount> accounts = [];

    /// <param name="known">The sources there are; null = all.</param>
    public SourceWorld(SourceKind? running = null, string pump = "", IEnumerable<AccountKind>? known = null)
        : base(Made, new InMemorySettingsStore())
    {
        foreach (var kind in known ?? Core.SourceKind.AllCases.Select(k => (AccountKind)k).Append(PumpSystem.Medtrum))
            accounts[kind] = new SourceAccount(kind);
        if (running is { } now) new SourceSpec(now).Store(Settings);
        Settings.Set(pump, WindowsSettings.SourcePump);
        Model = new SettingsModel(Settings);
        Model.UseOwn();
        All = new SourceSettings(this, Model);
        Host = new SettingsHost(Model) { App = this, Sources = All, Ask = Questions.Add, OpenLink = Links.Add };
        All.Shown = Host;
        Changed += Model.Refresh;
    }

    public SettingsModel Model { get; }
    public SourceSettings All { get; }
    public SettingsHost Host { get; }

    /// <summary>What the person was asked, and has not answered.</summary>
    public List<Question> Questions { get; } = [];
    public List<string> Links { get; } = [];
    /// <summary>What the logic was asked, in a word each.</summary>
    public List<string> Asked { get; } = [];
    /// <summary>What the logic answers next, and after it does what it would do; null = done.</summary>
    public Func<string, SourceAnswer>? Answers { get; set; }
    /// <summary>What happens at an ask that is done.</summary>
    public Action<string>? Done { get; set; }
    /// <summary>The passwords and addresses it was given.</summary>
    public List<string> Secrets { get; } = [];
    /// <summary>Answers wait until it is done; null = they come at once.</summary>
    public TaskCompletionSource? Gate { get; set; }

    public DateTimeOffset Clock { get; set; } = new(2026, 12, 24, 12, 0, 0, TimeSpan.Zero);
    public SourceNow World { get; set; } = new();
    public PumpState PumpNow { get; set; } = PumpState.None;
    public Reading? Newest { get; set; }
    public bool Apart { get; set; } = true;
    public ValueList<KeptPerson> KeptNow { get; set; } = [];
    public SensorLives.Sensor? Sensor { get; set; }
    /// <summary>Whom it follows.</summary>
    public LinkState LinkNow { get; set; } = new LinkState.NotFollowing();
    /// <summary>What the followed phone says of its own source.</summary>
    public WearerStatus? Theirs { get; set; }

    /// <summary>Every source, each set up as far as it can be or not at all.</summary>
    public static SourceWorld WithEverySource(bool signedIn)
    {
        var world = new SourceWorld(Core.SourceKind.Nightscout, pump: "medtrum");
        if (!signedIn) return world;
        foreach (var kind in new[]
        {
            Core.SourceKind.LibreLinkUp, Core.SourceKind.DexcomShare, Core.SourceKind.Nightscout, Core.SourceKind.MiniMed,
        })
            world.Say(kind, a => a with
            {
                Name = kind == Core.SourceKind.Nightscout ? "https://made-up.example.com" : "made-up",
                Reads = "p1",
                Follows = true,
                State = SourceHealth.State.Live,
                Last = world.Clock,
                People = [new("p1", "Ana"), new("p2", "Bea")],
            });
        world.Say(Core.SourceKind.LanJuggluco, a => a with
        {
            Name = "192.168.1.23",
            Reads = "3MH0A",
            State = SourceHealth.State.Live,
            Last = world.Clock,
            Token = true,
            People = [new("3MH0A", "3MH0A"), new("3MH0B", "3MH0B")],
            Found = [new("192.168.1.23", true)],
        });
        world.Say(PumpSystem.Medtrum, a => a with { Name = "made-up", Reads = "p1", State = SourceHealth.State.Live, Last = world.Clock });
        world.World = world.World with { Account = new AccountPump("medtrum:1", "A.", "ana", "Ana") };
        return world;
    }

    /// <summary>The logic says something of an account.</summary>
    public void Say(AccountKind kind, Func<SourceAccount, SourceAccount> change)
    {
        accounts[kind] = change(accounts[kind]);
        Model.Refresh();
    }

    /// <summary>Answers the one question there is.</summary>
    public void Answer(string title)
    {
        var question = Assert.Single(Questions);
        Questions.Clear();
        if (title == question.Cancel) question.Cancelled();
        else question.Answers.Single(a => a.Title == title).Act();
    }

    async Task<SourceAnswer> Ask(string what)
    {
        Asked.Add(what);
        if (Gate is { } gate) await gate.Task;
        var answer = Answers?.Invoke(what) ?? SourceAnswer.Ok;
        if (answer.Done) Done?.Invoke(what);
        return answer;
    }

    /// <summary>Waits until so many things were asked of the logic, and what follows from the last is done.</summary>
    public async Task WasAsked(int times)
    {
        await Testing.MainThread.Until(() => Asked.Count >= times);
        Assert.True(Asked.Count >= times, $"asked {Asked.Count} times, not {times}: {string.Join(", ", Asked)}");
        await Rest();
    }

    /// <summary>Whatever was started has had its turn.</summary>
    public async Task Rest()
    {
        for (var i = 0; i < 10; i++) await Task.Yield();
    }

    static string Same(bool? same) => same switch { true => " same", false => " another", _ => "" };

    public override bool ReadsGlucose => true;
    public override DateTimeOffset Now => Clock;
    public override ValueList<SourceAccount> Sources => [.. accounts.Values.Where(a => a.Kind.Source != null)];
    public override ValueList<SourceAccount> PumpAccounts => [.. accounts.Values.Where(a => a.Kind.Source is null)];
    public override ValueList<KeptPerson> Kept => KeptNow;
    public override bool KeepsApart => Apart;
    public override SensorLives.Sensor? SourceSensor => Sensor;
    public override Reading? NewestReading => Newest;
    public override PumpState Pump => PumpNow;
    public override WearerStatus? TheirStatus => Theirs;
    public override LinkState Link => LinkNow;

    public override SourceNow SourceNow => World with
    {
        Kind = SourceKind,
        Pump = PumpSystem.InUse(Settings.Value(WindowsSettings.SourcePump), SourceKind, PumpNow.Source?.Id),
        PumpState = PumpNow,
    };

    public override async Task<SourceAnswer> Choose(SourceKind kind, bool? same)
    {
        var went = await Ask($"choose {kind.RawValue}{Same(same)}");
        if (went.Done) new SourceSpec(kind).Store(Settings);
        return went;
    }

    public override Task<SourceAnswer> SignIn(AccountKind kind, SignInWith with)
    {
        Secrets.Add(with.RedirectedTo ?? with.Password);
        return Ask($"signIn {kind} {with.Account}{(with.Region is { } region ? $" {region}" : "")}");
    }

    /// <summary>Whether this logic can take a sign-in back.</summary>
    public bool TakesBack { get; set; } = true;

    public override Task<SourceAnswer> CancelSignIn(AccountKind kind)
    {
        // it overtakes the try on its way
        Asked.Add($"cancelSignIn {kind}");
        return Task.FromResult(TakesBack ? SourceAnswer.Ok : SourceRefusal.Failed);
    }

    public override async Task<(SignInPage? Page, SourceAnswer Answer)> PageToSignIn(AccountKind kind, string? region)
    {
        var went = await Ask($"signInPage {kind} {region}");
        return (went.Done ? new("https://made-up.example.com/", "made-up-app:/") : null, went);
    }

    public override Task<SourceAnswer> SignOut(AccountKind kind) => Ask($"signOut {kind}");
    public override Task<SourceAnswer> Retry(AccountKind kind) => Ask($"retry {kind}");
    public override Task<SourceAnswer> Pick(AccountKind kind, string? id, bool? same) =>
        Ask($"patient {kind} {id ?? "none"}{Same(same)}");

    public override Task<SourceAnswer> UseSite(AccountKind kind, string url, string? token, bool treatments, bool? same)
    {
        if (!string.IsNullOrEmpty(token)) Secrets.Add(token);
        var with = token switch { null => "-", "" => "none", _ => "token" };
        return Ask(kind == Core.SourceKind.Nightscout
            ? $"site {url} {with} {(treatments ? "both" : "read")}{Same(same)}" : $"phone {url} {with}{Same(same)}");
    }

    public override Task<SourceAnswer> LookAround(AccountKind kind) => Ask($"look {kind}");

    public override Task<SourceAnswer> BringBack(AccountKind kind, bool on) => Ask($"bringBack {kind} {on}");
    public override Task<SourceAnswer> DeleteKept(string id) => Ask($"deleteKept {id}");

    public override async Task<bool> AnswerPump(AccountPump asked, bool same) =>
        (await Ask($"pumpIs {asked.Id} {asked.Shown} {same}")).Done;

    // MARK: the page on screen

    /// <summary>The page shown now.</summary>
    public SettingsForm Form => SettingsForms.Shown(Host);

    /// <summary>Every button on it, the greyed ones too.</summary>
    public IEnumerable<Act> Acts => Form.Sections.SelectMany(s => s.Rows.SelectMany(r => r switch
    {
        TextRow t => t.Buttons,
        StatusRow st => st.Buttons,
        NoticeRow n => n.Content.Buttons,
        _ => ValueList<Act>.Empty,
    }).Concat(s.Buttons));

    /// <summary>Presses the button <paramref name="title"/>, which must be there and work.</summary>
    public void Press(string title)
    {
        var act = Acts.FirstOrDefault(a => a.Title == title)
            ?? throw new InvalidOperationException($"no '{title}' among {string.Join(", ", Acts.Select(a => a.Title))}");
        Assert.True(act.Greyed is null, $"'{title}' is greyed: {act.Greyed?.Reason}");
        act.Do();
    }

    public T Row<T>(string id) where T : SettingsRow => Form.Rows.OfType<T>().First(r => r.Id == id);

    /// <summary>Everything the page says, a line each.</summary>
    public string Words => string.Join("\n", Form.Sections.SelectMany(s => new[] { s.Title, s.Intro, s.Footer }
        .Concat(s.Rows.SelectMany(r => new[] { r.Title, r.Detail, r.Reason, (r as TextRow)?.Value, (r as NoticeRow)?.Content.Text })))
        .OfType<string>());

    public void Type(string id, string text) => Row<FieldRow>(id).Set(text);

    public void TypeSecret(string id, string text)
    {
        var row = Row<SecretRow>(id);
        row.Typed.Type(text);
        row.Edited();
    }
}
