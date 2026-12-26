// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary>The hub's rules against contracts/pump/cases/hub.json, plus the merge and the logic wired.</summary>
public class PumpHubTests
{
    static readonly Json doc = Contracts.Object("pump/cases/hub.json");
    const long Now = 1_797_249_600;
    static readonly PumpCaps all = new(true, true, true, true, true, true);
    static readonly PumpCaps none = new(false, false, false, false, false, false);

    static PumpSourceInfo Info(
        string id = "s", PumpRank rank = PumpRank.Online, long every = 300, long delay = 60, PumpCaps? caps = null) =>
        new(id, null, PumpAlgorithm.Pump, caps ?? all, rank, every, delay);

    [Fact]
    public void Freshness()
    {
        var check = new Check();
        Assert.Equal(doc.Long("floor_s"), PumpFresh.FloorS);
        Assert.Equal(doc.Long("margin_s"), PumpFresh.MarginS);
        Assert.Equal(doc.Long("lost_s"), PumpFresh.LostS);
        foreach (var c in doc.Array("fresh"))
        {
            var stale = PumpFresh.StaleAfterS(c.Long("every")!.Value, c.Long("delay")!.Value);
            check.Equal(c.Long("stale"), stale, c.Name);
            check.Equal(c.Long("lost"), PumpFresh.LostAfterS(stale), c.Name);
        }
        foreach (var c in doc.Array("link"))
            check.Equal(
                c.String("expect"),
                PumpFresh.Link(
                    Now, Now - c.Long("age")!.Value, Info(every: c.Long("every")!.Value, delay: c.Long("delay")!.Value))
                    .RawValue, c.Name);
        check.Done(atLeast: 10);
    }

    [Fact]
    public void Pick()
    {
        var check = new Check();
        foreach (var c in doc.Array("pick"))
        {
            ValueList<PumpFeed> feeds =
            [
                .. c.Array("sources").Select(s => new PumpFeed(
                    Info(s.Text("id"), s.Enum<PumpRank>("rank")),
                    s.Long("age") is { } age ? new PumpStatus(Now - age) : null)),
            ];
            check.Equal(c.String("expect"), PumpPick.Pick(Now, feeds)?.Info.Id, c.Name);
            check.Equal(c.String("expect"), PumpState.Of(Now, feeds).Source?.Id, c.Name);
        }
        check.Done(atLeast: 5);
    }

    static IEnumerable<long> Ages(Json o, string key) => o.Array(key).Select(a => Now - Num.Long(a.Element.GetDouble()));

    static IEnumerable<(long, long?)> Spans(Json o) =>
        o.Array("intervals").Select(i => (Now - i.Items[0].GetInt64(), (long?)(Now - i.Items[1].GetInt64())));

    static PumpFeed Feed(Json o, PumpSourceInfo info, PumpStatus? status) => new(info, status)
    {
        Iob = [.. Ages(o, "iob").Select(t => new IobPoint(t, 1))],
        Doses = [.. Ages(o, "doses").Select(t => new AutoDose(t, 0.1, true))],
        Intervals = [.. Spans(o).Select(s => new DeliveryInterval(DeliveryKind.Automated, s.Item1, s.Item2, Rate: 1))],
        Alarms = [.. Ages(o, "alarms").Select(t => new PumpAlarm(AlarmKind.Occlusion, t, Cleared: t))],
        Parts = [.. Ages(o, "parts").Select(t => new PumpPart(PartKind.Insulin, t))],
    };

    static void Rows(Check check, Json expect, PumpState st, string name)
    {
        check.Same(Spans(expect), st.Intervals.Select(i => (i.Start, i.End)), $"{name}: intervals");
        check.Same(Ages(expect, "iob"), st.Iob.Select(p => p.T), $"{name}: iob");
        check.Same(Ages(expect, "doses"), st.Doses.Select(d => d.T), $"{name}: doses");
        check.Same(Ages(expect, "alarms"), st.Alarms.Select(a => a.T), $"{name}: alarms");
        check.Same(Ages(expect, "parts"), st.Parts.Select(p => p.Start), $"{name}: parts");
    }

