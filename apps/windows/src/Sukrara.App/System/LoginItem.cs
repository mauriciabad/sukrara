// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary><i>Start with Windows</i> (LoginItem.swift). The switch always shows what Windows says
/// (<see cref="State"/>); a refused change is shown next to it (<see cref="LastError"/>), never instead of it. Ways out
/// (Settings › General): on → off; switched off in Windows → its startup apps; an error → try again or the startup
/// apps. Only a launch whose plan allows <see cref="Service.LoginItem"/> touches it (a dev build never registers
/// itself).</summary>
sealed class LoginItem
{
    public enum Status
    {
        /// <summary>Not a startup app.</summary>
        Off,
        On,
        /// <summary>Registered, but switched off in Windows' own list (Settings › Apps › Startup, or the Task Manager):
        /// only there it can be switched on again (the Mac's <c>needsApproval</c>).</summary>
        NeedsApproval,
        /// <summary>Off, and Windows alone can turn it on: the person switched it off in that list (the Microsoft Store's version,
        /// which has no switch of its own beside Windows').</summary>
        OffInWindows,
    }

    /// <summary>Windows' Settings › Apps › Startup.</summary>
    public const string StartupApps = "ms-settings:startupapps";

    static readonly Log log = new("app");
    readonly LoginService service;

    public LoginItem(LoginService service)
    {
        this.service = service;
        State = Now;
    }

    public Status State { get; private set; }

    /// <summary>The switch: on while registered (also while switched off in Windows, so it can be taken out again).
    ///</summary>
    public bool IsOn => IsRegistered(State);

    static bool IsRegistered(Status state) => state is Status.On or Status.NeedsApproval;

    /// <summary>The last change Windows refused or didn't take, in words; cleared by the next change that
    /// works.</summary>
    public string? LastError { get; private set; }

    /// <summary>Whether the row offers Windows' startup apps (where the person allows it).</summary>
    public bool OffersStartupApps => State is Status.NeedsApproval or Status.OffInWindows || LastError != null;

    /// <summary>The state or the error changed.</summary>
    public event Action? Changed;

    Status Now
    {
        get
        {
            try { return service.Status; }
            // it is asked again whenever Sukrara comes to the front
            catch (Exception e) when (IsRefusal(e))
            {
                log.Error("Windows doesn't say what starts with it", e);
                return Status.Off;
            }
        }
    }

    static bool IsRefusal(Exception e) => e is IOException or UnauthorizedAccessException or System.Security.SecurityException;

    /// <summary>Reads Windows again (whenever Sukrara comes to the front: the person may have changed it there). An
    /// error stays until Windows says what was asked for.</summary>
    public void Refresh() => Show(Now, LastError);

    public void Set(bool on)
    {
        string? failure = null;
        try
        {
            if (on) service.Register();
            else service.Unregister();
        }
        catch (Exception e) when (IsRefusal(e))
        {
            failure = e.Message;
        }
        // what Windows says now decides, not the exception
        var now = Now;
        // the person's own no is said by the state
        Show(now, IsRegistered(now) == on || now == Status.OffInWindows && failure is null ? null
            : failure ?? L10n.T("Windows didn't change its startup apps. Try again."));
    }

    void Show(Status state, string? error)
    {
        if (State == state && LastError == error) return;
        (State, LastError) = (state, error);
        Changed?.Invoke();
    }
}

/// <summary>Windows' list of startup apps, for this copy of Sukrara (<see cref="RunKey"/>, <see cref="PackageStartup"/>; tests fake it).</summary>
interface LoginService
{
    LoginItem.Status Status { get; }
    void Register();
    void Unregister();
}
