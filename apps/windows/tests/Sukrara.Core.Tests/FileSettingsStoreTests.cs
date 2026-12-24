// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core.Tests;

public sealed class FileSettingsStoreTests : IDisposable
{
    readonly string folder = Path.Combine(Path.GetTempPath(), "sukrara-settings-" + Guid.NewGuid().ToString("N"));
    readonly string path;

    public FileSettingsStoreTests() => path = new SukraraPaths(folder).Settings;

    public void Dispose()
    {
        if (Directory.Exists(folder)) Directory.Delete(folder, recursive: true);
    }

    FileSettingsStore Open() => new(path);

    [Fact]
    public void NothingStoredIsTheDefaults()
    {
        var store = Open();
        Assert.Equal("mixed", store.Value(WindowsSettings.MenubarValue));
        Assert.Equal(14, store.Value(WindowsSettings.ReportDays));
        Assert.False(File.Exists(path), "reading writes nothing");
    }

    /// <summary>Each kind of value a setting has, read back by the next run.</summary>
    [Fact]
    public void ItSurvivesAReopen()
    {
        var store = Open();
        store.Set("pill", WindowsSettings.MenubarValue);
        store.Set(false, WindowsSettings.MenubarColor);
        store.Set(30, WindowsSettings.ReportDays);
        store.Set(1_790_000_000.25, WindowsSettings.ManualStart);
        store.Set("""{"less":"Paseo «ñ»"}""", WindowsSettings.PumpModeNames);
        store.Set([1, 0, 255], WindowsSettings.Alerts);
        Assert.True(store.SetNumber(6, WindowsSettings.GraphHours));
        foreach (var s in new[] { store, Open() })
        {
            Assert.Equal("pill", s.Value(WindowsSettings.MenubarValue));
            Assert.False(s.Value(WindowsSettings.MenubarColor));
            Assert.Equal(30, s.Value(WindowsSettings.ReportDays));
            Assert.Equal(1_790_000_000.25, s.Value(WindowsSettings.ManualStart));
            Assert.Equal("""{"less":"Paseo «ñ»"}""", s.Value(WindowsSettings.PumpModeNames));
            Assert.Equal([1, 0, 255], s.Value(WindowsSettings.Alerts));
            Assert.Equal(6, s.Number(WindowsSettings.GraphHours));
        }
        Assert.Equal(["settings.json"], Directory.GetFiles(folder).Select(Path.GetFileName));
        Assert.Null(store.Unsaved);
    }

    [Fact]
    public void AValueOfAnotherTypeIsTheDefault()
    {
        var store = Open();
        store.Set("yes", new SettingSpec<string>(WindowsSettings.MenubarColor.Key, ""));
        store.Set(2.5, new SettingSpec<double>(WindowsSettings.ReportDays.Key, 0));
        store.Set("no base 64!", new SettingSpec<string>(WindowsSettings.Alerts.Key, ""));
        Assert.True(store.Value(WindowsSettings.MenubarColor));
        Assert.Equal(14, store.Value(WindowsSettings.ReportDays));
        Assert.Empty(store.Value(WindowsSettings.Alerts));
    }

    [Theory]
    [InlineData("{\"menubarValue\": \"pi")]
    [InlineData("")]
    [InlineData("[]")]
    [InlineData("null")]
    public void ABrokenFileIsKeptAside(string broken)
    {
        Directory.CreateDirectory(folder);
        File.WriteAllText(path, broken);
        var store = Open();
        Assert.Equal("mixed", store.Value(WindowsSettings.MenubarValue));
        Assert.Equal(broken, File.ReadAllText(Path.Combine(folder, "settings.broken.json")));
        store.Set("text", WindowsSettings.MenubarValue);
        Assert.Equal("text", Open().Value(WindowsSettings.MenubarValue));
    }

    [Fact]
    public void AChangeSaysItsKeyOnceStored()
    {
        var store = Open();
        var changed = new List<string>();
        store.Changed += key =>
        {
            Assert.Equal(store.Value(WindowsSettings.MenubarValue), Open().Value(WindowsSettings.MenubarValue));
            changed.Add(key);
        };
        store.Set("pill", WindowsSettings.MenubarValue);
        store.Set("pill", WindowsSettings.MenubarValue);
        store.Set("text", WindowsSettings.MenubarValue);
        Assert.Equal([WindowsSettings.MenubarValue.Key, WindowsSettings.MenubarValue.Key], changed);
    }

    [Fact]
    public async Task TwoThreadsLoseNothing()
    {
        var store = Open();
        var stop = TestContext.Current.CancellationToken;
        await Task.WhenAll(
            Task.Run(() => { for (var i = 1; i <= 40; i++) store.Set(i, WindowsSettings.ReportDays); }, stop),
            Task.Run(() => { for (var i = 1; i <= 40; i++) store.Set($"{i}", WindowsSettings.MenubarValue); }, stop));
        var again = Open();
        Assert.Equal((40, "40"), (again.Value(WindowsSettings.ReportDays), again.Value(WindowsSettings.MenubarValue)));
    }

    /// <summary>A file that can't be written (here a folder is in its place): the value is in force, the store says why
    /// it isn't stored, and the next change stores both.</summary>
    [Fact]
    public void WhatCantBeStoredIsInForceAndStoredLater()
    {
        var store = Open();
        Directory.CreateDirectory(path);
        store.Set("pill", WindowsSettings.MenubarValue);
        Assert.NotNull(store.Unsaved);
        Assert.Equal("pill", store.Value(WindowsSettings.MenubarValue));
        Directory.Delete(path);
        store.Set(false, WindowsSettings.MenubarColor);
        Assert.Null(store.Unsaved);
        Assert.Equal("pill", Open().Value(WindowsSettings.MenubarValue));
    }

    /// <summary>A file held by another app for good isn't taken for an empty one: the next change would write over it.
    /// </summary>
    [Fact]
    public void AFileThatCantBeReadIsntStartedOver()
    {
        Open().Set("pill", WindowsSettings.MenubarValue);
        using (new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.None))
            Assert.Throws<IOException>(() => Open());
        Assert.Equal("pill", Open().Value(WindowsSettings.MenubarValue));
    }
}
