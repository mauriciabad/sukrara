// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Sukrara.Core;
using Windows.UI.Notifications;

namespace Sukrara.App.Tests;

/// <summary>What Sukrara asks of Windows' notifications while it answers a message that another program sent and waits for: the
/// clock or a setting changed, an installer closes it. Windows itself answers here, under a name that nobody else has, and nothing is
/// ever shown: the only notice is for tomorrow, and goes at once.</summary>
[Collection(TrayIconTests.Windows)]
public sealed class SystemNotificationCenterTests : IDisposable
{
    const string Name = "app.mauri.sukrara.tests", Notice = "a-notice", TheOther = Name + ".other";

    readonly string folder = Directory.CreateTempSubdirectory("sukrara-notices-").FullName;
    readonly Action<Log.Entry>? sink = Log.Sink;
    readonly List<string> troubles = [];

    public SystemNotificationCenterTests() => Log.Sink = e =>
    {
        if (e is { Category: "notifications", Trouble: true }) lock (troubles) troubles.Add(e.Text);
    };

    public void Dispose()
    {
        Log.Sink = sink;
        foreach (var name in (string[])[Name, TheOther])
            foreach (var left in Waiting(name)) Theirs(name).RemoveFromSchedule(left);
        Directory.Delete(folder, recursive: true);
    }

    static ToastNotifier Theirs(string name) => ToastNotificationManager.CreateToastNotifier(name);
    static IReadOnlyList<ScheduledToastNotification> Waiting(string name = Name) => Theirs(name).GetScheduledToastNotifications();

    [Theory]
    [InlineData(Native.WM_TIMECHANGE, 0, 0)]
    [InlineData(Native.WM_SETTINGCHANGE, 0, 0)]
    // an installer, or the Microsoft Store, closes it
    [InlineData(Native.WM_ENDSESSION, 1, (int)Native.ENDSESSION_CLOSEAPP)]
    public void InsideAMessageWindowsTakesWhatItTakesOutsideOne(uint message, int w, int l)
    {
        using var app = new RunningApp(folder);
        // some PC may have no notifications at all: then nothing is told from this
        if (app.Post(Leave) is { } none) Assert.Skip($"this PC takes no notice: {none}");
        Assert.Single(Waiting());
        app.Post(Take);
        Assert.Empty(Waiting());
        var outside = Said();

        Assert.Null(app.Send(message, w, l, Leave));
        Assert.Single(Waiting());
        app.Send(message, w, l, Take);
        Assert.Empty(Waiting());
        Assert.Equal(outside, Said());
    }

    /// <summary>The website's Sukrara and the Microsoft Store's each have a name with Windows: whichever watches takes away what the other
    /// left waiting, whatever it was, and keeps its own. (That Windows lets a package do it too only an installed one can show.)</summary>
    [Fact]
    public void WhatWaitsUnderAnotherNameGoesAndOnesOwnStays()
    {
        void LeaveThere(string name, string tag)
        {
            var notice = new Windows.Data.Xml.Dom.XmlDocument();
            notice.LoadXml("<toast><visual><binding template='ToastGeneric'><text>INVENTED</text></binding></visual><audio silent='true'/></toast>");
            Theirs(name).AddToSchedule(new ScheduledToastNotification(notice, DateTimeOffset.Now.AddDays(1)) { Tag = tag, SuppressPopup = true });
        }
        try { LeaveThere(TheOther, Notice); }
        catch (Exception e) { Assert.Skip($"this PC takes no notice: {e.Message}"); }
        LeaveThere(TheOther, "another-notice");
        LeaveThere(Name, Notice);
        Assert.Equal((2, 1), (Waiting(TheOther).Count, Waiting().Count));
        SystemNotificationCenter.TakeAllOf(TheOther);
        Assert.Equal((0, 1), (Waiting(TheOther).Count, Waiting().Count));
    }

