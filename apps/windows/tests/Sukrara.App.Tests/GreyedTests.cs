// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.RegularExpressions;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What the tests of the settings share: a model over settings in memory, and the app's sources.</summary>
static class Scratch
{
    /// <summary>The settings over a fresh store, following nobody.</summary>
    /// <param name="own">This PC's own settings: every page can be changed.</param>
    public static SettingsModel Settings(WearerSettings? wearer = null, bool own = false, SettingsStoring? store = null)
    {
        var model = new SettingsModel(store ?? new InMemorySettingsStore(), wearer, version: "0");
        if (own) model.UseOwn();
        return model;
    }

    public static SettingsHost Host(SettingsModel model) => new(model);

    /// <summary>A pump whose data has come.</summary>
    public static PumpState Pump(string id, string? system = "minimed_780g") => PumpState.None with
    {
        Source = new PumpSourceInfo(
            id, system, PumpAlgorithm.Pump,
            new PumpCaps(
                LiveRate: true, SeparatesAutoBoluses: true, SendsIob: true, SendsMinus: false, SendsMax: false,
                LiveBolus: true),
            PumpRank.Online, EveryS: 300, DelayS: 0),
    };

    /// <summary>Every form there is: the start page, each page and the pages inside it.</summary>
    public static IEnumerable<(string Name, SettingsForm Form)> Forms(SettingsHost host)
    {
        foreach (var pane in SettingsPane.AllCases.Where(p => p.Exists))
        {
            yield return (pane.RawValue, SettingsForms.Of(pane, host)!);
            foreach (var page in pane.Pages) yield return ($"{pane.RawValue}/{page.Id}", SettingsForms.Of(page, host));
        }
    }

    static readonly string root = Path.GetFullPath(Path.Combine(Contracts.Root, "..", "apps", "windows", "src"));

    /// <summary>The app's sources under <paramref name="folder"/>, C# and XAML, but the files named.</summary>
    public static IEnumerable<(string File, string Text)> Sources(string folder, params string[] but) =>
        Directory.EnumerateFiles(Path.Combine(root, folder), "*.*", SearchOption.AllDirectories)
            .Where(f => Path.GetExtension(f) is ".cs" or ".xaml" && !f.Contains(@"\obj\", StringComparison.Ordinal)
                && !f.Contains(@"\bin\", StringComparison.Ordinal) && !but.Contains(Path.GetFileName(f)))
            .Select(f => (Path.GetFileName(f), File.ReadAllText(f)));

    /// <summary>The lines of <paramref name="sources"/> with <paramref name="pattern"/> outside comments, as
    /// "File.cs:12".</summary>
    public static IEnumerable<string> Uses(this IEnumerable<(string File, string Text)> sources, string pattern) =>
        from source in sources
        from line in source.Text.Split('\n').Index()
        where Regex.IsMatch(line.Item, pattern) && !line.Item.TrimStart().StartsWith("//", StringComparison.Ordinal)
        select $"{source.File}:{line.Index + 1}";
}

/// <summary>Greyed means explained (docs/SETTINGS.md §2): a dimmed control has its reason, and nothing does when it
/// works.</summary>
public class GreyedTests
{
    [Fact]
    public void TheOuterReasonComesFirst()
    {
        Assert.Null(Greyed.Unless(true, "Needs a pump"));
        Assert.Equal("Needs a pump", Greyed.Unless(false, "Needs a pump")?.Reason);
        Assert.Equal("Needs a pump", (Greyed.Unless(false, "Needs a pump") ?? Greyed.BySwitch(false))?.Reason);
        Assert.Equal("Needs the switch above on", (Greyed.Unless(true, "Needs a pump") ?? Greyed.BySwitch(false))?.Reason);
        Assert.Null(Greyed.BySwitch(true));
        Assert.Null(Greyed.During(false));
        Assert.Equal("One moment…", Greyed.During(true)?.Reason);
        Assert.Equal("Comes from their phone", Greyed.Theirs(true)?.Reason);
    }

    /// <summary>A row that doesn't write its reason stands under what does: its group's title (or the title over a group
    /// without one), a row above it in the group, or for the page's one reason the row that says it: <i>Settings from</i>,
    /// <i>Insulin pump</i> or what is worn, the page's own switch.</summary>
    [Fact]
    public void EveryGreyedRowOfThePagesSaysWhy()
    {
        var silent = new List<string>();
        foreach (var model in new[] { Scratch.Settings(), Scratch.Settings(own: true) })
            foreach (var (name, form) in Scratch.Forms(Scratch.Host(model)))
            {
                SettingsSection? titled = null;
                foreach (var section in form.Sections)
                {
                    if (section.Title != null) titled = section;
                    var over = form.Sections.TakeWhile(s => s != section).ToList();
                    foreach (var row in section.Rows.Where(r => r.Greyed != null))
                    {
                        Assert.False(string.IsNullOrWhiteSpace(row.Greyed!.Reason), $"{name}: {row.Title}");
                        var said = row.Says || section.Greyed != null || titled?.Greyed != null
                            || section.Rows.TakeWhile(r => r != row).Any()
                            || row.Greyed.Reason == Greyed.Theirs(true)!.Reason && over.Any(s => s.Id == "settings-from")
                            || row.Greyed.Reason == model.PumpNeeds?.Reason
                                && over.Any(s => s.Id == "choose-pump" || s.Rows is [WornRow, ..])
                            || row.Greyed.Reason == Greyed.BySwitch(false)!.Reason
                                && over.Any(s => s.Rows is [SwitchRow { IsOn: false }]);
                        if (!said) silent.Add($"{name}: {row.Title}: {row.Greyed.Reason}");
                    }
                }
            }
        Assert.True(silent.Count == 0, string.Join("\n", silent));
    }

    /// <summary>Nothing is dimmed but by <c>Greyable</c>, which asks for the reason (and a menu's line, whose reason stands at
    /// its right edge: Controls.cs).</summary>
    [Fact]
    public void NothingIsDisabledWithoutAReason() =>
        Assert.Empty(Scratch.Sources("Sukrara", "Greyable.cs", "Controls.cs").Uses(@"\bIsEnabled\s*="));
}
