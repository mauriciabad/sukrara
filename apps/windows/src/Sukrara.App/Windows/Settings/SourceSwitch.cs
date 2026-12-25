// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What Settings › Source and setup's steps about it hold (SourceSwitch.swift; #315, docs/44 "The model"): what is
/// typed, what is on its way, the last answer, and the pump or source being chosen. Everything else is the model's word.
/// <para>What choosing does: connecting a pump never moves the glucose by itself; a source that has to connect takes the place
/// of the one in use only once it has; a pump that brought the glucose stays until the new source connects, and then both
/// change at once; leaving a page half-way changes nothing.</para></summary>
sealed class SourceSettings
{
    readonly SettingsModel settings;
    bool looking;

    public SourceSettings(AppModel app, SettingsModel settings)
    {
        (App, this.settings) = (app, settings);
        LibreLinkUp = new(this);
        DexcomShare = new(this);
        Nightscout = new(this);
        CareLink = new(this);
        EasyView = new(this);
        Juggluco = new(this);
        SensorLife = new(this);
        settings.Changed += Look;
    }

    public AppModel App { get; }
    public SettingsStoring Store => settings.Store;
    public DateTimeOffset Now => App.Now;

    public LibreLinkUpModel LibreLinkUp { get; }
    public DexcomShareModel DexcomShare { get; }
    public NightscoutModel Nightscout { get; }
    public CareLinkModel CareLink { get; }
    public EasyViewModel EasyView { get; }
    public JugglucoModel Juggluco { get; }
    public SensorLifeModel SensorLife { get; }

    /// <summary>The source whose glucose shows.</summary>
    public SourceKind? Running => settings.Source.Running?.Kind;

    /// <summary>What is typed or shown here changed.</summary>
    public void Change() => settings.Refresh();

    // MARK: questions

    /// <summary>The settings or the setup on screen, over which a question is asked; null = neither is, and nobody can answer
    /// one. Set by them.</summary>
    public SettingsHost? Shown
    {
        get;
        set
        {
            field = value;
            if (value is null) ForgetSecrets();
            else Change();
        }
    }

    /// <summary>Asks. With nobody there to answer nothing happens, and the page says what waits.</summary>
    public void Ask(Question question) => Shown?.Ask(question);

    /// <summary>The source in use, whom this PC follows and whose history is here: what every question about a source is about
    /// (<see cref="StillSo"/>).</summary>
    public (SourceKind?, LinkRules.State, string?, bool, bool, ValueList<(AccountKind, string?)>) Here =>
        (App.SourceKind, App.Linked, App.FollowsSource ? App.LinkName : null, App.KeepsApart, App.HoldsHistory,
            App.Sources.Select(a => (a.Kind, a.Held)).ToValueList());

    /// <summary>Whether another source may be read at once. False = <i>Keep following?</i> is being asked (one person, one
    /// link), and leaving then chooses it (<see cref="Take"/>).</summary>
    public Func<SourceKind, bool> MayRead { get; set; } = _ => true;

    /// <summary>Something asked for wasn't done, and no field says why; null = nothing.</summary>
    public string? NotDone { get; private set; }

    /// <summary>Says <paramref name="text"/> at the top of the page.</summary>
    public void Say(string text)
    {
        NotDone = text;
        Change();
    }

    /// <summary>What didn't happen is said until the next thing asked for.</summary>
    public async Task<SourceAnswer> Do(Task<SourceAnswer> asked)
    {
        var went = await asked;
        Went(went);
        return went;
    }

    void Went(SourceAnswer went)
    {
        // that is no failure: what is so now is on the page
        NotDone = went.Done || went.Why == SourceRefusal.Changed ? null : went.Why == SourceRefusal.Offline ? L10n.T("No internet. Connect and try again.")
            : L10n.T("That wasn't done: nothing has changed. Try again.");
        Change();
    }

    /// <summary>What follows an answer that crossed a change on its way (<see cref="SourceRefusal.Changed"/>) only asks: nobody has
    /// answered for what is so now, so nothing is sent.</summary>
    public bool OnlyAsks { get; private set; }

