// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Windows.Foundation;

namespace Sukrara.Desktop;

/// <summary>Words and what stands at their right. Where that would leave the words a sliver (Windows' text at 200 %, a narrow
/// window), it goes under them: the words of a row are never cut nor broken in the middle.</summary>
sealed partial class SideOrUnder : Panel
{
    /// <summary>The words keep this much of the row, or all they need.</summary>
    const double Words = 0.4;
    const double Below = 8;

    readonly double gap;
    readonly FrameworkElement words, side;
    bool under;

    public SideOrUnder(double gap, FrameworkElement words, FrameworkElement side)
    {
        (this.gap, this.words, this.side) = (gap, words, side);
        Children.Add(words);
        Children.Add(side);
    }

    protected override Size MeasureOverride(Size room)
    {
        side.Measure(new(room.Width, double.PositiveInfinity));
        var beside = side.DesiredSize.Width;
        words.Measure(new(double.PositiveInfinity, double.PositiveInfinity));
        var needs = words.DesiredSize.Width;
        if (!double.IsFinite(room.Width))
        {
            under = false;
            return new(needs + (beside > 0 ? gap + beside : 0), Math.Max(words.DesiredSize.Height, side.DesiredSize.Height));
        }
        var left = beside > 0 ? Math.Max(0, room.Width - gap - beside) : room.Width;
        under = left < Math.Min(needs, room.Width * Words);
        words.Measure(new(under ? room.Width : left, double.PositiveInfinity));
        return new(room.Width, under
            ? words.DesiredSize.Height + Below + side.DesiredSize.Height
            : Math.Max(words.DesiredSize.Height, side.DesiredSize.Height));
    }

    protected override Size ArrangeOverride(Size room)
    {
        var (width, height) = (Math.Min(side.DesiredSize.Width, room.Width), side.DesiredSize.Height);
        if (under)
        {
            words.Arrange(new(0, 0, room.Width, words.DesiredSize.Height));
            side.Arrange(new(0, words.DesiredSize.Height + Below, width, height));
        }
        else
        {
            words.Arrange(new(0, 0, Math.Max(0, room.Width - (width > 0 ? gap + width : 0)), room.Height));
            side.Arrange(new(room.Width - width, 0, width, room.Height));
        }
        return room;
    }
}
