// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Microsoft.Windows.AppNotifications;
using SkiaSharp;
using Sukrara.App;
using Sukrara.Core;

namespace Sukrara.Desktop;

/// <summary>Registers Sukrara with Windows as an app that notifies, and hears the clicks: the only code that uses the
/// Windows App SDK's notifications. Everything else goes through <see cref="SystemNotificationCenter"/>.</summary>
/// <param name="paths">Where the icon that Windows shows beside a notification is kept.</param>
sealed class NotificationActivator(SukraraPaths paths) : NotificationActivation, IDisposable
{
    const int IconPixels = 96;
    static readonly Log log = new("notifications");

    public void Register(Action<string, IReadOnlyDictionary<string, string>> invoked)
    {
        var inPackage = PackageIdentity.Distribution == Distribution.Store;
        // the SDK registers the app under this id; without one it makes up its own, and what is posted and scheduled under
        // ours would be nobody's. A package has its id from Windows, and its name, its icon and what a click starts from its
        // manifest: told any of them, the SDK refuses, and nothing would alert
        if (!inPackage) Marshal.ThrowExceptionForHR(Native.SetCurrentProcessExplicitAppUserModelID(SukraraIDs.AppID));
        var manager = AppNotificationManager.Default;
        // before registering: the click that started Sukrara comes right after
        manager.NotificationInvoked += (_, e) => invoked(e.Argument, new Dictionary<string, string>(e.UserInput));
        if (!inPackage && Icon() is { } icon) manager.Register("Sukrara", new Uri(icon));
        else manager.Register();
    }

    /// <summary>The app's icon as a file, which is how Windows wants it; null = it can't be written, and Windows shows a
    /// general one.</summary>
    string? Icon()
    {
        var file = Path.Combine(paths.Data, "notification-icon.png");
        return StoreFiles.Attempt("notifications go without the app's icon", () =>
        {
            using var whole = SKBitmap.Decode(L10n.Resource("Pictures/ServiceIcons/sukrara.png"));
            using var small = whole.Resize(
                new SKSizeI(IconPixels, IconPixels), new SKSamplingOptions(SKCubicResampler.Mitchell));
            using var png = small.Encode(SKEncodedImageFormat.Png, 100);
            StoreFiles.Write(png.ToArray(), file);
        }) ? file : null;
    }

    /// <summary>What <see cref="Register"/> left with Windows for good, which outlives the program: only the uninstaller takes it
    /// away.</summary>
    public static void Forget()
    {
        Marshal.ThrowExceptionForHR(Native.SetCurrentProcessExplicitAppUserModelID(SukraraIDs.AppID));
        AppNotificationManager.Default.UnregisterAll();
    }

    public void Dispose()
    {
        try { AppNotificationManager.Default.Unregister(); }
        // Windows' notification service may be gone at the end of a session: nothing is left to do then
        catch (Exception e) { log.Error("notifications not unregistered", e); }
    }
}
