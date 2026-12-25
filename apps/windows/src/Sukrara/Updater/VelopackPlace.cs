// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Security.Cryptography;
using Sukrara.App;
using Sukrara.Core;
using Velopack;
using Velopack.Locators;
using Velopack.Logging;
using Velopack.Sources;

namespace Sukrara.Desktop;

/// <summary>Sukrara as Velopack installed it: a folder of its own with the running version in <c>current</c>, always the same
/// path, the packages, and <c>Update.exe</c>, which swaps the versions when Sukrara has ended. The only code that uses
/// Velopack. It never downloads: it gets a file whose signature was checked, so nothing unchecked is ever in its
/// folder. <b>Its errors never get out of here as they are</b>: some are plain <see cref="Exception"/>s that nobody could
/// tell from a fault of Sukrara's own, and an update that fails must not end what alerts.</summary>
sealed class VelopackPlace : UpdatePlace
{
    /// <summary>The name it is installed under, and its folder's in the person's local app data. Never
    /// <see cref="SukraraIDs.Folder"/>, where the readings are: uninstalling deletes this one whole.</summary>
    public const string PackageID = SukraraIDs.AppID;

    static readonly Log log = new("update");

    readonly IVelopackLocator locator;
    readonly VersionBefore before;

    internal VelopackPlace(IVelopackLocator locator, BackLink link)
    {
        this.locator = locator;
        before = new VersionBefore(locator.RootAppDir!, link);
    }

    /// <summary>The installed one that runs; null = this copy runs from somewhere else. Only for a run that may update
    /// itself: Velopack begins a log on this PC.</summary>
    public static VelopackPlace? Installed()
    {
        try { return Found(); }
        catch (Exception e)
        {
            log.Error("this Sukrara can't update itself", e);
            return null;
        }
    }

    static VelopackPlace? Found()
    {
        VelopackApp.Build().SetArgs([]).SetAppUserModelId(SukraraIDs.AppID).SetLogger(new Told())
            // an update goes in place when the person says so, never by itself at a start
            .SetAutoApplyOnStartup(false).Run();
        var locator = VelopackLocator.Current;
        return locator is { AppId: PackageID, IsPortable: false, CurrentlyInstalledVersion: not null, UpdateExePath: not null }
            ? new(locator, new RegistryBackLink()) : null;
    }

    UpdateManager Manager(IUpdateSource? source = null) => new(source ?? new Checked([]), null, locator);

    public Version? Ready
    {
        get
        {
            try { return Manager().UpdatePendingRestart is { } r ? Of(r.Version) : null; }
            catch (Exception e)
            {
                log.Error("an update that waits can't be read", e);
                return null;
            }
        }
    }

    static Version Of(SemanticVersion v) => new(v.Major, v.Minor, v.Patch);

    public async Task Keep(Version version, byte[] package, CancellationToken stop)
    {
        try { await Put(version, package, stop).ConfigureAwait(false); }
        catch (Exception e) when (e is not (OperationCanceledException or UpdateException))
        {
            // another Update.exe holds its lock, the disk is full, what it wrote isn't what it was given
            throw new UpdateException(UpdateFailure.Disk, e.GetType().Name);
        }
    }

    async Task Put(Version version, byte[] package, CancellationToken stop)
    {
        // one of the same name would be taken as it is
        Drop();
        // Velopack's download removes every other package
        before.Take(Of(locator.CurrentlyInstalledVersion!), locator.GetLocalPackages()
            .FirstOrDefault(p => p.Type == VelopackAssetType.Full && p.Version == locator.CurrentlyInstalledVersion)
            is { } running ? Path.Combine(locator.PackagesDir!, running.FileName) : null);
        var asset = new VelopackAsset
        {
            PackageId = PackageID,
            Version = SemanticVersion.Parse(version.ToString()),
            Type = VelopackAssetType.Full,
            FileName = $"{PackageID}-{version}-full.nupkg",
            Size = package.Length,
            SHA1 = "",
            SHA256 = Convert.ToHexString(SHA256.HashData(package)),
        };
        await Manager(new Checked(package)).DownloadUpdatesAsync(new UpdateInfo(asset, false), null, stop)
            .ConfigureAwait(false);
    }

    public void Drop()
    {
        foreach (var newer in locator.GetLocalPackages().Where(p => p.Version > locator.CurrentlyInstalledVersion!))
            StoreFiles.Attempt(
                "an update nobody wants stays", () => StoreFiles.Remove(Path.Combine(locator.PackagesDir!, newer.FileName)));
    }

    public bool RestartsAfterThis()
    {
        try
        {
            var manager = Manager();
            if (manager.UpdatePendingRestart is not { } update) return false;
            before.Offer();
            // silent: its own windows speak English, and over a failure the notice tells
            manager.WaitExitThenApplyUpdates(update, silent: true, restart: true);
            return true;
        }
        catch (Exception e)
        {
            log.Error("the updater doesn't open", e);
            return false;
        }
    }

    public bool CanGoBack => before.IsThere;
    public void ForgetBefore() => before.Forget();

    /// <summary>Hands Velopack the file that was checked.</summary>
    sealed class Checked(byte[] package) : IUpdateSource
    {
        public Task<VelopackAssetFeed> GetReleaseFeed(
            IVelopackLogger logger, string? appId, string channel, Guid? stagingId, VelopackAsset? latestLocalRelease) =>
            Task.FromResult(new VelopackAssetFeed());

        public Task DownloadReleaseEntry(
            IVelopackLogger logger, VelopackAsset releaseEntry, string localFile, Action<int> progress,
            CancellationToken cancelToken) => File.WriteAllBytesAsync(localFile, package, cancelToken);
    }

    /// <summary>What Velopack says goes wrong, in Sukrara's log. Not its words: they have paths, with the person's name.
    /// </summary>
    sealed class Told : IVelopackLogger
    {
        public void Log(VelopackLogLevel logLevel, string? message, Exception? exception)
        {
            if (logLevel >= VelopackLogLevel.Error) log.Error("the updater's own error, in its log", exception);
        }
    }
}
