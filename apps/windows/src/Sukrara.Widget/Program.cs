// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Diagnostics;
using System.Runtime.InteropServices;
using Microsoft.Windows.Widgets.Providers;
using Sukrara.App;
using Sukrara.Core;
using WinRT;

namespace Sukrara.Widget;

/// <summary>The widgets' program (the Mac's WidgetKit extension, <see cref="SukraraWidgetBundle"/>): Windows starts it from the
/// package while its board has one of Sukrara's widgets. It has no window, reads nothing but the pipe of the running Sukrara, and
/// ends by itself once no widget is left, or when the package is to be updated (<see cref="WidgetsWindow"/>). In a version that isn't a package it doesn't exist.</summary>
static class Program
{
    /// <summary>What Windows asks for by; the package's manifest has both.</summary>
    internal const string ProviderClass = "15e9c463-15ef-43de-a285-905f1d6641f5", Argument = "-WidgetBoard";

    static readonly Log log = new("widget");

    [MTAThread]
    static int Main(string[] args)
    {
        // somebody's double click in the folder: there is nothing to see
        if (args is not [Argument, ..] || PackageIdentity.Distribution != Distribution.Store) return 2;
        var data = DataScope.User(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), Distribution.Store);
        RotatingFileLog.Installed(data.Paths, "widget");
        try
        {
            ComWrappersSupport.InitializeComWrappers();
            Serve(data);
            return 0;
        }
        catch (Exception e)
        {
            log.Error("no widgets", e);
            return 1;
        }
    }

    static void Serve(DataScope data)
    {
        var pipe = WidgetPipe.Name(data);
        var widgets = new WidgetsOnBoard(
            new WindowsWidgetBoard(), new SnapshotProvider(stop => WidgetPipe.Listen(pipe, stop), new SystemClock()), OpenApp);
        AppDomain.CurrentDomain.UnhandledException += (_, e) =>
        {
            log.Error("the widgets' program ends", (Exception)e.ExceptionObject);
            // no number stays behind
            widgets.Rest();
        };
        using var ends = new ManualResetEventSlim();
        WidgetsWindow.Listen(() =>
        {
            widgets.Rest();
            ends.Set();
        });
        using var stop = new CancellationTokenSource();
        var running = Task.Run(() => widgets.Run(stop.Token));
        using (ClassObject.Register(Guid.Parse(ProviderClass), new WidgetProvider(widgets)))
        {
            // Windows starts this program a moment before it says which widget is new
            do ends.Wait(TimeSpan.FromMinutes(1));
            while (!ends.IsSet && !widgets.Empty && !running.IsCompleted);
        }
        stop.Cancel();
        running.Wait();
    }

    /// <summary>The Sukrara of this package: the running one opens it, or it starts.</summary>
    static void OpenApp(string link)
    {
        using var app = Process.Start(
            new ProcessStartInfo(Path.Combine(AppContext.BaseDirectory, "Sukrara.exe"), [link]) { UseShellExecute = false });
    }
}

/// <summary>One object that Windows gets from this process by its class (COM's class factory).</summary>
sealed partial class ClassObject : IDisposable
{
    const uint LocalServer = 4, MultipleUse = 1;
    const int NoAggregation = unchecked((int)0x80040110);

    readonly uint cookie;
    readonly Factory factory;

    ClassObject(Factory factory, uint cookie) => (this.factory, this.cookie) = (factory, cookie);

    public static ClassObject Register(Guid id, IWidgetProvider provider)
    {
        var factory = new Factory(provider);
        Marshal.ThrowExceptionForHR(CoRegisterClassObject(id, factory, LocalServer, MultipleUse, out var cookie));
        return new ClassObject(factory, cookie);
    }

    public void Dispose()
    {
        _ = CoRevokeClassObject(cookie);
        GC.KeepAlive(factory);
    }

    [ComImport, ComVisible(false), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    [Guid("00000001-0000-0000-C000-000000000046")]
    interface IClassFactory
    {
        [PreserveSig]
        int CreateInstance(nint outer, ref Guid riid, out nint made);
        [PreserveSig]
        int LockServer(bool locked);
    }

    [ComVisible(true)]
    sealed class Factory(IWidgetProvider provider) : IClassFactory
    {
        public int CreateInstance(nint outer, ref Guid riid, out nint made)
        {
            made = 0;
            if (outer != 0) return NoAggregation;
            var ours = MarshalInspectable<IWidgetProvider>.FromManaged(provider);
            try { return Marshal.QueryInterface(ours, in riid, out made); }
            finally { Marshal.Release(ours); }
        }

        public int LockServer(bool locked) => 0;
    }

    [DllImport("ole32.dll")]
    static extern int CoRegisterClassObject(
        [MarshalAs(UnmanagedType.LPStruct)] Guid id, [MarshalAs(UnmanagedType.IUnknown)] object made, uint context, uint flags,
        out uint cookie);

    [DllImport("ole32.dll")]
    static extern int CoRevokeClassObject(uint cookie);
}
