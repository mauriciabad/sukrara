// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using System.Diagnostics;
using System.Runtime.InteropServices;
using Microsoft.Win32.SafeHandles;

namespace Sukrara.App;

/// <summary>A program with those of its own that it started (Sukrara's helper: <see cref="StopKeeper"/>). What it only
/// opened, like the person's browser, isn't its own: it runs from another folder.</summary>
static unsafe partial class WholeProgram
{
    /// <summary>Ends <paramref name="app"/> by force, and its own programs: the helper first, or it would take this for
    /// something to tell of at the next start. Returns once they are gone.</summary>
    /// <exception cref="Win32Exception">Windows doesn't let this process end it.</exception>
    public static void End(Process app)
    {
        var started = app.StartTime;
        var folder = Path.GetDirectoryName(app.MainModule!.FileName) + Path.DirectorySeparatorChar;
        EndOwn();
        app.Kill();
        app.WaitForExit();
        EndOwn(); // what it still started meanwhile

        void EndOwn()
        {
            foreach (var id in StartedBy(app.Id))
                try
                {
                    using var own = Process.GetProcessById(id);
                    // Windows keeps the number of a parent that is long gone, which may be this one's now
                    var file = own.StartTime >= started ? own.MainModule?.FileName : null;
                    if (file?.StartsWith(folder, StringComparison.OrdinalIgnoreCase) != true) continue;
                    own.Kill();
                    own.WaitForExit();
                }
                // it has ended since, or it is Windows' own
                catch (Exception e) when (e is ArgumentException or InvalidOperationException or Win32Exception) { }
        }
    }

    /// <summary>The processes that <paramref name="parent"/> started.</summary>
    static List<int> StartedBy(int parent)
    {
        var o = new List<int>();
        using var all = CreateToolhelp32Snapshot(Processes, 0);
        var entry = new PROCESSENTRY32W { dwSize = (uint)sizeof(PROCESSENTRY32W) };
        for (var more = Process32FirstW(all, ref entry); more; more = Process32NextW(all, ref entry))
            if (entry.th32ParentProcessID == parent) o.Add(entry.th32ProcessID);
        return o;
    }

    const uint Processes = 2;

    [StructLayout(LayoutKind.Sequential)]
    struct PROCESSENTRY32W
    {
        public uint dwSize, cntUsage;
        public int th32ProcessID;
        public nuint th32DefaultHeapID;
        public uint th32ModuleID, cntThreads;
        public int th32ParentProcessID, pcPriClassBase;
        public uint dwFlags;
        public fixed char szExeFile[260];
    }

    [LibraryImport("kernel32", SetLastError = true)]
    private static partial SafeFileHandle CreateToolhelp32Snapshot(uint what, uint process);

    [LibraryImport("kernel32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool Process32FirstW(SafeFileHandle all, ref PROCESSENTRY32W entry);

    [LibraryImport("kernel32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool Process32NextW(SafeFileHandle all, ref PROCESSENTRY32W entry);
}