    /// <summary>Whether <paramref name="went"/> says so. Then what is so now is asked, if anything is to be; else the page shows
    /// it.</summary>
    /// <param name="again">The same from the start; null = nothing is to be asked.</param>
    public bool Overtaken(SourceAnswer went, Action? again)
    {
        if (went.Why != SourceRefusal.Changed) return false;
        (NotDone, OnlyAsks) = (null, true);
        try { again?.Invoke(); }
        finally { OnlyAsks = false; }
        Change();
        return true;
    }

    // MARK: the pages

    /// <summary>The kinds whose last try was cancelled: whatever comes of it, they take over from nobody until another try is
    /// done.</summary>
    readonly HashSet<AccountKind> takenBack = [];

    public void TakenBack(AccountKind kind) => takenBack.Add(kind);
    /// <summary>What the person asked of <paramref name="kind"/> was done.</summary>
    public void Wanted(AccountKind kind) => takenBack.Remove(kind);

    /// <summary><paramref name="kind"/> has connected, so that it can take the place of the one in use, and not by a try that was
    /// cancelled.</summary>
    public bool Ready(SourceKind kind) => App.Connected(kind) && !takenBack.Contains(kind);

    SourceKind? running;
    SettingsPage? page;

    /// <summary>The source that waits to connect, on its own page: the one in use goes on meanwhile.</summary>
    public SourceKind? Pending => settings.Pane == SettingsPane.Source
        ? settings.Pages.OfType<SettingsPage.Connect>().FirstOrDefault()?.Kind : null;

    /// <summary>The pump chosen with the next source (<c>source.pump</c>'s values), stored together with it.</summary>
    public string? PendingPump { get; private set; }

    /// <summary>The source picked with a pump, until its questions are answered and it is read.</summary>
    (SourceKind Kind, string Pump)? decided;

    /// <summary>The pump whose glucose comes with it, while another source is chosen in its place.</summary>
    public PumpSystem? Leaving { get; private set; }

    /// <summary>A pump just taken off, with its way back.</summary>
    public PumpSystem? RemovedPump { get; private set; }

    /// <summary>The Medtrum Nano was chosen and its account isn't signed in yet: it is the pump once it is.</summary>
    public bool AddingMedtrum { get; private set; }

    /// <summary>Settings changed, the app or the page shown: what waited on a page waits no more once it is left, and a source
    /// that connected takes its place.</summary>
    void Look()
    {
        if (looking) return;
        looking = true;
        try
        {
            var now = settings.Pages is [.., var last] ? last : null;
            if (settings.Pane != SettingsPane.Source)
            {
                (now, Leaving, PendingPump, RemovedPump, AddingMedtrum) = (null, null, null, null, false);
            }
            else if (now is not (SettingsPage.ChoosePump or SettingsPage.ChooseSource or SettingsPage.Connect))
                (Leaving, PendingPump) = (null, null);
            if (now is not SettingsPage.Medtrum) AddingMedtrum = false;
            if (now != page)
            {
                page = now;
                NotDone = null;
                ForgetTyped();
            }
            if (running != Running)
            {
                running = Running;
                ForgetTyped();
            }
            if (Pending is { } kind && Shown != null && Ready(kind)) PendingConnected(kind);
            AskWhosePump();
            AskWhosePhone();
        }
        finally { looking = false; }
    }

    /// <summary>What was typed and not sent, and the last answers, go: another page, or a step of setup that is left.</summary>
    public void ForgetTyped()
    {
        foreach (var typed in new SourceSignIn[] { LibreLinkUp, DexcomShare, CareLink, EasyView }) typed.Forget();
        Nightscout.Forget();
        Juggluco.Forget();
        SensorLife.Forget();
    }

    void ForgetSecrets()
    {
        foreach (var typed in new SourceSignIn[] { LibreLinkUp, DexcomShare, EasyView }) typed.Password.Forget();
        Nightscout.Token.Forget();
        Juggluco.Secret.Forget();
    }

    // MARK: choosing (docs/44 "The model")

    /// <summary>Opens <i>Choose pump</i> or <i>Choose source</i>.</summary>
    public void Choose(SettingsPage list)
    {
        (PendingPump, Leaving) = (null, null);
        settings.Open(list);
    }

    /// <summary>Whether picking <paramref name="picked"/> waits until it connects before it replaces <paramref name="running"/>
    /// (#267, Android's <c>SetupMachine.switchesWhenConnected</c>): an online source not set up yet. Its Connect has a page of
    /// its own meanwhile and the source in use keeps running; leaving the page drops it.</summary>
    public static bool SwitchesWhenConnected(SourceKind picked, SourceKind? running, bool connected) =>
        running is { } now && now != picked && !connected && picked.Connects;

