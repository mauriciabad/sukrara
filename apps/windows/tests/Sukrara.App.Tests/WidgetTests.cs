// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG // over the made-up person of the debug builds
using System.Runtime.CompilerServices;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Threading.Channels;
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What the tests of the widgets share: a board that isn't Windows', and what a Sukrara says to it.</summary>
sealed class WidgetWorld
{
    /// <summary>A made-up board: it keeps each widget's last card, as Windows' does.</summary>
    public sealed class MadeUpBoard : WidgetBoard
    {
        public List<PlacedWidget> Before { get; } = [];
        public Dictionary<string, WidgetCard> Shows { get; } = [];
        public int Taken { get; private set; }
        public bool Refuses { get; set; }
        public IReadOnlyList<PlacedWidget> Placed => Before;

        public void Show(string id, WidgetCard card)
        {
            if (Refuses) throw new InvalidOperationException("the board isn't there");
            Shows[id] = card;
            Taken++;
        }
    }

    public FakeClock Clock { get; } = new();
    public MadeUpBoard Board { get; } = new();
    public List<string> Opened { get; } = [];
    public WidgetsOnBoard Widgets { get; }
    readonly SnapshotProvider snapshots;
    Channel<WidgetSnapshot?> sukrara = Channel.CreateUnbounded<WidgetSnapshot?>();

    public WidgetWorld()
    {
        snapshots = new SnapshotProvider(Listen, Clock);
        Widgets = new WidgetsOnBoard(Board, snapshots, Opened.Add);
    }

    async IAsyncEnumerable<WidgetSnapshot?> Listen([EnumeratorCancellation] CancellationToken stop)
    {
        // each time the board opens is a new listener: it hears only what is said from then on
        var said = sukrara = Channel.CreateUnbounded<WidgetSnapshot?>();
        listens.Release();
        await foreach (var snapshot in said.Reader.ReadAllAsync(stop)) yield return snapshot;
    }

    readonly SemaphoreSlim listens = new(0);

    /// <summary>The board opens, or closes, with these widgets on it.</summary>
    public async Task Open(params PlacedWidget[] widgets)
    {
        foreach (var w in widgets) Widgets.Placed(w with { Active = true });
        Assert.True(await listens.WaitAsync(TimeSpan.FromSeconds(30)), "Sukrara is listened to while the board is open");
        Widgets.Refresh();
    }

    public void Close(params PlacedWidget[] widgets)
    {
        foreach (var w in widgets) Widgets.Deactivated(w.Id);
        Widgets.Refresh();
    }

    /// <summary>Sukrara says it, and the board shows it; null = Sukrara has ended.</summary>
    public async Task Says(WidgetSnapshot? snapshot)
    {
        var heard = new TaskCompletionSource();
        void Heard() => heard.TrySetResult();
        snapshots.Changed += Heard;
        sukrara.Writer.TryWrite(snapshot);
        await heard.Task.WaitAsync(TimeSpan.FromSeconds(30));
        snapshots.Changed -= Heard;
        Widgets.Refresh();
    }

    /// <summary>Time passes, awake or asleep, and the open board is looked at again.</summary>
    public void Later(double seconds)
    {
        Clock.Advance(seconds);
        Widgets.Refresh();
    }

    public static PlacedWidget Placed(WidgetKind kind, WidgetSize size = WidgetSize.Medium) =>
        new($"{kind}-{size}", kind, size, Active: false);

    /// <summary>Three hours of readings, the newest <paramref name="mgdl"/> and just taken.</summary>
    public WidgetSnapshot Snapshot(int mgdl = 143, NoDataReason? reason = null, int readings = 180)
    {
        var now = Clock.Now.ToUnixTimeSeconds();
        return new WidgetSnapshot
        {
            WrittenAt = now,
            Data = new CardData
            {
                Now = now,
                Readings = [.. Enumerable.Range(0, readings).Select(i =>
                    new GraphReading(now - (readings - 1 - i) * 60, mgdl - (readings - 1 - i) % 9, 0.4))],
            },
            Config = new GraphConfig(),
            Unit = GlucoseUnit.Mgdl,
            Reason = reason,
        };
    }
}

