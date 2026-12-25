// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Xml.Linq;
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Another app or service that a row or a stop of the map stands for, drawn as its app icon
/// (ServiceIcon.swift; Android's <c>Service</c>), with the same marks from the same sources (docs/10-showcase.md
/// "Service and app icons"). Only the services a computer works with: xDrip+, Health Connect, Tidepool and LibreView
/// are Android's.</summary>
enum AppService
{
    /// <summary>A sign of our own, a phone that has the glucose: Juggluco's launcher icon is its author's, and a
    /// permission for Microsoft's libraries (docs/66 "For the owner") can't cover it.</summary>
    Juggluco,
    /// <summary>Nightscout's owl, black on white (vector).</summary>
    Nightscout,
    /// <summary>LibreLinkUp's app icon, as its App Store and Google Play listings show it.</summary>
    LibreLinkUp,
    /// <summary>The Dexcom app (Dexcom G7's icon): Dexcom Share, which it uploads to, and the app itself on the
    /// map.</summary>
    Dexcom,
    /// <summary>Another Sukrara (the phone a follower reads): Sukrara's own app icon.</summary>
    Sukrara,
    /// <summary>MiniMed CareLink (a computer reads MiniMed through CareLink alone): the CareLink Connect app's icon.
    /// The owner chose to show it (docs/10).</summary>
    CareLink,
    /// <summary>MiniMed Mobile, on the phone that sends to CareLink: only on the map.</summary>
    MiniMed,
    /// <summary>The Libre app that sends to LibreLinkUp (FreeStyle Libre 3's icon): on the map.</summary>
    LibreApp,
    /// <summary>EasyPatch, the app that runs a Medtrum Nano: on the map.</summary>
    EasyPatch,
    /// <summary>EasyView, the account Sukrara reads a Medtrum Nano from (EasyFollow's icon).</summary>
    EasyView,
    /// <summary>AAPS, which only a phone can read: in the list of pumps, greyed.</summary>
    Aaps,
}

static class ServiceIcons
{
    extension(AppService service)
    {
        /// <summary>Its square art (<c>ServiceIcons</c>).</summary>
        public Picture? Picture => Pictures.Find("ServiceIcons", service.RawValue.ToLowerInvariant());

        /// <summary>The app or service a source reads from (Android <c>SourceIcon</c>).</summary>
        public static AppService Of(SourceKind kind) => kind switch
        {
            SourceKind.Sukrara => AppService.Sukrara,
            SourceKind.LanJuggluco => AppService.Juggluco,
            SourceKind.Nightscout => AppService.Nightscout,
            SourceKind.LibreLinkUp => AppService.LibreLinkUp,
            SourceKind.DexcomShare => AppService.Dexcom,
            SourceKind.MiniMed => AppService.CareLink,
            _ => throw new ArgumentOutOfRangeException(nameof(kind), kind, "has no icon"),
        };
    }
}

/// <summary>A service's icon at any size: its square art cut to a rounded square over a soft shadow, the shape every
/// app's icon has in both desktop apps (an 824-of-1024 square with 185.4 corners).</summary>
static class ServiceArt
{
    const double Tile = 824.0 / 1024, Corner = 185.4 / 1024;
    /// <summary>The pixels of a side a vector icon is kept at.</summary>
    const int Kept = 256;

    static readonly Lazy<SKImage?>[] arts =
        [.. AppService.AllCases.Select(s => new Lazy<SKImage?>(() => s.Picture is { } p ? Read(p) : null))];

    /// <summary>Draws <paramref name="service"/>'s icon in <paramref name="box"/>; nothing where its picture is
    /// missing. </summary>
    public static void Draw(SKCanvas sk, AppService service, Rect box)
    {
        if (arts[(int)service].Value is not { } art) return;
        var sampling = new SKSamplingOptions(SKFilterMode.Linear, SKMipmapMode.Linear);
        if (service == AppService.Sukrara)
        {
            // Sukrara's app icon is already a rounded square with its shadow: drawn whole
            sk.DrawImage(art, At(box), sampling);
            return;
        }
        var side = box.Width * Tile;
        var tile = At(new Rect(box.MidX - side / 2, box.MidY - side / 2, side, side));
        using var shape = new SKRoundRect(tile, (float)(box.Width * Corner));
        var (down, blur) = ((float)Math.Max(0.5, box.Width / 96), (float)Math.Max(0.5, box.Width / 64));
        using var shadow = SKImageFilter.CreateDropShadowOnly(0, down, blur, blur, SKColors.Black.WithAlpha(71));
        using var under = new SKPaint { IsAntialias = true, ImageFilter = shadow };
        sk.DrawRoundRect(shape, under);
        sk.Save();
        sk.ClipRoundRect(shape, antialias: true);
        sk.DrawImage(art, tile, sampling);
        sk.Restore();
    }

    static SKRect At(Rect r) => new((float)r.MinX, (float)r.MinY, (float)r.MaxX, (float)r.MaxY);

    static SKImage Read(Picture picture)
    {
        using var file = picture.Open();
        if (picture.Svg) return Vector(XDocument.Load(file).Root!);
        using var data = SKData.Create(file);
        return SKImage.FromEncodedData(data) ?? throw new InvalidDataException($"{picture.Name} isn't a picture");
    }

    /// <summary>The few things a service's vector icon is made of: filled rectangles and paths, and a group that moves
    /// and scales them. Anything else is an icon this can't draw, and it says so (the tests draw them all).</summary>
    static SKImage Vector(XElement svg)
    {
        var view = Numbers(svg.Attribute("viewBox")!.Value);
        using var surface = SKSurface.Create(new SKImageInfo(Kept, Kept, SKColorType.Rgba8888, SKAlphaType.Premul));
        var sk = surface.Canvas;
        sk.Clear(SKColors.Transparent);
        sk.Scale(Kept / view[2], Kept / view[3]);
        sk.Translate(-view[0], -view[1]);
        Shapes(sk, svg);
        return surface.Snapshot();
    }

    static void Shapes(SKCanvas sk, XElement parent)
    {
        foreach (var e in parent.Elements())
        {
            string? Said(string name) => e.Attribute(name)?.Value;
            float Side(string name) => float.Parse(Said(name)!, CultureInfo.InvariantCulture);
            using var fill = new SKPaint { IsAntialias = true };
            if (Said("fill") is { } colour) fill.Color = SKColor.Parse(colour);
            switch (e.Name.LocalName)
            {
                case "rect":
                    sk.DrawRect(Side("x"), Side("y"), Side("width"), Side("height"), fill);
                    break;
                case "path":
                    using (var path = SKPath.ParseSvgPathData(Said("d")!))
                    {
                        if (Said("fill-rule") == "evenodd") path.FillType = SKPathFillType.EvenOdd;
                        sk.DrawPath(path, fill);
                    }
                    break;
                case "g" when Said("transform")?.Split('(', ')') is ["translate", var by, " scale", var times, ""]:
                    var (move, scale) = (Numbers(by), Numbers(times));
                    sk.Save();
                    sk.Translate(move[0], move[1]);
                    sk.Scale(scale[0], scale[1]);
                    Shapes(sk, e);
                    sk.Restore();
                    break;
                default: throw new NotSupportedException($"a service's icon with {e.Name.LocalName}");
            }
        }
    }

    static float[] Numbers(string list) =>
        [.. list.Split(' ').Select(n => float.Parse(n, CultureInfo.InvariantCulture))];
}
