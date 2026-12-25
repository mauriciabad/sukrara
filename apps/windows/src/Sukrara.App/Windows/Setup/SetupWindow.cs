// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>A step of the setup as the window shows it: its question, what it means, its rows, and its buttons.</summary>
sealed record SetupPage(string Title)
{
    public ValueList<string> Text { get; init; } = [];
    /// <summary>Under the text, smaller.</summary>
    public string? Note { get; init; }
    public SettingsForm? Form { get; init; }
    /// <summary>To the step before; null = there is none.</summary>
    public Act? Back { get; init; }
    /// <summary>Leaves the step for later.</summary>
    public Act? Skip { get; init; }
    /// <summary>The way on (Enter); null = an answer goes on by itself.</summary>
    public Act? Next { get; init; }
}

/// <summary>The setup walk's state (SetupWindow.swift's <c>SetupModel</c>): the flow, and what its steps act on. Used on the UI
/// thread.</summary>
sealed class SetupModel
{
    /// <summary>The alert step's rows, as in Android's setup: the five levels and no data.</summary>
    public static readonly ValueList<AlertKind> ReviewedKinds =
        [AlertKind.VeryLow, AlertKind.Low, AlertKind.High, AlertKind.VeryHigh, AlertKind.ExtremelyHigh, AlertKind.NoData];

    readonly LoginItem? login;
    /// <summary>Levels changed on the alert step: nothing is kept before <i>Confirm levels</i>.</summary>
    readonly Dictionary<AlertKind, double> edited = [];

    /// <param name="settings">The settings window's model: the alert rules in use and <i>Settings from</i> (one alert store
    /// for both, so neither writes back an old copy of the other's change).</param>
    /// <param name="login"><i>Start with Windows</i>; null = this run may not touch it.</param>
    public SetupModel(SettingsModel settings, LoginItem? login)
    {
        (Settings, this.login) = (settings, login);
        Flow = SetupFlow.Load(settings.Store);
        Levels = new NumberDraft(Change);
        settings.Changed += () =>
        {
            SourceTaken();
            Change();
        };
        if (login != null) login.Changed += Change;
    }

    public SettingsModel Settings { get; }
    public SetupFlow Flow { get; }
    /// <summary>The alert step's numbers: <i>Confirm levels</i> waits for a wrong one. A new one whenever the step on screen
    /// changes: a field that loses the cursor as it goes away says so to the old one.</summary>
    public NumberDraft Levels { get; private set; }

    /// <summary>What the step shows may have changed.</summary>
    public event Action? Changed;

    void Change() => Changed?.Invoke();

    // MARK: whose glucose and where from

    /// <summary><i>Do you have Sukrara on your phone?</i>, as answered here; null = not yet.</summary>
    bool? pickedPhone;
    SourceKind pickedKind = SourceKind.Sukrara;

    /// <summary>The first question's answer as shown: chosen here, else what this PC reads (another Sukrara = yes), else yes,
    /// the recommended one: following Sukrara brings alerts, treatments and settings too.</summary>
    public bool Phone => pickedPhone ?? (Waits() || Settings.Source.Running is not { Stream: false });

    /// <summary>Somebody was asked and hasn't answered, beside a source that goes on: a yes too, over a restart.</summary>
    public Func<bool> Waits { get; init; } = () => false;

    /// <summary>The source the walk goes on with: following, or connecting that one.</summary>
    public SourceKind RunningKind => connecting is { } waits ? waits.Kind : Phone ? SourceKind.Sukrara
        : Settings.Source.Running is { Stream: false } running ? running.Kind : pickedKind;

    /// <summary>Where her alarms ring: the pump step's second half.</summary>
    public bool Ringing { get; private set; }

