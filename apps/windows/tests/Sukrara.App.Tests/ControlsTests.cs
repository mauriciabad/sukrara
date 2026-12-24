// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.RegularExpressions;
using System.Xml.Linq;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>One pattern per kind of input and notice across the app (#181): every text field is a <c>TextInput</c>, every
/// number a <c>NumberField</c>, every dialog's closing row <c>DialogButtons</c>, every warning a <c>Notice</c>.</summary>
public class ControlsTests
{
    /// <summary>The app's views, but the shared controls themselves.</summary>
    static IEnumerable<(string File, string Text)> Views => Scratch.Sources("Sukrara", "Controls.cs");

    [Fact]
    public void TextIsTypedInTheOneField()
    {
        Assert.Empty(Views.Uses(@"new (TextBox|PasswordBox|RichEditBox)\b|<(TextBox|PasswordBox|RichEditBox)\b"));
        // a field's name stands beside it, never inside; only a search has its word in it, as Windows' own
        Assert.Empty(Views.Uses("PlaceholderText").Except(
            Views.Uses(@"PlaceholderText = L10n\.T\(""Search ")));
    }

    [Fact]
    public void NumbersUseTheNumberField() => Assert.Empty(Views.Uses(@"new (NumberBox|Slider)\b|<(NumberBox|Slider)\b"));

    /// <summary>A warning is a <c>Notice</c>: its symbol in its colour, the words at full contrast.</summary>
    [Fact]
    public void WarningsAreNotices() => Assert.Empty(Views.Uses("new InfoBar|<InfoBar"));

    /// <summary>A page that scrolls and has a widest size stands in a <c>Grid</c>: right in a <c>ScrollViewer</c>, WinUI puts
    /// one with less in it than that off its middle, and cuts it in a narrow window.</summary>
    [Fact]
    public void WhatScrollsStaysInTheMiddle()
    {
        var off = Scratch.Sources("Sukrara").Where(v => v.File.EndsWith(".xaml", StringComparison.Ordinal))
            .SelectMany(v => XDocument.Parse(v.Text).Descendants()
                .Where(e => e.Parent?.Name.LocalName == "ScrollViewer" && e.Attribute("MaxWidth") != null)
                .Select(e => $"{v.File}: {e.Name.LocalName}"));
        Assert.Equal([], off);
    }

    // MARK: every window's own buttons

    /// <summary>A window whose content reaches its top keeps Windows' buttons in its theme: else they are light ones, nearly
    /// invisible on a light window or a dark one.</summary>
    [Fact]
    public void EveryWindowsButtonsFollowItsTheme()
    {
        var own = Scratch.Sources("Sukrara").Where(v => v.Text.Contains("ExtendsContentIntoTitleBar = true")).ToList();
        Assert.True(own.Count >= 3);
        Assert.Equal([], own.Where(v => !v.Text.Contains("Captions.Follow(this")).Select(v => v.File));
    }

    // MARK: names and refusals

    /// <summary>A button of pictures or of several parts has no words of its own: Narrator says "button".</summary>
    [Fact]
    public void EveryButtonHasItsName()
    {
        var views = Scratch.Sources("Sukrara").ToList();
        var nameless = new List<string>();
        foreach (var (file, text) in views.Where(v => v.File.EndsWith(".xaml", StringComparison.Ordinal)))
        {
            var code = views.FirstOrDefault(v => v.File == file + ".cs").Text ?? "";
            // WinUI's own: a control of ours names what is in it
            foreach (var button in XDocument.Parse(text).Descendants()
                .Where(e => e.Name.LocalName.EndsWith("Button", StringComparison.Ordinal)
                    && e.Name.NamespaceName.EndsWith("/presentation", StringComparison.Ordinal)))
            {
                string? Of(string name) =>
                    button.Attributes().FirstOrDefault(a => a.Name.LocalName == name)?.Value;
                var named = Of("Content") != null || Of("AutomationProperties.Name") != null
                    // named in code, by what it holds then
                    || Of("Name") is { } id && Regex.IsMatch(code, $@"\b(SetName|Name)\(\s*{id}\b");
                if (!named) nameless.Add($"{file}: {Of("Name") ?? Of("Click") ?? button.ToString()}");
            }
        }
        Assert.Equal([], nameless);
    }

    /// <summary>The same for one made in code: a name follows, unless its content is a text or Narrator skips it.</summary>
    [Fact]
    public void AButtonMadeInCodeHasItsName()
    {
        var nameless = new List<string>();
        foreach (var (file, text) in Scratch.Sources("Sukrara").Where(v => v.File.EndsWith(".cs", StringComparison.Ordinal)))
            foreach (Match made in Regex.Matches(text, @"(\w+) = new (Repeat|Toggle|DropDown|Hyperlink|Split)?Button\b"))
            {
                // up to the end of the method it is made in
                var end = text.IndexOf("\n    }", made.Index, StringComparison.Ordinal);
                var rest = text[made.Index..(end < 0 ? text.Length : end)];
                var id = made.Groups[1].Value;
                if (!Regex.IsMatch(rest, $@"SetName\({id}\b|SetAccessibilityView\({id}\b")
                    && !Regex.IsMatch(rest[..Math.Min(rest.Length, 260)], @"Content = (L10n\.|action|text|fix\.|answer\.|button\.)")
                    && !Regex.IsMatch(text, $@"SetName\(\s*{id}\b")) nameless.Add($"{file}: {id}");
            }
        Assert.Equal([], nameless);
    }

    /// <summary>What Windows may refuse is asked for in the one place that catches it: thrown in a click it ends the app,
    /// and its alerts with it.</summary>
    [Fact]
    public void WindowsRefusalsAreCaught() => Assert.Equal(
        [], Scratch.Sources("Sukrara", "ToWindows.cs").Concat(Scratch.Sources("Sukrara.App"))
            .Uses(@"\bClipboard\.|\bLauncher\.|Process\.Start\("));

    /// <summary>A page told again where to go while it is on screen doesn't listen twice.</summary>
    [Fact]
    public void APageListensOnce()
    {
        var pages = Scratch.Sources("Sukrara").Where(v => v.Text.Contains(", IShown", StringComparison.Ordinal)).ToList();
        Assert.Equal(6, pages.Count);
        foreach (var (file, text) in pages) Assert.True(text.Contains("if (!shown)", StringComparison.Ordinal), file);
    }

    // MARK: a control shows what is set

    /// <summary>A switch as WinUI has it: it moves first, and tells whoever moved it.</summary>
    sealed class FakeSwitch
    {
        public SettingControl<bool> Setting { get; }
        public List<Action> Later { get; } = [];
        public bool IsOn
        {
            get;
            set
            {
                if (field == value) return;
                field = value;
                Setting.Changed(value);
            }
        }

        public FakeSwitch() => Setting = new SettingControl<bool>(on => IsOn = on, Later.Add);

        public void Settle()
        {
            foreach (var act in Later.ToList()) act();
            Later.Clear();
        }
    }

    /// <summary><i>Sensor ended</i> asks before it goes off. Cancelled, the alert is still on and the switch says so.</summary>
    [Fact]
    public void ACancelledQuestionLeavesTheSwitchAsItWas()
    {
        var model = Scratch.Settings(own: true);
        Question? asked = null;
        var host = Scratch.Host(model) with { Ask = q => asked = q };
        SwitchRow Row() => SettingsForms.Of(SettingsPane.Alerts, host)!.Rows.OfType<SwitchRow>()
            .Single(r => r.Settings.Contains("alerts.sensorEnded"));
        var flip = new FakeSwitch();
        void Show() => flip.Setting.Show(Row().IsOn, Row().Set);
        model.Changed += Show;
        Show();
        Assert.True(flip.IsOn);
        flip.IsOn = false;
        flip.Settle();
        Assert.NotNull(asked);
        Assert.True(flip.IsOn && model.Alerts.Settings.SensorEnded);
        asked.Cancelled();
        Assert.True(flip.IsOn);
        // asked again, and answered
        flip.IsOn = false;
        flip.Settle();
        asked.Answers[0].Act();
        Assert.True(!flip.IsOn && !model.Alerts.Settings.SensorEnded);
        // back on needs no question
        flip.IsOn = true;
        flip.Settle();
        Assert.True(flip.IsOn && model.Alerts.Settings.SensorEnded);
    }

    /// <summary>What the app writes into a control is nobody's choice.</summary>
    [Fact]
    public void WritingAControlSetsNothing()
    {
        var set = new List<bool>();
        var flip = new FakeSwitch();
        flip.Setting.Show(true, set.Add);
        flip.Setting.Show(false, set.Add);
        flip.Settle();
        Assert.Empty(set);
        // a choice that isn't taken goes back
        flip.IsOn = true;
        flip.Settle();
        Assert.True(!flip.IsOn && set is [true]);
    }

    // MARK: one dialog at a time

    /// <summary>A second dialog in a window ends the app: all go through the one place that waits.</summary>
    [Fact]
    public void EveryDialogIsShownByTheOnePlace() => Assert.Empty(
        Scratch.Sources("Sukrara", "Dialogs.cs").Uses(@"\.ShowAsync\(").Concat(
            Scratch.Sources("Sukrara.App").Uses(@"\.ShowAsync\(")));

    /// <summary>Dialogs that close when the test says so.</summary>
    sealed class Stage
    {
        public DialogTurns Turns { get; } = new();
        public List<string> Shown { get; } = [];
        readonly Dictionary<string, TaskCompletionSource> open = [];

        public Task Show(string name)
        {
            // what WinUI does at a second one
            if (open.Count > 0) throw new InvalidOperationException("two dialogs");
            Shown.Add(name);
            return (open[name] = new TaskCompletionSource()).Task;
        }

        public void Close(string name)
        {
            open.Remove(name, out var closed);
            closed!.SetResult();
        }
    }

    [Fact]
    public Task AQuestionWaitsForTheDialogBeforeIt() => MainThread.Run(async () =>
    {
        var stage = new Stage();
        var edit = stage.Turns.Alone(() => stage.Show("edit"));
        var first = stage.Turns.InTurn("first", () => stage.Show("first"));
        var second = stage.Turns.InTurn("second", () => stage.Show("second"));
        Assert.Equal(["edit"], stage.Shown);
        stage.Close("edit");
        Assert.True(await edit);
        await MainThread.Until(() => stage.Shown.Count == 2);
        stage.Close("first");
        Assert.True(await first);
        await MainThread.Until(() => stage.Shown.Count == 3);
        Assert.False(second.IsCompleted);
        stage.Close("second");
        Assert.True(await second);
        Assert.Equal(["edit", "first", "second"], stage.Shown);
        Assert.False(stage.Turns.Busy);
    });

    [Fact]
    public Task TheSameThingIsntAskedTwice() => MainThread.Run(async () =>
    {
        var stage = new Stage();
        var question = stage.Turns.InTurn("reset?", () => stage.Show("reset?"));
        Assert.False(await stage.Turns.InTurn("reset?", () => stage.Show("again")));
        Assert.False(await stage.Turns.Alone(() => stage.Show("edit")));
        stage.Close("reset?");
        Assert.True(await question);
        // answered: it can be asked again
        var later = stage.Turns.InTurn("reset?", () => stage.Show("later"));
        stage.Close("later");
        Assert.True(await later);
    });

    /// <summary>One that fails gives its turn on.</summary>
    [Fact]
    public Task AnErrorDoesntKeepTheOthersWaiting() => MainThread.Run(async () =>
    {
        var stage = new Stage();
        await Assert.ThrowsAsync<InvalidOperationException>(
            () => stage.Turns.InTurn("broken", () => throw new InvalidOperationException("no window")));
        var next = stage.Turns.InTurn("next", () => stage.Show("next"));
        stage.Close("next");
        Assert.True(await next);
    });

    [Theory]
    [InlineData("4", 0.5, 0.5, 100, 1, "4.5")]
    [InlineData("4,3", 0.5, 0.5, 100, 1, "4.5")]
    [InlineData("4.3", -0.5, 0.5, 100, 1, "4")]
    [InlineData("", 0.5, 0.5, 100, 1, "0.5")]
    [InlineData("", -0.5, 0.5, 100, 1, "0.5")]
    [InlineData("100", 0.5, 0.5, 100, 1, "100")]
    [InlineData("12", 5, 0, 1439, 0, "15")]
    [InlineData("15", -5, 0, 1439, 0, "10")]
    [InlineData("", 5, 0, 1439, 0, "5")]
    [InlineData("3", -5, 0, 1439, 0, "0")]
    [InlineData("1438", 5, 0, 1439, 0, "1439")]
    public void AStepStaysOnTheGridAndInRange(string text, double by, double min, double max, int decimals, string expected) =>
        Assert.Equal(expected, NumberField.Stepped(text, by, min, max, decimals));

    /// <summary>What the person typed is never overwritten by a form that hasn't heard of it.</summary>
    [Fact]
    public void ARedrawNeverOverwritesTyping()
    {
        var field = new FieldText();
        Assert.Equal("70", field.Write("70", held: ""));
        field.Typed("7");
        // typed since, and the form still says what it knew
        Assert.Null(field.Write("7", held: "75"));
        Assert.Null(field.Write("70", held: "75"));
        field.Typed("75");
        Assert.Equal("80", field.Write("80", held: "75"));
    }

    // MARK: THE number input

    static NumberRow Row(double value, Action<double> set) => new("Low", SettingsSpec.BandLow, value, set);

    [Fact]
    public void ANumberOfTheListClosesTheField()
    {
        var set = new List<double>();
        var entry = new NumberEntry(Row(70, set.Add));
        Assert.False(entry.IsCustom);
        Assert.Equal(["65 mg/dL", "70 mg/dL", "75 mg/dL", "80 mg/dL", "Custom…"], entry.Choices);
        Assert.Equal(1, entry.Selected);
        entry.Pick(4);
        Assert.True(entry.IsCustom && entry.Selected == 4 && entry.Text == "70");
        entry.Pick(2);
        Assert.False(entry.IsCustom);
        Assert.Equal([75], set);
    }

    [Fact]
    public void OnlyAValueInRangeIsSet()
    {
        var set = new List<double>();
        var entry = new NumberEntry(Row(72, set.Add));
        Assert.True(entry.IsCustom && !entry.Invalid);
        Assert.Equal("Enter 40–120 mg/dL", entry.Note);
        foreach (var wrong in new[] { "7", "700", "", "seventy" })
        {
            entry.Type(wrong);
            entry.Commit();
            Assert.True(entry.Invalid, wrong);
            Assert.Equal(wrong, entry.Text);
        }
        Assert.Empty(set);
        entry.Type("68");
        entry.Commit();
        Assert.Equal([68], set);
    }

    /// <summary>An arrow counts from the number in sight: 78 typed over 70 and one up is 79, never 71.</summary>
    [Fact]
    public void AStepCountsFromWhatIsTyped()
    {
        var set = new List<double>();
        var entry = new NumberEntry(Row(72, set.Add));
        entry.Type("78");
        entry.Step(1);
        entry.Type("7");
        entry.Step(-1);
        entry.Type("120");
        entry.Step(1);
        Assert.Equal([79, 71, 120], set);
    }

    /// <summary>Where the numbers are confirmed together, each counts as it is typed, and its text stays as typed.</summary>
    [Fact]
    public void ADraftsNumberCountsAsItIsTyped()
    {
        var (value, told) = (70.0, 0);
        var draft = new NumberDraft(() => told++);
        NumberEntry entry = null!;
        NumberRow Now() => Row(value, v =>
        {
            value = v;
            entry.Row = Now();
        }) with
        { Unit = GlucoseUnit.Mmol, Draft = draft };
        entry = new NumberEntry(Now());
        entry.Type("4.");
        Assert.Equal(("4.", true), (entry.Text, draft.Right));
        entry.Type("4.4");
        Assert.Equal(79, value, tolerance: 1);
        Assert.Equal("4.4", entry.Text);
        entry.Type("44");
        entry.Type("443");
        Assert.True(!draft.Right && told == 1 && entry.Text == "443");
        entry.Step(-1);
        Assert.True(draft.Right && told == 2);
        Assert.Equal("4.3", entry.Text);
    }

    /// <summary>In mmol/L what is typed is stored in mg/dL, and the same value again changes nothing.</summary>
    [Fact]
    public void TheUnitIsThePersons()
    {
        var set = new List<double>();
        var entry = new NumberEntry(Row(70, set.Add) with { Unit = GlucoseUnit.Mmol });
        Assert.Equal("3.9 mmol/L", entry.Choices[entry.Selected]);
        entry.Pick(entry.Choices.Count - 1);
        entry.Type("4.4");
        entry.Commit();
        Assert.Equal(79, Assert.Single(set), tolerance: 1);
    }

    public static TheoryData<string> GlucoseFormats =>
        [.. SettingsSpec.Numbers.Where(n => n.Value.Mmol != null).Select(n => n.Key)];

    /// <summary>The unit rounds what is shown: 300 mg/dL reads 16.6 mmol/L, which alone is 299. The cursor passing through a
    /// field changes nothing, by any way out, nor does typing the number that is there.</summary>
    [Theory]
    [MemberData(nameof(GlucoseFormats))]
    public void ANumberNobodyChangedStaysAsItIs(string format)
    {
        var spec = SettingsSpec.Numbers[format];
        for (var number = spec.Min; number <= spec.Max; number += spec.Step)
            foreach (var draft in new[] { null, new NumberDraft(() => { }) })
            {
                var set = new List<double>();
                var entry = new NumberEntry(
                    new NumberRow("Low", spec, number, set.Add) { Unit = GlucoseUnit.Mmol, Draft = draft });
                var shown = entry.Text;
                // Tab and a click (the view says what the field holds, then that it was left), Enter
                entry.Type(shown);
                entry.Commit();
                entry.Type(shown.Replace('.', ','));
                entry.Commit();
                Assert.True(set.Count == 0, $"{format} {number}: {shown} set {string.Join(", ", set)}");
                Assert.Equal(shown, entry.Text);
                Assert.True(!entry.Invalid && draft?.Right != false);
            }
    }

    /// <summary>Typed over and typed back before it is confirmed, it is the number it was; a number really changed is
    /// set.</summary>
    [Fact]
    public void ADraftsNumberComesBackWhole()
    {
        var value = 300.0;
        NumberEntry entry = null!;
        NumberRow Now() => new("Extremely high", SettingsSpec.Numbers["thresholdExtremelyHigh"], value, v =>
        {
            value = v;
            entry.Row = Now();
        })
        { Unit = GlucoseUnit.Mmol, Draft = new NumberDraft(() => { }) };
        entry = new NumberEntry(Now());
        Assert.Equal("16.6", entry.Text);
        foreach (var typed in new[] { "1", "16", "16.", "16.7" }) entry.Type(typed);
        Assert.Equal(301, value);
        entry.Type("16.6");
        Assert.Equal(300, value);
        entry.Step(1);
        entry.Step(-1);
        Assert.Equal(300, value);
    }

    /// <summary>A redraw with the same value keeps what is being typed; another value takes its place.</summary>
    [Fact]
    public void ARedrawKeepsWhatIsBeingTyped()
    {
        var entry = new NumberEntry(Row(72, _ => { }));
        entry.Type("6");
        entry.Row = Row(72, _ => { });
        Assert.Equal("6", entry.Text);
        entry.Row = Row(74, _ => { });
        Assert.Equal("74", entry.Text);
    }

    [Fact]
    public void ARefusedValueSaysWhyAndStaysAsItWas()
    {
        var set = new List<double>();
        var entry = new NumberEntry(Row(70, set.Add) with { Refuse = v => v == 75 ? "Another one has it" : null });
        entry.Pick(2);
        Assert.Equal("Another one has it", entry.Refused);
        Assert.Empty(set);
        entry.Pick(3);
        Assert.True(entry.Refused is null && set is [80]);
    }
}
