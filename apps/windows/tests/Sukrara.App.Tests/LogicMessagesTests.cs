// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Every message with the logic (contracts/windows/logic.json) read into this app's types and written back equal;
/// the logic's Kotlin does the same with the same file.</summary>
public sealed class LogicMessagesTests
{
    static readonly Json all = Contracts.Object("windows/logic.json");

    static ReadOnlyMemory<byte> Line(JsonElement e) => Encoding.UTF8.GetBytes(e.GetRawText());

    static IEnumerable<JsonElement> Messages(string part) => all.Array(part).Select(j => j.Element);

    /// <summary>The names of the messages of <typeparamref name="T"/> seen, each held against its example.</summary>
    static HashSet<string> RoundTrip<T>(IEnumerable<JsonElement> examples, Check check) where T : class
    {
        var seen = new HashSet<string>();
        foreach (var example in examples)
        {
            var name = example.GetProperty("m").GetString()!;
            if (!LogicJson.Messages<T>().ContainsKey(name)) continue;
            seen.Add(name);
            var read = LogicJson.Of<T>(Line(example));
            check.Equal(null, read.Wrong, name);
            if (read.Message is not { } message) continue;
            using var back = JsonDocument.Parse(LogicJson.Line(message));
            check.True(
                JsonElement.DeepEquals(example, back.RootElement), $"{name}: {example.GetRawText()}\nis written back as\n{back.RootElement}\n");
        }
        return seen;
    }

    [Fact]
    public void EveryMessageIsReadAndWrittenBackEqual()
    {
        var check = new Check();
        var fromLogic = RoundTrip<FromLogic>(Messages("logic").Concat(Messages("test")), check);
        var toLogic = RoundTrip<ToLogic>(Messages("window").Concat(Messages("test")), check);
        check.Same([], LogicJson.Messages<FromLogic>().Keys.Except(fromLogic), "without an example, from the logic");
        check.Same([], LogicJson.Messages<ToLogic>().Keys.Except(toLogic), "without an example, from the window");
        // and none that only the file has
        var known = LogicJson.Messages<FromLogic>().Keys.Concat(LogicJson.Messages<ToLogic>().Keys).ToHashSet();
        check.Same(
            [], new[] { "logic", "window", "test" }.SelectMany(Messages).Select(e => e.GetProperty("m").GetString()!).Distinct()
                .Where(m => !known.Contains(m)), "known to nobody here");
        check.Equal(LogicJson.Version, all.Int("v")!.Value, "version");
        check.Done(150);
    }

    /// <summary>A word only the other side has costs its own entry, never the message: in every list of every message, and in
    /// the maps.</summary>
    [Fact]
    public void AnEntryNobodyCanReadCostsOnlyItself()
    {
        var check = new Check();
        foreach (var e in Messages("logic"))
        {
            var clean = Written(e.GetRawText());
            foreach (var (name, broken) in Broken(JsonNode.Parse(e.GetRawText())!))
            {
                var read = LogicJson.Of<FromLogic>(Encoding.UTF8.GetBytes(broken));
                check.Equal(null, read.Wrong, name);
                check.Equal(clean, Written(broken), name);
            }
        }
        check.Done(20);

        var log = """
            {"m":"treatments","entries":[],"deliveries":{"a":"sent","b":"teleported"},"canWrite":true,"pulled":[],"fromPump":[],"tokenOnlyReads":false}
            """;
        var kept = ((FromLogic.Treatments)LogicJson.Of<FromLogic>(Encoding.UTF8.GetBytes(log)).Message!).Log.Deliveries;
        Assert.Equal([new("a", TreatmentDelivery.Sent)], kept);
    }

    /// <summary>512 bytes of a picture can be 80 levels deep, and a stranger's phone nearby sends it: the others' offers show all
    /// the same.</summary>
    [Fact]
    public void AStrangersPictureCostsNobodyElsesOffer()
    {
        var picture = string.Concat(Enumerable.Repeat("{\"a\":", 250)) + "1" + new string('}', 250);
        var line = $$"""
            {"m":"offers","list":[{"id":"x","name":"Bea","avatar":{{picture}},"update":null},{"id":"y","name":"Ana","avatar":null,"update":null}]}
            """;
        var read = LogicJson.Of<FromLogic>(Encoding.UTF8.GetBytes(line));
        Assert.Null(read.Wrong);
        Assert.Contains(Assert.IsType<FromLogic.Offers>(read.Message).List, o => o.Id == "y");
    }

