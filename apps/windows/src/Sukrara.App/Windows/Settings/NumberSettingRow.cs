// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What a number setting's value is in words (NumberSettingRow.swift).</summary>
static class NumberSettingRow
{
    /// <summary>A stored value as the row says it in <paramref name="unit"/>: "70 mg/dL", "3.9 mmol/L", "Off", "Only once",
    /// "1 h".</summary>
    public static string Word(NumberSpec f, double v, GlucoseUnit unit) => Word(f.InUnit(unit), f.Shown(v, unit));

    /// <summary>A value of <paramref name="f"/> in its own units: "70 mg/dL", "Off", "Only once", "1 h".</summary>
    public static string Word(NumberSpec f, double v) => f.SpecialOf(v) switch
    {
        "off" => L10n.T("Off"),
        "once" => L10n.T("Only once"),
        "none" => L10n.T("None"),
        "until_turned_off" => L10n.T("Until you turn it off"),
        // whole hours of a format by halves without their decimal ("4 h" beside "2.5 h")
        null when f.Unit == "h" && f.Scale == 1 && v == Num.Rounded(v) => $"{Num.Int(v)} {f.Unit}",
        null when f.Id == SettingsSpec.SetDays.Id => SetTypeLook.Days((int)v),
        _ => f.Unit.Length == 0 ? L10n.Decimal(f.Text(v)) : $"{L10n.Decimal(f.Text(v))} {f.Unit}",
    };

    /// <summary>A stored value as Narrator says it in <paramref name="unit"/>: hours in full ("12 hours"), the rest as
    /// <see cref="Word(NumberSpec, double, GlucoseUnit)"/>.</summary>
    public static string Spoken(NumberSpec f, double v, GlucoseUnit unit) => Spoken(f.InUnit(unit), f.Shown(v, unit));

    /// <summary>A value of <paramref name="f"/> in its own units as Narrator says it: "12 hours", "70 mg/dL", "Off".
    /// </summary>
    public static string Spoken(NumberSpec f, double v) =>
        f.Unit == "h" && f.SpecialOf(v) is null ? Durations.Spoken(Num.Int(v * 60)) : Word(f, v);

    /// <summary>"On" / "Off".</summary>
    public static string OnOff(bool on) => on ? L10n.T("On") : L10n.T("Off");

    /// <summary>A value this PC shows but doesn't decide, with where it comes from: "70 mg/dL — from Marta".</summary>
    public static string ReadOnly(string value, string? source) =>
        string.IsNullOrEmpty(source) ? value : $"{value} — {source}";
}

/// <summary>The numbers of a form that is confirmed with a button (setup's alert levels, a custom set's days): the button
/// waits while a field holds something its row doesn't take, or it would confirm a number the person doesn't see.</summary>
/// <param name="changed">Whether the button waits changed.</param>
sealed class NumberDraft(Action changed)
{
    /// <summary>The rows with a wrong number, by their ids.</summary>
    readonly HashSet<string> wrong = [];

    public bool Right => wrong.Count == 0;

    /// <summary>Why the button waits; null = every number is right.</summary>
    public Greyed? Greyed => Greyed.Unless(Right, L10n.T("A number above isn't right yet"));

    public void Tell(string row, bool right)
    {
        if (right ? wrong.Remove(row) : wrong.Add(row)) changed();
    }
}

/// <summary>THE number input without its controls: a list of the format's presets and special values, and <i>Custom…</i>
/// where custom values are allowed, which shows a field with the unit and the range under it. Typed text that isn't in range
/// on the step makes the note red and isn't applied. A glucose format follows the person's unit: in mmol/L it offers the
/// schema's mmol/L variant and stores what is picked or typed in mg/dL.</summary>
sealed class NumberEntry
{
    NumberRow row;
    bool custom;

    public NumberEntry(NumberRow row)
    {
        this.row = row;
        Text = Written;
    }

    /// <summary>The row as it is now: a value that changed is written again, what is being typed for the same one stays.
    /// </summary>
    public NumberRow Row
    {
        get => row;
        set
        {
            var same = value.Number == row.Number && value.Unit == row.Unit && ReferenceEquals(value.Format, row.Format);
            row = value;
            // a draft's number comes back from the very text that made it, still being typed ("4." on the way to "4.4")
            if (!same && !(row.Draft != null && Shown.Parse(Text) is { } typed && Math.Abs(typed - ShownValue) < 1e-9))
                Text = Written;
        }
    }

    /// <summary>What the field holds, as typed.</summary>
    public string Text { get; private set; }
    /// <summary>Why the last value chosen wasn't taken; null = it was.</summary>
    public string? Refused { get; private set; }

