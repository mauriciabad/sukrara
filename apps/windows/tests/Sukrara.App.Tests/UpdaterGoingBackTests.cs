// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json.Nodes;
using Sukrara.Core;
using Sukrara.Desktop;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>This Sukrara over the files of a newer one, as after <i>Go back</i>: formats aren't migrated (CLAUDE.md), so this
/// is what the person finds. The website's page for going back says the same. Nothing is ever written over: what this
/// version can't read is set aside. (The readings, the treatments, the keys and the passwords are the logic's.)</summary>
public sealed class UpdaterGoingBackTests : IDisposable
{
    readonly SukraraPaths paths = new(Path.Combine(Path.GetTempPath(), "sukrara-back-" + Guid.NewGuid().ToString("N")));
    readonly FakeClock clock = new();

    public UpdaterGoingBackTests() => Directory.CreateDirectory(paths.Data);

    public void Dispose() => Directory.Delete(paths.Root, recursive: true);

    static void Change(string file, Action<JsonObject> newer)
    {
        var json = JsonNode.Parse(File.ReadAllText(file))!.AsObject();
        newer(json);
        File.WriteAllText(file, json.ToJsonString());
    }

    [Fact]
    public void SettingsStayButTheOnesTheNewerVersionStoresAnotherWay()
    {
        var store = new FileSettingsStore(paths.Settings);
        store.Set(6, WindowsSettings.GraphHours.Spec);
        store.Set("floating", WindowsSettings.GlucosePlace);
        Change(paths.Settings, s =>
        {
            s["ofTheNewerVersion"] = 1;
            s[WindowsSettings.GlucosePlace.Key] = new JsonObject { ["place"] = "floating" };
        });
        store = new FileSettingsStore(paths.Settings);
        Assert.Null(store.Lost);
        Assert.Equal(6, store.Value(WindowsSettings.GraphHours.Spec));
        // this one is its default again, without a word
        Assert.Equal(WindowsSettings.GlucosePlace.DefaultValue, store.Value(WindowsSettings.GlucosePlace));
        // what it doesn't know it keeps, for the newer version that comes next
        store.Set("large", WindowsSettings.FloatingSize);
        Assert.Contains("ofTheNewerVersion", File.ReadAllText(paths.Settings));
    }

    [Fact]
    public void ASettingsFileOfAnotherShapeIsSaidAndTheOneBeforeItComesBack()
    {
        var store = new FileSettingsStore(paths.Settings);
        store.Set(6, WindowsSettings.GraphHours.Spec);
        store.Set("large", WindowsSettings.FloatingSize);
        File.WriteAllText(paths.Settings, "[\"another shape\"]");
        store = new FileSettingsStore(paths.Settings, clock);
        Assert.True(store.Lost?.Restored);
        Assert.Equal(6, store.Value(WindowsSettings.GraphHours.Spec));
    }

    [Fact]
    public void AlertsStartWithNothingMuted()
    {
        File.WriteAllText(new AlertStateFile(paths).Url, """{"v":999,"engine":{"v":999},"mirror":{},"mirrored":false}""");
        Assert.Null(new AlertStateFile(paths).Load(clock.Now));
    }

    [Fact]
    public void TheUpdatersOwnMemoryIsReadWhateverIsNewInIt()
    {
        var file = Path.Combine(paths.Root, "updates.json");
        StoreFiles.Write(StoreFiles.Encode(new UpdateMemory(Skipped: "0.2.0", Installing: "0.3.0")), file);
        Change(file, m => m["ofTheNewerVersion"] = true);
        Assert.Equal("0.3.0", StoreFiles.Decode<UpdateMemory>(StoreFiles.Read(file)!)?.Installing);
    }
}