/// <summary>What is read out of a card.</summary>
static partial class WidgetCards
{
    public static JsonElement Body(this WidgetCard card) => JsonDocument.Parse(card.Template).RootElement.GetProperty("body");

    public static Dictionary<string, string> Texts(this WidgetCard card) =>
        JsonSerializer.Deserialize<Dictionary<string, string>>(card.Data)!;

    /// <summary>Everything it says, to eyes or to Narrator; the pictures are left out.</summary>
    public static string Says(this WidgetCard card) =>
        string.Join(" | ", card.Texts().Where(t => t.Key is not ("light" or "dark" or "width" or "height")).Select(t => t.Value));

    public static bool HasPicture(this WidgetCard card) => card.Texts().ContainsKey("light");

    public static SKBitmap Picture(this WidgetCard card, bool dark = false) => SKBitmap.Decode(
        Convert.FromBase64String(card.Texts()[dark ? "dark" : "light"]["data:image/png;base64,".Length..]));

    [GeneratedRegex(@"\$\{(\w+)\}")]
    public static partial Regex Bindings { get; }
}

/// <summary>What one card is.</summary>
public class WidgetEntryViewTests
{
    readonly WidgetWorld world = new();

    SnapshotEntry Entry(WidgetSnapshot snapshot, double after = 0) => new(world.Clock.Now.AddSeconds(after), snapshot);

    static IEnumerable<(BoardWidget Widget, WidgetSize Size)> All =>
        SukraraWidgetBundle.Widgets.SelectMany(w => w.Sizes.Select(s => (w, s)));

    /// <summary>One graph everywhere: the picture is the renderer's, of the widget's registered surface, in both themes.</summary>
    [Fact]
    public void EachIsItsSurfacesPictureLightAndDark()
    {
        var snapshot = world.Snapshot();
        foreach (var (widget, size) in All)
        {
            var card = WidgetEntryView.Card(widget.Kind, size, Entry(snapshot));
            foreach (var dark in new[] { false, true })
            {
                using var shown = card.Picture(dark);
                Assert.Equal((size.Picture.Width * 2, size.Picture.Height * 2), (shown.Width, shown.Height));
                var room = new Size(size.Picture.Width - 24, size.Picture.Height - 24);
                using var drawn = GlucoseCard.WidgetImage(
                    widget.Kind.Surface, room, snapshot.Config, snapshot.Data, snapshot.Unit, dark, tinted: false, 2, 12);
                // the round corners apart: the rows between them
                for (var y = 16; y < shown.Height - 16; y += 3)
                    for (var x = 0; x < shown.Width; x += 3)
                        Assert.Equal(drawn.GetPixel(x, y), shown.GetPixel(x, y));
                Assert.Equal(0, shown.GetPixel(0, 0).Alpha);
            }
            // one of the two pictures, whatever the board says its theme is, and one size on the board for both
            var pictures = card.Body().EnumerateArray().Where(e => e.GetProperty("type").GetString() == "Image").ToList();
            Assert.Equal(
                ["""${$host.hostTheme=="dark"}""", """${$host.hostTheme!="dark"}"""],
                pictures.Select(p => p.GetProperty("$when").GetString()));
            Assert.Equal(["${dark}", "${light}"], pictures.Select(p => p.GetProperty("url").GetString()));
            Assert.Equal($"{size.Picture.Width}px", card.Texts()["width"]);
            // a card is sent whole each time: it stays small
            Assert.True(card.Data.Length < 300_000, $"{widget.Kind} {size}: {card.Data.Length}");
        }
    }