    static string? Leave(SystemNotificationCenter center)
    {
        string? refused = "no answer";
        center.Add(
            new(Notice, new("INVENTED", "Not an alert", InterruptionLevel.Passive), At: DateTimeOffset.Now.AddDays(1)),
            error => refused = error?.ToString());
        return refused;
    }

    static string? Take(SystemNotificationCenter center)
    {
        center.RemoveScheduled(Notice);
        center.RemoveDelivered(Notice);
        _ = center.State;
        return null;
    }

    /// <summary>What failed since the last time.</summary>
    string Said()
    {
        lock (troubles)
        {
            var said = string.Join('\n', troubles);
            troubles.Clear();
            return said;
        }
    }

    /// <summary>The app's UI thread as far as Windows is concerned: with windows, in COM's words single-threaded, and with the
    /// tray icon's window, which hears all this.</summary>
    sealed class RunningApp : IDisposable
    {
        sealed class Nobody : NotificationActivation
        {
            public void Register(Action<string, IReadOnlyDictionary<string, string>> invoked) { }
        }

        const uint Sent = 1;
        const uint WM_QUIT = 0x12;

        readonly Thread thread;
        readonly ManualResetEventSlim there = new();
        SystemNotificationCenter center = null!;
        nint window;
        Func<SystemNotificationCenter, string?>? asked;
        uint how;
        string? answer;
        Exception? failed;

        public RunningApp(string folder)
        {
            thread = new Thread(() =>
            {
                SynchronizationContext.SetSynchronizationContext(new SynchronizationContext());
                using var tray = new TrayIcon();
                tray.SystemChanged += Do;
                tray.InstallerCloses += Do;
                tray.CloseAsked += Do;
                try { center = new(new Nobody(), DataScope.Isolated(folder).Paths, _ => { }, app: Name); }
                catch (Exception e) { failed = e; }
                window = tray.Handle;
                there.Set();
                while (GetMessageW(out var next, 0, 0, 0) > 0) DispatchMessageW(next);
            })
            { IsBackground = true };
            thread.SetApartmentState(ApartmentState.STA);
            thread.Start();
            there.Wait();
            Assert.Null(failed);
        }

        void Do()
        {
            how = InSendMessageEx(0);
            try { answer = asked!(center); }
            catch (Exception e) { failed = e; }
            there.Set();
        }

        /// <summary>In a turn of its own, as most of what Sukrara does.</summary>
        public string? Post(Func<SystemNotificationCenter, string?> what)
        {
            (asked, failed) = (what, null);
            there.Reset();
            Assert.True(PostMessageW(window, Native.WM_CLOSE, 0, 0));
            Assert.True(there.Wait(TimeSpan.FromSeconds(30)));
            Assert.Null(failed);
            Assert.Equal(0u, how);
            return answer;
        }

        /// <summary>While this thread, which sent the message, waits for its end.</summary>
        public string? Send(uint message, nint w, nint l, Func<SystemNotificationCenter, string?> what)
        {
            (asked, failed, how) = (what, null, 0);
            SendMessageW(window, message, w, l);
            Assert.Null(failed);
            Assert.Equal(Sent, how);
            return answer;
        }

        public void Dispose()
        {
            PostMessageW(window, WM_QUIT, 0, 0);
            thread.Join();
            there.Dispose();
        }

        [StructLayout(LayoutKind.Sequential)]
        struct MSG
        {
            public nint Window;
            public uint Message;
            public nint W, L;
            public uint Time;
            public int X, Y;
        }

        [DllImport("user32")]
        static extern int GetMessageW(out MSG message, nint window, uint first, uint last);
        [DllImport("user32")] static extern nint DispatchMessageW(in MSG message);
        [DllImport("user32")] static extern nint SendMessageW(nint window, uint message, nint w, nint l);
        [DllImport("user32")]
        [return: MarshalAs(UnmanagedType.Bool)]
        static extern bool PostMessageW(nint window, uint message, nint w, nint l);
        [DllImport("user32")] static extern uint InSendMessageEx(nint reserved);
    }
}
