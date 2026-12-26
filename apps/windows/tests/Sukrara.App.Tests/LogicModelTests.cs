// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Reflection;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What the logic says, as the windows read it, and what they ask of it, over the real pipe
/// (<see cref="LogicRig"/>).</summary>
public sealed class LogicModelTests
{
    static Task With(string script, Func<LogicRig, Task> test) => LogicRig.Run(script, async rig =>
    {
        await rig.IsReady();
        await test(rig);
    });

    static Task With(Func<LogicRig, Task> test) => With(LogicRig.Works, test);

    /// <summary>Two weeks before <c>ready</c>, the rest behind it: the chart, the report and the export have them all, and the
    /// window is never held up by them.</summary>
    [Fact]
    public Task NinetyDaysOfReadings() => With(
        LogicRig.Works.Replace("readings 1\n", "readings 14\n", StringComparison.Ordinal) + "\non opened\nreadings 90", async rig =>
        {
            var model = rig.Model;
            Assert.InRange(model.Readings(DateTimeOffset.MinValue).Count, 14 * 1440, 15 * 1440);
            var loads = model.HistoryLoads;
            // the rest comes now, not before its loads are counted
            model.Opened();
            await MainThread.Until(() => model.Readings(DateTimeOffset.MinValue).Count >= 90 * 1440 - 2);
            var all = model.Readings(DateTimeOffset.MinValue);
            Assert.InRange(all.Count, 90 * 1440 - 2, 90 * 1440 + 2);
            Assert.Equal(all.Count, all.Select(r => r.T).Distinct().Count());
            Assert.True(all.Zip(all.Skip(1)).All(p => p.First.T < p.Second.T));
            // the report counts anew
            Assert.True(model.HistoryLoads > loads);
            // the panel's card has a month, the others a day, each with its own trend
            Assert.InRange(model.PanelData.Readings.Count, 31 * 1440 - 10, 31 * 1440 + 10);
            Assert.InRange(model.CardData.Readings.Count, 1430, 1441);
            Assert.All(model.PanelData.Readings.Skip(10), r => Assert.NotNull(r.Rate));

            var stored = await model.StoredReadings(DateTimeOffset.MinValue);
            Assert.Equal(90 * 1440, stored.Count);
            Assert.All(stored, r => Assert.Null(r.Trend));
            Assert.Contains(stored, r => r.SensorRate != null);
        });

    [Fact]
    public Task WhatItIsToldAtItsStartAndAfter() => With("""
        on start
        say {"m":"hello","v":1,"build":"test"}
        beat 0.02
        states
        say {"m":"ready"}
        on set
        say {"m":"damaged","what":"treatments"}
        on zone
        on clock
        on network
        on awake
        on opened
        say {"m":"damaged","what":"alerts"}
        say {"m":"damaged","what":"readings","by":"anew"}
        say {"m":"damaged","what":"readings","by":"back"}
        """, async rig =>
    {
        rig.Settings.Set("mmol", WindowsSettings.Unit);
        rig.Model.SettingsTouched();
        await MainThread.Until(() => rig.Model.Damaged != null);
        Assert.Equal("Your treatments were damaged", rig.Model.Damaged?.Title);
        rig.Model.CloseDamaged();
        Assert.Null(rig.Model.Damaged);
        rig.Zone = TimeZoneInfo.FindSystemTimeZoneById("Romance Standard Time");
        rig.Model.SystemTimeChanged();
        rig.Model.NetworkChanged(online: true);
        rig.Model.DidWake();
        rig.Model.Opened();
        await MainThread.Until(() => rig.Model.Damaged != null);
        Assert.Equal("What the alerts remembered was damaged", rig.Model.Damaged?.Title);
        // a history of another version isn't damaged: it is kept, and said, each after the one before was read
        foreach (var title in new[] { "This version begins a new history", "Your history is as it was before the update" })
        {
            rig.Model.CloseDamaged();
            await MainThread.Until(() => rig.Model.Damaged?.Title == title);
        }
    });

    /// <summary>What isn't saved is said while it lasts, above everything but the glucose's own reason; it can't be
    /// closed.</summary>
    [Fact]
    public Task WhatIsNotSavedIsSaid() => With(LogicRig.Works + """

        on opened
        say {"m":"saves","trouble":"full"}
        on opened
        say {"m":"saves","trouble":"failing"}
        on opened
        say {"m":"saves","trouble":null}
        """, async rig =>
    {
        Assert.Null(rig.Model.NotSaving);
        rig.Model.Opened();
        await MainThread.Until(() => rig.Model.NotSaving != null);
        Assert.Equal(("Your PC's storage is full", true), (rig.Model.NotSaving?.Title, rig.Model.DiskFull));
        rig.Model.Opened();
        await MainThread.Until(() => !rig.Model.DiskFull);
        Assert.Equal("Sukrara can't save on this PC", rig.Model.NotSaving?.Title);
        rig.Model.Opened();
        await MainThread.Until(() => rig.Model.NotSaving == null);
    });

