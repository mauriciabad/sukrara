// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>Where the taskbar's buttons are. Windows 11 draws them itself and its old inner windows no longer say it, so
/// this asks its accessibility tree (UI Automation), as a screen reader does. That takes a tenth of a second and waits for
/// Explorer: it runs on a thread of its own, only when an app came or went (<see cref="Look"/>), and the glucose uses the
/// last answer.</summary>
sealed partial class TaskbarButtons : IDisposable
{
    static readonly Guid Automation = new("ff48dba4-60ef-4201-aa87-54103eef594e");
    static readonly Guid IAutomation = new("30cbe57d-d9d0-452a-ab13-7ac5ac4825ee");
    const int ControlType = 30003, Button = 50000, Descendants = 4;

    [LibraryImport("ole32")]
    private static partial int CoCreateInstance(in Guid type, nint outer, uint context, in Guid as_, out nint made);
    [LibraryImport("oleaut32")] private static partial void SysFreeString(nint text);

    /// <summary>A VARIANT holding a whole number.</summary>
    [StructLayout(LayoutKind.Sequential, Size = 24)]
    struct Whole { public ushort Type; ushort a, b, c; public int Value; }

    /// <summary>The buttons of the apps with Start, search and task view (<paramref name="Apps"/>), and the widgets' button
    /// (<paramref name="Widgets"/>), screen pixels.</summary>
    public sealed record Found(Rect? Apps, Rect? Widgets);

    readonly CancellationTokenSource stop = new();
    volatile Found? last;

    /// <summary>The last answer; null = none yet, or Windows doesn't say.</summary>
    public Found? Last => last;

    /// <summary>Windows tells of most changes, not of all (a widget's news, an icon pinned): it is asked now and then
    /// too.</summary>
    static readonly TimeSpan anyway = TimeSpan.FromSeconds(30);
    /// <summary>The buttons slide to their new place.</summary>
    static readonly TimeSpan settling = TimeSpan.FromMilliseconds(600);
    /// <summary>An app that changes its title ten times a second asks for nothing more.</summary>
    static readonly TimeSpan pause = TimeSpan.FromSeconds(2);

    readonly SemaphoreSlim asked = new(1, 1);
    volatile bool wanted;

    /// <summary>Whether the glucose is on the taskbar: nobody is asked otherwise.</summary>
    public bool Wanted
    {
        get => wanted;
        set
        {
            if (wanted == value) return;
            wanted = value;
            if (value) Look();
        }
    }

    /// <summary>The buttons may have moved: ask again.</summary>
    public void Look()
    {
        try { if (asked.CurrentCount == 0) asked.Release(); }
        catch (SemaphoreFullException) { } // asked already
    }

    public TaskbarButtons() => _ = Task.Run(async () =>
    {
        try
        {
            while (true)
            {
                await asked.WaitAsync(anyway, stop.Token).ConfigureAwait(false);
                if (!Wanted) continue;
                last = Seen(last, Read, Hidden);
                await Task.Delay(settling, stop.Token).ConfigureAwait(false);
                last = Seen(last, Read, Hidden);
                await Task.Delay(pause, stop.Token).ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException) { }
    });

    /// <summary>What is known after another look. Of a taskbar that has slid away Windows no longer says where its widgets' button is, and
    /// taken for gone, the glucose would stand on it as the taskbar comes back: what was known holds until it can be seen
    /// again. (It may slide away during the look, so that is asked after it.)</summary>
    internal static Found? Seen(Found? known, Func<Found?> look, Func<bool> hidden) => look() is { } now && !hidden() ? now : known;

    static bool Hidden() => Taskbar.Read(null) is { Hidden: true };

    static unsafe Found? Read()
    {
        var bar = Native.FindWindowW("Shell_TrayWnd", null);
        if (bar == 0 || CoCreateInstance(Automation, 0, 1, IAutomation, out var ui) < 0) return null;
        nint root = 0, isButton = 0, found = 0;
        try
        {
            // IUIAutomation: ElementFromHandle is its 7th method, CreatePropertyCondition its 24th
            if (((delegate* unmanaged<nint, nint, nint*, int>)Method(ui, 6))(ui, bar, &root) < 0 || root == 0) return null;
            if (((delegate* unmanaged<nint, int, Whole, nint*, int>)Method(ui, 23))(
                    ui, ControlType, new Whole { Type = 3, Value = Button }, &isButton) < 0) return null;
            // IUIAutomationElement: FindAll
            if (((delegate* unmanaged<nint, int, nint, nint*, int>)Method(root, 6))(root, Descendants, isButton, &found) < 0
                || found == 0) return null;
            int count;
            if (((delegate* unmanaged<nint, int*, int>)Method(found, 3))(found, &count) < 0) return null;
            Rect? apps = null, widgets = null;
            for (var i = 0; i < count; i++)
            {
                nint one = 0;
                if (((delegate* unmanaged<nint, int, nint*, int>)Method(found, 4))(found, i, &one) < 0 || one == 0) continue;
                try
                {
                    Native.RECT r;
                    if (((delegate* unmanaged<nint, Native.RECT*, int>)Method(one, 43))(one, &r) < 0 || r.Right <= r.Left) continue;
                    // the notification area's own buttons are the notification area's business
                    if (Text(one, 30).StartsWith("SystemTray.", StringComparison.Ordinal)) continue;
                    var at = Taskbar.Of(r);
                    if (Text(one, 29) == "WidgetsButton") widgets = at;
                    else apps = apps?.Union(at) ?? at;
                }
                finally { Release(one); }
            }
            return new Found(apps, widgets);
        }
        finally
        {
            foreach (var o in new[] { found, isButton, root, ui }) Release(o);
        }
    }

    static unsafe void* Method(nint o, int index) => (*(void***)o)[index];

    static void Release(nint o)
    {
        if (o != 0) Marshal.Release(o);
    }

    /// <summary>One of an element's texts (29 = its automation id, 30 = its class).</summary>
    static unsafe string Text(nint element, int method)
    {
        nint text = 0;
        if (((delegate* unmanaged<nint, nint*, int>)Method(element, method))(element, &text) < 0 || text == 0) return "";
        var s = Marshal.PtrToStringBSTR(text);
        SysFreeString(text);
        return s;
    }

    public void Dispose() => stop.Cancel();
}