    [Fact]
    public void History()
    {
        var check = new Check();
        foreach (var c in doc.Child("history").Array("cases"))
        {
            var read = Feed(c.Child("read"), Info("ns"), new PumpStatus(Now));
            // one history, or several (each with its id)
            var several = c.Array("imported").ToList();
            List<PumpFeed> imported = several.Count == 0
                ? [Feed(c.Child("imported"), Info("tidepool", PumpRank.Imported), null)]
                : [.. several.Select(h => Feed(h, Info(h.Text("id"), PumpRank.Imported), null))];
            foreach (var st in new[]
            {
                PumpState.Of(Now, [read, .. imported]), PumpState.Of(Now, [.. Enumerable.Reverse(imported), read]),
            })
            {
                check.Equal("ns", st.Source?.Id, c.Name);
                Rows(check, c.Expect, st, c.Name);
            }
        }
        check.Done(atLeast: 20);
    }

    [Fact]
    public void Kin()
    {
        var check = new Check();
        static PumpFeed Of(Json o)
        {
            var t = Now - o.Long("age")!.Value;
            var a = o.Array("automation").Select(x => x.Element).ToList();
            var status = new PumpStatus(
                t,
                Automation: a.Count == 0 ? null
                    : new PumpAutomation(Automation.FromRawValue(a[0].Str)!.Value, Now - a[1].GetInt64()),
                Insulin: o.Number("insulin") is { } u ? new PumpInsulin(u, t) : null);
            return Feed(o, Info(o.Text("id"), o.Enum<PumpRank>("rank")) with { System = o.String("system") }, status);
        }
        foreach (var c in doc.Child("kin").Array("cases"))
        {
            List<PumpFeed> feeds = [.. c.Array("feeds").Select(Of)];
            foreach (var st in new[] { PumpState.Of(Now, feeds), PumpState.Of(Now, [.. Enumerable.Reverse(feeds)]) })
            {
                check.Equal(c.Expect.String("source"), st.Source?.Id, c.Name);
                Rows(check, c.Expect, st, c.Name);
                check.Equal(c.Expect.String("automation"), st.Status?.Automation?.State.RawValue, c.Name);
                check.Equal(c.Expect.Number("insulin"), st.Status?.Insulin?.Units, c.Name);
            }
        }
        check.Done(atLeast: 20);
    }

    static readonly PumpUpdate update = new(
        new PumpStatus(
            Now, Delivery: new PumpDeliveryNow(DeliveryKind.Automated, Now, Rate: 1),
            Iob: new PumpIob(-0.4, IobCounts.Net, Now),
            Bolus: new PumpBolus(BolusPhase.Delivering, Now, Delivered: 1, Programmed: 3)),
        [new(Now, -0.4)], [new(Now - 300, 0.05, false), new(Now - 300, 0.2, true)],
        [new(DeliveryKind.Automated, Now - 600, Rate: 0.8)], MaxBasal: 3);

    [Fact]
    public void Capabilities()
    {
        var check = new Check();
        foreach (var c in doc.Child("caps").Array("cases"))
        {
            bool Cap(string key) => c.Child("caps").Bool(key) ?? true;
            var caps = new PumpCaps(
                Cap("liveRate"), Cap("separatesAutoBoluses"), Cap("sendsIob"), Cap("sendsMinus"), Cap("sendsMax"),
                Cap("liveBolus"));
            var f = new PumpFeed(Info(caps: caps)).Apply(update, Now);
            var e = c.Expect;
            check.Near(e.Number("rate"), f.Status?.Delivery?.Rate, $"{c.Name}: rate");
            check.Near(e.Number("intervalRate"), f.Intervals.FirstOrDefault()?.Rate, $"{c.Name}: interval");
            check.Same(
                e.Array("doses").Select(d => (d.Items[0].GetDouble(), d.Items[1].GetBoolean())),
                f.Doses.Select(d => (d.Units, d.Bolus)), $"{c.Name}: doses");
            check.Near(e.Number("iob"), f.Status?.Iob?.Units, $"{c.Name}: iob");
            check.Near(e.Number("iob"), f.Iob.FirstOrDefault()?.Units, $"{c.Name}: iob series");
            check.Equal(e.Bool("bolus"), f.Status?.Bolus != null, $"{c.Name}: bolus");
            check.Near(e.Number("maxBasal"), f.MaxBasal, $"{c.Name}: max");
            // accepting an accepted update changes nothing, and the stores' replay is the same feed
            check.Equal(f, f.Apply(f.ToUpdate(), Now), $"{c.Name}: replayed");
        }
        check.Done(atLeast: 20);
    }