    /// <summary>The phone nearby: looked for only when the logic says so, its frames cross both ways, and it is left when the
    /// logic goes.</summary>
    [Fact]
    public Task ThePhoneNearby() => With(LogicRig.Works + """

        on opened
        say {"m":"radio","on":true}
        on nearby
        on nearby
        say {"m":"send","phone":"0000000000A1","frame":"AQI="}
        on wrote
        on frame
        say {"m":"leave","phone":"0000000000A1","for":600}
        on nearby
        say {"m":"damaged","what":"readings"}
        on opened
        die 3
        """, async rig =>
    {
        var phones = rig.Bluetooth;
        Assert.Equal(0, phones.Looks);
        rig.Model.Opened();
        await MainThread.Until(() => phones.Found != null);
        phones.Found!(new("0000000000A1", 0xA1, true));
        await MainThread.Until(() => phones.Asked.Count == 1);
        var phone = phones.Answers();
        await MainThread.Until(() => phone.Written.Count == 1);
        Assert.Equal([1, 2], phone.Written[0]);
        phone.Answers.Dequeue().SetResult(true);
        phones.Asked[0].Received([3]);
        await MainThread.Until(() => phone.Left);
        await rig.Said();
        // the logic goes: nobody looks for a phone any more, until the next one asks
        rig.Time.Pass(NearbyRadio.Again);
        await MainThread.Until(() => phones.Found != null);
        rig.Model.Opened();
        await MainThread.Until(() => phones.Found == null);
        Assert.Null(phones.Found);
    });

    /// <summary>Windows doesn't let Sukrara use Bluetooth: the panel says so, only while a phone is looked for.</summary>
    [Fact]
    public Task BluetoothThatIsRefusedIsSaid() => With(LogicRig.Works + """

        say {"m":"link","state":"following","code":null,"pairing":null,"problem":null,"name":"Ana","me":null,"canWrite":false,"path":"internet","site":null,"held":true,"heldSince":null,"keysUnreadable":false}
        on opened
        say {"m":"radio","on":true}
        on nearby
        on opened
        say {"m":"radio","on":false}
        """, async rig =>
    {
        rig.Bluetooth.Why = NearbyState.Refused;
        Assert.False(rig.Model.BluetoothBlocked);
        rig.Model.Opened();
        await MainThread.Until(() => rig.Model.BluetoothBlocked);
        rig.Model.Opened();
        await MainThread.Until(() => !rig.Model.BluetoothBlocked);
        Assert.False(rig.Model.BluetoothBlocked);
    });

    /// <summary>A reading newer than the last minute's look would else be one of the future.</summary>
    [Fact]
    public Task WhatComesIsShownAtItsOwnMoment() => With(LogicRig.Works + """

        on opened
        say {"m":"plan","noData":null}
        """, async rig =>
    {
        var before = rig.Model.CardData.Now;
        rig.Clock.Advance(40);
        rig.Model.Opened();
        await MainThread.Until(() => rig.Model.CardData.Now > before);
        Assert.Equal(before + 40, rig.Model.CardData.Now, tolerance: 0.001);
        // and nothing waits in Windows: No data is off
        Assert.Empty(rig.Center.Scheduled);
    });

    /// <summary>The logic keeps where the glucose comes from; the settings' own rules read it from their store.</summary>
    [Fact]
    public Task WhereTheGlucoseComesFromIsTheLogicsToSay() => With(rig =>
    {
        Assert.Equal(SourceKind.LibreLinkUp, rig.Model.SourceKind);
        Assert.Equal(SettingsFrom.Custom, rig.Settings.SettingsFrom);
        Assert.Equal(FlowNow.Works, rig.Model.SourceNow.Glucose);
        return Task.CompletedTask;
    });

    // MARK: numbers from nowhere