    /// <summary>An answer goes on by itself (#267). Yes: on to <i>Follow someone</i>. A source in use goes on until somebody is
    /// followed, so the glucose never stops for an answer. No: to the pump and the sources this PC reads itself, also when an
    /// earlier yes had answered them.</summary>
    public void ChoosePhone(SettingsHost host, bool yes)
    {
        pickedPhone = yes;
        (Ringing, connecting, awaited) = (false, null, null);
        FollowAgain(host);
        Flow.Complete(SetupFlow.Step.Phone);
        if (yes) Flow.Complete(SetupFlow.Step.Source);
        else
        {
            if (pickedKind == SourceKind.Sukrara) pickedKind = SourceKind.Nightscout;
            Flow.Open(SetupFlow.Step.Pump);
        }
        Keep();
    }

    /// <summary>The follow step was done for another answer than the one just given: it is open again, or the walk would go on
    /// with nobody followed and nothing connected.</summary>
    void FollowAgain(SettingsHost host)
    {
        if (!FollowDone(host)) Flow.Reask(SetupFlow.Step.Follow);
    }

    /// <summary>The source chosen here that isn't read yet: a question, or the logic, has to answer first.</summary>
    (SourceKind Kind, SettingsHost Host)? awaited;

    /// <summary>The source chosen that has to connect first while another one is read: that one goes on until then, so
    /// choosing stops no glucose. Leaving its step forgets it.</summary>
    (SourceKind Kind, SettingsHost Host)? connecting;

    /// <summary>A source chosen: the walk goes on once it is the one in use, or to where it connects. While someone is
    /// followed, <i>Keep following?</i> comes first; while this PC holds a history, whether it is the same person's.</summary>
    public void ChooseSource(SettingsHost host, SourceKind kind)
    {
        // the same as the first question's yes: it is the source once somebody is followed
        if (kind == SourceKind.Sukrara)
        {
            ChoosePhone(host, yes: true);
            return;
        }
        pickedKind = kind;
        if (Settings.Source.Running is { Stream: false } running && running.Kind != kind && kind.Connects
            && host.App is { Linked: LinkRules.State.None } app && !app.Connected(kind))
        {
            connecting = (kind, host);
            FollowAgain(host);
            Complete(SetupFlow.Step.Source);
            return;
        }
        awaited = (kind, host);
        if (Settings.Source.Running?.Kind != kind) Read(host, kind);
        SourceTaken();
    }

    /// <summary>Reads it from now on, after what has to be asked: about whom this PC follows, then about its history. What
    /// changed before an answer is asked about from the start.</summary>
    static void Read(SettingsHost host, SourceKind kind)
    {
        if (host.Leave?.Pick(kind, LeaveOrigin.Setup) != false) host.Sources?.Apply(kind, again: () => Read(host, kind));
    }

    /// <summary>The window closed: a source that hadn't connected yet isn't waited for any more.</summary>
    public void Closed() => (connecting, awaited) = (null, null);

    void SourceTaken()
    {
        // not one whose sign-in was taken back meanwhile
        if (connecting is { } waits && waits.Host.Sources?.Ready(waits.Kind) == true)
        {
            connecting = null;
            Read(waits.Host, waits.Kind);
        }
        if (awaited is not { } asked || Settings.Source.Running?.Kind != asked.Kind) return;
        awaited = null;
        FollowAgain(asked.Host);
        if (Flow.Current == SetupFlow.Step.Source) Complete(SetupFlow.Step.Source);
    }

    /// <summary><i>Do you use an insulin pump?</i>: a pump asks first where her alarms ring, on the same step; <i>No</i> goes on
    /// to the source.</summary>
    /// <param name="pump">null = none.</param>
    public void AnswerPump(SettingsHost host, PumpSystem? pump)
    {
        Settings.UsePump(pump);
        if (pump is null) PumpDone(host);
        else
        {
            Ringing = true;
            Change();
        }
    }

    /// <summary>On from the pump: one that brings the glucose is its source too, any other goes on to the sources.</summary>
    public void PumpDone(SettingsHost host)
    {
        Ringing = false;
        Flow.Complete(SetupFlow.Step.Pump);
        Flow.Open(SetupFlow.Step.Source);
        Keep();
        if (Settings.Store.PumpSystem?.Source is { } kind) ChooseSource(host, kind);
    }

