// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;

namespace Sukrara.Graph;

/// <summary>Material Symbols "bluetooth_connected" (Apache 2.0), the Android app's mark for a device connected over
/// Bluetooth (BluetoothGlyph.swift).</summary>
public static class BluetoothGlyph
{
    /// <summary>viewBox 0 -960 960 960.</summary>
    internal const string Data =
        "M440-80v-304L256-200l-56-56 224-224-224-224 56-56 184 184v-304h40l228 228-172 172 172 172L480-80h-40Zm80-496 "
        + "76-76-76-74v150Zm0 342 76-74-76-76v150ZM200-420q-25 0-42.5-17.5T140-480q0-25 17.5-42.5T200-540q25 0 42.5 "
        + "17.5T260-480q0 25-17.5 42.5T200-420Zm560 0q-25 0-42.5-17.5T700-480q0-25 17.5-42.5T760-540q25 0 42.5 "
        + "17.5T820-480q0 25-17.5 42.5T760-420Z";

    static readonly Lazy<DrawPath> glyph = new(() => SVGPath.Parse(Data));

    /// <summary>The glyph's outline filling <paramref name="rect"/>, for the place to fill with its own ink.</summary>
    public static DrawPath Path(Rect rect)
    {
        using var p = glyph.Value.Sk();
        float sx = (float)(rect.Width / 960), sy = (float)(rect.Height / 960);
        using var moved = new SKPath();
        p.Transform(new SKMatrix(sx, 0, (float)rect.MinX, 0, sy, (float)rect.MinY + 960 * sy, 0, 0, 1), moved);
        return DrawPath.Of(moved);
    }
}