    /// <summary>A logic with a mistake says <i>No data</i> will ring in the year 285 million: nothing ends for it, and the
    /// notice for a stopped Sukrara waits.</summary>
    [Fact]
    public Task APlanFromNowhereEndsNothing() => With(LogicRig.Works + """

        on opened
        say {"m":"plan","noData":9007199254740991}
        """ + LogicRig.Marks, async rig =>
    {
        rig.Model.Opened();
        await rig.Said();
        await rig.PassBeating(125);
        Assert.Equal(LogicStanding.Ready, rig.Model.Standing);
        Assert.NotNull(rig.Center.Scheduled.GetValueOrDefault(LastWord.Id));
    });

    /// <summary>Every number of every message it can say, each once far out of all sense: what the windows read of the model
    /// never fails, nor does the look every minute. At moments of its own after the messages' (h): what of a pump's day or week
    /// counts depends on it, and on the real clock a fault showed on some days only.</summary>
    [Theory, InlineData(-1), InlineData(0.1), InlineData(26), InlineData(24 * 8)]
    public Task NoNumberItSaysHarmsAnything(double hoursLater)
    {
        double[] odd = [-1, 0, int.MinValue, int.MaxValue, long.MinValue, 9e18, 253402300800, 1e300];
        var lines = new List<string>();
        DateTimeOffset? moment = null;
        foreach (var message in Contracts.Object("windows/logic.json").Array("logic").Select(j => j.Element))
        {
            var name = message.GetProperty("m").GetString();
            if (name == "pump" && message.TryGetProperty("status", out var status) && status.ValueKind == JsonValueKind.Object)
                moment = DateTimeOffset.FromUnixTimeSeconds(status.GetProperty("t").GetInt64());
            // a run's own, and the pipe's questions
            if (name is "hello" or "beat" or "ready" or "ok" or "failed" or "damaged") continue;
            var raw = message.GetRawText();
            foreach (var at in Numbers(JsonNode.Parse(raw)!).ToList())
                foreach (var n in odd)
                {
                    var changed = JsonNode.Parse(raw)!;
                    Put(changed, at, n);
                    lines.Add(changed.ToJsonString());
                    // one of the year 9000 in the history would hide the next ones
                    if (name == "readings") lines.Add($$$"""{"m":"readings","history":{{{1000 + lines.Count}}},"list":[]}""");
                }
        }
        Assert.InRange(lines.Count, 500, 20_000);
        Assert.NotNull(moment);
        var getters = typeof(LogicModel).GetProperties(BindingFlags.Public | BindingFlags.Instance)
            .Where(p => p.CanRead && p.GetIndexParameters().Length == 0).ToList();
        var failed = new List<string>();
        return With(LogicRig.Works + "\non opened\n" + string.Join("\n", lines.Select(l => $"say {l}")) + LogicRig.Marks, async rig =>
        {
            var taken = 0;
            rig.Model.Heard = _ =>
            {
                if (taken++ is var i && i >= lines.Count) return;
                void Try(string what, Action read)
                {
                    try { read(); }
                    catch (Exception e) { failed.Add($"{what}: {(e.InnerException ?? e).GetType().Name} after {lines[i]}"); }
                }
                foreach (var p in getters) Try(p.Name, () => p.GetValue(rig.Model));
                Try("the minute", rig.Model.SystemTimeChanged);
            };
            rig.Clock.SetForward((moment.Value.AddHours(hoursLater) - rig.Clock.Now).TotalSeconds);
            rig.Model.Opened();
            await rig.Said();
            Assert.True(failed.Count == 0, $"{failed.Count}\n{string.Join("\n", failed.DistinctBy(f => f[..60]).Take(30))}");
        });
    }

    static IEnumerable<object[]> Numbers(JsonNode node, params object[] path) => node switch
    {
        JsonObject o => o.Where(p => p.Value != null).SelectMany(p => Numbers(p.Value!, [.. path, p.Key])),
        JsonArray a => a.Select((v, i) => (v, i)).Where(x => x.v != null).SelectMany(x => Numbers(x.v!, [.. path, x.i])),
        JsonValue v when v.GetValueKind() == JsonValueKind.Number => [path],
        _ => [],
    };

    static void Put(JsonNode node, object[] path, double n)
    {
        foreach (var step in path[..^1]) node = step is string key ? node[key]! : node[(int)step]!;
        JsonNode value = Math.Abs(n) < 1e19 && n == Math.Truncate(n) ? JsonValue.Create((long)n) : JsonValue.Create(n);
        if (path[^1] is string name) node[name] = value;
        else node[(int)path[^1]] = value;
    }