    /// <summary>The follow step is done: somebody is followed or was asked, or the source is connected.</summary>
    public bool FollowDone(SettingsHost host) => host.App is { } app && RunningKind switch
    {
        SourceKind.Sukrara => app.Link is LinkState.Following or LinkState.Requested,
        var kind => connecting is null && app.Connected(kind),
    };

    /// <summary>An invite was opened on this PC. A setup on screen, or never walked, shows it: the invite has answered whose
    /// glucose this is. Its first page, which says what Sukrara isn't, comes before it all the same.</summary>
    /// <param name="open">The setup is on screen.</param>
    /// <returns>False = the settings show it.</returns>
    public bool TakeInvite(bool open)
    {
        if (!open && !Flow.IsFirstRun) return false;
        (pickedPhone, Ringing, connecting, awaited) = (true, false, null, null);
        // whatever was done there before, this invite is new
        Flow.Reask(SetupFlow.Step.Follow);
        Flow.Answered(SetupFlow.Step.Phone, SetupFlow.Step.Source);
        if (Flow.Current != SetupFlow.Step.Welcome) Flow.Open(SetupFlow.Step.Follow);
        Keep();
        return true;
    }

    /// <summary>The step on screen now.</summary>
    /// <param name="close">Closes the window.</param>
    public SetupPage Page(SettingsHost host, Action close) =>
        Flow.Current is { } step ? SetupPages.Of(step, this, host, close) : SetupPages.Done(this, host, close);

    /// <summary>To the step before; over the pump and the source when the phone is followed, which answered both.</summary>
    public void Back()
    {
        Levels = new NumberDraft(Change);
        connecting = null;
        if (Ringing && Flow.Current == SetupFlow.Step.Pump) Ringing = false;
        else if (Phone) Flow.Back(SetupFlow.Step.Source, SetupFlow.Step.Pump);
        else Flow.Back();
        Change();
    }

    public void Complete(SetupFlow.Step step)
    {
        Flow.Complete(step);
        Keep();
    }

    public void Skip(SetupFlow.Step step)
    {
        Flow.Skip(step);
        // an earlier yes on the phone had answered the source: it is asked again
        if (step == SetupFlow.Step.Pump) Flow.Open(SetupFlow.Step.Source);
        (Ringing, connecting) = (false, null);
        Keep();
    }

    public void Resume()
    {
        Levels = new NumberDraft(Change);
        Flow.Resume();
        Change();
    }

    void Keep()
    {
        Levels = new NumberDraft(Change);
        Flow.Save(Settings.Store);
        Change();
    }

    // MARK: Start with Windows

    /// <summary>This run may not touch it: a development or test build.</summary>
    public bool CanStart => login != null;
    public bool Starts => login?.State == LoginItem.Status.On;

    /// <summary>Asks Windows; the step is done only once Windows starts Sukrara. Switched off in its list or refused, the step
    /// stays, with the reason and the way there; after switching it on there the same button finds it on.</summary>
    public void StartWithWindows()
    {
        if (login is null) return;
        login.Refresh();
        if (!Starts) login.Set(true);
        if (Starts) Complete(SetupFlow.Step.OpenAtLogin);
    }

    // MARK: the alert step

    /// <summary>A row's value: the change made here, else the level in use (the wearer's, the defaults or this PC's own; no
    /// data is always this PC's).</summary>
    public double Threshold(AlertKind kind) =>
        edited.TryGetValue(kind, out var v) ? v : Settings.ShownAlerts[kind].Threshold;

    public void SetThreshold(double value, AlertKind kind)
    {
        edited[kind] = value;
        Change();
    }

    /// <summary>The five levels keep their order (very low &lt; low &lt; high &lt; very high &lt; extremely high); else
    /// <i>Confirm levels</i> waits.</summary>
    public bool ThresholdsInOrder
    {
        get
        {
            double[] levels = [.. ReviewedKinds.Where(k => k != AlertKind.NoData).Select(Threshold)];
            return levels.Zip(levels.Skip(1)).All(pair => pair.First < pair.Second);
        }
    }

