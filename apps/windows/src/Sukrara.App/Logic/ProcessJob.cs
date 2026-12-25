// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using System.Runtime.InteropServices;
using Microsoft.Win32.SafeHandles;

namespace Sukrara.App;

/// <summary>A Windows job object that ends every process in it when Sukrara ends, however that happens: Windows closes the
/// handle with the process, and the job goes with its last handle.</summary>
sealed partial class ProcessJob : IDisposable
{
    const int ExtendedLimits = 9;
    /// <summary><c>JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE</c>.</summary>
    const uint EndWithTheJob = 0x2000;

    [StructLayout(LayoutKind.Sequential)]
    struct Limits
    {
        public long ProcessTime, JobTime;
        public uint Flags;
        public nuint SmallestWorkingSet, LargestWorkingSet;
        public uint Processes;
        public nuint Affinity;
        public uint Priority, Scheduling;
        public ulong Reads, Writes, Others, ReadBytes, WrittenBytes, OtherBytes;
        public nuint ProcessMemory, JobMemory, PeakProcessMemory, PeakJobMemory;
    }

    [LibraryImport("kernel32", SetLastError = true, StringMarshalling = StringMarshalling.Utf16)]
    private static partial SafeFileHandle CreateJobObjectW(nint attributes, string? name);

    [LibraryImport("kernel32", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool SetInformationJobObject(SafeFileHandle job, int what, in Limits limits, int size);

    [LibraryImport("kernel32", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool AssignProcessToJobObject(SafeFileHandle job, nint process);

    [LibraryImport("kernel32", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool TerminateJobObject(SafeFileHandle job, uint exitCode);

    readonly SafeFileHandle job;

    public ProcessJob()
    {
        job = CreateJobObjectW(0, null);
        if (job.IsInvalid
            || !SetInformationJobObject(job, ExtendedLimits, new Limits { Flags = EndWithTheJob }, Marshal.SizeOf<Limits>()))
            throw new Win32Exception();
    }

    /// <summary>From here on <paramref name="process"/>, and what it starts, are in the job; false = Windows
    /// refused.</summary>
    public bool Take(nint process) => AssignProcessToJobObject(job, process);

    /// <summary>Ends everything in it at once.</summary>
    public void End() => TerminateJobObject(job, 1);

    public void Dispose() => job.Dispose();
}