    /// <summary>Two files were damaged: the person hears of both, one after the other.</summary>
    [Fact]
    public Task EveryDamagedFileIsTold() => With(LogicRig.Works + """

        on opened
        say {"m":"damaged","what":"treatments"}
        say {"m":"damaged","what":"alerts"}
        say {"m":"radio","on":true}
        """, async rig =>
    {
        rig.Model.Opened();
        await MainThread.Until(() => rig.Bluetooth.Found != null);
        Assert.Equal("Your treatments were damaged", rig.Model.Damaged?.Title);
        rig.Model.CloseDamaged();
        Assert.Equal("What the alerts remembered was damaged", rig.Model.Damaged?.Title);
        rig.Model.CloseDamaged();
        Assert.Null(rig.Model.Damaged);
    });

    /// <summary>Another person's readings are here, and a line of the last one's comes late.</summary>
    [Fact]
    public void ALateLineOfAnEarlierHistoryIsNobodys()
    {
        var history = new LogicHistory();
        void Comes(int number, params int[] minutes) =>
            history.Take(new(number, [.. minutes.Select(m => new LogicRow(m * 60, 100 + number, null, null))]));
        Comes(4, 1, 2);
        Comes(9, 5);
        Comes(4, 3);
        Assert.Equal([109], history.Since(DateTimeOffset.UnixEpoch).Select(r => r.Mgdl));
        Comes(9, 6);
        Assert.Equal([109, 109], history.Since(DateTimeOffset.UnixEpoch).Select(r => r.Mgdl));
        // the next run counts anew
        history.Clear();
        Comes(4, 7);
        Assert.Equal([104], history.Since(DateTimeOffset.UnixEpoch).Select(r => r.Mgdl));
    }

    // MARK: sleep

    /// <summary>Windows says that the PC goes to sleep, and the logic still says a plan: the notice for a stopped Sukrara
    /// stays away until the PC is awake.</summary>
    [Fact]
    public Task APlanThatComesBeforeTheSleepLeavesNoNotice() => With(
        LogicRig.Works + "\non sleeps\nplan 30" + LogicRig.Marks + "on awake\nplan 40", async rig =>
        {
            Assert.NotEmpty(rig.Center.Scheduled);
            rig.Model.WillSleep();
            await rig.Said();
            Assert.Empty(rig.Center.Scheduled);
            await rig.PassBeating(65);
            Assert.Empty(rig.Center.Scheduled);
            rig.Model.DidWake();
            await MainThread.Until(() => rig.Center.Scheduled.Count > 0);
            Assert.NotEmpty(rig.Center.Scheduled);
        });

    /// <summary>The sleep was called off, and Windows doesn't say so.</summary>
    [Fact]
    public Task ASleepThatNeverComesPutsTheNoticeBack() => With(LogicRig.Works, async rig =>
    {
        rig.Model.WillSleep();
        await rig.PassBeating(110);
        Assert.Empty(rig.Center.Scheduled);
        await rig.PassBeating(75);
        Assert.NotEmpty(rig.Center.Scheduled);
    });

    /// <summary>In the last half second of a minute there is less than a second to the next one: the model waits a whole one, and
    /// goes on.</summary>
    [Theory, InlineData(0), InlineData(30), InlineData(59.4), InlineData(59.7), InlineData(59.99)]
    public Task TheNextLookIsNeverTooNearToWaitFor(double second) => With(rig =>
    {
        Assert.NotNull(rig.Model.NewestReading);
        rig.Clock.Advance((second - rig.Clock.Now.TimeIntervalSince1970 % 60 + 60) % 60);
        rig.Model.SystemTimeChanged();
        Assert.InRange(rig.Model.NextLook, 1, 60.6);
        return Task.CompletedTask;
    });

    // MARK: a fall, a journey, a maintenance

    /// <summary>#388: this PC repeats the wearer's alerts, and the readings stop in the middle of a fall. Its minutes end with
    /// them, with nothing else to wake the card: a trend is judged by fresh readings alone.</summary>
    [Fact]
    public Task AFallsMinutesEndWithTheReadingsWhileThisPCRepeatsTheWearersAlerts()
    {
        var at = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
        var falling = string.Join(",", new[] { 240, 236, 232, 228, 224 }.Select((v, i) => $"[{at - 240 + 60 * i},{v},null,null]"));
        return With(LogicRig.Works + $$$"""

            on opened
            say {"m":"alerts","active":{},"quiets":[],"muteAllUntil":0,"lifted":{},"nightUntil":null,"mirroring":true,"rules":{"on":true}}
            say {"m":"readings","history":2,"list":[{{{falling}}}]}
            """ + LogicRig.Marks, async rig =>
        {
            rig.Model.Opened();
            await rig.Said();
            var paused = new AlertStatus.Paused(AlertStatus.Side.High, at + 11 * 60);
            Assert.Equal(paused, rig.Model.CardData.Alerts.Status);
            await rig.PassBeating(145);
            Assert.Equal(paused, rig.Model.CardData.Alerts.Status);
            await rig.PassBeating(10);
            Assert.Equal(new AlertStatus.Needed(AlertStatus.Side.High), rig.Model.CardData.Alerts.Status);
        });
    }

