// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Desktop;

namespace Sukrara.App.Tests;

/// <summary>Reading the feed, and the notes in it.</summary>
public class UpdaterFeedTests
{
    static readonly Version current = new(0, 1, 0), windows = new(10, 0, 22631);
    static readonly string signature = Convert.ToBase64String(new byte[UpdateKey.SignatureSize]);

    /// <summary>A feed's item, as the Mac's <c>appcast.py</c> writes them.</summary>
    internal static string Item(
        string version, string url = "https://example.test/a.nupkg", long length = 5, string? signed = null, string os = "windows-x64",
        string minimum = "10.0.17763", string notes = "") => $"""
        <item>
          <title>Sukrara {version}</title>
          <sparkle:version>1</sparkle:version>
          <sparkle:shortVersionString>{version}</sparkle:shortVersionString>
          <sparkle:minimumSystemVersion>{minimum}</sparkle:minimumSystemVersion>
          <sparkle:fullReleaseNotesLink>https://github.com/mauriciabad/sukrara/releases/tag/windows-v{version}</sparkle:fullReleaseNotesLink>
          <description><![CDATA[{notes}]]></description>
          <enclosure url="{url}" length="{length}" type="application/octet-stream" sparkle:os="{os}"
            sparkle:edSignature="{signed ?? signature}"/>
        </item>
        """;

    internal static byte[] Feed(params string[] items) => Encoding.UTF8.GetBytes($"""
        <?xml version="1.0" encoding="utf-8"?>
        <!-- a comment, as the Mac's has -->
        <rss version="2.0" xmlns:sparkle="http://www.andymatuschak.org/xml-namespaces/sparkle">
          <channel>
            <title>Sukrara for Windows</title>
            {string.Join('\n', items)}
          </channel>
        </rss>
        """);

    static FeedItem? Newest(params string[] items) => UpdateFeed.Newest(Feed(items), current, "x64", windows);

    static void IsNoFeed(byte[] feed) => Assert.Equal(
        UpdateFailure.BadFeed,
        Assert.Throws<UpdateException>(() => UpdateFeed.Newest(feed, current, "x64", windows)).Why);

    [Fact]
    public void TheNewestVersionForThisPCIsTheUpdate()
    {
        var update = Newest(
            Item("0.9.0"), Item("0.10.0", notes: "<p>New</p>"), Item("0.2.0"),
            // another kind of processor, a Windows this PC doesn't have, the Mac's
            Item("0.12.0", os: "windows-arm64"), Item("0.13.0", minimum: "10.0.26100"), Item("0.14.0", os: "macos"));
        // 0.10 is after 0.9
        Assert.Equal(new Version(0, 10, 0), update!.Version);
        Assert.Equal(("<p>New</p>", 5L), (update.Notes, update.Length));
        Assert.EndsWith("/windows-v0.10.0", update.Page!.AbsolutePath);
    }

    [Fact]
    public void ThisVersionAndOlderOnesAreNoUpdate()
    {
        Assert.Null(Newest(Item("0.1.0"), Item("0.0.9")));
        Assert.Null(Newest());
    }

    /// <summary>What the Microsoft Store's version compares its own update with: the first that cures this one, not the newest.</summary>
    [Fact]
    public void TheFirstMarkedVersionAfterThisOneCuresIt()
    {
        static string Marked(string version, string os = "windows-x64") =>
            Item(version, os: os).Replace("</item>", "<sparkle:criticalUpdate/></item>", StringComparison.Ordinal);
        static Version? Cure(params string[] items) => UpdateFeed.Cure(Feed(items), current, "x64", windows);
        Assert.Equal(new Version(0, 3, 0), Cure(Item("0.5.0"), Marked("0.4.0"), Marked("0.3.0"), Item("0.2.0"), Marked("0.1.0")));
        Assert.Null(Cure(Item("0.5.0"), Marked("0.1.0"), Marked("0.2.0", "windows-arm64")));
        Assert.Throws<UpdateException>(() => Cure(Marked("0.3.0"), Item("0.2.0", length: 0)));
    }

    [Theory]
    [InlineData("")]
    [InlineData("<html><body>Sign in to the hotel's network</body></html>")]
    [InlineData("<!DOCTYPE rss [<!ENTITY a \"b\">]><rss><channel/></rss>")]
    [InlineData("<rss/>")]
    public void WhatIsNotTheFeedIsSaidAndNotTakenForNoUpdate(string answer) => IsNoFeed(Encoding.UTF8.GetBytes(answer));

    [Fact]
    public void AnUpdateThatCannotBeCheckedMakesTheFeedWrong()
    {
        IsNoFeed(Feed(Item("0.2.0", signed: "")));
        IsNoFeed(Feed(Item("0.2.0", signed: "c2hvcnQ=")));
        IsNoFeed(Feed(Item("0.2.0", length: 0)));
        IsNoFeed(Feed(Item("0.2.0", length: UpdateFeed.LargestPackage + 1)));
        IsNoFeed(Feed(Item("0.2.0", url: "a.nupkg")));
        IsNoFeed(Feed(Item("0.2")));
        IsNoFeed(Feed(Item("new")));
    }

    [Fact]
    public void TheNotesKeepTheirListsAndLooks()
    {
        var notes = UpdateNotes.Of(
            "<p>Hello <b>you</b></p>\n<h3>More</h3>\n<ul><li>One <i>two</i><ul><li>Inside</li></ul></li><li>Three<p>again</p></li></ul>");
        Assert.Equal(
            ["0  Hello you", "0 # More", "1 • One two", "2 • Inside", "1 • Three", "1  again"],
            notes.Select(n => $"{n.Depth} {(n.Heading ? "#" : n.Marked ? "•" : "")} {string.Concat(n.Runs.Select(r => r.Text))}"));
        Assert.True(notes[0].Runs[1].Bold && notes[2].Runs[1].Italic);
    }

    /// <summary>The feed isn't signed: whoever changes it can write in the notes, and must not lead anyone away.</summary>
    [Fact]
    public void ALinkInTheNotesLeadsOnlyToSukrara()
    {
        Uri? Link(string to) => UpdateNotes.Of($"<p><a href=\"{to}\">this</a></p>")[0].Runs[0].Link;
        Assert.NotNull(Link("https://github.com/mauriciabad/sukrara/issues/1"));
        Assert.NotNull(Link("https://sukrara.mauri.app/windows/"));
        foreach (var away in new[]
        {
            "https://example.test/", "http://sukrara.mauri.app/", "https://sukrara.mauri.app.example.test/",
            "https://github.com/another/sukrara", "https://github.com/mauriciabad/sukrara/../../another",
            "https://sukrara.mauri.app@example.test/", "file:///C:/a.exe",
        })
            Assert.Null(Link(away));
        // notes that can't be read leave the update without notes
        Assert.Empty(UpdateNotes.Of("<p>open"));
    }
}
