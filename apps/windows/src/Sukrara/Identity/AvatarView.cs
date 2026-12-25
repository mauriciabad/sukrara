// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;
using Sukrara.Share;

namespace Sukrara.Desktop;

/// <summary>A person's generated picture (AvatarDrawing.swift). Narrator skips it: the name next to it says who it is.
/// </summary>
public sealed partial class AvatarView : UserControl
{
    readonly DrawnPicture picture;
    AvatarDrawing? drawing;

    public AvatarView(double size = 32)
    {
        IsTabStop = false;
        picture = new DrawnPicture(size, (_, scale) => drawing?.Image(size, scale));
        Content = picture;
    }

    internal void Show(Avatar? avatar, string name)
    {
        var next = AvatarDrawing.Of(avatar, name);
        if (next == drawing) return;
        drawing = next;
        picture.Paint();
    }
}
