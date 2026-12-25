// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.IO.Compression;
using System.Xml;
using System.Xml.Linq;

namespace Sukrara.Desktop;

/// <summary>An update's file: a Velopack package (a zip with one version of the app, <c>tools/release/windows-release.py</c>).
/// Its signature is over all of it, and what it says it is lies inside, unlike the feed's words.</summary>
static class UpdatePackage
{
    /// <summary>Checks that <paramref name="package"/> is Sukrara's, and is what the feed said.</summary>
    /// <param name="item">What the feed said of it.</param>
    /// <param name="key">Sukrara's public key.</param>
    /// <param name="current">The version that runs.</param>
    /// <param name="arch">The kind of processor this Sukrara is for.</param>
    /// <exception cref="UpdateException">It isn't.</exception>
    public static void Check(byte[] package, FeedItem item, byte[] key, Version current, string arch)
    {
        // before anything else reads a byte of it
        if (!UpdateKey.Signed(key, package, item.Signature)) throw new UpdateException(UpdateFailure.NotSigned);
        var says = Manifest(package);
        string? Say(string name) => (string?)says.Elements().FirstOrDefault(e => e.Name.LocalName == name);
        if (Say("id") != VelopackPlace.PackageID || Say("machineArchitecture") != arch
            || UpdateFeed.VersionOf(Say("version")) != item.Version || item.Version <= current)
            throw new UpdateException(UpdateFailure.WrongPackage, $"{Say("version")} {Say("machineArchitecture")}");
    }

    static XElement Manifest(byte[] package)
    {
        try
        {
            using var zip = new ZipArchive(new MemoryStream(package), ZipArchiveMode.Read);
            using var file = zip.GetEntry(VelopackPlace.PackageID + ".nuspec")?.Open();
            if (file != null && XDocument.Load(file).Root?.Elements().FirstOrDefault() is { } metadata) return metadata;
        }
        catch (Exception e) when (e is InvalidDataException or XmlException) { }
        throw new UpdateException(UpdateFailure.WrongPackage, "no manifest");
    }
}