    /// <summary>What was read of <paramref name="line"/>, as it is written again.</summary>
    static string? Written(string line) => LogicJson.Of<FromLogic>(Encoding.UTF8.GetBytes(line)).Message is { } m
        ? JsonNode.Parse(LogicJson.Line(m))!.ToJsonString() : null;

    /// <summary>The message with one more entry that is none, once for each of its lists.</summary>
    static IEnumerable<(string Name, string Line)> Broken(JsonNode message)
    {
        // a reading is a row of its own: with one thing more it is itself what can't be read
        foreach (var path in Lists(message).Where(p => p is not [.., int]).ToList())
        {
            var other = message.DeepClone();
            var list = path.Aggregate(other, (n, step) => step is int i ? n[i]! : n[(string)step]!).AsArray();
            list.Add((JsonNode)true);
            yield return ($"{message["m"]} {string.Join(".", path)}", other.ToJsonString());
        }
    }

    static IEnumerable<object[]> Lists(JsonNode? n) => n switch
    {
        JsonArray a => a.SelectMany((x, i) => Lists(x).Select(p => (object[])[i, .. p])).Prepend([]),
        JsonObject o => o.SelectMany(x => Lists(x.Value).Select(p => (object[])[x.Key, .. p])),
        _ => [],
    };

    /// <summary>What only a test sends isn't among the messages of a release.</summary>
    [Fact]
    public void TheMessagesOfATestAreSaidToBe()
    {
        string[] only = ["again", "did", "given", "time"];
        Assert.Equal(
            only, Messages("test").Select(e => e.GetProperty("m").GetString()!)
                .Except(Messages("logic").Concat(Messages("window")).Select(e => e.GetProperty("m").GetString()!)).Order());
    }

    [Fact]
    public void WhatAnAnswerBringsIsReadAndWrittenBackEqual()
    {
        var check = new Check();
        void Same<T>(string to) where T : class
        {
            var line = all.Array("answers").Single(a => a.String("to") == to).Child("ok").Element;
            var ok = Assert.IsType<FromLogic.Ok>(LogicJson.Of<FromLogic>(Line(line)).Message);
            var back = LogicJson.Object(ok);
            foreach (var (name, value) in LogicJson.Object(ok.Answer<T>()!))
                if (name != "m") back[name] = value?.DeepClone();
            check.True(JsonNode.DeepEquals(JsonNode.Parse(line.GetRawText()), back), to);
        }
        Same<LogicAnswer.Stored>("stored");
        Same<LogicAnswer.Invite>("invite");
        Same<LogicAnswer.SignInPage>("signInPage");
        check.Same(
            ["invite", "signInPage", "stored"], all.Array("answers").Select(a => a.String("to")!).Order(), "answers");
        check.Done(4);
    }

    // MARK: what isn't as it should be

    [Theory]
    [InlineData("{\"m\":\"plan\",\"noData\":5,\"new\":[1]}", null)]
    [InlineData("{\"m\":\"plan\"}", null)]
    [InlineData("{\"m\":\"dance\",\"q\":7}", "a message nobody knows")]
    [InlineData("{\"q\":7}", "not a message")]
    [InlineData("[1,2]", "not a message")]
    public void AFieldNobodyKnowsIsIgnoredAndAMessageNobodyKnowsIsSaid(string line, string? wrong) =>
        Assert.Equal(wrong, LogicJson.Of<FromLogic>(Encoding.UTF8.GetBytes(line)).Wrong);

    [Theory]
    [InlineData("{\"m\":\"plan\",\"noData\":\"soon\"}")]
    [InlineData("{\"m\":\"glucose\",\"rea")]
    [InlineData("{\"m\":\"readings\",\"history\":1,\"list\":[[1,2]]}")]
    [InlineData("\u0000\u0001")]
    [InlineData("")]
    public void WhatCantBeReadIsSaidWithoutWhatItHolds(string line)
    {
        var read = LogicJson.Of<FromLogic>(Encoding.UTF8.GetBytes(line));
        Assert.Null(read.Message);
        Assert.StartsWith("it can't be read (", read.Wrong);
        Assert.DoesNotContain("soon", read.Wrong);
    }

    /// <summary>The logic sends no picture, path or history of the link at first: missing is not known.</summary>
    [Fact]
    public void ALinkWithoutWhatIsntKnownYetIsRead()
    {
        var link = Assert.IsType<FromLogic.Link>(LogicJson.Of<FromLogic>(
            """{"m":"link","state":"following","name":"Ana","canWrite":true,"keysUnreadable":false}"""u8.ToArray()).Message);
        Assert.Equal((null, null, null, null), (link.Me, link.Path, link.Held, link.Problem));
    }