    /// <summary>A scale whose longest tip is <paramref name="uh"/> u/h, whatever her usual is; null = the automatic
    /// one. </summary>
    static PumpParams LongestTip(double? uh) =>
        new() { Scale = uh is { } x ? new PumpScale(false, TipTimes: 0, TipExtra: x) : new PumpScale() };

    /// <summary>A status that carries her usual and peak (a follower's <c>sukrara</c> source) gives them as sent
    /// (hub.json <c>said</c>).</summary>
    [Fact]
    public void SentUsualAndPeak()
    {
        var check = new Check();
        var said = doc.Child("said");
        var at = said.Long("now")!.Value;
        ValueList<AutoDose> doses =
        [
            .. said.Array("doses").Select(
                d => new AutoDose(d.Items[0].GetInt64(), d.Items[1].GetDouble(), d.Items[2].GetBoolean())),
        ];
        foreach (var c in said.Array("cases"))
        {
            var n = new PumpState
            {
                Source = Info(every: 300, delay: 0, caps: none),
                Status = new PumpStatus(at, Usual: c.Number("usual"), Peak: c.Number("peak")),
                Doses = doses,
                Slots = PumpRate.Slots(doses),
            }.Now(at, LongestTip(c.Number("tipFixed")))!;
            check.Near(c.Expect.Number("usual"), n.Usual, $"{c.Name}: usual");
            check.Near(c.Expect.Number("full"), n.Full, $"{c.Name}: full");
            check.Near(c.Expect.Number("peak"), n.Peak, $"{c.Name}: peak");
            check.Near(c.Expect.Number("rate"), n.Rate.Uh, $"{c.Name}: rate");
        }
        check.Done(atLeast: 8);
    }

    [Fact]
    public void MergeUpsertsByKeyCoversItsSpanAndKeepsFifteenDays()
    {
        var f = new PumpFeed(Info(caps: all with { LiveRate = false })).Apply(
            new PumpUpdate(
                Iob: [new(Now - 600, 1), new(Now - 300, 1.2), new(Now - 16 * 86_400, 3)],
                Modes: [new("m", ModeKind.Less, Now - 900)], Parts: [new(PartKind.Site, Now - 20 * 86_400)]), Now);
        // older than 15 days goes, except each part's newest session
        Assert.Equal([Now - 600, Now - 300], f.Iob.Select(p => p.T));
        Assert.Single(f.Parts);
        f = f.Apply(
            new PumpUpdate(Iob: [new(Now - 300, 1.3)], Modes: [new("m", ModeKind.Less, Now - 900, End: Now - 60)]), Now);
        Assert.Equal([1, 1.3], f.Iob.Select(p => p.Units));
        Assert.Equal([Now - 60], f.Modes.Select(m => m.End!.Value));
        // an answer that mirrors its span: the doses and bolus details there that it no longer holds go; active
        // insulin, modes and alarms are said as seen and stay
        f = f.Apply(
            new PumpUpdate(
                Doses: [new(Now - 600, 0.1, false), new(Now - 300, 0.1, false)],
                Boluses: [new("r1", Now - 300, Unconfirmed: true)]), Now);
        Assert.Single(f.Boluses);
        f = f.Apply(
            new PumpUpdate(Iob: [new(Now, 0.9)], Doses: [new(Now, 0.1, false)], Covers: new PumpSpan(Now - 450, Now)), Now);
        Assert.Equal([Now - 600, Now - 300, Now], f.Iob.Select(p => p.T));
        Assert.Equal([Now - 600, Now], f.Doses.Select(d => d.T));
        Assert.Empty(f.Boluses);
        Assert.Single(f.Modes);
        var st = new PumpStatus(Now);
        f = f.Apply(new PumpUpdate(st), Now);
        Assert.Equal(st, f.Status);
        Assert.Equal(st, f.Apply(new PumpUpdate(), Now).Status);
    }

