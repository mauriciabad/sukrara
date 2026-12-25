// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;

namespace Sukrara.App;

/// <summary>Windows' contrast themes (Settings › Accessibility). While one is on, light or dark is what its own ground is: what
/// Windows says of the apps and of the taskbar is still the choice from before, and dark digits on a black taskbar are none.
/// </summary>
static partial class Contrast
{
    const uint SPI_GETHIGHCONTRAST = 0x42;
    const uint HCF_HIGHCONTRASTON = 1;
    const int COLOR_WINDOW = 5;

    [StructLayout(LayoutKind.Sequential)]
    struct HIGHCONTRASTW
    {
        public int Size;
        public uint Flags;
        public nint Scheme;
    }

    [LibraryImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool SystemParametersInfoW(uint action, int size, ref HIGHCONTRASTW value, uint flags);

    [LibraryImport("user32.dll")]
    private static partial uint GetSysColor(int index);

    /// <summary>Whether the ground of the contrast theme is dark; null = none is on.</summary>
    public static bool? IsDark
    {
        get
        {
            var now = new HIGHCONTRASTW { Size = Marshal.SizeOf<HIGHCONTRASTW>() };
            return SystemParametersInfoW(SPI_GETHIGHCONTRAST, now.Size, ref now, 0) && (now.Flags & HCF_HIGHCONTRASTON) != 0
                ? Dark(GetSysColor(COLOR_WINDOW)) : null;
        }
    }

    /// <summary>Whether white reads better than black on <paramref name="ground"/> (0x00BBGGRR).</summary>
    internal static bool Dark(uint ground) =>
        0.299 * (ground & 0xFF) + 0.587 * (ground >> 8 & 0xFF) + 0.114 * (ground >> 16 & 0xFF) < 128;
}
