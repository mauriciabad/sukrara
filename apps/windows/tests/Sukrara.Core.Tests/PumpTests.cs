// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text.Json;
using Sukrara.Testing;

namespace Sukrara.Core.Tests;

/// <summary>The pump model and its rules against every case of contracts/pump.</summary>
public class PumpTests
{
    static Json Doc(string path) => Contracts.Object("pump/" + path);

    /// <summary>Minutes from <paramref name="now"/> → epoch s.</summary>
    static long? Minutes(double? min, long now) => min is { } m ? now + Num.Long(m * 60) : null;

    sealed record Input(
        PumpStatus Status, ValueList<AutoSlot> Slots, ValueList<DeliveryInterval> Intervals, ValueList<PumpMode> Modes);

    static Input Read(Json c, long now)
    {
        var st = c.Child("status");
        long? At(Json j, string key) => Minutes(j.Number(key), now);
        var status = new PumpStatus(
            At(st, "t") ?? now,
            Automation: new PumpAutomation(
                st.Raw<Automation>("automation") ?? Automation.Automatic, now, st.String("automationName"),
                At(st, "automationSince")),
            Delivery: st.Object("delivery") is { } d
                ? new PumpDeliveryNow(
                    d.Enum<DeliveryKind>("kind"), now, d.Raw<SuspendWhy>("why"), d.Number("rate"), At(d, "until")) : null,
            Bolus: st.Object("bolus") is { } b
                ? new PumpBolus(
                    b.Enum<BolusPhase>("phase"), now, b.Number("delivered"), b.Number("programmed"), b.Number("extUnits"),
                    b.Int("extMinutes"), End: At(b, "end")) : null);
        var slots = new SortedDictionary<long, AutoSlot>();
        void Add(long start, double basal, double bolus)
        {
            var o = slots.GetValueOrDefault(start) ?? new AutoSlot(start);
            slots[start] = new AutoSlot(start, o.Basal + basal, o.Bolus + bolus, o.Count + 1);
        }
        foreach (var r in c.Array("runs"))
            for (var m = r.Int("from")!.Value; m < r.Int("to"); m += 5)
                Add(now + m * 60, r.Number("basal") ?? 0, r.Number("bolus") ?? 0);
        foreach (var s in c.Array("slots").Select(s => s.Items))
            Add(Minutes(s[0].Num, now)!.Value, s[1].GetDouble(), s[2].GetDouble());
        return new Input(
            status, [.. slots.Values],
            [
                .. c.Array("intervals").Select(i => new DeliveryInterval(
                    i.Enum<DeliveryKind>("kind"), At(i, "start")!.Value, At(i, "end"), At(i, "expectedEnd"),
                    i.Number("rate"), i.Number("percent"), i.Number("units"), i.Raw<SuspendWhy>("why"))),
            ],
            [
                .. c.Array("modes").Select((m, n) => new PumpMode(
                    $"m{n}", m.Enum<ModeKind>("kind"), At(m, "start")!.Value, m.String("name"), m.Number("target"),
                    m.Number("percent"), At(m, "expectedEnd"), At(m, "end"))),
            ]);
    }

    [Fact]
    public void EveryEnumHasModelJsonsIds()
    {
        static IEnumerable<string> Ids<T>() where T : struct, Enum => Enum.GetValues<T>().Select(v => v.RawValue);
        var ours = new Dictionary<string, IEnumerable<string>>
        {
            ["algorithm"] = Ids<PumpAlgorithm>(),
            ["automation"] = Ids<Automation>(),
            ["delivery"] = Ids<DeliveryKind>(),
            ["suspendWhy"] = Ids<SuspendWhy>(),
            ["iobCounts"] = Ids<IobCounts>(),
            ["part"] = Ids<PartKind>(),
            ["siteLook"] = Ids<SiteLook>(),
            ["partBy"] = Ids<PartBy>(),
            ["mode"] = Ids<ModeKind>(),
            ["modeBy"] = Ids<ModeBy>(),
            ["bolusPhase"] = Ids<BolusPhase>(),
            ["bolusEnd"] = Ids<BolusEnd>(),
            ["mealSize"] = Ids<MealSize>(),
            ["alarm"] = Ids<AlarmKind>(),
            ["flow"] = Ids<PumpFlow>(),
            ["override"] = Ids<OverrideKind>(),
            ["level"] = Ids<CareLevel>(),
            ["link"] = Ids<PumpLink>(),
            ["rank"] = Ids<PumpRank>(),
        };
        var enums = Doc("model.json").Child("enums");
        Assert.Equal(enums.Keys.ToValueSet(), ours.Keys.ToValueSet());
        foreach (var (k, ids) in ours) Assert.Equal(enums.Child(k).Strings("values"), ids);
    }

