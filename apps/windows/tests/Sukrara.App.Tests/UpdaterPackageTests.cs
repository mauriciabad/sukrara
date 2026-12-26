// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.IO.Compression;
using System.Text;
using NSec.Cryptography;
using Sukrara.Desktop;

namespace Sukrara.App.Tests;

/// <summary>Updates for tests, signed with a key that is made in memory and dies with the test.</summary>
sealed class UpdateMaker : IDisposable
{
    readonly Key key = new(SignatureAlgorithm.Ed25519);

    public byte[] Public => key.PublicKey.Export(KeyBlobFormat.RawPublicKey);

    public byte[] Sign(byte[] data) => SignatureAlgorithm.Ed25519.Sign(key, data);

    public void Dispose() => key.Dispose();

    /// <summary>A package as the release tool makes it, as far as the updater reads it.</summary>
    public static byte[] Package(string version = "0.2.0", string arch = "x64", string id = VelopackPlace.PackageID)
    {
        var whole = new MemoryStream();
        using (var zip = new ZipArchive(whole, ZipArchiveMode.Create, leaveOpen: true))
        {
            Put(zip, "lib/app/Sukrara.exe", $"Sukrara {version}");
            Put(zip, $"{id}.nuspec", $"""
                <?xml version="1.0" encoding="utf-8"?>
                <package xmlns="http://schemas.microsoft.com/packaging/2010/07/nuspec.xsd">
                <metadata>
                <id>{id}</id>
                <title>Sukrara</title>
                <version>{version}</version>
                <machineArchitecture>{arch}</machineArchitecture>
                </metadata>
                </package>
                """);
        }
        return whole.ToArray();
    }

    public static void Put(ZipArchive zip, string name, string text)
    {
        using var to = zip.CreateEntry(name).Open();
        to.Write(Encoding.UTF8.GetBytes(text));
    }

    /// <summary>The feed's item of <paramref name="package"/>.</summary>
    public FeedItem Item(byte[] package, string version = "0.2.0") =>
        new(Version.Parse(version), new Uri("https://example.test/a.nupkg"), package.Length, Sign(package), null, "");
}

/// <summary>What a package has to be before Velopack gets it.</summary>
public sealed class UpdaterPackageTests : IDisposable
{
    readonly UpdateMaker maker = new();

    public void Dispose() => maker.Dispose();

    void Check(byte[] package, FeedItem item, byte[]? key = null) =>
        UpdatePackage.Check(package, item, key ?? maker.Public, new Version(0, 1, 0), "x64");

    UpdateFailure Refused(byte[] package, FeedItem item, byte[]? key = null) =>
        Assert.Throws<UpdateException>(() => Check(package, item, key)).Why;

    [Fact]
    public void ASignedPackageOfThisAppIsTaken()
    {
        var package = UpdateMaker.Package();
        Check(package, maker.Item(package));
    }

    [Fact]
    public void AnotherKeysSignatureIsRefused()
    {
        var package = UpdateMaker.Package();
        using var someone = new UpdateMaker();
        Assert.Equal(UpdateFailure.NotSigned, Refused(package, someone.Item(package)));
        Assert.Equal(UpdateFailure.NotSigned, Refused(package, maker.Item(package), someone.Public));
        // a key that isn't one signs nothing
        Assert.Equal(UpdateFailure.NotSigned, Refused(package, maker.Item(package), new byte[31]));
    }

    [Fact]
    public void AChangedFileIsRefusedWhereverItChanged()
    {
        var package = UpdateMaker.Package();
        var item = maker.Item(package);
        foreach (var at in new[] { 0, package.Length / 2, package.Length - 1 })
        {
            var changed = package.ToArray();
            changed[at] ^= 1;
            Assert.Equal(UpdateFailure.NotSigned, Refused(changed, item));
        }
        Assert.Equal(UpdateFailure.NotSigned, Refused([.. package, 0], item));
        Assert.Equal(UpdateFailure.NotSigned, Refused(package, item with { Signature = new byte[64] }));
    }

    /// <summary>Whoever takes the feed over has every old update with its good signature: none of them passes for a new
    /// one.</summary>
    [Fact]
    public void AnOldUpdateIsNotTakenForANewOne()
    {
        var old = UpdateMaker.Package("0.0.9");
        Assert.Equal(UpdateFailure.WrongPackage, Refused(old, maker.Item(old, "0.2.0")));
        Assert.Equal(UpdateFailure.WrongPackage, Refused(old, maker.Item(old, "0.0.9")));
        var same = UpdateMaker.Package("0.1.0");
        Assert.Equal(UpdateFailure.WrongPackage, Refused(same, maker.Item(same, "0.1.0")));
    }

    [Fact]
    public void WhatIsNotThisAppForThisPCIsRefusedThoughSigned()
    {
        foreach (var package in new[]
        {
            UpdateMaker.Package(arch: "arm64"), UpdateMaker.Package(id: "app.mauri.another"),
            "no zip at all"u8.ToArray(), Empty(),
        })
            Assert.Equal(UpdateFailure.WrongPackage, Refused(package, maker.Item(package)));

        static byte[] Empty()
        {
            var whole = new MemoryStream();
            using (var zip = new ZipArchive(whole, ZipArchiveMode.Create, leaveOpen: true)) UpdateMaker.Put(zip, "a.txt", "a");
            return whole.ToArray();
        }
    }

    /// <summary>RFC 8032's first and second test: what the Mac's <c>sign_update</c> makes is this plain Ed25519.</summary>
    [Theory]
    [InlineData(
        "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a", "",
        "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b")]
    [InlineData(
        "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c", "72",
        "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00")]
    public void TheSignatureIsPlainEd25519(string key, string message, string signature) => Assert.True(UpdateKey.Signed(
        Convert.FromHexString(key), Convert.FromHexString(message), Convert.FromHexString(signature)));
}
