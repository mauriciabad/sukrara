// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Xml.Linq;
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Every look names a picture that is in the app, and the drawings use only what Windows draws of an SVG
/// (WinUI's <c>SvgImageSource</c>: no text, filter, style sheet or picture inside).</summary>
public class SensorLookTests
{
    static readonly XNamespace svg = "http://www.w3.org/2000/svg";

    [Fact]
    public void EveryLookIsDrawn()
    {
        Assert.All(SensorLook.AllCases, look => Assert.True(Draws(look.Image, middle: true), look.RawValue));
        Assert.All(PumpPicture.AllCases, look => Assert.True(Draws(look.Image), look.RawValue));
        Assert.All(SetCatalog.Sets, s => Assert.True(Draws(SetTypeLook.Picture(s.Id, [])), s.Id));
        Assert.All(SetCatalog.CustomLooks, look => Assert.True(Draws(SetTypeLook.PictureOf(look)), look));
    }

    [Fact]
    public void APictureNobodyHasIsNone()
    {
        Assert.Null(Pictures.Find("SetLooks", "nothing"));
        Assert.Null(Pictures.Find("nowhere", "pod"));
    }

    /// <summary>Every file of the Mac's <c>Resources/</c> can be opened by its folder and name, SVG or PNG; only Juggluco's
    /// launcher icon isn't there, and a sign of our own is (docs/66 "For the owner").</summary>
    [Fact]
    public void EveryPictureOfTheMacIsInTheApp()
    {
        var mac = Path.GetFullPath(Path.Combine(Contracts.Root, "../apps/macos/Sources/SukraraApp/Resources"));
        var files = Directory.GetFiles(mac, "*.*", SearchOption.AllDirectories);
        Assert.True(files.Length > 50, "the folder is found");
        foreach (var file in files)
        {
            var picture = Pictures.Find(Path.GetFileName(Path.GetDirectoryName(file)!), Path.GetFileNameWithoutExtension(file));
            Assert.True(picture != null, file);
            if (Path.GetFileName(file) == "juggluco.png")
            {
                Assert.True(picture.Svg);
                continue;
            }
            using var stream = picture.Open();
            Assert.Equal(new FileInfo(file).Length, stream.Length);
        }
    }

    /// <summary>Painted, on a clear ground, with nothing in it that Windows leaves out.</summary>
    /// <param name="middle">Its middle is painted too (a patch beside its pump has none).</param>
    static bool Draws(Picture? picture, bool middle = false)
    {
        if (picture is not { Svg: true }) return false;
        using var stream = picture.Open();
        var root = XDocument.Load(stream).Root!;
        XName[] known = [svg + "defs", svg + "linearGradient", svg + "stop", svg + "path"];
        var foreign = root.Descendants().Select(e => e.Name).Except(known).ToList();
        Assert.True(foreign.Count == 0, $"{picture}: {string.Join(", ", foreign)}");
        var box = root.Attribute("viewBox")!.Value.Split(' ')
            .Select(n => float.Parse(n, CultureInfo.InvariantCulture)).ToArray();
        var shapes = root.Elements(svg + "path").Where(p => p.Attribute("fill")?.Value != "none")
            .Select(p => SKPath.ParseSvgPathData(p.Attribute("d")!.Value)).ToList();
        bool Painted(double x, double y) =>
            shapes.Any(p => p.Contains(box[0] + (float)x * box[2], box[1] + (float)y * box[3]));
        var places = from x in Enumerable.Range(1, 9) from y in Enumerable.Range(1, 9) select Painted(x / 10.0, y / 10.0);
        return places.Count(on => on) > 8 && !Painted(0, 0) && (!middle || Painted(0.5, 0.5));
    }
}
