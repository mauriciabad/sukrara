// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Windows.ApplicationModel;

namespace Sukrara.App.Tests;

/// <summary><i>Start with Windows</i> over a made-up list of startup apps, never the PC's own.</summary>
public class LoginItemTests
{
    sealed class FakeLogin : LoginService
    {
        public LoginItem.Status Status { get; set; }
        /// <summary>What Windows says once Sukrara is registered, and once it isn't.</summary>
        public LoginItem.Status Registered { get; set; } = LoginItem.Status.On;
        public LoginItem.Status Unregistered { get; set; } = LoginItem.Status.Off;
        public Exception? Refuses { get; set; }

        public void Register() => Take(Registered);
        public void Unregister() => Take(Unregistered);

        void Take(LoginItem.Status next)
        {
            Status = next;
            if (Refuses != null) throw Refuses;
        }
    }

    [Fact]
    public void TheSwitchFollowsWindows()
    {
        var windows = new FakeLogin();
        var item = new LoginItem(windows);
        Assert.False(item.IsOn);
        item.Set(true);
        Assert.Equal((LoginItem.Status.On, null, false), (item.State, item.LastError, item.OffersStartupApps));
        item.Set(false);
        Assert.Equal(LoginItem.Status.Off, item.State);
        // the person switched it off in Windows' own list once: registering doesn't bring it back, and the row says
        // where
        windows.Registered = LoginItem.Status.NeedsApproval;
        item.Set(true);
        Assert.Equal((LoginItem.Status.NeedsApproval, true, true), (item.State, item.IsOn, item.OffersStartupApps));
    }

    [Fact]
    public void ARefusedChangeSaysWhyAndTheSwitchShowsHowItIs()
    {
        var windows = new FakeLogin
        {
            Refuses = new UnauthorizedAccessException("not here"),
            Registered = LoginItem.Status.Off,
        };
        var item = new LoginItem(windows);
        item.Set(true);
        Assert.Equal((LoginItem.Status.Off, "not here", true), (item.State, item.LastError, item.OffersStartupApps));
        item.Refresh(); // back from Windows' settings: the reason stays on screen
        Assert.NotNull(item.LastError);
        (windows.Refuses, windows.Registered) = (null, LoginItem.Status.On);
        item.Set(true);
        Assert.Equal((LoginItem.Status.On, null), (item.State, item.LastError));
        (windows.Refuses, windows.Unregistered) = (new IOException("busy"), LoginItem.Status.On);
        item.Set(false);
        Assert.Equal((LoginItem.Status.On, "busy"), (item.State, item.LastError));
    }

    [Fact]
    public void AnErrorAlthoughItWasDoneIsNone()
    {
        var item = new LoginItem(new FakeLogin { Refuses = new IOException("late") });
        item.Set(true);
        Assert.Equal((LoginItem.Status.On, null), (item.State, item.LastError));
    }

    [Fact]
    public void AChangeThatDoesntTakeSaysSo()
    {
        var item = new LoginItem(new FakeLogin { Registered = LoginItem.Status.Off });
        item.Set(true);
        Assert.False(item.IsOn);
        Assert.Equal(L10n.T("Windows didn't change its startup apps. Try again."), item.LastError);
    }

    [Fact]
    public void ItTellsOnlyWhatChanged()
    {
        var windows = new FakeLogin();
        var item = new LoginItem(windows);
        var told = 0;
        item.Changed += () => told++;
        item.Refresh();
        Assert.Equal(0, told);
        windows.Status = LoginItem.Status.On; // switched on in Windows
        item.Refresh();
        Assert.Equal(1, told);
    }

    /// <summary>The Microsoft Store's version has one switch, Windows': turned off there, no program turns it on.</summary>
    [Fact]
    public void WhatThePersonTurnedOffInWindowsIsOffAndSaysWhere()
    {
        Assert.Equal(
            [LoginItem.Status.Off, LoginItem.Status.OffInWindows, LoginItem.Status.On, LoginItem.Status.Off, LoginItem.Status.On],
            Enum.GetValues<StartupTaskState>().Order().Select(PackageStartup.Of));
        var windows = new FakeLogin
        {
            Status = LoginItem.Status.OffInWindows,
            Registered = LoginItem.Status.OffInWindows,
            Unregistered = LoginItem.Status.OffInWindows,
        };
        var item = new LoginItem(windows);
        item.Set(true);
        Assert.Equal((false, true, null), (item.IsOn, item.OffersStartupApps, item.LastError));
        Assert.Equal(L10n.T("It's switched off in Windows' startup apps. Switch Sukrara on there."), StartWithWindowsRows.Note(item.State, item.LastError));
        // it is what they chose: the panel has nothing to warn of
        Assert.Empty(BlockedFeature.Of(bluetooth: false, item.State));
        item.Set(false);
        Assert.Null(item.LastError);
        // whoever manages the PC says no: in words
        (windows.Status, windows.Registered) = (LoginItem.Status.Off, LoginItem.Status.Off);
        windows.Refuses = new UnauthorizedAccessException("not on this PC");
        item.Set(true);
        Assert.Equal((LoginItem.Status.Off, "not on this PC"), (item.State, item.LastError));
    }

