// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What the panel and Home show around the overview (PanelView.swift): every state says what it is and has its way
/// out, in the Mac's order.</summary>
public class PanelFrameTests
{
    readonly FakeClock clock = new();
    readonly InMemorySettingsStore settings = new();
    readonly List<(PageId Page, string? Where)> went = [];
    readonly List<string> links = [];
    int customs, adds, sets;

    FixtureModel Person(string? pump = null) => MadeUpPerson.Of(clock, settings, pump);

    ValueList<AttentionItem> Attention(AppModel model, Action? setup = null) => AttentionContent.Of(model, new AttentionLinks
    {
        Go = (page, where) => went.Add((page, where)),
        OpenLink = links.Add,
        CustomMute = () => customs++,
        Copy = _ => { },
        OpenSetup = setup,
    }, model.Now);

    PanelContent Panel(AppModel model) => PanelContent.Of(
        model, model.Now, (page, where) => went.Add((page, where)), () => adds++, () => sets++, () => customs++);

    // MARK: around the overview

    [Fact]
    public Task WithAllWellThereIsNothingToAttendTo() => MainThread.Run(() =>
    {
        var model = Person();
        Assert.Empty(Attention(model));
        var panel = Panel(model);
        Assert.True(panel.MadeUp);
        Assert.Null(panel.Add.Greyed);
        Assert.Equal(["Mute all", "Treatments", "Report"], panel.Tiles.Select(t => t.Act.Title));
        Assert.Equal(model.LinkName, panel.Whose);
        panel.Add.Do();
        Assert.Equal(1, adds);
    });

    [Fact]
    public Task WithAPumpItsTileAndItsSetAreThere() => MainThread.Run(() =>
    {
        var model = Person("auto");
        var panel = Panel(model);
        Assert.Equal("Pump", panel.Tiles[^1].Act.Title);
        panel.Tiles[^1].Act.Do();
        Assert.Equal((PageId.Pump, null), Assert.Single(went));
        Assert.Equal(model.LogsSetChanges, panel.SetChange != null);
        panel.SetChange!.Do();
        Assert.Equal(1, sets);
    });

    /// <summary>A pump page nobody has: the glucose says how it arrives, in a word and a symbol.</summary>
    [Fact]
    public Task TheStripSaysHowTheReadingsCome() => MainThread.Run(() =>
    {
        var model = Person();
        Assert.Equal("Internet", Panel(model).Path?.Word);
        model.NetworkChanged(online: false);
        var offline = Panel(model).Path!;
        Assert.Equal("Offline", offline.Word);
        Assert.Contains("can't arrive", offline.Help);
        PathBadge[] all = [new(new PathNow(LinkPath.Nearby)), new(new PathNow(LinkPath.Internet)), offline];
        Assert.Equal(3, all.Select(b => b.Glyph).Distinct().Count());
    });

    // MARK: why there is no value

    /// <summary>Every reason the app can give says what it is, and the button it offers does something or isn't there.</summary>
    [Fact]
    public Task EveryReasonHasItsWordsAndItsWay() => MainThread.Run(() =>
    {
        var model = Person();
        foreach (var reason in FixtureModel.Reasons.SelectMany(g => g.Reasons))
        {
            model.Tried = reason;
            var first = Attention(model)[0];
            Assert.Equal("reason", first.Id);
            var (title, buttons) = first switch
            {
                AttentionBlock b => (b.Title, b.Buttons),
                AttentionNotice n => (n.Content.Title, n.Content.Buttons),
                _ => throw new InvalidOperationException($"{first}"),
            };
            Assert.False(string.IsNullOrWhiteSpace(title), $"{reason}");
            // an update can't be got in a run without an updater: no button rather than one that does nothing
            if (reason.Action is null or NoDataReason.Offer.Update) Assert.Empty(buttons);
            else Assert.Equal(model.Reason!.Action, Assert.Single(buttons).Title);
        }
    });

    [Fact]
    public Task AWrongClockOpensWindowsPage() => MainThread.Run(() =>
    {
        var model = Person();
        model.Tried = FixtureModel.Reasons.SelectMany(g => g.Reasons).First(r => r.Action == NoDataReason.Offer.Clock);
        ((AttentionBlock)Attention(model)[0]).Buttons[0].Do();
        Assert.Equal([SourceTrouble.ClockSettings], links);
        model.Tried = FixtureModel.Reasons.SelectMany(g => g.Reasons).First(r => r.Action == NoDataReason.Offer.Follow);
        var follow = Attention(model)[0];
        (follow is AttentionBlock b ? b.Buttons[0] : ((AttentionNotice)follow).Content.Buttons[0]).Do();
        Assert.Equal((PageId.Settings, "source"), Assert.Single(went));
    });

    // MARK: the alerts

    [Fact]
    public Task MuteAllIsUndoneWhereItIsSaid() => MainThread.Run(async () =>
    {
        var model = Person();
        var tile = Panel(model).Tiles[0].Act;
        Assert.DoesNotContain(tile.Menu, a => a?.Title == "Unmute");
        // the first length mutes, the last opens the field
        tile.Menu[0]!.Do();
        await MainThread.Until(() => model.Alerts.Ui.MuteAllUntil != null);
        tile.Menu[^1]!.Do();
        Assert.Equal(1, customs);
        var block = Attention(model).OfType<AttentionBlock>().Single(b => b.Id == "mute-all");
        var muted = Panel(model).Tiles[0].Act;
        Assert.Equal(("Muted", "Unmute"), (muted.Title, muted.Menu[0]!.Title));
        block.Buttons[0].Do();
        await MainThread.Until(() => model.Alerts.Ui.MuteAllUntil is null);
        Assert.DoesNotContain(Attention(model), i => i.Id == "mute-all");
    });

    [Fact]
    public Task WhereNothingCanAlertMuteAllSaysWhy() => MainThread.Run(() =>
    {
        var model = new UnconnectedModel(new LaunchPlan(
            new LaunchMode.Fixture(), ServicesPlan.None,
            DataScope.Isolated(Path.Combine(Path.GetTempPath(), "sukrara-panel"))), settings);
        var panel = Panel(model);
        Assert.Equal("This version can't alert yet", panel.Tiles[0].Act.Greyed?.Reason);
        Assert.False(string.IsNullOrWhiteSpace(panel.Add.Greyed?.Reason));
        Assert.Null(panel.Path);
    });

    // MARK: setup and the settings' file

    [Fact]
    public Task SetupLeftHalfWaySaysSo() => MainThread.Run(() =>
    {
        var opened = 0;
        var item = Assert.IsType<AttentionBlock>(Assert.Single(Attention(Person(), () => opened++)));
        Assert.Equal("Setup isn't finished", item.Title);
        item.Buttons[0].Do();
        Assert.Equal(1, opened);
    });

    [Fact]
    public Task SettingsThatWereDamagedAreSaidUntilRead() => MainThread.Run(() =>
    {
        var folder = Directory.CreateTempSubdirectory("sukrara-lost").FullName;
        try
        {
            var path = Path.Combine(folder, "settings.json");
            File.WriteAllText(path, "{ not json");
            var file = new FileSettingsStore(path);
            var notice = SettingsTrouble.Of(file)!;
            Assert.Contains("defaults", notice.Title);
            notice.Buttons[0].Do();
            Assert.Null(SettingsTrouble.Of(file));
            Assert.Null(SettingsTrouble.Of(new FileSettingsStore(path)));
        }
        finally { Directory.Delete(folder, recursive: true); }
    });
}
#endif
