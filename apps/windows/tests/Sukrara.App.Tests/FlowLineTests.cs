// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>The map of how the glucose arrives (<c>FlowLine</c>): its words are the contract's in both languages, every
/// map a computer can draw has a name for every stop and a sentence for Narrator, and its drops run when they should
/// (Android's FlowLineTest).</summary>
public class FlowLineTests
{
    /// <summary>Everything a computer can be told, so no state meets a word the catalog lacks.</summary>
    static readonly IReadOnlyList<FlowPicture> maps = [.. AllMaps()];

    static IEnumerable<FlowPicture> AllMaps()
    {
        foreach (var list in FlowList.AllCases)
            if (list != FlowList.Sensor) yield return FlowMap.List(list);
        FlowSource?[] sources =
        [
            null, .. FlowSource.AllCases
                .Where(s => s is not (FlowSource.Sensor or FlowSource.PhoneApp or FlowSource.DexcomApp)),
        ];
        FlowPump?[] pumps =
            [null, .. FlowPump.AllCases.Where(p => p is not (FlowPump.Omnipod5 or FlowPump.Aaps))];
        ValueMap<FlowLink, FlowNow>[] links =
        [
            ValueMap<FlowLink, FlowNow>.Empty,
            .. FlowLink.AllCases.SelectMany(l => new[] { FlowNow.Broken, FlowNow.Waiting }
                .Select(now => ValueMap<FlowLink, FlowNow>.Empty.With(l, now))),
        ];
        (bool Held, string? Name, string? Looper)[] whose =
            [(false, null, null), (true, "Ana", "Loop"), (false, "Ana", null)];
        foreach (var source in sources)
            foreach (var pump in pumps)
                foreach (var link in links)
                    foreach (var (held, name, looper) in whose)
                        yield return FlowMap.Of(new FlowState
                        {
                            Source = source,
                            Pump = pump,
                            PumpHeld = held,
                            PumpSaid = name != null,
                            Name = name,
                            Looper = looper,
                            Links = link,
                        });
    }

    [Fact]
    public void TheWordsAreTheContracts()
    {
        void Check(string id, string? key, Json texts)
        {
            Assert.True(key != null, id);
            foreach (var language in AppLanguage.AllCases)
            {
                AppLanguage.Forced = language;
                var want = System.Text.RegularExpressions.Regex.Replace(
                    texts.Child(id).String(language.RawValue)!, @"%(\d)\$s", "%$1$@");
                // the contract's word for any computer names the Mac
                if (id == "thisMac") want = want.Replace("Mac", "PC", StringComparison.Ordinal);
                Assert.Equal(want, L10n.T(key!));
            }
        }
        var words = maps.SelectMany(m => m.Stops.Select(s => s.Name).Concat(m.Says.SelectMany(s => s.Args)))
            .Select(n => n.Word).Distinct().Where(w => w.Brand == null && w != FlowWord.Given).ToList();
        Assert.Contains(FlowWord.ThisMac, words);
        foreach (var word in words) Check(word.RawValue, FlowTexts.English(word), FlowCases.Words);
        foreach (var say in maps.SelectMany(m => m.Says).Select(s => s.Say).Distinct())
            Check(say.RawValue, FlowTexts.English(say), FlowCases.Sentences);
    }

    [Fact]
    public void EveryMapOfAComputerIsSaid()
    {
        Assert.True(maps.Count > 500);
        foreach (var m in maps)
        {
            Assert.All(m.Stops, s => Assert.NotEmpty(FlowTexts.Name(s.Name)));
            var says = FlowTexts.Says(m);
            Assert.NotEmpty(says);
            Assert.DoesNotContain("%", says);
            Assert.True(char.IsUpper(says[0]), says);
        }
    }

    static readonly FlowFont font = new(12);

    static FlowPlan Plan(string name) =>
        FlowLayout.Of(FlowCases.Picture(name), 400, font, n => FlowCases.Word(n, "en"));

    [Fact]
    public void OnlyWhatIsNewHasADropAfterAChange()
    {
        var works = Plan("MiniMed 780G");
        var broken = Plan("MiniMed 780G: CareLink signed out");
        Assert.Equal(5, FlowRuns.Of(works, since: null).Count);
        Assert.Empty(FlowRuns.Of(broken, since: works));
        var back = Assert.Single(FlowRuns.Of(works, since: broken));
        Assert.Equal(FlowPlace.CareLink, works.Tracks[back.Track].Way.From);
        Assert.Equal(0, back.Start);
        // nothing new: no drop, then the rest; Sukrara's pop is part of the run
        static double End(FlowPlan plan, FlowPlan? since) => FlowRuns.End(plan, FlowRuns.Of(plan, since));
        Assert.Equal(0, End(broken, since: works));
        Assert.True(End(works, since: broken) > FlowRuns.Pop);
        Assert.Equal(0, End(Plan("Nothing connected yet"), since: null));
        // the maps that share a page, the sections of the lists, fit the beat, so they leave together
        foreach (var c in FlowCases.Cases.Where(c => c.Name.StartsWith("Choose ", StringComparison.Ordinal)))
            Assert.True(End(Plan(c.Name), since: null) <= FlowBeat.Every - FlowBeat.Rest, c.Name);
    }