    /// <summary>The levels come from the wearer or the defaults: changing one makes them this PC's own.</summary>
    public bool LevelsMirrored => !Settings.Editable;

    /// <summary><i>Confirm levels</i>: keeps the changed ones and completes the step (never without this button). A changed
    /// level applies only as this PC's own rule, so the settings in use become this PC's own first (nothing else on screen
    /// changes); no data is always this PC's. Nothing changed = nothing written. With a wrong number in sight it does
    /// nothing: it would confirm another one.</summary>
    public void ConfirmThresholds()
    {
        if (!Levels.Right || !ThresholdsInOrder) return;
        var shown = Settings.ShownAlerts;
        var changed = edited.Where(e => shown[e.Key].Threshold != e.Value).ToList();
        if (changed.Any(e => e.Key != AlertKind.NoData)) Settings.UseInUseAsOwn();
        if (changed.Count > 0)
            Settings.Alerts.Update(s => changed.Aggregate(
                s, (all, e) => all.With(e.Key, all[e.Key] with { Threshold = e.Value })));
        edited.Clear();
        Complete(SetupFlow.Step.Alerts);
    }
}

/// <summary>Two or more answers as large cards, one click each (the Mac's <c>PhoneChoice</c>).</summary>
/// <param name="Selected">The answer so far, by its place; -1 = none.</param>
sealed record CardsRow(string Title, ValueList<AnswerCard> Cards, int Selected) : SettingsRow(Title);

/// <param name="Glyph">In Windows' icon font.</param>
/// <param name="Mark"><i>Recommended</i>.</param>
sealed record AnswerCard(string Glyph, string Title, string Means, Action Choose, string? Mark = null);

/// <summary>What each step shows (SetupWindow.swift's <c>SetupView</c>): THE list of the setup's pages. A step whose page isn't
/// written isn't asked. The setup is offered only where it can bring glucose (<see cref="AppModel.ReadsGlucose"/>).</summary>
static class SetupPages
{
    delegate SetupPage Maker(SetupModel model, SettingsHost host, Action close);

    /// <summary>The steps this version has, in order.</summary>
    public static ValueList<SetupFlow.Step> Steps => [.. SetupFlow.Step.AllCases.Where(s => MakerOf(s) != null)];

    public static SetupPage Of(SetupFlow.Step step, SetupModel model, SettingsHost host, Action close) =>
        (MakerOf(step) ?? throw new InvalidOperationException($"{step} has no page"))(model, host, close);

    static Maker? MakerOf(SetupFlow.Step step) => step switch
    {
        SetupFlow.Step.Welcome => Welcome,
        SetupFlow.Step.Phone => Phone,
        SetupFlow.Step.Pump => Pump,
        SetupFlow.Step.Source => Source,
        SetupFlow.Step.Follow => Follow,
        SetupFlow.Step.Alerts => Alerts,
        SetupFlow.Step.GlucosePlace => Place,
        SetupFlow.Step.Notifications => Notifications,
        SetupFlow.Step.OpenAtLogin => OpenAtLogin,
        _ => null,
    };

    static SetupPage Step(SetupModel model, SetupFlow.Step step, string title, Act next) => new(title)
    {
        Back = new Act(L10n.T("Back"), model.Back),
        Skip = new Act(L10n.T("Skip"), () => model.Skip(step)),
        Next = next,
    };

    static SetupPage Welcome(SetupModel model, SettingsHost host, Action close) => new(L10n.T("Welcome to Sukrara"))
    {
        Text = [L10n.T("Sukrara shows your glucose on the taskbar and alerts you when it's out of range.")],
        Note = L10n.T(
            "Sukrara isn't a medical device: values can be wrong, late or missing, and alerts may not ring. Check your sensor's app or a meter, and ask your doctor, before you decide on a treatment."),
        Skip = new Act(L10n.T("Set up later"), () =>
        {
            model.Skip(SetupFlow.Step.Welcome);
            close();
        }),
        Next = new Act(L10n.T("Start"), () => model.Complete(SetupFlow.Step.Welcome)),
    };

