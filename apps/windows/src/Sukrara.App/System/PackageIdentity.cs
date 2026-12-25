// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;

namespace Sukrara.App;

/// <summary>Whether this process runs from an installed package (the Microsoft Store's, an MSIX): Windows gives it an identity
/// then, and with it what it gives only to packages.</summary>
static partial class PackageIdentity
{
    const int NoPackage = 15700; // APPMODEL_ERROR_NO_PACKAGE

    public static Distribution Distribution
    {
        get
        {
            var length = 0u;
            return GetCurrentPackageFullName(ref length, 0) == NoPackage ? Distribution.Github : Distribution.Store;
        }
    }

    [LibraryImport("kernel32.dll")]
    private static partial int GetCurrentPackageFullName(ref uint length, nint name);
}
