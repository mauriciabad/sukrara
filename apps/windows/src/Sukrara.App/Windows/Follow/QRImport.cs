// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;
using Windows.Graphics.Imaging;
using ZXing;
using ZXing.Common;
using ZXing.QrCode;

namespace Sukrara.App;

/// <summary>What a picture had: an invite link, or none (null); or it took too long, and nobody knows.</summary>
readonly record struct PictureRead(string? Link, bool TooLong = false);

/// <summary>Reads a Sukrara invite from a QR code in a picture (a screenshot of the phone's invite, a photo), QRImport.swift.
/// On this PC: Windows opens the picture, ZXing reads the code, and nothing is kept or sent. A picture can come from anyone:
/// nothing but an invite link ever comes out of one, and one that breaks a reader has no code. The camera's scanner picks its
/// invite the same way.</summary>
/// <remarks>ZXing can't be stopped, and a picture made for it (thousands of a QR code's corners) would keep it busy for minutes:
/// it tries every three of them. So the corners are counted as they are found, and what a picture may take is limited.
/// </remarks>
static class QRImport
{
    /// <summary>A code has 3 corners, and a photo has other things that look like one. More than <see cref="Several"/>, and only
    /// the likeliest three are tried; more than <see cref="Most"/>, and the picture has no code.</summary>
    const int Several = 40, Most = 400;

    /// <summary>How long (s) a picture may take, all in all.</summary>
    const double Longest = 8;

    /// <summary>Never two at once: one that was given up on may still be at work.</summary>
    static readonly SemaphoreSlim one = new(1);

    /// <summary>The largest picture that is opened: bytes of the file, and points of the picture.</summary>
    const long MostBytes = 64L * 1024 * 1024, MostPoints = 150_000_000;

    /// <summary>The longest side a picture is looked at with, one after the other: a photo's code is found faster and more
    /// surely in a smaller one, a small code in a large screenshot only in the larger.</summary>
    static readonly double[] sides = [1200, 3600];

    static readonly Log log = new("follow");

    /// <summary>The first of the texts of QR codes that is an invite link, by the pasted link's own check; null = none.
    /// </summary>
    public static string? Invite(IEnumerable<string> texts) =>
        texts.Select(InviteLink.Of).FirstOrDefault(link => link != null);

    /// <summary>Looks for the invite in the picture <paramref name="file"/>.</summary>
    public static Task<PictureRead> Read(string file) => Read(() => Invite(file), Longest);

    /// <param name="look">Looks through a picture; it can't be stopped.</param>
    /// <param name="longest">How long (s) it is waited for.</param>
    internal static async Task<PictureRead> Read(Func<Task<string?>> look, double longest)
    {
        var limit = TimeSpan.FromSeconds(longest);
        if (!await one.WaitAsync(limit)) return new(null, TooLong: true);
        var work = Task.Run(async () =>
        {
            try { return await look(); }
            finally { one.Release(); }
        });
        if (await Task.WhenAny(work, Task.Delay(limit)) == work) return new(await work);
        log.Error("a picture took too long");
        return new(null, TooLong: true);
    }

    /// <summary>The invite in the picture <paramref name="file"/>; null = there is none, or it is no picture.</summary>
    static async Task<string?> Invite(string file)
    {
        try
        {
            await using var stream = File.OpenRead(file);
            return await Invite(stream);
        }
        // whatever is wrong with the file, it has no invite: the step says so. Its name may be a person's
        catch (Exception e)
        {
            log.Error($"a picture wasn't read ({e.GetType().Name})");
            return null;
        }
    }

    static async Task<string?> Invite(Stream picture)
    {
        if (picture.Length > MostBytes) return null;
        var decoder = await BitmapDecoder.CreateAsync(picture.AsRandomAccessStream());
        if ((long)decoder.PixelWidth * decoder.PixelHeight > MostPoints) return null;
        foreach (var side in sides)
        {
            var scale = Math.Min(1, side / Math.Max(decoder.PixelWidth, decoder.PixelHeight));
            var (w, h) = (Math.Max(1, (uint)(decoder.PixelWidth * scale)), Math.Max(1, (uint)(decoder.PixelHeight * scale)));
            var pixels = await decoder.GetPixelDataAsync(
                BitmapPixelFormat.Bgra8, BitmapAlphaMode.Ignore, new BitmapTransform
                {
                    ScaledWidth = w,
                    ScaledHeight = h,
                    InterpolationMode = BitmapInterpolationMode.Fant,
                }, ExifOrientationMode.IgnoreExifOrientation, ColorManagementMode.DoNotColorManage);
            if (Invite(Texts((int)w, (int)h, pixels.DetachPixelData())) is { } link) return link;
            if (scale >= 1) break;
        }
        return null;
    }

    /// <summary>The texts of the QR codes in a picture, rows of blue, green, red, alpha. It takes some milliseconds: not for
    /// the UI thread.</summary>
    public static ValueList<string> Texts(int width, int height, byte[] bgra)
    {
        try
        {
            var light = new RGBLuminanceSource(bgra, width, height, RGBLuminanceSource.BitmapFormat.BGRA32);
            // white on black too, as a dark theme may show it
            return Texts(light) is { Count: > 0 } found ? found : Texts(light.invert());
        }
        catch (Exception e)
        {
            log.Error($"a picture's codes weren't read ({e.GetType().Name})");
            return [];
        }
    }

    /// <summary>Every code of a picture that looks like one of a few; the likeliest of one full of corners.</summary>
    static ValueList<string> Texts(LuminanceSource picture)
    {
        try { return Texts(Reader(Several).DecodeMultiple(picture)); }
        catch (TooManyCorners) { }
        try { return Texts(Reader(Most).Decode(picture) is { } one ? [one] : null); }
        catch (TooManyCorners) { return []; }
    }

    static ValueList<string> Texts(Result[]? found) => [.. (found ?? []).Select(r => r.Text).OfType<string>()];

    static BarcodeReaderGeneric Reader(int most)
    {
        var reader = new BarcodeReaderGeneric
        {
            Options = new DecodingOptions { PossibleFormats = [BarcodeFormat.QR_CODE], TryHarder = true },
        };
        var corners = 0;
        // told of each as it is found, before any three of them are tried
        reader.ResultPointFound += _ =>
        {
            if (++corners > most) throw new TooManyCorners();
        };
        return reader;
    }

    sealed class TooManyCorners : Exception;

    /// <summary>The QR code of <paramref name="text"/> by its modules, the quiet edge with them; true = dark (tests, and the
    /// made-up camera).</summary>
    internal static bool[,] Code(string text)
    {
        var code = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, new Dictionary<EncodeHintType, object>
        {
            [EncodeHintType.MARGIN] = 4,
        });
        var modules = new bool[code.Width, code.Height];
        for (var x = 0; x < code.Width; x++)
            for (var y = 0; y < code.Height; y++) modules[x, y] = code[x, y];
        return modules;
    }
}