    /// <summary>One person, one link: following Sukrara, or a source this PC reads itself. The words fit someone who follows
    /// their own phone and a parent who follows a child's. It can't be skipped: without it Sukrara reads nothing, and closing
    /// the window leaves it to <i>Finish setup…</i>.</summary>
    static SetupPage Phone(SetupModel model, SettingsHost host, Action close) =>
        new(L10n.T("Do you have Sukrara on your phone?"))
        {
            Back = new Act(L10n.T("Back"), model.Back),
            Form = new SettingsForm(
            [
                new SettingsSection(
                [
                    new CardsRow(L10n.T("Do you have Sukrara on your phone?"),
                    [
                        new AnswerCard("\uE8EA", L10n.T("Yes · Follow it"), L10n.T(
                            "Follow the phone that reads the sensor, yours or your child's: alerts, treatments and settings come with it"),
                            () => model.ChoosePhone(host, yes: true), L10n.T("Recommended")),
                        new AnswerCard("\uE774", L10n.T("No · Read it here"), L10n.T(
                            "An online account or site read on this PC, treatments logged here: no Sukrara on the phone"),
                            () => model.ChoosePhone(host, yes: false)),
                    ], model.Phone ? 0 : 1),
                ])
                { Id = "phone", Footer = L10n.T("You can change it any time in Settings › Source.") },
            ]),
        };

    /// <summary>The pump decides how the glucose can arrive; after one, where her alarms ring.</summary>
    static SetupPage Pump(SetupModel model, SettingsHost host, Action close)
    {
        var skip = new Act(L10n.T("Skip"), () => model.Skip(SetupFlow.Step.Pump));
        var back = new Act(L10n.T("Back"), model.Back);
        return model.Ringing
            ? new SetupPage(L10n.T("Where should your alerts ring?"))
            {
                Text =
                [
                    L10n.T(
                        "Your pump, its app and Sukrara can all ring for the same low. Choose where you want to hear it, and Sukrara adapts."),
                ],
                Form = new SettingsForm([AlertSourcesSection.Of(model.Settings) with { Id = "rings", Title = null }]),
                Back = back,
                Skip = skip,
                Next = new Act(L10n.T("Continue"), () => model.PumpDone(host)),
            }
            : new SetupPage(L10n.T("Do you use an insulin pump?"))
            {
                Text = [L10n.T("Sukrara shows its active insulin and status. It never controls it.")],
                Form = new SettingsForm(PumpChoices.Sections(
                    host, model.Flow.States.TryGetValue(SetupFlow.Step.Pump, out var state) && state == SetupFlow.StepState.Done,
                    pump => model.AnswerPump(host, pump), asking: true)),
                Back = back,
                Skip = skip,
            };
    }

    static SetupPage Source(SetupModel model, SettingsHost host, Action close) =>
        new(L10n.T("Where does the glucose come from?"))
        {
            Back = new Act(L10n.T("Back"), model.Back),
            Form = new SettingsForm(
            [
                .. host.Sources?.NotDone is { } not
                    ? [new SettingsSection([new NoticeRow(new NoticeContent(not, Tone: NoticeTone.Error))]) { Id = "not-done" }]
                    : Array.Empty<SettingsSection>(),
                .. SourceChoices.Sections(host, kind => model.ChooseSource(host, kind), withoutSukrara: !model.Phone),
            ]),
        };