    /// <summary>#315: an automatic pump nothing is heard of may be correcting the high, so the card never says <i>Take insulin</i>
    /// on top of it; <i>Eat carbs</i> as always.</summary>
    [Theory, InlineData(202, true), InlineData(202, false), InlineData(60, true)]
    public Task NoInsulinIsAskedForWhileAPumpIsUnheard(int mgdl, bool unheard)
    {
        var at = DateTimeOffset.UtcNow.ToUnixTimeSeconds();
        var pump = Contracts.Object("windows/logic.json").Array("logic").Select(j => j.Element)
            .First(e => e.GetProperty("m").GetString() == "pump" && e.TryGetProperty("unheard", out _)).GetRawText();
        if (!unheard) pump = pump.Replace("\"unheard\": true", "\"unheard\": false", StringComparison.Ordinal);
        return With(LogicRig.Works + $$$"""

            on opened
            say {"m":"alerts","active":{},"quiets":[],"muteAllUntil":0,"lifted":{},"nightUntil":null,"mirroring":true,"rules":{"on":true}}
            say {"m":"readings","history":2,"list":[[{{{at}}},{{{mgdl}}},null,null]]}
            say {{{pump}}}
            """ + LogicRig.Marks, async rig =>
        {
            rig.Model.Opened();
            await rig.Said();
            var side = mgdl > 100 ? AlertStatus.Side.High : AlertStatus.Side.Low;
            Assert.Equal(unheard, rig.Model.PumpUnheard);
            Assert.Equal(
                unheard && side == AlertStatus.Side.High ? AlertStatus.None : new AlertStatus.Needed(side),
                rig.Model.CardData.Alerts.Status);
        });
    }

    static string Sources(string ahead) => $$$"""

        say {"m":"sources","chosen":{"person":"yours","kind":"libreLinkUp"},"list":[{"kind":"libreLinkUp","account":"a","state":"live","people":[],"last":null,"ahead":{{{ahead}}}}]}
        """;

    /// <summary>LibreView's next maintenance has its one quiet heads-up, an hour before, by Windows itself. In another time zone
    /// it is there anew, for it names hours; once the account says no more of it, it is called off.</summary>
    [Fact]
    public Task AMaintenanceHasItsHeadsUp()
    {
        var start = DateTimeOffset.UtcNow.ToUnixTimeSeconds() + 5 * 3600;
        return With(
            LogicRig.Works + "\non opened" + Sources($$"""{"start":{{start}},"end":{{start + 7200}}}""") + LogicRig.Marks
                + "on opened" + Sources("null") + LogicRig.Marks, async rig =>
            {
                NotificationRequest? Waits() => rig.Center.Scheduled.Values.SingleOrDefault(r => r.Id != LastWord.Id);
                Assert.Null(Waits());
                rig.Model.Opened();
                await rig.Said();
                Assert.Equal(DateTimeOffset.FromUnixTimeSeconds(start - 3600), Waits()?.At);
                Assert.Equal((InterruptionLevel.Passive, AlertSound.None), (Waits()!.Content.Level, Waits()!.Content.Sound));
                var posted = rig.Center.Added.Count(r => r.Id == Waits()!.Id);
                rig.Model.SystemTimeChanged();
                Assert.Equal(posted, rig.Center.Added.Count(r => r.Id == Waits()!.Id));
                rig.Zone = TimeZoneInfo.FindSystemTimeZoneById("Asia/Tokyo");
                rig.Model.SystemTimeChanged();
                Assert.Equal(posted + 1, rig.Center.Added.Count(r => r.Id == Waits()!.Id));
                rig.Model.Opened();
                await rig.Said();
                Assert.Null(Waits());
            });
    }

