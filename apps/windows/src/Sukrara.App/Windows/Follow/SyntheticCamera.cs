// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Core;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>A made-up camera, debug builds only: never the PC's. In a trial run, which may not open the real one, it shows a
/// phone in a dim room with another QR code first, then with a made-up invite (SyntheticCamera.swift).</summary>
sealed class SyntheticCamera : QRCamera
{
    const int Width = 960, Height = 540;

    /// <summary>A well-formed invite link that no wearer made.</summary>
    public const string Invite = Wire.InviteBase + "made-up-made-up-made-up-made-up0";

    MainTask? feed;

    public CameraAccess Access => CameraAccess.Allowed;
    public bool Known => true;
    public ValueList<CameraChoice> Cameras { get; } = [new("1", "Made-up camera"), new("2", "Made-up camera 2")];
    public string? Current { get; private set; } = "1";
    public Action? Changed { get; set; }

    public void Select(string id) => Current = id;

    public void Start(Action<CameraPicture> picture, Action<ValueList<string>> reading, Action<bool> failed)
    {
        if (feed != null) return;
        feed = MainActor.Start(async stop =>
        {
            foreach (var (text, wait) in new[] { ("https://example.com/menu", 4.0), (Invite, 8.0) })
            {
                var shown = Phone(text);
                picture(shown);
                await Sleep.For(wait / 2, stop);
                // read from the picture itself, as the real one is
                var texts = await Task.Run(() => QRImport.Texts(shown.Width, shown.Height, shown.Bgra), stop);
                if (stop.IsCancellationRequested) return;
                reading(texts);
                await Sleep.For(wait / 2, stop);
            }
        });
    }

    public void Stop()
    {
        feed?.Cancel();
        feed = null;
    }

    /// <summary>A phone held up in a dim room, its screen showing the QR code of <paramref name="text"/>.</summary>
    internal static CameraPicture Phone(string text)
    {
        var bgra = new byte[Width * Height * 4];
        var code = QRImport.Code(text);
        var module = 200 / code.GetLength(0);
        var side = module * code.GetLength(0);
        var (left, top) = ((Width - side) / 2, (Height - side) / 2);
        for (var y = 0; y < Height; y++)
            for (var x = 0; x < Width; x++)
            {
                var phone = Math.Abs(x - Width / 2) < 125 && Math.Abs(y - Height / 2) < 250;
                var screen = Math.Abs(x - Width / 2) < 115 && Math.Abs(y - Height / 2) < 238;
                var dark = x >= left && x < left + side && y >= top && y < top + side
                    && code[(x - left) / module, (y - top) / module];
                var light = (byte)(screen ? dark ? 0 : 255 : phone ? 14 : 88 - 50 * y / Height);
                var at = (y * Width + x) * 4;
                (bgra[at], bgra[at + 1], bgra[at + 2], bgra[at + 3]) = (light, light, light, 255);
            }
        return new CameraPicture(Width, Height, bgra);
    }
}
#endif