    /// <summary>The sizes the layout tests draw every scene at (surfaces.json) are the ones people get.</summary>
    [Fact]
    public void TheRegistryHasTheseSizes()
    {
        var registered = Contracts.Object("graph/surfaces/surfaces.json").Child("windows").Array("surfaces");
        foreach (var widget in SukraraWidgetBundle.Widgets)
            Assert.Equal(
                widget.Sizes.Select(s => $"[{s.Picture.Width - 24},{s.Picture.Height - 24}]"),
                registered.Single(e => e.String("id") == widget.Kind.Surface.RawValue).Array("sizes")
                    .Select(s => Regex.Replace(s.Element.GetRawText(), @"\s", "")));
    }

    /// <summary>What the layout asks for is in the data: a hole would show as "${…}".</summary>
    [Fact]
    public void NoTextIsMissing()
    {
        SnapshotEntry?[] entries = [null, new(world.Clock.Now, null), Entry(world.Snapshot())];
        foreach (var card in entries.Select(e => WidgetEntryView.Card(WidgetKind.Value, WidgetSize.Medium, e)))
        {
            var asked = WidgetCards.Bindings.Matches(card.Template).Select(m => m.Groups[1].Value).ToHashSet();
            Assert.Equal(asked.Order(), card.Texts().Keys.Order());
            Assert.Contains($"\"verb\": \"{WidgetEntryView.Open}\"", card.Template, StringComparison.Ordinal);
        }
    }

    /// <summary>What Narrator says is the card's sentence, in the person's language, with its age.</summary>
    [Theory, InlineData("en"), InlineData("es")]
    public void NarratorHearsTheCardsSentence(string language)
    {
        AppLanguage.Forced = AppLanguage.FromRawValue(language);
        var snapshot = world.Snapshot();
        foreach (var (widget, size) in All)
            foreach (var after in new[] { 0.0, 400, 1300, 4 * 3600 })
            {
                var entry = Entry(snapshot, after);
                var card = WidgetEntryView.Card(widget.Kind, size, entry);
                Assert.Equal(
                    GlucoseCard.AccessibilityLabel(entry.Data!, snapshot.Unit, widget.Kind.Surface, snapshot.Config),
                    card.Texts()["spoken"]);
                Assert.All(card.Body().EnumerateArray().Take(2), p => Assert.Equal("${spoken}", p.GetProperty("altText").GetString()));
            }
    }

    /// <summary>The time under a card has its day: a card left on the board reads as old the next day.</summary>
    [Fact]
    public void TheReadingsTimeIsWrittenWithItsDay()
    {
        AppLanguage.Forced = AppLanguage.En;
        var snapshot = world.Snapshot();
        var taken = DateTimeOffset.FromUnixTimeSeconds((long)snapshot.Data.Latest!.T).ToLocalTime();
        var day = taken.ToString("ddd", System.Globalization.CultureInfo.CurrentCulture);
        foreach (var after in new[] { 0.0, 60, 1300, 20 * 3600 })
            Assert.Equal(
                $"Last reading {day} {Clock.Time(taken)}",
                WidgetEntryView.Card(WidgetKind.Graph, WidgetSize.Large, Entry(snapshot, after)).Texts()["from"]);
    }

    /// <summary>With no reading a widget says why, in words that are Windows' and not the Mac's; a value is never hidden by
    /// one.</summary>
    [Theory, InlineData("en"), InlineData("es")]
    public void EveryReasonHasItsWords(string language)
    {
        AppLanguage.Forced = AppLanguage.FromRawValue(language);
        var seen = new HashSet<string>();
        foreach (var reason in FixtureModel.Reasons.SelectMany(r => r.Reasons))
        {
            var card = WidgetEntryView.Card(
                WidgetKind.Combined, WidgetSize.Medium, Entry(world.Snapshot(reason: reason, readings: 0)));
            Assert.False(card.HasPicture());
            var texts = card.Texts();
            Assert.All(["noData", "title", "next"], k => Assert.NotEqual("", texts[k]));
            Assert.DoesNotContain("Mac", card.Says(), StringComparison.Ordinal);
            seen.Add(texts["title"]);
            Assert.True(WidgetEntryView.Card(
                WidgetKind.Combined, WidgetSize.Medium, Entry(world.Snapshot(reason: reason))).HasPicture());
        }
        Assert.True(seen.Count > 25, $"{seen.Count} titles");
        Assert.Contains(language == "en" ? "Waiting for them to allow this PC" : "Esperando a que permita este PC", seen);
    }
}