    /// <summary>A muted note says until when: in another time zone, in its hours.</summary>
    [Fact]
    public Task AMutedNoteFollowsAJourney() => With(LogicRig.Works + $$"""

        on opened
        say {"m":"muted","side":"low","until":{{DateTimeOffset.UtcNow.ToUnixTimeSeconds() + 1800}}}
        """ + LogicRig.Marks, async rig =>
    {
        rig.Model.Opened();
        await rig.Said();
        int Posts() => rig.Center.Added.Count(r => r.Id == AlertNotificationIDs.MutedNotificationID(AlertSide.Low));
        Assert.Equal(1, Posts());
        rig.Zone = TimeZoneInfo.FindSystemTimeZoneById("Asia/Tokyo");
        rig.Model.SystemTimeChanged();
        Assert.Equal(2, Posts());
    });

    // MARK: rings that cross with an answer

    const string VeryLow =
        """{"m":"ring","q":5,"id":"v","slot":"level","kind":"very_low","side":"low","sound":true,"alarm":true,"escalated":false,"treated":0,"n":1,"at":1798135200,"threshold":55,"reading":null,"who":null,"relaxed":0,"canRelax":true,"because":null}""";

    /// <summary>The logic rang before it heard of the mute: the sound comes after the click, and ends with the
    /// answer.</summary>
    [Theory, InlineData("muteAll"), InlineData("mute")]
    public Task ARingThatCrossesAMuteIsSilentOnceItIsDone(string how) => With(
        LogicRig.Works + $"\nanswer late 0.3\non {how}\nsay {VeryLow}", async rig =>
        {
            var done = rig.Model.Perform(
                how == "mute" ? new AlertAction.Mute(AlertSide.Low, 30) : new AlertAction.MuteAll(rig.Clock.Now.AddHours(1)));
            await MainThread.Until(() => rig.Player.Going.Count == 1);
            Assert.False(done.IsCompleted);
            Assert.True(await done);
            Assert.Empty(rig.Player.Going);
        });

    // MARK: why there is no value

    static NoDataReason? Reason(
        string why, SourceKind? kind = SourceKind.LibreLinkUp, LogicSource? source = null, LinkState? link = null,
        long? heard = 5000)
    {
        var m = Assert.IsType<FromLogic.Why>(LogicJson.Of<FromLogic>(Encoding.UTF8.GetBytes(why)).Message);
        return LogicWhy.Of(
            m, kind, source ?? (kind is { } k ? new(k, "account", "live", [], null) : null),
            link ?? new LinkState.NotFollowing(), heard);
    }

    static string Why(string state, string more = "") => $$$"""{"m":"why","state":"{{{state}}}"{{{more}}}}""";

    [Fact]
    public void EveryStateOfASourceHasItsReason()
    {
        var states = Contracts.Object("sources/health.json")["states"]!.Value.EnumerateArray().Select(s => s.GetString()!);
        SourceKind[] online =
            [SourceKind.Nightscout, SourceKind.LibreLinkUp, SourceKind.MiniMed, SourceKind.DexcomShare];
        foreach (var kind in online)
        {
            foreach (var state in states)
            {
                var reason = Reason(Why(state), kind);
                Assert.Equal(state is "live" or "late" or "warmingUp", reason == null);
                // and words
                if (reason != null) Assert.NotEmpty(NoDataText.Of(reason, 6000).Title);
            }
            // without an account it isn't refused: it was never set up
            Assert.Contains(
                kind == SourceKind.Nightscout ? "NoSite" : "NotSignedIn",
                Reason(Why("signedOut"), kind, new(kind, null, null, [], null))?.ToString());
        }
        Assert.Equal(
            new NoDataReason.LibreLinkUp(new NoDataReason.LibreLinkUpWait.Maintenance(7000)),
            Reason(Why("noNewReadings", ",\"problem\":\"maintenance\",\"until\":7000")));
        Assert.Equal(
            new NoDataReason.LibreLinkUp(new NoDataReason.LibreLinkUpWait.Silent(4000)), Reason(Why("noNewReadings", ",\"since\":4000")));
        Assert.Equal(
            new NoDataReason.LibreLinkUp(new NoDataReason.LibreLinkUpWait.PickedGone()),
            Reason(Why("notShared"), source: new(SourceKind.LibreLinkUp, "a", "notShared", [new("1", "Ana")], null)));
        Assert.Equal(new NoDataReason.ClockBehind(7), Reason(Why("live", ",\"clockBehind\":7")));
        Assert.Equal(new NoDataReason.UpdateToFollow(true), Reason(Why("live", ",\"update\":\"this\"")));
    }

