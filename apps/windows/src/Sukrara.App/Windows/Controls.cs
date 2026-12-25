// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.App;

// What the shared controls decide and say, without WinUI (Controls.swift): the controls themselves are in
// Sukrara/Settings/Controls.cs. Every number is typed in the one NumberField, every warning is a Notice, every question
// with an answer that can't be undone a Question.

/// <summary>THE number field's rules (the control has the same name in the windows).</summary>
static class NumberField
{
    /// <summary><paramref name="text"/> one step of <paramref name="by"/> further (a negative one steps down) on the
    /// step's grid (4.3 + 0.5 → 4.5), kept from <paramref name="min"/> to <paramref name="max"/>, from the typed value
    /// (<c>,</c> or <c>.</c> as the decimal mark); from nothing, up gives one step, down the lowest value. Written with
    /// up to <paramref name="decimals"/> decimals ("4", "4.5").</summary>
    public static string Stepped(string text, double by, double min, double max, int decimals = 0)
    {
        var s = Math.Abs(by);
        var next = Typed(text) is { } typed
            ? by > 0 ? (Math.Floor(typed / s + 1e-9) + 1) * s : (Math.Ceiling(typed / s - 1e-9) - 1) * s
            : by > 0 ? s : min;
        var k = Math.Pow(10, decimals);
        var v = Num.Rounded(Math.Min(Math.Max(next, min), max) * k) / k;
        return v % 1 == 0 ? v.ToString("F0", CultureInfo.InvariantCulture)
            : Num.Fixed(v, decimals, CultureInfo.InvariantCulture);
    }

    static double? Typed(string text) =>
        double.TryParse(
            text.Trim().Replace(',', '.'), NumberStyles.AllowLeadingSign | NumberStyles.AllowDecimalPoint,
            CultureInfo.InvariantCulture, out var v) ? v : null;
}

/// <summary>What a field on screen and the form behind it both had last, so that neither overwrites the other. A form
/// draws all its fields again whenever anything in it changes: that must never undo a key the person has pressed and
/// the form hasn't heard of yet (a dose would change by itself).</summary>
sealed class FieldText
{
    string both = "";

    /// <summary>The field changed and holds <paramref name="held"/>: whether the person typed it. What the form wrote itself
    /// comes back the same way, and a form that took it as typed would hold on to it when what it has changes (an address,
    /// after another phone is chosen).</summary>
    public bool Typed(string held)
    {
        if (held == both) return false;
        both = held;
        return true;
    }

    /// <summary>What to write into a field that holds <paramref name="held"/> when its form has
    /// <paramref name="form"/>; null = leave it. Only what the form changed itself (a step, an amount that is in the
    /// log now), and only over what it knew.</summary>
    public string? Write(string form, string held)
    {
        if (form == both || held != both) return null;
        both = form;
        return form;
    }
}

/// <summary>What kind of notice it is: its symbol, its colour, how Narrator says it.</summary>
enum NoticeTone
{
    /// <summary>Something to fix; nothing has failed yet (a blocked feature, notifications off).</summary>
    Warning,
    /// <summary>Something failed (settings that couldn't be read, a follow that didn't work).</summary>
    Error,
    /// <summary>A note on what is shown, not a fault (a report over too little data).</summary>
    Note,
    /// <summary>A suggestion (the card guide's tip): nothing to fix.</summary>
    Tip,
    /// <summary>Another Sukrara speaks another version (docs/48 "When versions differ"; the Mac's
    /// <c>UpdateNotice</c>).</summary>
    Update,
}

/// <summary>A button of a notice, a group or a panel block: what it says, what it does, and why it can't be pressed.
/// </summary>
/// <param name="Title">A verb first ("Open notification settings").</param>
sealed record Act(string Title, Action Do)
{
    public Greyed? Greyed { get; init; }
    /// <summary>What Narrator says instead of <c>Title</c>, where the button alone says too little ("Alerts: Unmute").
    /// </summary>
    public string? Spoken { get; init; }
    /// <summary>Its tooltip, and Narrator's explanation.</summary>
    public string? Hint { get; init; }
    /// <summary>It ends or deletes something for good: never the default button.</summary>
    public bool Destructive { get; init; }
    /// <summary>The choices of a button that opens a menu (<i>Mute</i>); <c>Do</c> isn't used then.</summary>
    public ValueList<Act?> Menu { get; init; } = [];
}

/// <summary>THE notice (every warning or error in a form, a window or the panel): a title, an optional explanation, its
/// buttons. The control is <c>Notice</c>.</summary>
sealed record NoticeContent(string Title, string? Text = null, NoticeTone Tone = NoticeTone.Warning)
{
    public ValueList<Act> Buttons { get; init; } = [];
}

/// <summary>A question with an answer that joins, overwrites or ends something for good, or counts insulin twice: a
/// reflex Enter must not give it, so Enter and Esc both take <see cref="Cancel"/>. A question whose answer only deletes
/// what can be brought back is no <c>Question</c>. The dialog is <c>QuestionDialog</c>.</summary>
sealed record Question(string Title, string Text, ValueList<Question.Answer> Answers)
{
    public sealed record Answer(string Title, Action Act, bool Destructive = false);

    /// <summary>What Narrator says for <c>Text</c>, when that differs (amounts in words).</summary>
    public string? Spoken { get; init; }
    public string Cancel { get; init; } = L10n.T("Cancel");
    /// <summary>What cancelling does (never run when its window is closed from elsewhere).</summary>
    public Action Cancelled { get; init; } = () => { };
    /// <summary>Once it is cancelled, what this asks about is over: the dialog closes, or never opens, and neither an answer
    /// nor <see cref="Cancelled"/> does anything.</summary>
    public CancellationToken Until { get; init; }

    /// <summary><i>Is it the same person?</i>, before another site or account is read (<paramref name="text"/>: which):
    /// joining two people's histories can't be undone.</summary>
    public static Question Whose(string text, Action same, Action another, Action? cancelled = null) =>
        new(L10n.T("Is it the same person?"), text,
            [new(L10n.T("Same person"), same), new(L10n.T("Someone else"), another)])
        { Cancelled = cancelled ?? (() => { }) };
}