    [Fact]
    public void TheLogicIsWiredWithTheSourcesBolusWindow()
    {
        // a Control-IQ-like rate source: its automatic boluses count over 60 min, not the 30-min window
        var src = Info() with { BolusWindowMin = 60 };
        var f = new PumpFeed(src).Apply(
            new PumpUpdate(
                new PumpStatus(
                    Now, Automation: new PumpAutomation(Automation.Automatic, Now),
                    Delivery: new PumpDeliveryNow(DeliveryKind.Automated, Now, Rate: 1)),
                Doses: [new(Now - 45 * 60, 1.2, true)], Intervals: [new(DeliveryKind.Automated, Now - 3600, Rate: 1)]), Now);
        var state = PumpState.Of(Now, [f]);
        var n = state.Now(Now, new PumpParams { Zone = TimeZoneInfo.Utc })!;
        Assert.Equal(PumpFlow.Flowing, n.Rate.Flow);
        Assert.Equal(2.2, n.Rate.Uh!.Value, 1e-6);
        Assert.Equal(PumpLink.Fresh, n.Link);
        Assert.Equal(1, state.Now(Now, new PumpParams { Corrections = false })!.Rate.Uh!.Value, 1e-6);
        Assert.Null(n.Usual);
        Assert.Null(n.Full);
        Assert.Equal(3, state.Now(Now, LongestTip(3))!.Full!.Value, 1e-6);
        Assert.Equal(PumpPeak.UntilWeek, n.Peak);
        // old data: the last rate known, struck; nothing heard → no PumpNow
        var old = PumpState.Of(Now + 1200, [f]).Now(Now + 1200)!;
        Assert.Equal(PumpLink.Old, old.Link);
        Assert.Equal(2.2, old.Rate.Uh!.Value, 1e-6);
        Assert.Null(PumpState.Of(Now, [new PumpFeed(src)]).Now(Now));
        Assert.Null(PumpState.None.Now(Now));
    }

    [Fact]
    public void TheHubAttachesPicksAndDetaches()
    {
        PumpSourceInfo mm = Info("minimed", PumpRank.PhoneApp), ns = Info("nightscout");
        var hub = new PumpHub().Attach(mm).Attach(ns);
        PumpState State() => hub.State(Now, null, new HashSet<string> { "minimed", "nightscout" });
        Assert.Equal("minimed", State().Source?.Id);
        hub = hub.Apply(new PumpUpdate(new PumpStatus(Now - 600)), "minimed", Now)
            .Apply(new PumpUpdate(new PumpStatus(Now - 60)), "nightscout", Now)
            .Apply(new PumpUpdate(new PumpStatus(Now)), "nobody", Now);
        // MiniMed old, Nightscout fresh: Nightscout
        Assert.Equal("nightscout", State().Source?.Id);
        Assert.Equal(["nightscout", "minimed"], State().Attached);
        hub = hub.Detach("nightscout");
        Assert.Equal("minimed", State().Source?.Id);
        // the same id again starts empty
        hub = hub.Attach(mm);
        Assert.Null(State().Status);
        hub = hub.Detach("minimed");
        Assert.Equal(PumpState.None, State());
    }

    /// <summary>Whose pump (<see cref="PumpPerson"/>): a feed that isn't known to be the person's is never read, alone
    /// or beside theirs, and its rows never fill theirs.</summary>
    [Fact]
    public void AnotherPersonsPumpIsNeverRead()
    {
        var hub = new PumpHub();
        foreach (var (id, units) in new[] { ("medtrum", 4.5), ("nightscout:0000000b", 3.0), ("sukrara", 0.4) })
            hub = hub.Attach(Info(id, id == "sukrara" ? PumpRank.Sukrara : PumpRank.Online)).Apply(
                new PumpUpdate(
                    new PumpStatus(Now - 60, Iob: new PumpIob(units, IobCounts.Bolus, Now - 60)), [new(Now - 60, units)]),
                id, Now);
        var child = hub.State(Now, new PumpGlucose(SourceKind.Sukrara));
        Assert.Equal(0.4, child.Status?.Iob?.Units);
        Assert.Equal([0.4], child.Iob.Select(p => p.Units));
        Assert.Equal(["sukrara"], child.Attached);
        Assert.Equal(PumpState.None, hub.State(Now, new PumpGlucose(SourceKind.LibreLinkUp)));
        Assert.Equal(PumpState.None, hub.State(Now, new PumpGlucose(SourceKind.Nightscout, "nightscout:0000000a")));
        Assert.Equal(PumpState.None, hub.State(Now, null));
    }