    /// <summary>A source picked in the list. The one in use opens its page; an online one not set up yet waits on its page until
    /// it connects, and the one in use goes on meanwhile; any other applies at once, after what has to be asked.</summary>
    public void PickSource(SourceKind kind)
    {
        var pump = PendingPump;
        decided = pump is null ? null : (kind, pump);
        var now = Running;
        if (kind == now)
        {
            // nothing changes: the pump that brings this glucose stays too
            Show(new SettingsPage.Service(kind));
        }
        // nobody is followed yet: the source in use goes on until somebody allows this PC, and that makes it the source
        else if (kind == SourceKind.Sukrara && !settings.Following()) Show(new SettingsPage.Follow());
        else if (SwitchesWhenConnected(kind, now, App.Connected(kind)))
        {
            Show(new SettingsPage.Connect(kind));
            PendingPump = pump;
        }
        else
        {
            Show(null);
            if (MayRead(kind)) Apply(kind);
        }
    }

    /// <summary>Settings › Source with <paramref name="page"/> open in it; null = the page itself.</summary>
    void Show(SettingsPage? page)
    {
        settings.Go(SettingsPane.Source);
        if (page != null) settings.Open(page);
    }

    /// <summary>The source that waited connected: it takes the place of the one in use now.</summary>
    void PendingConnected(SourceKind kind)
    {
        settings.Go(SettingsPane.Source);
        if (MayRead(kind)) Apply(kind);
    }

    /// <summary>Reads <paramref name="kind"/>, once <i>Is it the same person?</i> is answered where it has to be asked: where the
    /// histories stay apart nothing is lost and nothing is asked; else what this PC holds goes on with the same person's, or is
    /// deleted. Setup comes here too, after its own <i>Keep following?</i>.</summary>
    /// <param name="again">Chooses it from the start, when what is asked about isn't so any more; null = as in the list.</param>
    public void Apply(SourceKind kind, Action? again = null)
    {
        var pump = PumpWith(kind);
        again ??= Anew(kind, pump);
        if (!App.KeepsApart && App.HoldsHistory) AskWhose(kind, pump, again);
        else if (!OnlyAsks) Counts(kind, () => Take(kind, null, pump, again), again)();
    }

    void AskWhose(SourceKind kind, string? pump, Action again) => Ask(Question.Whose(
        WhoseText, same: Counts(kind, () => Take(kind, true, pump, again), again),
        another: Counts(kind, () => Take(kind, false, pump, again), again)).DeletesTheOther());

    /// <summary>What the logic does with the history of whoever was read, when it keeps none apart.</summary>
    public static string WhoseText => L10n.T(
        "The history on this PC stays if the new source reads the same person. If it reads someone else, the history is deleted first: two people's glucose never mix.");

    /// <summary>Choosing <paramref name="kind"/> counts while nothing of <see cref="Here"/> changes and it can still be
    /// read.</summary>
    Action Counts(SourceKind kind, Func<Task> act, Action again) =>
        StillSo.Answer(() => (Here, App.Connected(kind), App.Account(kind)?.Name), act, again);

    Action Anew(SourceKind kind, string? pump) => () =>
    {
        PendingPump = pump;
        PickSource(kind);
    };

    /// <summary>The pump picked with <paramref name="kind"/>, once.</summary>
    string? PumpWith(SourceKind kind)
    {
        var pump = decided?.Kind == kind ? decided?.Pump : null;
        decided = null;
        return pump;
    }

    /// <summary>Reads <paramref name="kind"/> from now on, with the pump chosen with it.</summary>
    /// <param name="same">It is the same person's as what this PC holds; null = nobody was asked.</param>
    public void Take(SourceKind kind, bool? same)
    {
        var pump = PumpWith(kind);
        MainActor.Start(() => Take(kind, same, pump, Anew(kind, pump)));
    }