    [Theory]
    [InlineData("cases/rate.json")]
    [InlineData("cases/holding.json")]
    public void TheRateAndTheFlow(string file)
    {
        var check = new Check();
        var d = Doc(file);
        var start = d.Long("now")!.Value;
        foreach (var c in d.Array("cases"))
        {
            var i = Read(c, start);
            var got = PumpRate.Now(
                start + (c.Long("at") ?? 0), i.Status, i.Modes, i.Slots, i.Intervals, c.Int("windowMin") ?? 30,
                c.Bool("corrections") ?? true, c.Int("bolusWindowMin"), c.Bool("liveRate") ?? false);
            check.Near(c.Expect.Number("uh"), got.Uh, c.Name);
            check.Equal(c.Expect.String("flow"), got.Flow.RawValue, c.Name);
        }
        check.Done(atLeast: 10);
    }

    [Fact]
    public void HerUsualAndTheDailyDose()
    {
        var check = new Check();
        var d = Doc("cases/usual.json");
        var now = d.Long("now")!.Value;
        foreach (var c in d.Array("usual"))
        {
            var i = Read(c, now);
            check.Near(
                c.Number("expect"),
                PumpUsual.Uh(now, i.Slots, i.Intervals, c.Bool("corrections") ?? true, c.Int("days") ?? 7), c.Name);
        }
        foreach (var c in d.Array("daily"))
        {
            var i = Read(c, now);
            var boluses = c.Array("boluses").Select(b => (now + (long)b.Items[0].GetDouble() * 60, b.Items[1].GetDouble()));
            check.Near(c.Number("expect"), PumpUsual.Daily(now, i.Slots, i.Intervals, boluses), c.Name);
        }
        check.Done(atLeast: 10);
    }

    static long Local(string s, TimeZoneInfo zone) =>
        zone.Moments(DateTime.ParseExact(s, "yyyy-MM-dd'T'HH:mm", CultureInfo.InvariantCulture))[0].ToUnixTimeSeconds();

    /// <summary>A day as its epoch day.</summary>
    static long? EpochDay(string? s) => s == null ? null : Local(s + "T12:00", TimeZoneInfo.Utc) / 86400;

    static TimeZoneInfo Zone(string id) => TimeZoneInfo.FindSystemTimeZoneById(id);

    [Fact]
    public void HerTypicalPeak()
    {
        var check = new Check();
        var d = Doc("cases/peak.json");
        var zone = Zone(d.Text("tz"));
        foreach (var c in d.Array("cases"))
        {
            var iob = c.Array("iob").Select(p => new IobPoint(Local(p.Items[0].Str!, zone), p.Items[1].GetDouble()));
            check.Near(
                c.Number("expect"),
                PumpPeak.Typical(iob, Local(c.Text("now"), zone), d.Int("dayStart")!.Value, zone, c.Int("days") ?? 7), c.Name);
        }
        check.Done(atLeast: 5);
    }

    [Fact]
    public void TheScale()
    {
        var check = new Check();
        foreach (var c in Doc("cases/scale.json").Array("cases"))
        {
            var o = c.Child("scale");
            var start = new PumpScale();
            var s = new PumpScale(
                o.Bool("auto") ?? true, o.Number("colourTimes") ?? start.ColourTimes,
                ColourExtra: o.Number("colourExtra") ?? start.ColourExtra, TipTimes: o.Number("tipTimes") ?? start.TipTimes,
                TipExtra: o.Number("tipExtra") ?? start.TipExtra);
            check.Near(c.Expect.Number("colour"), s.Colour(c.Number("typical")!.Value), c.Name);
            check.Near(c.Expect.Number("tip"), s.Tip(c.Number("usual")), c.Name);
        }
        check.Done(atLeast: 10);
    }

