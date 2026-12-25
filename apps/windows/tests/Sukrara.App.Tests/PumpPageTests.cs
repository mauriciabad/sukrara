// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>A set change logged from the Pump page: it is said only once it is in the log, and for a moment it can be
/// taken back or given another of her sets.</summary>
public class PumpPageTests
{
    readonly FakeClock clock = new();
    readonly InMemorySettingsStore settings = new();

    (FixtureModel App, TreatmentsModel Treatments, PumpPageModel Page) Open()
    {
        settings.Set(
            new SetConfig([new MySet("minimed-extended", 7), new MySet("minimed-mio-advance", 3)]).Json,
            WindowsSettings.PumpSets);
        var app = MadeUpPerson.Of(clock, settings, pump: "auto");
        var treatments = new TreatmentsModel([], canWrite: true, app, clock);
        app.Sync(treatments);
        return (app, treatments, new PumpPageModel(treatments, app, clock));
    }

    static ValueList<Treatment> Sets(FixtureModel app) =>
        [.. app.TreatmentLog.Entries.Where(t => t.K == Treatment.Kind.Site)];

    [Fact]
    public Task AChangeIsLoggedWithTheSetUsedLast() => MainThread.Run(async () =>
    {
        var (app, _, page) = Open();
        var before = Sets(app).Count;
        var at = clock.Now.ToUnixTimeSeconds();
        Assert.Equal(LogAnswer.Logged, await page.LogChange(at));
        var logged = Sets(app);
        Assert.Equal(before + 1, logged.Count);
        var set = logged.Single(t => t.Id == page.Logged!.Treatment.Id);
        Assert.Equal((at, "minimed-extended", 7), (set.T, set.St, set.Sd));
        Assert.True(page.UndoAvailable);
        clock.Advance(PumpPageModel.UndoSeconds + 1);
        Assert.False(page.UndoAvailable);
    });

    [Fact]
    public Task ItCanBeTakenBackOrGivenAnotherSet() => MainThread.Run(async () =>
    {
        var (app, treatments, page) = Open();
        var before = Sets(app);
        await page.LogChange(clock.Now.ToUnixTimeSeconds());
        var id = page.Logged!.Treatment.Id;
        clock.Advance(5);
        Assert.Equal(LogAnswer.Logged, await page.ChangeType("minimed-mio-advance"));
        Assert.Equal(("minimed-mio-advance", 3), (page.Logged!.Treatment.St, page.Logged.Treatment.Sd));
        Assert.Equal("minimed-mio-advance", Sets(app).Single(t => t.Id == id).St);
        clock.Advance(5);
        app.Sync(treatments);
        Assert.True(await page.Undo());
        Assert.Null(page.Logged);
        Assert.Equal(before, Sets(app));
    });

    /// <summary>Two quick presses are one change, and Undo takes it back whole.</summary>
    [Fact]
    public Task TwoQuickPressesLogOneChange() => MainThread.Run(async () =>
    {
        var (app, treatments, page) = Open();
        var before = Sets(app);
        var now = clock.Now.ToUnixTimeSeconds();
        await Task.WhenAll(page.LogChange(now - 1800), page.LogChange(now - 1800));
        clock.Advance(1);
        Assert.Equal(LogAnswer.Logged, await page.LogChange(now - 3600));
        Assert.Equal(before.Count + 1, Sets(app).Count);
        Assert.Equal(now - 1800, page.Logged!.Treatment.T);
        app.Sync(treatments);
        Assert.True(await page.Undo());
        Assert.Equal(before, Sets(app));
    });

    /// <summary>A change nobody confirmed isn't said to be logged; once the log has it, it is, with its Undo.</summary>
    [Fact]
    public Task AChangeNobodyConfirmed() => MainThread.Run(async () =>
    {
        var (app, _, _) = Open();
        var late = new TaskCompletionSource<bool>();
        var log = new RecordingSender { Answer = _ => late.Task };
        var treatments = new TreatmentsModel([], canWrite: true, log, clock, (_, _) => Task.CompletedTask);
        var page = new PumpPageModel(treatments, app, clock);
        Assert.Equal(LogAnswer.Unconfirmed, await page.LogChange(clock.Now.ToUnixTimeSeconds()));
        Assert.True(page.Logged == null && !page.Confirmed());
        late.SetResult(true);
        await MainThread.Until(() => treatments.Rows.Count > 0);
        Assert.True(page.Confirmed() && page.Logged?.Treatment.Id == log.Sent[0].Id && !page.Confirmed());
    });

    /// <summary>What couldn't be stored is never said to be logged.</summary>
    [Fact]
    public Task AChangeThatIsntStoredIsntSaid() => MainThread.Run(async () =>
    {
        var (app, treatments, page) = Open();
        treatments.Actions = null;
        Assert.Equal(LogAnswer.Refused, await page.LogChange(clock.Now.ToUnixTimeSeconds()));
        Assert.Null(page.Logged);
        Assert.DoesNotContain(Sets(app), t => t.T == clock.Now.ToUnixTimeSeconds());
    });
}
#endif