    async Task Take(SourceKind kind, bool? same, string? pump, Action again)
    {
        var here = Here;
        var went = await App.Choose(kind, same);
        // the logic knows of a history that nobody was asked about
        if (same is null && went.Why == SourceRefusal.Whose)
        {
            if (Here == here) AskWhose(kind, pump, again);
            else again();
            return;
        }
        if (Overtaken(went, again)) return;
        Went(went);
        if (!went.Done) return;
        if (pump != null) settings.UsePump(PumpSystem.FromRawValue(pump));
        // nothing there to read yet: its page has what it needs
        var empty = !App.Connected(kind) || kind == SourceKind.Sukrara && !settings.Following();
        if (empty && settings is { Pane: SettingsPane.Source, Pages: [] }) settings.Open(new SettingsPage.Service(kind));
    }

    /// <summary>A pump picked in the list; null = <i>No pump</i>.</summary>
    public void PickPump(PumpSystem? pump)
    {
        var now = App.SourceNow;
        RemovedPump = null;
        if (pump?.Source is { } kind)
        {
            PendingPump = pump.Value.RawValue;
            if (kind == Running) settings.UsePump(pump);
            PickSource(kind);
            return;
        }
        if (now is { Together: true, Pump: { } brought and not PumpSystem.Sukrara })
        {
            // it brings the glucose: where that comes from now is asked first
            settings.Open(new SettingsPage.ChooseSource());
            (PendingPump, Leaving) = (pump?.RawValue ?? PumpSystem.None, brought);
            Change();
            return;
        }
        if (pump != PumpSystem.Medtrum)
        {
            Show(null);
            settings.UsePump(pump);
            if (pump is null) RemovedPump = now.Pump;
            Change();
            return;
        }
        Show(new SettingsPage.Medtrum());
        if (EasyView.Account.SignedIn) settings.UsePump(PumpSystem.Medtrum);
        else AddingMedtrum = true;
        Change();
    }

    /// <summary><i>Undo</i> on a pump just taken off.</summary>
    public void UndoRemovedPump()
    {
        if (RemovedPump is not { } pump) return;
        RemovedPump = null;
        settings.UsePump(pump);
    }

    /// <summary>An EasyView account was accepted while the Medtrum Nano was being chosen: it is the pump now.</summary>
    public void SignedInToEasyView()
    {
        if (!AddingMedtrum) return;
        AddingMedtrum = false;
        settings.UsePump(PumpSystem.Medtrum);
    }

    /// <summary>Asks whose the other Juggluco on this network is, once by itself, while its page or, with Juggluco the source,
    /// Settings › Source is open.</summary>
    void AskWhosePhone()
    {
        if (Shown is null || settings.Pane != SettingsPane.Source) return;
        if (settings.Pages is [] ? Running == SourceKind.LanJuggluco : settings.Pages[^1]
            is SettingsPage.Service { Kind: SourceKind.LanJuggluco } or SettingsPage.Connect { Kind: SourceKind.LanJuggluco })
            Juggluco.AskOnce();
    }

    // MARK: whose pump (PumpWhose.cs)

    /// <summary>The account and person last asked about: closed without an answer it isn't asked again by itself.</summary>
    (string Pump, string? Shown)? askedOf;

    /// <summary>Asks whose pump it is, once by itself while Settings › Source or the pump's page is open: again for another
    /// person or account.</summary>
    void AskWhosePump()
    {
        if (Shown is null || settings.Pane != SettingsPane.Source || settings.Pages is not ([] or [.., SettingsPage.Medtrum])) return;
        if (App.SourceNow is not { Pump: PumpSystem.Medtrum, Account: { Asks: true } pump }) return;
        if (askedOf != (pump.Id, pump.Shown)) AskWhosePump(pump);
    }

    /// <summary>The question, by itself or from <i>Whose pump</i>. The answer is about the pump and the person in it: one that
    /// changed meanwhile takes none.</summary>
    public void AskWhosePump(AccountPump pump)
    {
        askedOf = (pump.Id, pump.Shown);
        var words = new PumpQuestion(pump);
        Action Answer(bool same) => StillSo.Answer(
            () => App.SourceNow.Account is { } now ? (now.Id, now.Shown, now.ShownName) : default,
            () => Do(Answered(pump, same)), () =>
            {
                if (App.SourceNow is { Pump: PumpSystem.Medtrum, Account: { Shown: not null } now }) AskWhosePump(now);
            });
        Ask(new Question(words.Title, words.Text, [new(words.Same, Answer(true)), new(words.Another, Answer(false))]));
    }