    [Fact]
    public void SetDays()
    {
        var check = new Check();
        var d = Doc("cases/days.json");
        var zone = Zone(d.Text("tz"));
        var dayStart = d.Int("dayStart")!.Value;
        foreach (var c in d.Array("cases"))
        {
            var z = c.String("tz") is { } tz ? Zone(tz) : zone;
            var left = PumpDays.Left(
                Local(c.Text("start"), z), c.Int("lifeDays")!.Value, Local(c.Text("now"), z), c.Int("dayStart") ?? dayStart, z);
            check.Equal(c.Expect.Int("left"), left, c.Name);
            check.Equal(c.Expect.String("text"), PumpDays.Text(left), c.Name);
            check.Equal(c.Expect.String("level"), PumpDays.Level(left).RawValue, c.Name);
        }
        foreach (var c in d.Array("sameDay"))
            check.Equal(
                EpochDay(c.String("expect")),
                PumpDays.SameDay(
                    Local(c.Text("start"), zone), c.Int("lifeDays"),
                    c.String("sensorEnd") is { } end ? Local(end, zone) : null, Local(c.Text("now"), zone), dayStart, zone),
                c.Name);
        foreach (var c in d.Array("due"))
            check.Equal(
                EpochDay(c.String("expect")),
                PumpDays.Due(Local(c.Text("start"), zone), c.Int("lifeDays")!.Value, dayStart, zone), c.Name);
        check.Done(atLeast: 20);
    }

    [Fact]
    public void TimeLeft()
    {
        var check = new Check();
        var d = Doc("cases/timeleft.json");
        var now = d.Long("now")!.Value;
        void Left(Json c, long? got)
        {
            check.Equal(c.Expect.Long("s"), got, c.Name);
            check.Equal(c.Expect.String("text"), got is { } s ? Durations.Whole((int)(s / 60)) : null, c.Name);
        }
        foreach (var c in d.Array("insulin"))
            Left(
                c, PumpTimeLeft.Insulin(
                    c.Number("units"), c.Number("daily"), Minutes(c.Number("ownEnd") * 60, now), now));
        foreach (var c in d.Array("battery"))
            Left(
                c, PumpTimeLeft.Battery(
                    c.Array("readings").Select(r => (Minutes(r.Items[0].Num * 60, now)!.Value, r.Items[1].GetDouble())), now,
                    c.Bool("charging") ?? false, c.Number("typicalH")));
        check.Done(atLeast: 10);
    }

    [Fact]
    public void Amounts()
    {
        var check = new Check();
        CultureInfo en = CultureInfo.GetCultureInfo("en"), es = CultureInfo.GetCultureInfo("es");
        foreach (var c in Doc("cases/amounts.json").Array("cases"))
        {
            var a = c.Number("a")!.Value;
            var (n, inEn, inEs) = c.Text("k") switch
            {
                "iob" => (PumpAmount.Number(a), PumpAmount.Units(a, en), PumpAmount.Units(a, es)),
                "rate" => (PumpAmount.Number(a), PumpAmount.Rate(a, en), PumpAmount.Rate(a, es)),
                "dose" => (AmountText.Exact(a), AmountText.Units(a, en), AmountText.Units(a, es)),
                var k => throw new InvalidDataException(k),
            };
            check.Equal(c.String("n"), n, c.Name);
            check.Equal(c.String("en"), inEn, c.Name);
            check.Equal(c.String("es"), inEs, c.Name);
            if (c.String("k") == "rate") check.Equal(c.String("short"), PumpAmount.Rate(a, en, shortened: true), c.Name);
        }
        check.Done(atLeast: 30);
    }

    [Fact]
    public void Overrides()
    {
        var check = new Check();
        var d = Doc("cases/overrides.json");
        var now = d.Long("now")!.Value;
        foreach (var c in d.Array("cases"))
        {
            var i = Read(c, now);
            var t = c.Array("treatment").Select(x => x.Element.Num).ToList();
            var treatment = t.Count == 0 ? null
                : new PumpOverride(OverrideKind.Treatment, Minutes(t[0], now), Minutes(t[1], now));
            check.Same(
                c.Array("expect").Select(e => new PumpOverride(
                    e.Enum<OverrideKind>("kind"), Minutes(e.Number("since"), now), Minutes(e.Number("end"), now))),
                PumpOverrides.Active(now, i.Status, i.Modes, treatment), c.Name);
        }
        check.Done(atLeast: 10);
    }

