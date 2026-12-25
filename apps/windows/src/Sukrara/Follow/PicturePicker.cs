// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.Windows.Storage.Pickers;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>Windows' dialog to choose a picture.</summary>
static class PicturePicker
{
    static readonly Log log = new("windows");

    /// <summary>The file chosen; null = none.</summary>
    /// <param name="over">Any element of the window it is asked for in.</param>
    public static async Task<string?> Pick(UIElement over)
    {
        try
        {
            var picker = new FileOpenPicker(over.XamlRoot.ContentIslandEnvironment.AppWindowId)
            {
                SuggestedStartLocation = PickerLocationId.PicturesLibrary,
            };
            foreach (var type in new[] { ".png", ".jpg", ".jpeg", ".webp", ".heic", ".bmp", ".gif" })
                picker.FileTypeFilter.Add(type);
            return (await picker.PickSingleFileAsync())?.Path;
        }
        // no dialog, as if nothing had been chosen: the link can still be pasted
        catch (Exception e)
        {
            log.Error("the dialog to choose a picture didn't open", e);
            return null;
        }
    }
}
