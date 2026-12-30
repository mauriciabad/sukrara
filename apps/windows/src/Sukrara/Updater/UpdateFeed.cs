// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Xml;
using System.Xml.Linq;

namespace Sukrara.Desktop;

/// <summary>An update as the feed offers it. Nothing here is trusted: the package has to say the same, under Sukrara's
/// signature (<see cref="UpdatePackage"/>).</summary>
/// <param name="Package">Where it is downloaded from.</param>
/// <param name="Length">Its size in bytes.</param>
/// <param name="Signature">What Sukrara's key signed it with.</param>
/// <param name="Page">Its release's page.</param>
/// <param name="Notes">What changed, as the release tool writes it: a little HTML.</param>
/// <param name="Matters">It, or one between it and the version that runs, cures something that keeps Sukrara from alerting
/// (Sparkle's <c>criticalUpdate</c>): Windows says so too, not only the panel.</param>
sealed record FeedItem(
    Version Version, Uri Package, long Length, byte[] Signature, Uri? Page, string Notes, bool Matters = false);

/// <summary>The update feed (<c>tools/release/windows-release.py</c> writes it): the Mac's format, Sparkle's appcast, with an
/// item per version and kind of PC. The website's version updates from it; the Microsoft Store's reads one thing in it
/// (<see cref="Cure"/>).</summary>
static class UpdateFeed
{
    public static readonly Uri Address = new("https://sukrara.mauri.app/appcast-windows.xml");

    /// <summary>The largest package taken: the download is held in memory until its signature is checked.</summary>
    public const long LargestPackage = 400_000_000;

    static readonly XNamespace sparkle = "http://www.andymatuschak.org/xml-namespaces/sparkle";

    /// <summary>The newest update after <paramref name="current"/> for this PC; null = there is none.</summary>
    /// <param name="current">The version that runs.</param>
    /// <param name="arch">The kind of processor it runs on: x64 or arm64.</param>
    /// <param name="windows">The PC's Windows.</param>
    /// <exception cref="UpdateException">It isn't Sukrara's feed.</exception>
    public static FeedItem? Newest(byte[] feed, Version current, string arch, Version windows)
    {
        var newer = Newer(feed, current, arch, windows);
        // one that mattered matters to whoever hasn't got it, also when a plain one came after it
        return newer.MaxBy(i => i.Version) is { } newest ? newest with { Matters = newer.Exists(i => i.Matters) } : null;
    }

    /// <summary>The first version after <paramref name="current"/> that <see cref="FeedItem.Matters"/>; null = none does. A number to
    /// compare with, for the Microsoft Store's version: what it installs, and from where, is the Store's.</summary>
    /// <inheritdoc cref="Newest"/>
    public static Version? Cure(byte[] feed, Version current, string arch, Version windows) =>
        Newer(feed, current, arch, windows).Where(i => i.Matters).Min(i => i.Version);

    static List<FeedItem> Newer(byte[] feed, Version current, string arch, Version windows)
    {
        var channel = Parse(feed).Root is { Name.LocalName: "rss" } rss ? rss.Element("channel") : null;
        if (channel == null) throw new UpdateException(UpdateFailure.BadFeed, "no channel");
        return channel.Elements("item")
            .Where(i => (string?)i.Element("enclosure")?.Attribute(sparkle + "os") == "windows-" + arch)
            .Where(i => VersionOf((string?)i.Element(sparkle + "minimumSystemVersion")) <= windows)
            .Select(Read)
            .Where(i => i.Version > current)
            .ToList();
    }

    static XDocument Parse(byte[] feed)
    {
        try
        {
            using var reader = XmlReader.Create(
                new MemoryStream(feed), new XmlReaderSettings { DtdProcessing = DtdProcessing.Prohibit, XmlResolver = null });
            return XDocument.Load(reader);
        }
        catch (XmlException) { throw new UpdateException(UpdateFailure.BadFeed, "not XML"); }
    }

    /// <summary>An item for this PC that can't be read makes the whole feed wrong: passing over it could hide the update that
    /// matters.</summary>
    static FeedItem Read(XElement item)
    {
        var file = item.Element("enclosure")!;
        var signature = new byte[UpdateKey.SignatureSize];
        if (!Uri.TryCreate((string?)file.Attribute("url"), UriKind.Absolute, out var url)
            || !long.TryParse((string?)file.Attribute("length"), NumberStyles.None, CultureInfo.InvariantCulture, out var length)
            || length is <= 0 or > LargestPackage
            || !Convert.TryFromBase64String((string?)file.Attribute(sparkle + "edSignature") ?? "", signature, out var size)
            || size != signature.Length)
            throw new UpdateException(UpdateFailure.BadFeed, "an update without its file, its size or its signature");
        return new FeedItem(
            VersionOf((string?)item.Element(sparkle + "shortVersionString")), url, length, signature,
            Uri.TryCreate((string?)item.Element(sparkle + "fullReleaseNotesLink"), UriKind.Absolute, out var page) ? page : null,
            (string?)item.Element("description") ?? "", item.Element(sparkle + "criticalUpdate") != null);
    }

    /// <summary>"0.2.0", also as a package says it.</summary>
    public static Version VersionOf(string? text) =>
        Version.TryParse(text, out var v) && v.Build >= 0 && v.Revision < 0
            ? v : throw new UpdateException(UpdateFailure.BadFeed, "not a version");
}