    [Fact]
    public void ReadingTraps()
    {
        var check = new Check();
        var d = Doc("cases/delivery.json");
        var now = d.Long("now")!.Value;
        foreach (var c in d.Array("cases"))
        {
            var got = PumpDelivery.FromTemps(
                c.Array("records").Select(r => new TempRecord(
                    Minutes(r.Number("t"), now)!.Value, r.Number("duration")!.Value, r.Number("absolute"), r.Number("percent"),
                    r.Bool("suspend") ?? false)),
                c.Number("scheduled"), now);
            var want = c.Array("expect").Select(e => e.Items).ToList();
            check.Equal(want.Count, got.Count, c.Name);
            foreach (var (w, g) in want.Zip(got))
            {
                check.Equal(w[0].Str, g.Kind.RawValue, c.Name);
                check.Equal(Minutes(w[1].Num, now), g.Start, $"{c.Name} start");
                check.Equal(Minutes(w[2].Num, now), g.End, $"{c.Name} end");
                check.Near(w[3].Num, g.Rate, $"{c.Name} rate");
                check.Near(w[4].Num, g.Percent, $"{c.Name} percent");
                check.Equal(w[5].Str, g.Why?.RawValue, $"{c.Name} why");
            }
        }
        check.Done(atLeast: 20);
    }

    /// <summary>The automatic-dose guard (cases/automatic.json).</summary>
    [Fact]
    public void AutomaticDoses()
    {
        var check = new Check();
        foreach (var c in Doc("cases/automatic.json").Array("cases"))
        {
            var fields = c.Child("fields");
            check.Equal(
                c.Bool("automatic"), AutomaticDose.Of(c.Text("source"), fields.Keys.ToDictionary(k => k, k => fields.Text(k))),
                c.Name);
        }
        check.Done(atLeast: 30);
    }

    [Fact]
    public void SetCatalogue()
    {
        var catalog = Doc("sets.json");
        Assert.Equal(
            catalog.Array("sets").Select(s => new CatalogSet(
                s.Text("id"), s.Text("brand"), s.Text("name"), s.Int("days")!.Value, s.Enum<SetKind>("kind"), s.Text("look"),
                s.Strings("pumps"), s.Enum<SetStatus>("status"))),
            SetCatalog.Sets);
        Assert.Equal(catalog.Array("pumps").ToValueMap(p => p.Text("id"), p => p.Text("name")), SetCatalog.Pumps);
        Assert.Equal(catalog.Strings("customLooks"), SetCatalog.CustomLooks);
    }

    /// <summary><i>My infusion sets</i> as stored: her order, custom sets whole, and what isn't a set left
    /// out.</summary>
    [Fact]
    public void MySetsAsStored()
    {
        ValueList<MySet> sets = [new("minimed-extended", 6), new("own-1a2b3c4d", 4, "The blue one", "grip")];
        Assert.Equal(sets, SetConfig.FromJson(new SetConfig(sets).Json).Sets);
        Assert.Equal("", new SetConfig().Json);
        Assert.Empty(SetConfig.FromJson("").Sets);
        Assert.Empty(SetConfig.FromJson("set3,extended").Sets);
        Assert.Equal(
            [new MySet("minimed-extended", 7), new MySet("own-1a2b3c4d", 3, "Blue", "round")],
            SetConfig.FromJson(
                """
                [{"id":"minimed-extended","days":99},{"id":"weird","days":3},{"id":"own-5e6f7a8b","days":3},
                 {"id":"own-1a2b3c4d","days":3,"name":" Blue ","look":"nope"},{"id":"minimed-extended","days":2}]
                """).Sets);
        Assert.Matches("^own-[0-9a-f]{8}$", PumpSets.NewCustomId());
    }