/// <summary>What the board shows, and when: a number only while it is open and Sukrara answers.</summary>
public class WidgetsOnBoardTests
{
    static readonly PlacedWidget value = WidgetWorld.Placed(WidgetKind.Value);
    static readonly PlacedWidget graph = WidgetWorld.Placed(WidgetKind.Graph, WidgetSize.Large);

    readonly WidgetWorld world = new();

    WidgetCard Shown(PlacedWidget widget) => world.Board.Shows[widget.Id];

    /// <summary>No glucose in it: no picture, and no number in its words.</summary>
    void NoNumber(PlacedWidget widget)
    {
        Assert.False(Shown(widget).HasPicture());
        Assert.DoesNotMatch(@"\d", Shown(widget).Says());
    }

    void SaysOpenSukrara(PlacedWidget widget)
    {
        NoNumber(widget);
        Assert.Equal(new WidgetWords().OpenApp, Shown(widget).Texts()["title"]);
    }

    /// <summary>A card left there by a program that was ended, or before the PC was off, goes as soon as this one starts.</summary>
    [Fact]
    public void WhatWasOnTheBoardBeforeRests()
    {
        world.Board.Before.Add(value);
        world.Board.Shows[value.Id] = WidgetEntryView.Card(
            value.Kind, value.Size, new SnapshotEntry(world.Clock.Now, world.Snapshot()));
        Assert.True(Shown(value).HasPicture());
        world.Widgets.Start();
        Assert.Null(world.Widgets.Refresh());
        NoNumber(value);
        Assert.False(world.Widgets.Empty);
    }

    [Fact]
    public async Task ANumberIsThereOnlyWhileTheBoardIsOpen()
    {
        await world.Open(value, graph);
        // Sukrara hasn't answered yet
        NoNumber(value);
        await world.Says(world.Snapshot(143));
        Assert.Contains("143", Shown(value).Says(), StringComparison.Ordinal);
        Assert.True(Shown(graph).HasPicture());
        world.Close(value);
        NoNumber(value);
        Assert.True(Shown(graph).HasPicture());
        world.Close(graph);
        NoNumber(graph);
        Assert.Null(world.Widgets.Refresh()); // and nothing to wait for
    }

    /// <summary>What was heard when the board was open before is no beginning for the next time.</summary>
    [Fact]
    public async Task OpenedAgainItBeginsWithoutTheOldNumber()
    {
        await world.Open(value);
        await world.Says(world.Snapshot(143));
        world.Close(value);
        world.Clock.Advance(60);
        await world.Open(value);
        NoNumber(value);
        await world.Says(world.Snapshot(151));
        Assert.Contains("151", Shown(value).Says(), StringComparison.Ordinal);
    }

    /// <summary>Sukrara says nothing more, though it runs: the card ages by itself at the steps every surface has.</summary>
    [Fact]
    public async Task AValueAgesByItself()
    {
        AppLanguage.Forced = AppLanguage.En;
        await world.Open(value);
        await world.Says(world.Snapshot(143));
        var fresh = Shown(value).Texts();
        Assert.DoesNotContain("old", fresh["spoken"], StringComparison.Ordinal);
        world.Later(5 * 60 + 2);
        var old = Shown(value).Texts();
        Assert.Contains("old reading", old["spoken"], StringComparison.Ordinal);
        Assert.NotEqual(fresh["light"], old["light"]); // struck through
        world.Later(15 * 60);
        Assert.DoesNotContain("143", Shown(value).Says(), StringComparison.Ordinal);
        Assert.Contains("no reading since", Shown(value).Texts()["spoken"], StringComparison.Ordinal);
    }