    /// <summary>Following someone, or connecting the source chosen.</summary>
    static SetupPage Follow(SetupModel model, SettingsHost host, Action close)
    {
        var kind = model.RunningKind;
        return Step(
            model, SetupFlow.Step.Follow, kind switch
            {
                SourceKind.Sukrara => L10n.T("Follow someone"),
                SourceKind.Nightscout => L10n.T("Connect Nightscout"),
                SourceKind.LibreLinkUp => L10n.T("Sign in to LibreLinkUp"),
                SourceKind.DexcomShare => L10n.T("Sign in to Dexcom Share"),
                SourceKind.MiniMed => L10n.T("Sign in to CareLink"),
                _ => L10n.T("Connect Juggluco"),
            },
            new Act(L10n.T("Continue"), () => model.Complete(SetupFlow.Step.Follow))
            {
                Greyed = Greyed.Unless(model.FollowDone(host), L10n.T("Connect first")),
            }) with
        {
            Form = kind == SourceKind.Sukrara ? FollowStep.Form(host) : ConnectForm.Of(kind, ConnectPlace.Setup, host),
        };
    }

    /// <summary>The five levels and no data, each with THE number input over the step's draft; the order rule and where the
    /// levels come from under them.</summary>
    static SetupPage Alerts(SetupModel model, SettingsHost host, Action close)
    {
        var settings = model.Settings;
        return Step(model, SetupFlow.Step.Alerts, L10n.T("Check your alerts"),
            new Act(L10n.T("Confirm levels"), model.ConfirmThresholds)
            {
                Greyed = model.Levels.Greyed ?? Greyed.Unless(model.ThresholdsInOrder, L10n.T("Put the values above in order")),
            }) with
        {
            // the one thing the rows don't show: every other settings change applies at once, these wait
            Text = [L10n.T("Nothing is saved until you confirm.")],
            Form = new SettingsForm(
            [
                new SettingsSection([.. SetupModel.ReviewedKinds.Select(k => Level(model, k))])
                {
                    Id = "levels", Footer = model.LevelsMirrored ? Mirrored(settings) : null,
                },
                .. model.ThresholdsInOrder ? Array.Empty<SettingsSection>() :
                [
                    new SettingsSection([new NoticeRow(new NoticeContent(L10n.T(
                        "Keep the order: very low below low, low below high, high below very high, very high below extremely high.")))])
                    { Id = "order" },
                ],
            ]),
        };
    }

    static NumberRow Level(SetupModel model, AlertKind kind)
    {
        var (id, settings) = ($"alerts.threshold.{kind.RawValue}", model.Settings);
        var on = settings.ShownAlerts[kind].On;
        return new NumberRow(
            AlertsRangesPane.KindName(kind), AlertsRangesPane.Format(id)!, model.Threshold(kind),
            v => model.SetThreshold(v, kind))
        {
            Unit = settings.Unit,
            Settings = [id],
            Draft = model.Levels,
            Span = v => ThresholdLine(kind, v, on, settings.Unit),
        };
    }

    /// <summary>The line under a level: what sets the alert off, the comparison the engine makes on the number beside it (which
    /// has the unit): "Up to 55", "Below 70", "From 180" (contracts/alerts/SPEC.md §1); "Off" for an alert that is off;
    /// nothing for no data, whose "20 min" already says it.</summary>
    internal static string? ThresholdLine(AlertKind kind, double v, bool on, GlucoseUnit unit)
    {
        if (!on) return L10n.T("Off");
        var n = unit.Format(Num.Int(v));
        return kind switch
        {
            AlertKind.Low => L10n.F($"Below {n}"),
            AlertKind.VeryLow => L10n.F($"Up to {n}"),
            AlertKind.High or AlertKind.VeryHigh or AlertKind.ExtremelyHigh => L10n.F($"From {n}"),
            _ => null,
        };
    }

    /// <summary>Where the levels come from while they aren't this PC's own, and what changing one does.</summary>
    static string Mirrored(SettingsModel settings) =>
        settings.SettingsFrom == SettingsFrom.Wearer && settings.Wearer?.Wearer is { } who
            ? L10n.F(
                $"These are {who}'s alerts, from their phone. Changing a level makes them this PC's own settings (Settings from: This PC's own).")
            : L10n.T(
                "These are Sukrara's defaults. Changing a level makes them this PC's own settings (Settings from: This PC's own).");

