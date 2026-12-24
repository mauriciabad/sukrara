// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Where the question was asked: only that window shows it.</summary>
enum LeaveOrigin { Settings, Setup }

/// <summary>What a window is to ask about the link.</summary>
abstract record LeaveAsk
{
    LeaveAsk() { }

    /// <summary><i>Keep following Ana?</i>, before another source takes its place.</summary>
    public sealed record Keep(Question Question) : LeaveAsk;
    /// <summary><i>Stop following Ana?</i>, with what it asks (<see cref="LeaveLinkModel.Form"/>).</summary>
    public sealed record Leave : LeaveAsk;
}

/// <summary>One person, one link (docs/44 Appendix G; contracts/sources/link.json; LeaveLink.swift): choosing another source
/// while this PC follows a Sukrara asks <i>Keep following?</i> first, and leaving asks only the questions whose answers differ,
/// then does them in the contract's order: the settings, the history and the link (<see cref="AppModel.LeaveLink"/>), the new
/// source or none. Settings › Source and the setup share it. Used on the UI thread.</summary>
sealed class LeaveLinkModel(AppModel app, SettingsModel settings)
{
    /// <summary>Reads the source chosen from now on: true = the history that stayed goes on with it; null = nobody was asked
    /// whose it is.</summary>
    public Action<SourceKind, bool?> Take { get; set; } = (_, _) => { };

    /// <summary>There is something to ask, or what is asked changed.</summary>
    public event Action? Changed;

    /// <summary>The source chosen that asks; null = <i>Stop following</i> alone.</summary>
    public SourceKind? Picked { get; private set; }
    /// <summary>What leaving asks now.</summary>
    public ValueList<LinkRules.LeaveQuestion> Questions { get; private set; } = [];
    /// <summary>The answers, preselected so that nothing the person sees shifts and nothing is lost.</summary>
    public bool KeepSettings { get; private set; }
    public bool KeepHistory { get; private set; }
    /// <summary>It is being left: its buttons wait.</summary>
    public bool Leaving { get; private set; }
    /// <summary>It couldn't be: this PC still follows.</summary>
    public bool Failed { get; private set; }

    LinkRules.SettingsResult? result;
    /// <summary>The wearer's settings as they last were: they go with the link.</summary>
    WearerSettings? theirs;
    DateTimeOffset? since;
    LeaveOrigin origin;
    LeaveAsk? asked;

    /// <summary>What the window of <paramref name="from"/> has to ask now, once; null = nothing.</summary>
    public LeaveAsk? Next(LeaveOrigin from)
    {
        if (from != origin) return null;
        var now = asked;
        asked = null;
        return now;
    }

    /// <summary>Whether <paramref name="kind"/> can be read at once. False = something is asked first: whoever chose it does
    /// nothing, for the answer goes on by itself.</summary>
    public bool Pick(SourceKind kind, LeaveOrigin from)
    {
        if (LinkRules.PickAsks(app.Linked, kind) is not { } question) return true;
        (Picked, origin) = (kind, from);
        if (question == LinkRules.PickQuestion.Leave) AskLeave();
        else
        {
            // the safe answer is what closing does
            asked = new LeaveAsk.Keep(new Question(KeepTitle, KeepText,
                [new(L10n.T("Stop following…"), AskLeave, Destructive: true)])
            {
                Cancel = L10n.T("Keep following"),
                Cancelled = Cancel,
            });
            Changed?.Invoke();
        }
        return false;
    }

    /// <summary><i>Stop following…</i>: the questions, then no source.</summary>
    public void StopFollowing(LeaveOrigin from)
    {
        (Picked, origin) = (null, from);
        AskLeave();
    }

    void AskLeave()
    {
        var held = app.LinkHistory;
        (Questions, result) = LinkRules.Leave(settings.SettingsFrom, Theirs, held.Held);
        (since, theirs) = (held.Since, settings.Wearer);
        (KeepSettings, KeepHistory) = (LinkRules.KeepTheirSettings, LinkRules.KeepHistory);
        Failed = false;
        asked = new LeaveAsk.Leave();
        Changed?.Invoke();
    }

    /// <summary>The wearer's mirrored settings as this PC holds them.</summary>
    LinkRules.Theirs Theirs
    {
        get
        {
            if (settings.Wearer is not { } wearer) return LinkRules.Theirs.None;
            var rules = settings.Alerts.Settings.WithMirroredDefaults();
            return GraphConfig.Load(new WearerOnly(), wearer) == new GraphConfig() && rules.Mirroring(wearer) == rules
                ? LinkRules.Theirs.Defaults : LinkRules.Theirs.Differ;
        }
    }

    /// <summary>Everything stays as it is.</summary>
    public void Cancel()
    {
        if (Leaving) return;
        Picked = null;
        Changed?.Invoke();
    }