    /// <summary>The PC slept with the board open: the first look after it has no number, however little of its own time the
    /// program lived.</summary>
    [Fact]
    public async Task AfterANightNoNumberIsLeft()
    {
        await world.Open(value, graph);
        await world.Says(world.Snapshot(143));
        Assert.True(world.Widgets.Refresh() <= 2, "an open board is looked at every two seconds");
        world.Later(8 * 3600);
        Assert.DoesNotContain("143", Shown(value).Says(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task WhenSukraraEndsTheNumberGoesAtOnce()
    {
        await world.Open(value, graph);
        await world.Says(world.Snapshot(143));
        await world.Says(null);
        SaysOpenSukrara(value);
        SaysOpenSukrara(graph);
        // open again
        await world.Says(world.Snapshot(150));
        Assert.True(Shown(value).HasPicture());
    }

    /// <summary>The clock set back doesn't make a reading young again for longer than it is.</summary>
    [Fact]
    public async Task AClockSetBackIsTakenUp()
    {
        await world.Open(value);
        await world.Says(world.Snapshot(143));
        world.Later(6 * 60);
        var old = Shown(value);
        world.Later(-5 * 60);
        Assert.NotEqual(old, Shown(value));
    }

    [Fact]
    public async Task NothingIsDrawnTwice()
    {
        await world.Open(value);
        await world.Says(world.Snapshot());
        var taken = world.Board.Taken;
        world.Later(2);
        world.Later(2);
        Assert.Equal(taken, world.Board.Taken);
        // another size is another picture
        world.Widgets.Placed(value with { Size = WidgetSize.Large, Active = true });
        world.Widgets.Refresh();
        using var picture = Shown(value).Picture();
        Assert.Equal(728, picture.Height);
    }

    /// <summary>A board that doesn't take the card without a number is given it again.</summary>
    [Fact]
    public async Task WhatTheBoardRefusesIsTriedAgain()
    {
        await world.Open(value);
        await world.Says(world.Snapshot(143));
        world.Board.Refuses = true;
        world.Close(value);
        Assert.Contains("143", Shown(value).Says(), StringComparison.Ordinal);
        Assert.Equal(WidgetsOnBoard.Again, world.Widgets.Refresh());
        world.Board.Refuses = false;
        Assert.Null(world.Widgets.Refresh());
        NoNumber(value);
    }

    /// <summary>Settings of another version, a drawing that fails: the card before mustn't stay.</summary>
    [Fact]
    public async Task ACardThatCantBeDrawnSaysToOpenSukrara()
    {
        await world.Open(value);
        await world.Says(world.Snapshot(143));
        await world.Says(world.Snapshot() with { Config = null! });
        SaysOpenSukrara(value);
    }

    /// <summary>The program ends in order: no number stays behind.</summary>
    [Fact]
    public async Task TheEndLeavesNoNumber()
    {
        using var stop = new CancellationTokenSource();
        await world.Open(value);
        await world.Says(world.Snapshot());
        var running = world.Widgets.Run(stop.Token);
        await stop.CancelAsync();
        await running;
        NoNumber(value);
    }

    [Fact]
    public void ARemovedWidgetIsForgotten()
    {
        world.Widgets.Placed(value);
        world.Widgets.Refresh();
        world.Widgets.Removed(value.Id);
        world.Board.Shows.Clear();
        world.Widgets.Refresh();
        Assert.Empty(world.Board.Shows);
        Assert.True(world.Widgets.Empty);
    }

    [Fact]
    public void AClickOpensThePanel()
    {
        world.Widgets.Clicked("something else");
        Assert.Empty(world.Opened);
        world.Widgets.Clicked(WidgetEntryView.Open);
        Assert.IsType<AppLink.Panel>(AppLink.Of(Assert.Single(world.Opened)));
        // and it is one the app starts with
        Assert.NotNull(LaunchPlan.LinkIn(world.Opened));
    }
}

/// <summary>From the model to the widgets' program, over a real pipe of this process.</summary>
public class WidgetFeedTests
{
    static string Pipe() => $"sukrara-tests.{Guid.NewGuid():N}";

    static async Task<WidgetSnapshot?> Next(IAsyncEnumerator<WidgetSnapshot?> heard)
    {
        Assert.True(await heard.MoveNextAsync().AsTask().WaitAsync(TimeSpan.FromSeconds(30)));
        return heard.Current;
    }

    [Fact]
    public Task TheWidgetsHearWhatTheModelShows() => MainThread.Run(async () =>
    {
        var name = Pipe();
        var world = new FixtureWorld(settings: s => s.Set(6, WindowsSettings.WidgetHours.Spec));
        using var stop = new CancellationTokenSource();
        await using var heard = WidgetPipe.Listen(name, stop.Token).GetAsyncEnumerator(stop.Token);
        // no Sukrara yet
        Assert.Null(await Next(heard));
        using var feed = new WidgetFeed(name);
        feed.Follow(world.App);
        var first = await Next(heard);
        while (first is null) first = await Next(heard);
        Assert.Equal(world.App.CardData.Readings, first.Data.Readings);
        Assert.Equal(world.App.Unit, first.Unit);
        // the widgets' own settings, not the panel's
        Assert.Equal(6, first.Config.Hours);
        Assert.NotEqual(6, world.App.Graph.Hours);
        // a changed setting is heard; what the widgets don't show isn't said again
        world.App.SettingsTouched();
        world.Store.Set(GlucoseUnit.Mmol.RawValue, WindowsSettings.Unit);
        world.App.SettingsTouched();
        Assert.Equal(GlucoseUnit.Mmol, (await Next(heard))?.Unit);
    });

    /// <summary>However Sukrara ends, its pipe goes with it, and the widgets know.</summary>
    [Fact]
    public Task WhenSukraraEndsTheWidgetsKnow() => MainThread.Run(async () =>
    {
        var name = Pipe();
        var world = new FixtureWorld();
        using var stop = new CancellationTokenSource();
        var feed = new WidgetFeed(name);
        feed.Follow(world.App);
        await using var heard = WidgetPipe.Listen(name, stop.Token).GetAsyncEnumerator(stop.Token);
        while (await Next(heard) is null) { }
        feed.Dispose();
        Assert.Null(await Next(heard));
    });

    /// <summary>Another person's Sukrara, or a dev run's, is never the one the widgets hear.</summary>
    [Fact]
    public void EachDataFolderHasItsPipe()
    {
        var mine = WidgetPipe.Name(DataScope.User(@"C:\Users\u\AppData\Local"));
        Assert.Equal(mine, WidgetPipe.Name(DataScope.User(@"c:\users\U\appdata\local")));
        Assert.NotEqual(mine, WidgetPipe.Name(DataScope.User(@"C:\Users\v\AppData\Local")));
        Assert.NotEqual(mine, WidgetPipe.Name(DataScope.Isolated(@"C:\Users\u\AppData\Local\Sukrara")));
    }

    /// <summary>The widgets' own settings work where there are widgets; elsewhere they are greyed and say why.</summary>
    [Fact]
    public void TheWidgetsSettingsAreGreyedWithoutWidgets()
    {
        foreach (var distribution in new[] { Distribution.Github, Distribution.Store })
        {
            var model = new SettingsModel(new InMemorySettingsStore(), version: "0", distribution: distribution);
            model.UseOwn();
            var sections = Scratch.Forms(Scratch.Host(model)).SelectMany(f => f.Form.Sections)
                .Where(s => s.Title == "Widgets").ToList();
            Assert.True(sections.Count >= 4, $"{sections.Count}");
            foreach (var section in sections)
            {
                var why = distribution == Distribution.Github ? "Widgets need Sukrara from the Microsoft Store, which isn't there yet" : null;
                Assert.Equal(why, section.Greyed?.Reason);
                Assert.All(section.Rows, r => Assert.Equal(why, r.Greyed?.Reason));
            }
        }
    }
}
#endif