    [Fact]
    public void EveryStateOfTheLinkHasItsReason()
    {
        var following = new LinkState.Following("Ana", true);
        Assert.Null(Reason(Why("live"), SourceKind.Sukrara, link: following));
        Assert.Equal(
            new NoDataReason.Wearer(new WearerQuiet.Silent(4000)),
            Reason(Why("offline", ",\"since\":4000,\"wearer\":\"phone\""), SourceKind.Sukrara, link: following));
        var theirs = Assert.IsType<WearerQuiet.Source>(Assert.IsType<NoDataReason.Wearer>(
            Reason(Why("signedOut", ",\"wearer\":\"libreLinkUp\""), SourceKind.Sukrara, link: following)).Quiet);
        Assert.Equal(("libreLinkUp", "signedOut", 5000), (theirs.Status.Src, theirs.Status.St, theirs.HeardAt));
        Assert.IsType<NoDataReason.NoSource>(Reason(Why("live"), kind: null));
        Assert.IsType<NoDataReason.NotFollowing>(Reason(Why("live"), SourceKind.Sukrara));
        foreach (var state in new[] { "requested", "declined", "inviteUsed", "inviteExpired", "revoked", "broken", "news" })
        {
            var link = LogicWhy.Link(Assert.IsType<FromLogic.Link>(LogicJson.Of<FromLogic>(Encoding.UTF8.GetBytes(
                $$$"""{"m":"link","state":"{{{state}}}","canWrite":false,"keysUnreadable":false}""")).Message));
            Assert.False(link.IsFollowing);
            Assert.NotEmpty(NoDataText.Of(Reason(Why("live"), SourceKind.Sukrara, link: link)!, 6000).Title);
        }
    }

    // MARK: the alerts' state

    static AlertUIState Ui(string rest) => LogicAlerts.Ui(Assert.IsType<FromLogic.Alerts>(LogicJson.Of<FromLogic>(
        Encoding.UTF8.GetBytes($$$"""{"m":"alerts","lifted":{},"mirroring":false,"rules":{},{{{rest}}}}""")).Message));

    /// <summary>A very low rings while carbs keep the low quiet: it is never taken for quiet, on the card or in the
    /// panel.</summary>
    [Fact]
    public void AVeryLowBesideAQuietLowIsNotQuiet()
    {
        const string low =
            """{"kind":"low","on":true,"reason":{"what":"treatment","kind":"carbs","at":100,"until":1000},"relax":0,"canRelax":true}""";
        var ui = Ui($$$"""
            "active":{"level":{"kind":"very_low","firedAt":500,"n":1}},"quiets":[{{{low}}}],"muteAllUntil":0
            """);
        Assert.Null(ui.Active[AlertGroup.Level].Quiet);
        Assert.True(ui.IsAlerting);
        Assert.IsType<AlertStatus.Needed>(CardAlertsMapping.Status(ui, [], DateTimeOffset.FromUnixTimeSeconds(600)));
        // the low itself is
        ui = Ui($$$"""
            "active":{"level":{"kind":"low","firedAt":500,"n":1}},"quiets":[{{{low}}}],"muteAllUntil":0
            """);
        Assert.IsType<QuietReason.Treatment>(ui.Active[AlertGroup.Level].Quiet);
        Assert.False(ui.IsAlerting);
    }

    [Theory]
    [InlineData("0", false, false)]
    [InlineData("null", true, true)]
    [InlineData("9000", true, false)]
    public void MuteAll(string until, bool on, bool forever)
    {
        var ui = Ui($$$"""
            "active":{"level":{"kind":"very_low","firedAt":500,"n":1}},"quiets":[],"muteAllUntil":{{{until}}}
            """);
        Assert.Equal(on, ui.MuteAllUntil != null);
        Assert.Equal(forever, ui.MuteAllUntil == Mutes.MuteAllForever);
        Assert.Equal(on, ui.Active[AlertGroup.Level].Quiet is QuietReason.AllMuted);
    }

    /// <summary>Back in range within a time nobody said: paused without one, never <i>needed</i>.</summary>
    [Theory, InlineData("12", 12 * 60 + 600.0), InlineData("null", AlertStatus.Never)]
    public void FallingBackIntoRange(string minutes, double until)
    {
        var ui = Ui($$$"""
            "active":{"level":{"kind":"high","firedAt":500,"n":1}},"muteAllUntil":0,
            "quiets":[{"kind":"high","on":true,"reason":{"what":"falling_back","minutes":{{{minutes}}}},"relax":0,"canRelax":true}]
            """);
        Assert.Equal(
            new AlertStatus.Paused(AlertStatus.Side.High, until),
            CardAlertsMapping.Status(ui, [], DateTimeOffset.FromUnixTimeSeconds(600)));
    }