    [Fact]
    public void ADropGoesFromStopToStopAndSukraraPops()
    {
        var plan = Plan("MiniMed 780G");
        var runs = FlowRuns.Of(plan, since: null);
        var run = runs[0];
        var points = plan.Tracks[run.Track].Points;
        Assert.Equal(points[0], FlowRuns.Drop(run, plan, run.Start));
        var near = FlowRuns.Drop(run, plan, run.End - 0.01)!.Value;
        Assert.True((near - points[^1]).Length < 0.1);
        Assert.Null(FlowRuns.Drop(run, plan, run.End));
        Assert.Equal(1, FlowRuns.Popped(runs, plan, 0));
        var lands = runs.Where(r => plan.Tracks[r.Track].Way.To == FlowPlace.Sukrara).Min(r => r.End);
        Assert.Equal(1.12, FlowRuns.Popped(runs, plan, lands + FlowRuns.Pop / 2), 1e-9);
    }

    // MARK: the loop

    /// <summary>Waiting moves its time on at once; the wait that would go past <paramref name="until"/> (ms) ends the
    /// loop, as closing the page does.</summary>
    sealed class Steps(double until) : IDisposable
    {
        readonly CancellationTokenSource closed = new();
        public double Ms { get; private set; }
        public List<string> Seen { get; } = [];

        public Task Run(double? fresh, double all) => FlowRuns.Loop(
            fresh, all, Sleep, step => Seen.Add($"{step} {Ms}"), closed.Token);

        Task Sleep(double ms, CancellationToken stop)
        {
            if (Ms + ms > until) closed.Cancel();
            stop.ThrowIfCancellationRequested();
            Ms += ms;
            return Task.CompletedTask;
        }

        public void Dispose() => closed.Dispose();
    }

    [Fact]
    public async Task TheDropsLeaveAgainAfterARest()
    {
        using var page = new Steps(19_500);
        await page.Run(fresh: null, all: 1500);
        Assert.Equal(["All 0", "Rest 1500", "All 9000", "Rest 10500", "All 18000", "Rest 19500"], page.Seen);
    }

    [Fact]
    public async Task AfterAChangeWhatIsNewGoesFirst()
    {
        using var page = new Steps(9000);
        await page.Run(fresh: 500, all: 1500);
        Assert.Equal(["New 0", "Rest 500", "All 9000"], page.Seen);
        // a break has nothing new: it rests, then every drop runs
        using var later = new Steps(9000);
        await later.Run(fresh: 0, all: 1500);
        Assert.Equal(["All 9000"], later.Seen);
    }

    [Fact]
    public async Task AMapWithNothingToMoveNeverStarts()
    {
        using var page = new Steps(60_000);
        await page.Run(fresh: null, all: 0);
        Assert.Empty(page.Seen);
        Assert.Equal(0, page.Ms);
    }

    // MARK: the drawing

    static readonly FlowInks inks = new(
        Color.Hex(0x1B1B1B), Color.Hex(0x5F5F5F), Color.Hex(0xC42B1C), Color.Hex(0xFFFFFF), Strong: false);

    /// <summary>Every service on the map has its icon: a missing file would leave its circle empty.</summary>
    [Fact]
    public void EveryServiceHasItsIcon()
    {
        foreach (var service in AppService.AllCases)
        {
            Assert.True(service.Picture != null, $"{service}");
            using var picture = new SkiaSharp.SKBitmap(64, 64);
            using (var sk = new SkiaSharp.SKCanvas(picture)) ServiceArt.Draw(sk, service, new Rect(0, 0, 64, 64));
            Assert.True(picture.GetPixel(32, 32).Alpha == 255, $"{service}");
            Assert.Equal(0, picture.GetPixel(0, 0).Alpha);
        }
    }

    /// <summary>Red only where something stopped: a map that works, or only waits, shows none.</summary>
    [Fact]
    public void OnlyWhatStoppedIsRed()
    {
        static bool Red(FlowPlan plan)
        {
            // Sukrara's lime and the apps' icons have colours of their own: only the ways are looked at
            using var picture = new FlowCanvas(plan, null, 1, font, inks).Picture(2);
            return plan.Tracks.SelectMany(t => t.Points.Take(t.Cut)).Any(p =>
            {
                var c = picture.GetPixel((int)(p.X * 2), (int)(p.Y * 2));
                return c.Alpha > 200 && c.Red > 170 && c.Green < 80;
            });
        }
        Assert.True(Red(Plan("MiniMed 780G: CareLink signed out")));
        Assert.False(Red(Plan("MiniMed 780G")));
        Assert.False(Red(Plan("Nothing connected yet")));
    }

    /// <summary>Half way through a change the map is between the two, and drawn without a fault for every
    /// pair.</summary>
    [Fact]
    public void AChangeIsDrawnBetweenAnyTwoMaps()
    {
        var plans = FlowCases.OnAComputer.Select(c => FlowLayout.Of(c.Picture, 312, font, FlowTexts.Name)).ToList();
        for (var i = 1; i < plans.Count; i++)
            foreach (var progress in new[] { 0, 0.5, 0.9 })
            {
                var canvas = new FlowCanvas(plans[i], plans[i - 1], progress, font, inks);
                using var picture = canvas.Picture(1);
                Assert.Equal((int)Math.Ceiling(plans[i].Height), picture.Height);
            }
    }
}