    [Fact]
    public void TheNewestActiveInsulinIsTheNumberNow()
    {
        var check = new Check();
        foreach (var c in doc.Child("iob").Array("cases"))
        {
            var age = c.Long("age")!.Value;
            var own = c.Array("status").Select(x => x.Element.GetDouble()).ToList();
            var status = new PumpStatus(
                Now - age, Iob: own.Count == 0 ? null : new PumpIob(own[0], IobCounts.Bolus, Now - (long)own[1]));
            var f = new PumpFeed(Info("minimed"), status)
            {
                Iob = [.. c.Array("points").Select(p => new IobPoint(Now - p.Items[0].GetInt64(), p.Items[1].GetDouble()))],
            };
            var got = PumpState.Of(Now, [f]).Status!;
            check.Equal(Now - age, got.T, c.Name);
            var e = c.Array("expect").Select(x => x.Element.GetDouble()).ToList();
            check.Equal(e.Count == 0 ? null : (double?)e[0], got.Iob?.Units, c.Name);
            check.Equal(e.Count == 0 ? null : (long?)(Now - (long)e[1]), got.Iob?.T, c.Name);
        }
        check.Done(atLeast: 12);
    }

    /// <summary>An update as JSON comes back the same (the stores, the follower's feed), and one with an unknown word
    /// is none. </summary>
    [Fact]
    public void AnUpdateComesBackFromItsJson()
    {
        var u = update with
        {
            Alarms = [new(AlarmKind.InsulinLow, Now, "5")],
            Covers = new PumpSpan(1, 2),
            Boluses = [new("r", Now)],
        };
        var json = Coding.Encode(u);
        Assert.Contains("\"kind\":\"insulin_low\"", json);
        Assert.Equal(u, Coding.Decode<PumpUpdate>(json));
        Assert.Null(Coding.Decode<PumpUpdate>(json.Replace("insulin_low", "nothing")));
        // a null is left out and read back as null; what can't be null must be there
        Assert.Equal(Info("a"), Coding.Decode<PumpSourceInfo>(Coding.Encode(Info("a"))));
        Assert.Equal(new PumpInsulin(null, 5, 50), Coding.Decode<PumpInsulin>("""{"t":5,"atLeast":50}"""));
        Assert.Null(Coding.Decode<PumpInsulin>("""{"units":5}"""));
    }

    /// <summary>What a follower knows of the wearer's alarms: the update's open ones and the status's, old by the
    /// source's cadence (contracts/alerts/SPEC.md §8).</summary>
    [Fact]
    public void ThePumpsAlarmsNow()
    {
        PumpAlarm low = new(AlarmKind.InsulinLow, Now - 60), over = new(AlarmKind.Occlusion, Now - 900, Cleared: Now - 300);
        var got = PumpAlarmsNow.Of(new PumpUpdate(new PumpStatus(Now, Alarm: low), Alarms: [over]), Info())!;
        Assert.Equal([low], got.Open);
        Assert.Equal(420, got.StaleS);
        Assert.True(got.Fresh(Now + 419));
        Assert.False(got.Fresh(Now + 420));
        Assert.True(got.Fresh(Now - 100));
        // said twice: once
        Assert.Single(PumpAlarmsNow.Of(new PumpUpdate(new PumpStatus(Now, Alarm: low), Alarms: [low]), Info())!.Open);
        Assert.Null(PumpAlarmsNow.Of(new PumpUpdate(Alarms: [low]), Info()));
        Assert.False(PumpAlarmsNow.NoPump.Fresh(0));
    }
}