    async Task<SourceAnswer> Answered(AccountPump pump, bool same) =>
        await App.AnswerPump(pump, same) ? SourceAnswer.Ok : SourceRefusal.Failed;

    // MARK: whom to read

    /// <summary>Reads another person of an account, or the one a sign-in found; one who isn't the one this PC holds readings of
    /// is asked about first.</summary>
    public void Read(AccountKind kind, string id, string name)
    {
        if (App.Account(kind)?.Held is { } held && held != id) AskToRead(kind, id, name);
        else if (!OnlyAsks)
            MainActor.Start(() => Pick(
                kind, id, same: null, whose: () => AskToRead(kind, id, name), again: () => ReadAnew(kind, id)));
    }

    /// <summary>The same person, if the account still shows them.</summary>
    void ReadAnew(AccountKind kind, string id)
    {
        if (App.Account(kind)?.People.FirstOrDefault(p => p.Id == id) is { } still) Read(kind, id, still.Name);
    }

    void AskToRead(AccountKind kind, string id, string name)
    {
        string? Held() => App.Account(kind) is { Held: { } held } a ? a.People.FirstOrDefault(p => p.Id == held)?.Name : null;
        Ask(AnotherPerson(name, Held(), StillSo.Answer(
            () => (Here, Held(), App.Account(kind)?.Name, App.Account(kind)?.People),
            () => Pick(kind, id, same: false, again: () => ReadAnew(kind, id)), () => ReadAnew(kind, id))));
    }

    /// <param name="done">What follows once it is so.</param>
    /// <param name="whose">Asks, when the logic knows of a history that nobody was asked about.</param>
    /// <param name="again">Asks anew, when another history is here by the time the logic hears it.</param>
    public async Task Pick(
        AccountKind kind, string? id, bool? same, Action? done = null, Action? whose = null, Action? again = null)
    {
        var went = await App.Pick(kind, id, same);
        if (went.Why == SourceRefusal.Whose && whose != null)
        {
            whose();
            return;
        }
        if (Overtaken(went, again)) return;
        Went(went);
        if (!went.Done) return;
        done?.Invoke();
        if (id is null) return;
        Wanted(kind);
        Change();
    }

    /// <summary>What an answer about whoever waits in <paramref name="kind"/> does: nothing for another who waits by
    /// then.</summary>
    /// <param name="again">Null = nothing: a <i>Cancel</i> leaves everything as it is.</param>
    public Action AboutWaiting(AccountKind kind, Func<Task> act, Action? again) =>
        StillSo.Answer(() => (Here, App.Account(kind)?.Waits?.Id, App.Account(kind)?.Name), act, again ?? (() => { }));

    /// <summary>Asks before the account of <paramref name="kind"/>, on its own page, goes. Another account by then is asked about;
    /// one that isn't the source any more, or has gone, isn't touched.</summary>
    public void AskToForget(AccountKind kind, string title, string text, string answer, Func<Task> forget, bool destructive = false) =>
        Ask(new Question(title, text,
            [new(answer, StillSo.Answer(() => (App.SourceKind, App.Account(kind)?.Name), forget, () =>
            {
                if (App.Account(kind) is { SignedIn: true } && (kind.Source is null || kind.Source == App.SourceKind))
                    AskToForget(kind, title, text, answer, forget, destructive);
            }), destructive)]));

    /// <summary>The question before another person's glucose replaces the one this PC reads: the alerts change person, so it
    /// asks.</summary>
    /// <param name="who">Whose is about to be read; blank = they have no name.</param>
    /// <param name="held">Whose this PC holds; blank = not known.</param>
    public Question AnotherPerson(string who, string? held, Action read)
    {
        who = PersonName(who);
        var text = (App.KeepsApart, string.IsNullOrWhiteSpace(held)) switch
        {
            (true, true) => L10n.F($"This PC then shows {who}'s glucose and alerts on it. The readings and treatments it holds now stay here, apart, and come back if that person is read again."),
            // the Mac's Spanish counts each time the name comes
            (true, false) => L10n.Fill(L10n.T("This PC then shows %1$@'s glucose and alerts on it instead of %2$@'s. %2$@'s readings and treatments stay here, apart, and come back if %2$@ is read again."), who, held!, held!, held!),
            (false, true) => L10n.T("The readings on this PC and the treatments logged here are deleted: two people's glucose never mix."),
            _ => L10n.F($"{held}'s readings on this PC and the treatments logged here are deleted: two people's glucose never mix."),
        };
        return new Question(
            L10n.F($"Read {who}'s glucose?"), text,
            [new(L10n.F($"Read {who}'s glucose"), read, Destructive: !App.KeepsApart)]);
    }