    /// <summary><i>Where do you want to see your glucose?</i> (docs/65): the same choice as Settings › Taskbar, applied at once,
    /// and the icon's way out of the ^.</summary>
    static SetupPage Place(SetupModel model, SettingsHost host, Action close) => Step(
        model, SetupFlow.Step.GlucosePlace, L10n.T("Where do you want to see your glucose?"),
        new Act(L10n.T("Continue"), () => model.Complete(SetupFlow.Step.GlucosePlace))) with
    {
        Form = MenubarSection.Places(host),
    };

    /// <summary>Windows lets an app notify without asking, unless the person turned it off.</summary>
    static SetupPage Notifications(SetupModel model, SettingsHost host, Action close)
    {
        var permission = model.Settings.Notifications()?.Permission;
        ValueList<SettingsRow> state = permission switch
        {
            null => [],
            { Off: false, Down.Count: 0 } =>
                [new TextRow(L10n.T("Notifications are on")) { Picture = new RowPicture.Glyph("\uE73E") }],
            _ => [new NoticeRow(new NoticeContent(permission.Title)
            {
                Buttons = [AlertsRangesPane.OpenNotificationSettings(host)],
            })],
        };
        return Step(
            model, SetupFlow.Step.Notifications, L10n.T("Notifications"),
            new Act(L10n.T("Continue"), () => model.Complete(SetupFlow.Step.Notifications))
            {
                Greyed = Greyed.Unless(
                        permission != null, L10n.T("Not available in this run (development or test build)."))
                    ?? Greyed.Unless(permission is { Off: false }, L10n.T("Turn Sukrara's notifications on first, or skip")),
            }) with
        {
            Text = [L10n.T("Alerts reach you as notifications, even when Sukrara is in the background.")],
            Form = new SettingsForm(
            [
                .. state.Count > 0 ? [new SettingsSection(state) { Id = "state" }] : Array.Empty<SettingsSection>(),
                .. AlertsRangesPane.DoNotDisturb(host) is { } quiet ? [quiet] : Array.Empty<SettingsSection>(),
            ]),
        };
    }

    static SetupPage OpenAtLogin(SetupModel model, SettingsHost host, Action close) => Step(
        model, SetupFlow.Step.OpenAtLogin, L10n.T("Start with Windows"),
        new Act(model.Starts ? L10n.T("Continue") : L10n.T("Start with Windows"), model.StartWithWindows)
        {
            Greyed = Greyed.Unless(model.CanStart, L10n.T("Not available in this run (development or test build).")),
        }) with
    {
        Text = [L10n.T("Your glucose and its alerts are there as soon as you sign in.")],
        Form = new SettingsForm([StartWithWindowsRows.Of(host) with { Title = null, Id = "startup" }]),
    };

    /// <summary>Windows' own page of when the PC sleeps.</summary>
    const string PowerSettings = "ms-settings:powersleep";

    public static SetupPage Done(SetupModel model, SettingsHost host, Action close)
    {
        var all = model.Flow.IsComplete;
        return new SetupPage(all ? L10n.T("All set") : L10n.T("Almost done"))
        {
            Text =
            [
                all ? L10n.T("Sukrara goes on beside the clock. Click its icon or your glucose to open it.")
                    : L10n.T("Some steps were skipped. “Finish setup…” in Sukrara's panel takes you back to them."),
            ],
            // nobody would find out before the first night
            Form = new SettingsForm(
            [
                new SettingsSection(
                [
                    new NoticeRow(new NoticeContent(
                        L10n.T("This PC gives no alerts while it sleeps"), L10n.T("If you count on it at night, turn its sleep off."),
                        NoticeTone.Note)
                    { Buttons = [new Act(L10n.T("Power settings…"), () => host.OpenLink(PowerSettings))] }),
                ])
                { Id = "sleep" },
            ]),
            Skip = all ? null : new Act(L10n.T("Finish now"), model.Resume),
            Next = new Act(L10n.T("Done"), close),
        };
    }
}