    /// <summary>A password crosses once, and is nowhere else: a record says all it holds, wherever it is written.</summary>
    [Fact]
    public void AMessageWithASecretNeverSaysIt()
    {
        ToLogic[] secret =
        [
            new ToLogic.SignIn(SourceKind.LibreLinkUp, "who", "S3CRET", null), new ToLogic.Site(SourceKind.Nightscout, "https://x", "S3CRET", true, null),
            new ToLogic.SignIn(SourceKind.MiniMed, null, null, null, "app:/x?code=S3CRET"), new ToLogic.Invite("https://x#S3CRET"),
        ];
        foreach (var message in secret)
        {
            Assert.DoesNotContain("S3CRET", message.ToString());
            Assert.Contains("S3CRET", Encoding.UTF8.GetString(LogicJson.Line(message)));
        }
    }

    // MARK: the settings

    [Fact]
    public void EverySettingOfThisPCCrossesByItsSchemaIdOrIsTheLogicsOwn()
    {
        var store = new InMemorySettingsStore();
        store.Set(82.0, WindowsSettings.BandLow.Spec);
        new AlertSettingsStore(store).Update(s => s.With(AlertKind.Low, s[AlertKind.Low] with { Threshold = 77 }));
        var told = LogicSettings.Of(store);
        Assert.Equal(82, told["graph.band.low"].GetDouble());
        Assert.Equal("mgdl", told["general.unit"].GetString()); // never touched, so its default
        Assert.Equal(77, AlertSettings.Decode(Encoding.UTF8.GetBytes(told["alerts"].GetRawText()))[AlertKind.Low].Threshold);

        string[] logics =
        [
            "source.careLinkCountry", "source.careLinkPatient", "source.dexcomShareAccount", "source.jugglucoAddress",
            "source.kind", "source.libreLinkUpPatient", "source.nightscoutTreatments", "source.nightscoutUrl",
            "source.pumpWhose",
        ];
        // where a row is kept on this PC: Windows' own place for it, else the Mac's
        static Json Here(Json row) => new(row["windows"] ?? row["mac"] ?? default);
        var rows = Contracts.Object("settings/settings.json").Array("settings")
            // passwords, and what Windows itself keeps, are in no settings file; the alerts' rows are inside `alerts`
            .Where(s => s.String("type") != "secret" && Here(s).String("store") == "defaults" && !Here(s).Has("path"))
            .Select(s => s.String("id")!);
        Assert.Equal(rows.Except(logics).Append("alerts").Order(), told.Keys.Order());
    }

    /// <summary>The schema gave Windows a setting that the app didn't know yet, and the logic never started (2026-12-26). It is left out, and
    /// the rest crosses; the test above still says that one is missing.</summary>
    [Fact]
    public void ASettingThatNothingReadsKeepsNothingFromStarting()
    {
        var store = new InMemorySettingsStore();
        var unknown = LogicSettings.Rows[0] with { Id = "voice.made.up", Windows = "defaults:voiceMadeUp" };
        Assert.Equal(LogicSettings.Of(store).Keys.Order(), LogicSettings.Of(store, [unknown, .. LogicSettings.Rows]).Keys.Order());
    }

    [Fact]
    public void OnlyWhatChangedCrossesAgain()
    {
        var store = new InMemorySettingsStore();
        var before = LogicSettings.Of(store);
        Assert.Empty(LogicSettings.Changed(before, LogicSettings.Of(store)));
        store.Set("mmol", WindowsSettings.Unit);
        Assert.Equal(["general.unit"], LogicSettings.Changed(before, LogicSettings.Of(store)).Keys);
    }

    [Fact]
    public void TheWearersSettingsReadAsThePhoneSharesThem()
    {
        var m = Assert.IsType<FromLogic.Wearer>(LogicJson.Of<FromLogic>(Line(
            Messages("logic").First(e => e.GetProperty("m").GetString() == "wearer"))).Message);
        var theirs = LogicSettings.Wearer(m.Settings, "Ana")!;
        Assert.Equal((72, false, "Ana"), (theirs.Number("graph.band.low"), theirs.Bool("graph.side"), theirs.Wearer));
        Assert.Equal(80, theirs.Number("alerts.threshold.low"));
        Assert.Null(LogicSettings.Wearer(null, "Ana"));
    }
}
#endif
