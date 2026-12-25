// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Sukrara.Core;
using Windows.ApplicationModel;
using Windows.ApplicationModel.Activation;

namespace Sukrara.App;

/// <summary>Whether this process runs from Sukrara's installed package (the Microsoft Store's, an MSIX): Windows gives it an
/// identity then, and with it what it gives only to packages. What another package's program starts can carry that one's
/// identity, which isn't ours.</summary>
static unsafe partial class PackageIdentity
{
    static readonly Log log = new("app");

    /// <summary>A process keeps the identity it was started with.</summary>
    public static Distribution Distribution { get; } =
        FamilyName() == SukraraIDs.PackageFamily ? Distribution.Store : Distribution.Github;

    /// <summary>What Windows knows this Sukrara by in its notifications and their settings.</summary>
    public static string AppID { get; } = Distribution == Distribution.Store ? SukraraIDs.PackageAppID : SukraraIDs.AppID;

    /// <summary>Whether Windows started this one from the package's startup task (<i>Start with Windows</i>).</summary>
    public static bool StartedAtSignIn
    {
        get
        {
            if (Distribution != Distribution.Store) return false;
            try { return AppInstance.GetActivatedEventArgs()?.Kind == ActivationKind.StartupTask; }
            // then it is taken for a person's: at worst they are asked something they could have been spared
            catch (Exception e)
            {
                log.Error("Windows doesn't say what started Sukrara", e);
                return false;
            }
        }
    }

    /// <summary>null = this process has no package.</summary>
    static string? FamilyName()
    {
        const int longest = 256;
        var name = stackalloc char[longest];
        var length = (uint)longest;
        return GetCurrentPackageFamilyName(ref length, name) == 0 ? new string(name) : null;
    }

    [LibraryImport("kernel32.dll")]
    private static partial int GetCurrentPackageFamilyName(ref uint length, char* name);
}