    /// <summary>The format as shown and typed (itself, or its mmol/L variant) and the value in it.</summary>
    NumberSpec Shown => row.Format.InUnit(row.Unit);
    double ShownValue => row.Format.Shown(row.Number, row.Unit);
    string Written => Number(ShownValue);
    string Number(double v) => L10n.Decimal(Shown.Text(v));

    /// <summary>The field is open: <i>Custom…</i> was chosen, or the value is none of the list's.</summary>
    public bool IsCustom => Shown.Custom && (custom || !Shown.IsPreset(ShownValue) && Shown.SpecialOf(ShownValue) is null);

    public string Unit => Shown.Unit;

    /// <summary>"Enter 40–120 mg/dL": what can be typed.</summary>
    public string Note => L10n.F($"Enter {Number(Shown.Min)}–{Number(Shown.Max)} {Shown.Unit}");

    /// <summary>What is typed isn't a value it takes.</summary>
    public bool Invalid => Shown.Parse(Text) is null;

    /// <summary>What the value means: of a valid one being typed, else of the one set.</summary>
    public string? Span => row.Span?.Invoke(
        IsCustom && Shown.Parse(Text) is { } v ? row.Format.Stored(v, row.Unit) : row.Number);

    /// <summary>A place's "Same as the panel" value (the format's <c>same_as_app</c>); null for a row that follows nothing.
    /// </summary>
    double? Same
    {
        get
        {
            if (row.Follows is null) return null;
            foreach (var (value, word) in Shown.Special)
                if (word == "same_as_app") return value;
            return null;
        }
    }

    /// <summary>The list: a place's <i>Same as the panel</i>, the presets and special values, <i>Custom…</i> (no value).
    /// </summary>
    ValueList<(string Name, double? Value)> Items
    {
        get
        {
            var (f, same) = (Shown, Same);
            var special = f.Special.Select(s => s.Value).Where(v => !f.Presets.Contains(v) && v != same).Order();
            return
            [
                .. same is { } s ? [(PlaceSummary.SameAsPanel(NumberSettingRow.Word(f, row.Follows!.Value)), s)]
                    : Array.Empty<(string, double?)>(),
                .. f.Presets.Concat(special).Select(v => (NumberSettingRow.Word(f, v), (double?)v)),
                .. f.Custom ? [(L10n.T("Custom…"), null)] : Array.Empty<(string, double?)>(),
            ];
        }
    }

    public ValueList<string> Choices => [.. Items.Select(i => i.Name)];

    /// <summary>The one in use, by its place in <see cref="Choices"/>.</summary>
    public int Selected
    {
        get
        {
            var items = Items;
            if (IsCustom) return items.Count - 1;
            for (var i = 0; i < items.Count; i++)
                if (items[i].Value is { } v && Math.Abs(v - ShownValue) < 1e-9) return i;
            return -1;
        }
    }

    /// <summary>What Narrator says of the value in use.</summary>
    public string Spoken => Same is { } same && !IsCustom && ShownValue == same
        ? PlaceSummary.SpokenFollowing(NumberSettingRow.Spoken(Shown, row.Follows!.Value))
        : NumberSettingRow.Spoken(row.Format, row.Number, row.Unit);

    /// <summary>One of <see cref="Choices"/> was picked.</summary>
    public void Pick(int i)
    {
        if (Items[i].Value is { } v)
        {
            custom = false;
            Take(row.Format.Stored(v, row.Unit));
            Tell();
            return;
        }
        // a place that followed starts its own from the value it followed
        if (Same is { } same && ShownValue == same) Text = Number(row.Follows!.Value);
        custom = true;
        Tell();
    }

    public void Type(string text)
    {
        Text = text;
        if (row.Draft is null) return;
        // the field stays open, also over one of the list's
        custom = true;
        if (Shown.Parse(text) is { } v && row.Format.Stored(v, row.Unit) is var stored && stored != row.Number
            && row.Refuse?.Invoke(stored) is null) row.Set(stored);
        Tell();
    }

    /// <summary>Says to the form whether its button may go on.</summary>
    void Tell() => row.Draft?.Tell(row.Id, right: !IsCustom || !Invalid);

    /// <summary>Enter, or the cursor left the field: what is typed is set, if it can be.</summary>
    public void Commit()
    {
        if (Shown.Parse(Text) is { } v) Take(row.Format.Stored(v, row.Unit));
    }

    /// <summary>One click up (+1) or down (−1), from what the field shows: a number typed and not set yet counts, and one
    /// that isn't a value it takes steps from the value set.</summary>
    public void Step(int sign)
    {
        Take(row.Format.Stored(Shown.Coerce((Shown.Parse(Text) ?? ShownValue) + sign * Shown.Nudge), row.Unit));
        Tell();
    }

    void Take(double v)
    {
        Refused = row.Refuse?.Invoke(v);
        if (Refused is null && v != row.Number) row.Set(v);
        else Text = Written;
    }
}
