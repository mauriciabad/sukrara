// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Desktop;

/// <summary>Why there is no update. Whatever it is, nothing was installed and the Sukrara that runs goes on.</summary>
enum UpdateFailure
{
    /// <summary>The feed doesn't answer: no internet, a server that is down.</summary>
    NoAnswer,
    /// <summary>What answers isn't Sukrara's feed (a hotel's sign-in page).</summary>
    BadFeed,
    /// <summary>The download was cut, or isn't as long as the feed says.</summary>
    BrokenDownload,
    /// <summary>What came isn't what Sukrara's key signed: another key, or a changed file.</summary>
    NotSigned,
    /// <summary>It is signed, but isn't the version, or for the kind of PC, the feed says it is: an old update offered as a
    /// new one.</summary>
    WrongPackage,
    /// <summary>The disk is full, or Windows doesn't let the files be written.</summary>
    Disk,
    /// <summary>This copy runs from a folder of its own, not from where the installer puts it: there is nowhere to put an
    /// update.</summary>
    NotInstalled,
    /// <summary>What puts the update in place didn't start.</summary>
    CannotRestart,
    /// <summary>The Microsoft Store doesn't answer.</summary>
    NoStore,
    /// <summary>Windows doesn't open Sukrara's page in the Microsoft Store.</summary>
    NoStorePage,
}

sealed class UpdateException(UpdateFailure why, string detail = "") : Exception($"no update: {why} {detail}".TrimEnd())
{
    public UpdateFailure Why => why;
}