    /// <summary>The set's rules (contracts/pump/sets.json, cases/sets.json).</summary>
    [Fact]
    public void Sets()
    {
        var check = new Check();
        var d = Doc("cases/sets.json");
        IEnumerable<Json> Cases(string key)
        {
            Assert.NotEmpty(d.Array(key));
            return d.Array(key).Select(c => c.Named($"{key}: {c.String("name")}"));
        }
        static SetConfig Mine(Json c) => new([
            .. c.Array("mine").Select(s => new MySet(s.Text("id"), s.Int("days")!.Value, s.String("name"), s.String("look"))),
        ]);
        static ValueList<SiteEntry> Entries(Json c) =>
        [
            .. c.Array("entries").Select(e => new SiteEntry(
                e.Long("t")!.Value, e.String("type"), e.Int("days"), e.Raw<PartBy>("by") ?? PartBy.Person,
                e.Bool("deleted") ?? false, e.Long("logged") ?? 0)),
        ];
        static PumpPart Part(Json p) => new(
            PartKind.Site, p.Long("start")!.Value, p.Raw<SiteLook>("look"), p.String("type"), p.Int("lifeDays"),
            p.Enum<PartBy>("by"));
        foreach (var c in Cases("forPump"))
            check.Same(c.Strings("expect"), PumpSets.ForPump(c.String("model")).Select(s => s.Id), c.Name);
        foreach (var c in Cases("brands"))
            check.Equal(
                c.Expect.Keys.ToValueMap(k => k, k => c.Expect.Int(k)!.Value),
                PumpSets.Brands(c.String("model")).ToValueMap(b => b.Brand, b => b.Sets.Count), c.Name);
        foreach (var c in Cases("search"))
            check.Same(c.Strings("expect"), PumpSets.Search(c.Text("text")).Select(s => s.Id), c.Name);
        foreach (var c in Cases("choice"))
        {
            var got = PumpSets.Choice(Mine(c), Entries(c));
            check.Same(c.Expect.Strings("types"), got.Sets.Select(s => s.Id), c.Name);
            check.Equal(c.Expect.String("next"), got.Next, c.Name);
            check.Equal(c.Expect.Int("days"), got.Days(got.Next), c.Name);
        }
        foreach (var c in Cases("site"))
        {
            ValueList<PumpPart> parts = [.. c.Array("parts").Select(Part)];
            var now = c.Long("now")!.Value;
            var want = c.Object("expect") is { } e ? Part(e) : null;
            check.Equal(want, PumpSets.Site(parts, Entries(c), now, Mine(c)), c.Name);
            // a follower has no list of hers: from the part as it is told, the same set and the same days
            if (want != null && parts.Any(p => p.Start == want.Start))
                check.Equal(
                    want, PumpSets.Site(PumpSets.Told(parts, Entries(c), now, Mine(c)), Entries(c), now), $"told: {c.Name}");
        }
        foreach (var c in Cases("refill"))
            check.Equal(
                c.Bool("expect"),
                PumpSets.RefillAsk(c.Long("now")!.Value, c.Long("refill")!.Value, c.Long("site"), c.Long("asked")), c.Name);
        // the quick actions window's Set side
        foreach (var c in Cases("correct"))
            check.Equal(c.Int("expect"), PumpSets.Correct(Entries(c), c.Long("now")!.Value), c.Name);
        foreach (var c in Cases("opens"))
        {
            bool On(string key) => c.Bool(key)!.Value;
            check.Equal(
                c.String("expect"),
                PumpSets.Opens(On("refill"), On("correcting"), On("low"), On("ringing"), On("treatment")).RawValue, c.Name);
        }
        foreach (var c in Cases("word"))
            check.Equal(c.String("expect"), PumpSets.Word(c.String("model"), c.Raw<SiteLook>("look")).RawValue, c.Name);
        foreach (var c in Cases("first"))
            check.Equal(c.String("expect"), PumpSets.First(c.Int("typeDays"), c.Int("left")).RawValue, c.Name);
        foreach (var c in Cases("jump"))
            check.Equal(c.Bool("expect"), PumpSets.Jumped(c.Number("before"), c.Number("after")), c.Name);
        check.Done(atLeast: 50);
    }