    [Theory]
    [InlineData(null, null, 0)]
    [InlineData(@"""C:\Apps\Sukrara\Sukrara.exe"" --at-sign-in", null, 1)]
    [InlineData(@"""c:\apps\sukrara\sukrara.exe"" --at-sign-in", 0x02, 1)]
    [InlineData(@"""C:\Apps\Sukrara\Sukrara.exe"" --at-sign-in", 0x06, 1)]
    // switched off in the Task Manager, or in Windows' settings
    [InlineData(@"""C:\Apps\Sukrara\Sukrara.exe"" --at-sign-in", 0x03, 2)]
    [InlineData(@"""C:\Apps\Sukrara\Sukrara.exe"" --at-sign-in", 0x07, 2)]
    // as 0.1.0 wrote it: Windows starts this one
    [InlineData(@"""C:\Apps\Sukrara\Sukrara.exe""", null, 1)]
    [InlineData(@"""C:\Apps\Sukrara\Sukrara.exe""", 0x03, 2)]
    // another copy would start, not this one
    [InlineData(@"""D:\Old\Sukrara.exe"" --at-sign-in", 0x02, 0)]
    public void WindowsListIsReadAsWindowsDoes(string? command, int? approved, int status) =>
        Assert.Equal(
            (LoginItem.Status)status,
            new RunKey(@"C:\Apps\Sukrara\Sukrara.exe").Of(command, approved is { } b ? [(byte)b, 0, 0, 0] : null));

    /// <summary>Beside the Microsoft Store's version it has to know a sign-in from a person who opens it, or it asks them to choose between
    /// the two each time. Alone it is started as 0.1.0 is, which refuses an argument: whoever goes back to that one has somebody
    /// watching after the next sign-in. Only this copy's own entry is written anew.</summary>
    [Theory]
    [InlineData(true, @"""c:\apps\Sukrara\Sukrara.exe""", @"""C:\Apps\Sukrara\Sukrara.exe"" --at-sign-in")]
    [InlineData(true, @"""C:\Apps\Sukrara\Sukrara.exe"" --at-sign-in", null)]
    [InlineData(false, @"""C:\Apps\Sukrara\Sukrara.exe""", null)]
    [InlineData(false, @"""C:\Apps\Sukrara\Sukrara.exe"" --at-sign-in", @"""C:\Apps\Sukrara\Sukrara.exe""")]
    [InlineData(true, @"""D:\Old\Sukrara.exe""", null)]
    [InlineData(false, @"""D:\Old\Sukrara.exe"" --at-sign-in", null)]
    [InlineData(true, null, null)]
    public void ItsEntryIsWrittenAsItHasToBe(bool besideTheStores, string? command, string? renewed) =>
        Assert.Equal(renewed, new RunKey(@"C:\Apps\Sukrara\Sukrara.exe", () => besideTheStores).Renewed(command));

    /// <summary>A version that doesn't watch is gone back from: it leaves the entry as the one before wrote it.</summary>
    [Fact]
    public async Task ItsEntryStaysUntilItWatches()
    {
        var (looks, renewed) = (0, 0);
        await OtherVersion.StartAtSignIn(
            () => looks == 3, () => renewed++,
            (_, _) =>
            {
                Assert.Equal(0, renewed);
                looks++;
                return Task.CompletedTask;
            }, CancellationToken.None);
        Assert.Equal((3, 1), (looks, renewed));
        using var stop = new CancellationTokenSource();
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => OtherVersion.StartAtSignIn(
            () => false, () => renewed++,
            (_, given) =>
            {
                stop.Cancel();
                given.ThrowIfCancellationRequested();
                return Task.CompletedTask;
            }, stop.Token));
        Assert.Equal(1, renewed);
    }
}
