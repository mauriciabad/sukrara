// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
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
    }

    /// <summary>Windows' Settings › Apps › Startup.</summary>
    public const string StartupApps = "ms-settings:startupapps";

    readonly LoginService service;

    public LoginItem(LoginService service)
    {
        this.service = service;
        State = service.Status;
    }

    public Status State { get; private set; }

    /// <summary>The switch: on while registered (also while switched off in Windows, so it can be taken out again).
    ///</summary>
    public bool IsOn => State != Status.Off;

    /// <summary>The last change Windows refused or didn't take, in words; cleared by the next change that
    /// works.</summary>
    public string? LastError { get; private set; }

    /// <summary>Whether the row offers Windows' startup apps (where the person allows it).</summary>
    public bool OffersStartupApps => State == Status.NeedsApproval || LastError != null;

    /// <summary>The state or the error changed.</summary>
    public event Action? Changed;

    /// <summary>Reads Windows again (whenever Sukrara comes to the front: the person may have changed it there). An
    /// error stays until Windows says what was asked for.</summary>
    public void Refresh() => Show(service.Status, LastError);

    public void Set(bool on)
    {
        string? failure = null;
        try
        {
            if (on) service.Register();
            else service.Unregister();
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or System.Security.SecurityException)
        {
            failure = e.Message;
        }
        // what Windows says now decides, not the exception
        var now = service.Status;
        Show(now, (now != Status.Off) == on ? null
            : failure ?? L10n.T("Windows didn't change its startup apps. Try again."));
    }

    void Show(Status state, string? error)
    {
        if (State == state && LastError == error) return;
        (State, LastError) = (state, error);
        Changed?.Invoke();
    }
}

/// <summary>Windows' list of startup apps, for this copy of Sukrara (<see cref="RunKey"/>; tests fake it).</summary>
interface LoginService
{
    LoginItem.Status Status { get; }
    void Register();
    void Unregister();
}
