// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Security.AccessControl;
using System.Security.Principal;

namespace Sukrara.Testing;

/// <summary>A disk with no room left, for the files under one folder: no file or folder is made, replaced or added to, as
/// on a full one, and everything is still read. (Tests don't fill a real disk.)</summary>
public static class DiskFull
{
    public static void Refuse(string folder) => Set(folder, full: true);

    /// <summary>Room again; also what a test does before it deletes the folder.</summary>
    public static void Allow(string folder) => Set(folder, full: false);

    static void Set(string folder, bool full)
    {
        if (!OperatingSystem.IsWindows()) throw new PlatformNotSupportedException("the tests of apps/windows run on Windows");
        var info = new DirectoryInfo(folder);
        var rights = info.GetAccessControl();
        // for everything in the folder, now and later; whoever owns it may always change this back
        var noWrites = new FileSystemAccessRule(
            WindowsIdentity.GetCurrent().User!,
            FileSystemRights.CreateFiles | FileSystemRights.AppendData | FileSystemRights.Delete
                | FileSystemRights.DeleteSubdirectoriesAndFiles,
            InheritanceFlags.ContainerInherit | InheritanceFlags.ObjectInherit, PropagationFlags.None,
            AccessControlType.Deny);
        if (full) rights.AddAccessRule(noWrites);
        else rights.RemoveAccessRule(noWrites);
        info.SetAccessControl(rights);
    }
}
