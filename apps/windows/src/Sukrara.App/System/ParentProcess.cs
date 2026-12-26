// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using System.Diagnostics;
using System.Runtime.InteropServices;

namespace Sukrara.App;

/// <summary>What the program that started this one was started with: the uninstaller doesn't hand its own arguments on.</summary>
static partial class ParentProcess
{
    const int BasicInformation = 0, CommandLineInformation = 60;

    [LibraryImport("ntdll")]
    private static partial int NtQueryInformationProcess(nint process, int what, nint into, int size, out int needs);

    [LibraryImport("shell32", StringMarshalling = StringMarshalling.Utf16, SetLastError = true)]
    private static partial nint CommandLineToArgvW(string line, out int count);

    [LibraryImport("kernel32")]
    private static partial nint LocalFree(nint memory);

    /// <summary>Its arguments, the program's own name first.</summary>
    /// <exception cref="Win32Exception">Windows doesn't say.</exception>
    /// <exception cref="InvalidOperationException">It has ended.</exception>
    public static string[] Arguments()
    {
        // ProcessBasicInformation: its sixth pointer is the process that started this one
        var id = Asked(Process.GetCurrentProcess().Handle, BasicInformation, at => (int)Marshal.ReadIntPtr(at, 5 * nint.Size));
        using var parent = Find(id);
        return Split(Asked(parent.Handle, CommandLineInformation, at =>
            // a UNICODE_STRING: its length in bytes, and where its text is
            Marshal.PtrToStringUni(Marshal.ReadIntPtr(at, nint.Size), (ushort)Marshal.ReadInt16(at) / 2)));
    }

    /// <summary>The helper opened this one again after a crash (<see cref="StopKeeper"/>). false also where Windows doesn't say.</summary>
    public static bool IsTheHelper
    {
        get
        {
            try { return Path.GetFileName(Arguments()[0]).Equals(StopKeeper.HelperName, StringComparison.OrdinalIgnoreCase); }
            // without a parent to ask, it wasn't: the helper waits until it knows that Sukrara opened
            catch (Exception e) when (e is Win32Exception or InvalidOperationException or IndexOutOfRangeException) { return false; }
        }
    }

    static Process Find(int id)
    {
        try { return Process.GetProcessById(id); }
        catch (ArgumentException e) { throw new InvalidOperationException("the parent has ended", e); }
    }

    static T Asked<T>(nint process, int what, Func<nint, T> read)
    {
        _ = NtQueryInformationProcess(process, what, 0, 0, out var needs);
        var size = Math.Max(needs, 6 * nint.Size);
        var memory = Marshal.AllocHGlobal(size);
        try
        {
            var status = NtQueryInformationProcess(process, what, memory, size, out _);
            return status >= 0 ? read(memory) : throw new Win32Exception(status);
        }
        finally { Marshal.FreeHGlobal(memory); }
    }

    /// <summary>As Windows splits a command line.</summary>
    internal static string[] Split(string line)
    {
        var list = CommandLineToArgvW(line, out var count);
        if (list == 0) throw new Win32Exception();
        try { return [.. Enumerable.Range(0, count).Select(i => Marshal.PtrToStringUni(Marshal.ReadIntPtr(list, i * nint.Size))!)]; }
        finally { _ = LocalFree(list); }
    }
}
