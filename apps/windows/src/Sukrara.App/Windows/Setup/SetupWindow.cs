// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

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
        settings.Changed += Change;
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

    /// <summary>The step on screen now.</summary>
    /// <param name="close">Closes the window.</param>
    public SetupPage Page(SettingsHost host, Action close) =>
        Flow.Current is { } step ? SetupPages.Of(step, this, host, close) : SetupPages.Done(this, close);

    public void Back()
    {
        Levels = new NumberDraft(Change);
        Flow.Back();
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

/// <summary>What each step shows (SetupWindow.swift's <c>SetupView</c>): THE list of the setup's pages. A step whose page isn't
/// written isn't asked, and without the source's own setup isn't offered: it would end with no glucose.</summary>
static class SetupPages
{
    delegate SetupPage Maker(SetupModel model, SettingsHost host, Action close);

    /// <summary>The steps this version has, in order.</summary>
    public static ValueList<SetupFlow.Step> Steps => [.. SetupFlow.Step.AllCases.Where(s => MakerOf(s) != null)];

    /// <summary>The setup can bring glucose: it opens at the first start, and <i>Finish setup</i> says what is left.</summary>
    public static bool Offered => MakerOf(SetupFlow.Step.Source) != null && MakerOf(SetupFlow.Step.Follow) != null;

    public static SetupPage Of(SetupFlow.Step step, SetupModel model, SettingsHost host, Action close) =>
        (MakerOf(step) ?? throw new InvalidOperationException($"{step} has no page"))(model, host, close);

    static Maker? MakerOf(SetupFlow.Step step) => step switch
    {
        SetupFlow.Step.Welcome => Welcome,
        SetupFlow.Step.Alerts => Alerts,
        SetupFlow.Step.GlucosePlace => Place,
        SetupFlow.Step.Notifications => Notifications,
        SetupFlow.Step.OpenAtLogin => OpenAtLogin,
        // the phone, the pump, the source and following go with Settings › Source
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

    public static SetupPage Done(SetupModel model, Action close)
    {
        var all = model.Flow.IsComplete;
        return new SetupPage(all ? L10n.T("All set") : L10n.T("Almost done"))
        {
            Text =
            [
                all ? L10n.T("Sukrara goes on beside the clock. Click its icon or your glucose to open it.")
                    : L10n.T("Some steps were skipped. “Finish setup…” in Sukrara's panel takes you back to them."),
            ],
            Skip = all ? null : new Act(L10n.T("Finish now"), model.Resume),
            Next = new Act(L10n.T("Done"), close),
        };
    }
}