    /// <summary>The treatment list for pump users (cases/list.json).</summary>
    [Fact]
    public void TreatmentList()
    {
        var check = new Check();
        var d = Doc("cases/list.json");
        var now = d.Long("now")!.Value;
        Assert.Equal(d.Long("near_s"), PumpList.NearS);
        Assert.Equal(d.Long("run_gap_s"), PumpList.RunGapS);
        long M(JsonElement e) => Minutes(e.Num, now)!.Value;
        PumpBolusDetail Detail(Json j)
        {
            var a = j.Items;
            return new PumpBolusDetail(
                a[0].Str!, M(a[1]), a[2].Str, a[3].Num, a[4].Num, a[5].Num, (int?)a[6].Num, BolusEnd.FromRawValue(a[7].Str),
                a[8].GetBoolean());
        }
        foreach (var c in d.Array("bolus"))
        {
            var got = PumpList.Bolus(Detail(c.Child("detail")));
            check.Equal(c.Expect.String("kind"), got.Look.RawValue, c.Name);
            check.Near(c.Expect.Number("units"), got.Units, c.Name);
            check.Near(c.Expect.Number("of"), got.Of, $"{c.Name} of");
            check.Near(c.Expect.Number("now"), got.Now, $"{c.Name} now");
            check.Near(c.Expect.Number("ext"), got.Ext, $"{c.Name} ext");
            check.Equal(c.Expect.Int("minutes"), got.Minutes, c.Name);
        }
        foreach (var c in d.Array("rows"))
        {
            var got = PumpList.Rows(
                c.Array("entries").ToDictionary(e => e.Items[0].Str!, e => M(e.Items[1])),
                c.Array("boluses").Select(Detail),
                c.Array("doses").Select(x => new AutoDose(M(x.Items[0]), x.Items[1].GetDouble(), x.Items[2].GetBoolean())),
                Zone(d.Text("zone")), M(c["from"]!.Value), M(c["to"]!.Value));
            var piles = c.Expect.Array("piles").Select(x => x.Items).ToList();
            check.Equal(piles.Count, got.Piles.Count, c.Name);
            foreach (var (x, p) in piles.Zip(got.Piles))
            {
                check.Equal((x[0].Str!, M(x[1])), (p.Record, p.T), c.Name);
                check.Near(x[2].Num, p.Units, c.Name);
            }
            var runs = c.Expect.Array("runs").Select(x => x.Items).ToList();
            check.Equal(runs.Count, got.Runs.Count, c.Name);
            foreach (var (x, r) in runs.Zip(got.Runs))
            {
                check.Equal((M(x[0]), M(x[1]), x[2].GetInt32()), (r.From, r.To, r.Count), c.Name);
                check.Near(x[3].Num, r.Units, c.Name);
            }
        }
        foreach (var c in d.Array("near"))
        {
            var got = PumpList.Near(c.Array("boluses").Select(Detail), M(c["t"]!.Value));
            var want = c.Array("expect").Select(x => x.Items).ToList();
            check.Same(want.Select(x => M(x[0])), got.Select(b => b.T), c.Name);
            foreach (var (x, b) in want.Zip(got)) check.Near(x[1].Num, b.Units, c.Name);
        }
        foreach (var c in d.Array("given"))
        {
            IEnumerable<(long, double)> Doses(string key) =>
                c.Array(key).Select(x => (M(x.Items[0]), x.Items[1].GetDouble()));
            check.Same(Doses("expect"), PumpList.Given(Doses("rapid"), c.Array("boluses").Select(Detail)), c.Name);
        }
        check.Done(atLeast: 50);
    }

    /// <summary>A pump record's id is SHA-256's first 16 bytes, never the pump's own
    /// (contracts/pump/README.md).</summary>
    [Fact]
    public void ARecordsIdIsHashed()
    {
        var id = PumpRecord.Id("minimed", "1");
        Assert.Matches("^[0-9a-f]{32}$", id);
        Assert.NotEqual(id, PumpRecord.Id("nightscout", "1"));
        // SHA-256("a:b")
        Assert.Equal(
            Convert.ToHexStringLower(System.Security.Cryptography.SHA256.HashData("a:b"u8))[..32], PumpRecord.Id("a", "b"));
    }
}