    /// <summary>A person's name, or what to call them without one.</summary>
    public static string PersonName(string name) => string.IsNullOrWhiteSpace(name) ? L10n.T("Someone without a name") : name;
}

static class SourceQuestions
{
    /// <summary>The answer that it is someone else deletes what is here.</summary>
    public static Question DeletesTheOther(this Question question) => question with
    {
        Answers = [.. question.Answers.Select((a, i) => i == question.Answers.Count - 1 ? a with { Destructive = true } : a)],
    };
}

/// <summary>What a sign-in holds, whatever the service: what is typed, whether it is on its way, and the last
/// answer.</summary>
abstract class SourceSignIn(AccountKind kind, SourceSettings all)
{
    string? name;

    protected SourceSettings All { get; } = all;
    public AccountKind Kind { get; } = kind;

    /// <summary>The account as it is set up.</summary>
    public SourceAccount Account => All.App.Account(Kind) ?? new SourceAccount(Kind);

    /// <summary>The account's name as typed, else the one signed in with.</summary>
    public string Name
    {
        get => name ?? Account.Name ?? "";
        set
        {
            name = value;
            Edited();
        }
    }

    public SecretText Password { get; } = new();

    /// <summary>A sign-in or <i>Try again</i> on its way.</summary>
    public bool Busy { get; private set; }
    /// <summary>Why the last one wasn't done, until something is typed; null = it was, or there was none.</summary>
    public SourceRefusal? Result { get; protected set; }
    /// <summary><i>Change account</i>: the form over an account signed in (<i>Keep this account</i> goes back).</summary>
    public bool Changing { get; protected set; }
    /// <summary>Counts how often <i>Sign in again</i> asked for the password.</summary>
    public int PasswordAsked { get; private set; }
    /// <summary>The one picked among several, before <i>Choose</i>.</summary>
    public string? Picked
    {
        get => picked;
        set
        {
            picked = value;
            All.Change();
        }
    }
    string? picked;

    public DateTimeOffset Now => All.Now;

    /// <summary>The service's icon.</summary>
    public AppService Service => Kind.Source is { } source ? AppService.Of(source) : AppService.EasyView;

    /// <summary>Enter in the name: the cursor goes on to the password.</summary>
    public void AskPassword()
    {
        PasswordAsked++;
        All.Change();
    }

    /// <summary>The form is over an account that still works: <i>Keep this account</i>.</summary>
    public virtual bool CanKeep => Changing && Account is { SignedIn: true, SignInAgain: false };

    /// <summary>Both are typed.</summary>
    public bool Typed => Name.Trim().Length > 0 && !Password.IsEmpty;

    /// <summary>Something was typed: the last answer goes.</summary>
    public void Edited()
    {
        if (!Busy) Result = null;
        All.Change();
    }

    /// <summary>One try with what is typed.</summary>
    /// <param name="region">The service's name for where the account lives.</param>
    protected async Task<bool> SignIn(string? region = null)
    {
        if (Busy || !Typed) return false;
        var account = Name.Trim();
        var went = await Run(() => All.App.SignIn(Kind, new SignInWith(account, Password.Text, region)));
        if (went is not { Done: true } && went?.Why != SourceRefusal.NoOne) return false;
        // it was taken, or signed in with nobody to show: the password has done its work
        Password.Forget();
        (Changing, name, picked) = (false, null, null);
        All.Change();
        return went is { Done: true };
    }

    /// <summary>Asks, one thing at a time; null = something else was on its way, or the page was left meanwhile.</summary>
    protected async Task<SourceAnswer?> Run(Func<Task<SourceAnswer>> ask)
    {
        if (Busy) return null;
        (Busy, Result) = (true, null);
        var mine = ++turn;
        All.Change();
        // one cancelled before it ends first: its answer is never taken for this one's
        await settled;
        if (mine != turn) return null;
        var had = Account.SignedIn;
        var asked = ask();
        going = (asked, had);
        var went = await asked;
        if (mine != turn) return null;
        (Busy, Result, going) = (false, went.Why, null);
        if (went.Done) All.Wanted(Kind);
        All.Change();
        return went;
    }