    /// <summary><i>Stop following</i>. False = it couldn't: this PC still follows, and the question stays.</summary>
    public async Task<bool> Confirm()
    {
        if (Leaving) return false;
        (Leaving, Failed) = (true, false);
        Changed?.Invoke();
        theirs = settings.Wearer ?? theirs;
        // what nobody was asked about stays: readings may have come since the dialog opened
        bool? keep = Questions.Contains(LinkRules.LeaveQuestion.History) ? KeepHistory : null;
        var left = await app.LeaveLink(keep ?? true);
        // only once it is done: until then the wearer's decide, and one that failed must not have cost this PC its own. The
        // next source is read after it, so no alert ever runs on others
        if (left) KeepSettingsOf(theirs);
        (Leaving, Failed) = (false, !left);
        // kept, it was "for when it reads the same person"; deleted, there may still be what was here before the link
        if (left && Picked is { } kind) Take(kind, keep == true ? true : null);
        if (left) Picked = null;
        Changed?.Invoke();
        return left;
    }

    void KeepSettingsOf(WearerSettings? wearer)
    {
        switch (Questions.Contains(LinkRules.LeaveQuestion.Settings)
            ? KeepSettings ? LinkRules.SettingsResult.Theirs : LinkRules.SettingsResult.Defaults
            : result ?? LinkRules.SettingsResult.Own)
        {
            case LinkRules.SettingsResult.Theirs when wearer != null: settings.CopyWearer(wearer); break;
            case LinkRules.SettingsResult.Own: settings.UseOwn(); break;
            default: settings.UseDefaultsAsOwn(); break;
        }
    }

    // MARK: words

    string? Who => app.LinkName;

    public string KeepTitle =>
        Who is { } who ? L10n.F($"Keep following {who}?") : L10n.T("Keep following this Sukrara?");

    /// <summary>What the link already brings, whichever source was chosen; that one named only in what it would cost.
    /// </summary>
    string KeepText
    {
        get
        {
            var source = Picked switch
            {
                SourceKind.LanJuggluco => "Juggluco",
                { } kind => SourceChoiceModel.Title(kind),
                null => "",
            };
            return Who is { } who
                ? L10n.F(
                    $"{who}'s Sukrara already sends this PC the glucose it reads, from whichever source it uses, with treatments, pen doses, alerts and settings. Reading {source} here instead means this PC stops following it.")
                : L10n.F(
                    $"This Sukrara already sends this PC the glucose it reads, from whichever source it uses, with treatments, pen doses, alerts and settings. Reading {source} here instead means this PC stops following it.");
        }
    }

    public string LeaveTitle =>
        Who is { } who ? L10n.F($"Stop following {who}?") : L10n.T("Stop following this Sukrara?");

    /// <summary>What the wearer's phone learns, what happens to the glucose here, and the way back.</summary>
    public ValueList<string> LeaveText
    {
        get
        {
            var again = L10n.T("To follow again you need a new invite link, or their phone nearby.");
            var told = app.Linked != LinkRules.State.Active ? again
                : (Who is { } who ? L10n.F($"{who}'s phone is told.") : L10n.T("Their phone is told.")) + " " + again;
            return Picked is null && app.Linked == LinkRules.State.Active
                ? [told, L10n.T("This PC then shows no glucose and alerts nobody until you choose where it comes from.")] : [told];
        }
    }

    /// <summary>The questions, each with what its answers keep.</summary>
    public SettingsForm Form => new([.. Questions.Select(q => q == LinkRules.LeaveQuestion.Settings
        ? Ask("settings", L10n.T("Settings on this PC"), KeepSettings, v => KeepSettings = v,
            new RowOption(Who is { } who ? L10n.F($"Keep {who}'s settings") : L10n.T("Keep their settings"))
            {
                Detail = L10n.T("Alerts, ranges and the graph stay as they are now, as this PC's own."),
            },
            new RowOption(L10n.T("Sukrara's defaults"))
            {
                Detail = L10n.T("Alerts, ranges and the graph go back to how Sukrara starts."),
            })
        : Ask("history", L10n.T("The history this PC received"), KeepHistory, v => KeepHistory = v,
            new RowOption(L10n.T("Keep it"))
            {
                Detail = L10n.T("The next source continues it: for when it reads the same person."),
            },
            new RowOption(L10n.T("Delete it"))
            {
                Detail = Deletes,
            }))]);

    string Deletes
    {
        get
        {
            if (since?.LocalDateTime.ToString("d", AppLanguage.Current.Locale) is not { } date)
                return L10n.T("Deletes the glucose and treatments received.");
            return L10n.F($"Deletes the glucose and treatments received since {date}.");
        }
    }

    SettingsSection Ask(string id, string title, bool first, Action<bool> set, params ReadOnlySpan<RowOption> answers) => new(
    [
        new OptionsRow(title, ValueList.Create(answers), first ? 0 : 1, i =>
        {
            if (Leaving) return;
            set(i == 0);
            Changed?.Invoke();
        })
        { Titled = false },
    ])
    { Id = id, Title = title };
}