    // MARK: what is asked of it

    static Treatment Carbs(bool deleted = false) =>
        new(Treatment.Kind.Carbs, 15, 1000, 1_000_000, Treatment.Origin.Mac, Del: deleted, Id: "made-up");

    [Fact]
    public Task ATreatmentIsInTheLogOnceItSaysSo() => With(async rig => Assert.True(await rig.Model.Send(Carbs())));

    [Fact]
    public Task OneItRefusesIsNot() => With("answer failed not_stored\n" + LogicRig.Works, async rig =>
    {
        Assert.False(await rig.Model.Send(Carbs()));
        // and an export doesn't pass for an empty one
        await Assert.ThrowsAsync<IOException>(() => rig.Model.StoredReadings(DateTimeOffset.MinValue));
        Assert.False(await rig.Model.RetrySource());
        Assert.False(await rig.Model.LeaveLink(keepHistory: true));
    });

    /// <summary>One that nobody took says so in the list, with <i>Retry</i>, which sends it once more.</summary>
    [Fact]
    public Task ATreatmentNobodyTookIsShownAsSuch() => With(
        LogicRig.Works + "\nsay {\"m\":\"treatments\",\"entries\":[" + JsonSerializer.Serialize(Carbs(), LogicJson.Options)
        + $"],\"deliveries\":{{\"{Carbs().Id}\":\"failed\"}},\"canWrite\":true,\"pulled\":[],\"fromPump\":[],\"tokenOnlyReads\":false}}"
        + "\non log" + LogicRig.Marks, async rig =>
    {
        await MainThread.Until(() => rig.Model.TreatmentLog.Entries.Count > 0);
        var page = new TreatmentsModel([], canWrite: false, actions: null);
        rig.Model.Sync(page);
        var row = Assert.Single(page.Rows);
        Assert.Equal(TreatmentDeliveryState.Failed, row.Delivery);
        await page.Retry(row);
        await rig.Said();
    });

    /// <summary>A dose is for the log of whoever is shown as it is entered, and says so: another's by then, and the logic keeps
    /// it out (<c>changed</c>).</summary>
    [Fact]
    public Task ATreatmentSaysWhoseLogItIsFor() => With(
        "answer failed changed\n" + LogicRig.Works + "\non log {\"history\":1}" + LogicRig.Marks, async rig =>
    {
        Assert.False(await rig.Model.Send(Carbs()));
        await rig.Said();
    });

    /// <summary>It died with the answer: whether the entry is on the disk only the next run's log tells.</summary>
    [Theory, InlineData(true), InlineData(false)]
    public Task ATreatmentWhoseAnswerDiedWithItIsLookedForInTheNextRun(bool stored) => With(
        LogicRig.Works.Replace("on start", "answer never\non start", StringComparison.Ordinal)
        + "\nfirst 1 on log\nfirst 1 die 3"
        + (stored ? "\nsay {\"m\":\"treatments\",\"entries\":[" + JsonSerializer.Serialize(Carbs(), LogicJson.Options)
            + "],\"deliveries\":{},\"canWrite\":true,\"pulled\":[],\"fromPump\":[],\"tokenOnlyReads\":false}" : ""),
        async rig =>
        {
            var logged = rig.Model.Send(Carbs());
            await rig.Is(LogicStanding.Stopped);
            Assert.False(logged.IsCompleted);
            rig.Time.Pass(2);
            await rig.WasStarted(2);
            await rig.IsReady();
            if (stored) await MainThread.Until(() => rig.Model.TreatmentLog.Entries.Count > 0);
            await rig.PassBeating(40);
            await MainThread.Until(() => logged.IsCompleted);
            Assert.Equal(stored, await logged);
        });

    [Fact]
    public Task WhileItIsntReadyNothingAskedHappensButAnAnswerToAnAlertWaits() => With(LogicRig.Works + "\non opened\ndie 1", async rig =>
    {
        rig.Model.Opened();
        await rig.Is(LogicStanding.Stopped);
        // LogicAnswersTests has what becomes of it
        Assert.False(rig.Model.Perform(new AlertAction.Mute(AlertSide.Low, 30)).IsCompleted);
        Assert.False(await rig.Model.SetProfile(new("Test PC", null)));
        // but this PC's own notification can still be tried
        Assert.Null(rig.Model.NoTestAlert);
        Assert.True(await rig.Model.SendTestAlert(AlertKind.Low));
        Assert.Single(rig.Player.Rings);
    });
}
#endif
