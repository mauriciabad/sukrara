// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>This PC's first-run walk as a pure state machine (SetupFlow.swift): Welcome → Do you have Sukrara on your phone?
/// → Do you use an insulin pump? → Source (both only when the PC reads it itself: the pump decides how the glucose can
/// arrive, and a followed phone brings its own) → Follow, or connect the source → Alerts (levels confirmed explicitly) →
/// Where do you want to see your glucose? (Windows' own) → Notifications → Start with Windows → Done.
/// <para>Every step but the source's two can be skipped; a skipped step keeps <i>Finish setup</i> in the panel until it is
/// done. The steps' states are kept under the schema key <c>setup.steps</c>.</para></summary>
sealed class SetupFlow
{
    public enum Step { Welcome, Phone, Pump, Source, Follow, Alerts, GlucosePlace, Notifications, OpenAtLogin }

    public enum StepState { Done, Skipped }

    static readonly Log log = new("setup");

    /// <summary>The walk's steps, in order: the ones this version has a page for.</summary>
    readonly ValueList<Step> steps;

    /// <param name="steps">The steps there are; null = the ones with a page (<see cref="SetupPages"/>).</param>
    public SetupFlow(ValueMap<Step, StepState>? states = null, ValueList<Step>? steps = null)
    {
        States = states ?? ValueMap<Step, StepState>.Empty;
        this.steps = steps ?? SetupPages.Steps;
        foreach (var step in this.steps)
            if (!States.ContainsKey(step) && !Passed(step))
            {
                Current = step;
                break;
            }
    }

    public ValueMap<Step, StepState> States { get; private set; }

    /// <summary>The step on screen; null = the walk is over (the Done page, or closed).</summary>
    public Step? Current
    {
        get;
        private set
        {
            field = value;
            WentBack = false;
        }
    }

    /// <summary>The last move was Back: the step slides in from the other side.</summary>
    public bool WentBack { get; private set; }

    /// <summary>The walk was never finished or skipped through: it opens at the start.</summary>
    public bool IsFirstRun => States.Count == 0;

    /// <summary>The steps left to do, skipped or never reached; none = setup is complete.</summary>
    public ValueList<Step> Unfinished =>
        [.. steps.Where(s => s != Step.Welcome && StateOf(s) != StepState.Done && !Passed(s))];

    public bool NeedsFinishing => !IsFirstRun && !IsComplete;
    public bool IsComplete => Unfinished.Count == 0;

    StepState? StateOf(Step step) => States.TryGetValue(step, out var state) ? state : null;

    /// <summary><i>Do you use an insulin pump?</i>, which a later step's answer went past (a followed phone brings its own):
    /// not asked (Android's <c>SetupMachine.passed</c>); <i>Choose pump…</i> answers it.</summary>
    bool Passed(Step step) =>
        step == Step.Pump && !States.ContainsKey(step)
        && steps.SkipWhile(s => s != step).Skip(1).Any(States.ContainsKey);

    public void Complete(Step step) => Record(step, StepState.Done);
    public void Skip(Step step) => Record(step, StepState.Skipped);

    /// <summary>To the step before, over the ones in <paramref name="over"/> (the source step when the phone is followed); the
    /// state of the step left stays as it was.</summary>
    public void Back(params ReadOnlySpan<Step> over)
    {
        if (Current is not { } from) return;
        Step? previous = null;
        foreach (var step in steps)
        {
            if (step == from) break;
            if (!over.Contains(step)) previous = step;
        }
        if (previous is null) return;
        Current = previous;
        WentBack = true;
    }

    /// <summary><i>Finish now</i> (the Done page): the first unfinished step.</summary>
    public void Resume() => Current = Unfinished.Select(s => (Step?)s).FirstOrDefault();

    /// <summary><i>Finish setup…</i>: the walk goes on exactly where it was left (the step on screen when the window closed;
    /// after a restart the first one not reached), never back at an earlier skipped step; once the walk is over, the first
    /// unfinished one.</summary>
    public void Reopen()
    {
        if (Current is null) Resume();
    }

    /// <summary>To one step.</summary>
    public void Open(Step step) => Current = step;

    /// <summary>Something else answered these (an invite opened): the walk stays where it is and doesn't ask them.</summary>
    public void Answered(params ReadOnlySpan<Step> answered)
    {
        foreach (var step in answered) States = States.With(step, StepState.Done);
    }

    /// <summary>What was done there isn't so any more (another answer was given before it): it is asked again.</summary>
    public void Reask(Step step) => States = States.Without(step);

    void Record(Step step, StepState state)
    {
        // skipping never undoes a step already done (Follow done earlier, then walked past again)
        if (!(state == StepState.Skipped && StateOf(step) == StepState.Done)) States = States.With(step, state);
        Current = steps.SkipWhile(s => s != step).Skip(1)
            .Where(s => StateOf(s) != StepState.Done && !Passed(s)).Select(s => (Step?)s).FirstOrDefault();
    }

    // MARK: kept (setup.steps)

    /// <summary>The walk as it was left. A step another version had is dropped; a value that can't be read counts as never
    /// walked: the steps are asked again, nothing they set is lost.</summary>
    public static SetupFlow Load(SettingsStoring store)
    {
        var kept = store.Value(WindowsSettings.SetupSteps);
        if (kept.Length == 0) return new SetupFlow();
        if (Coding.Decode<Dictionary<string, string>>(Encoding.UTF8.GetString(kept)) is not { } raw)
        {
            log.Error("the setup's steps couldn't be read: they are asked again");
            return new SetupFlow();
        }
        var states = ValueMap<Step, StepState>.Empty;
        foreach (var (name, state) in raw)
            if (Step.FromRawValue(name) is { } step && StepState.FromRawValue(state) is { } known)
                states = states.With(step, known);
        return new SetupFlow(states);
    }

    /// <summary><paramref name="step"/> counts as never walked: what it had set up is no longer so.</summary>
    public static void AskAgain(SettingsStoring store, Step step)
    {
        var flow = Load(store);
        if (flow.StateOf(step) == null) return;
        flow.States = flow.States.Without(step);
        flow.Save(store);
    }

    /// <summary>What <paramref name="step"/> sets up is so already, by another way. A walk that never began still asks
    /// everything.</summary>
    public static void NoNeedToAsk(SettingsStoring store, Step step)
    {
        var flow = Load(store);
        if (flow.IsFirstRun) return;
        flow.Answered(step);
        flow.Save(store);
    }

    public void Save(SettingsStoring store) => store.Set(
        Encoding.UTF8.GetBytes(Coding.Encode(new SortedDictionary<string, string>(
            States.ToDictionary(s => s.Key.RawValue, s => s.Value.RawValue), StringComparer.Ordinal))),
        WindowsSettings.SetupSteps);
}