    /// <summary>Which try is the one waited for: a cancelled one answers to nobody.</summary>
    int turn;

    /// <summary>The try on its way, and whether there was an account before it.</summary>
    (Task<SourceAnswer> Answer, bool Had)? going;
    /// <summary>The last one cancelled is over, and the account as it was before it.</summary>
    Task settled = Task.CompletedTask;

    /// <summary><i>Cancel</i> while it is on its way: what is typed stays, nothing takes over, and the account is as it was
    /// before.</summary>
    public virtual void Cancel()
    {
        if (!Busy) return;
        turn++;
        Busy = false;
        All.TakenBack(Kind);
        if (going is { } on) settled = TakeBack(on.Answer, on.Had);
        going = null;
        All.Change();
    }

    async Task TakeBack(Task<SourceAnswer> answer, bool had)
    {
        var undone = await All.App.CancelSignIn(Kind);
        var went = await answer;
        // a logic that can't take one back, and it went through: without an account before it is signed out again, else the
        // person has to know
        if (undone.Done || !went.Done && went.Why != SourceRefusal.NoOne) return;
        if (!had) await All.Do(All.App.SignOut(Kind));
        else All.Say(L10n.F($"It had already signed in: the account is now {Account.Name}. Change it back if you don't want that."));
    }

    /// <summary><i>Change account</i>.</summary>
    public virtual void Change()
    {
        (Changing, name, Result) = (true, null, null);
        All.Change();
    }

    /// <summary><i>Sign in again</i>: the form with the name it had, the cursor in the password.</summary>
    public virtual void SignInAgain()
    {
        Password.Forget();
        PasswordAsked++;
        Change();
    }

    /// <summary><i>Keep this account</i>.</summary>
    public virtual void Keep()
    {
        Password.Forget();
        (Changing, name, Result) = (false, null, null);
        All.Change();
    }

    /// <summary><i>Try again</i>: the source, and whom the account follows, asked now without a password.</summary>
    public async Task Retry()
    {
        if (await Run(() => All.App.Retry(Kind)) is { Done: true }) AskAboutWaiting();
    }

    /// <summary>A sign-in or <i>Try again</i> found another person than the one this PC holds readings of: they are read only
    /// once somebody says so. Asked at once, and by the page's <i>Answer…</i> for as long as they wait.</summary>
    public virtual void AskAboutWaiting()
    {
        if (Account.Waits is not { } waits) return;
        if (waits.Other) AskWhose(waits);
        else if (!All.OnlyAsks)
            MainActor.Start(() => All.Pick(
                Kind, waits.Id, same: null, whose: () => AskWhose(waits), again: AskAboutWaiting));
    }

    /// <summary>The question about <paramref name="waits"/>, in the service's words.</summary>
    protected virtual void AskWhose(SourceWaits waits)
    {
        var held = Account.People.FirstOrDefault(p => p.Id == Account.Held)?.Name;
        All.Ask(All.AnotherPerson(
            waits.Name, held, All.AboutWaiting(
                Kind, () => All.Pick(Kind, waits.Id, same: false, again: AskAboutWaiting), AskAboutWaiting)) with
        {
            Cancelled = All.AboutWaiting(Kind, () => All.Pick(Kind, null, null), null),
        });
    }

    /// <summary>Signs out: nothing more of it arrives.</summary>
    public async Task SignOut()
    {
        Forget();
        await All.Do(All.App.SignOut(Kind));
    }

    /// <summary>The page was left.</summary>
    public virtual void Forget()
    {
        Password.Forget();
        (Changing, name, picked, Result) = (false, null, null, null);
    }

    // MARK: rows every service has

    public Act RetryAct(string? title = null) => new(
        Busy ? L10n.T("Trying…") : title ?? L10n.T("Try again"), () => MainActor.Start(Retry))
    { Greyed = Greyed.During(Busy) };

    /// <summary><i>Sign out of …</i>, asked first.</summary>
    /// <param name="answer">What does it.</param>
    public SettingsSection SignOutSection(string button, string title, string text, string answer, bool destructive = false) =>
        new([])
        {
            Id = "sign-out",
            Buttons = [new Act(button, () => All.AskToForget(Kind, title, text, answer, SignOut, destructive))],
        };
}
