// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.App;
using Windows.ApplicationModel;
using Windows.Services.Store;

namespace Sukrara.Desktop;

/// <summary>This PC's Microsoft Store, asked for Sukrara's own package. The Store itself limits how often it looks: every 30 minutes,
/// ten times a day (<see href="https://learn.microsoft.com/uwp/api/windows.services.store.storecontext.getappandoptionalstorepackageupdatesasync">
/// its page</see>, 2026-10-21). Its mark for an update that matters (<c>Mandatory</c>) isn't read: others have it on updates that
/// nobody marked (docs/66, "An update that matters").</summary>
/// <param name="window">A window of Sukrara's, which Windows wants to know from a program that isn't confined; 0 = none
/// yet.</param>
/// <param name="opens">Opens a link; false = Windows doesn't (<c>ToWindows.Opens</c>).</param>
sealed class MicrosoftStore(Func<nint> window, Func<string, Task<bool>> opens) : StoreShelf
{
    public async Task<StoreUpdate?> Newest(CancellationToken stop)
    {
        IReadOnlyList<StorePackageUpdate> found;
        try
        {
            var store = StoreContext.GetDefault();
            if (window() is not 0 and var owner) WinRT.Interop.InitializeWithWindow.Initialize(store, owner);
            found = await store.GetAppAndOptionalStorePackageUpdatesAsync().AsTask(stop);
        }
        catch (OperationCanceledException) { throw; }
        // its page: "may throw exceptions" of any kind, without a network or with a Store that is broken
        catch (Exception e) { throw new UpdateException(UpdateFailure.NoStore, $"0x{e.HResult:X8}"); }
        if (found.Count == 0) return null;
        // the widgets, the logic: all of Sukrara is one package
        var version = found.Select(u => Ours(u.Package.Id.Version)).Max();
        return new StoreUpdate(version > Version.Parse(AppBuild.Version) ? version : null);
    }

    public Task<bool> OpenPage() => opens(UpdateNotice.StorePage);

    /// <summary>The Store wants a first number that isn't 0, so a package's is one more than Sukrara's own: 0.1.0 is 1.1.0.0 there
    /// (<c>Package.targets</c>).</summary>
    internal static Version Ours(PackageVersion version) => new(Math.Max(0, version.Major - 1), version.Minor, version.Build);
}
