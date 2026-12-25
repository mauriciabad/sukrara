// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Desktop;

/// <summary>Where a checked update waits, and what puts it in place: all the updater knows of how Sukrara is installed
/// (<see cref="VelopackPlace"/>; tests have their own).</summary>
interface UpdatePlace
{
    /// <summary>The update that is ready, checked and whole; null = none.</summary>
    Version? Ready { get; }

    /// <summary>Keeps a checked update beside the version that runs, which goes on: it counts only once it is whole.</summary>
    /// <param name="package">The file, its signature already checked (<see cref="UpdatePackage"/>).</param>
    Task Keep(Version version, byte[] package, CancellationToken stop);

    /// <summary>Forgets the update that is ready.</summary>
    void Drop();

    /// <summary>Has the update put in place and Sukrara opened again once this one has ended. false = Windows didn't let it:
    /// then nothing may end.</summary>
    bool RestartsAfterThis();

    /// <summary>The version that ran before the last update is on this PC, and one button puts it back.</summary>
    bool CanGoBack { get; }

    /// <summary>The new version watches: the one before isn't needed any more.</summary>
    void ForgetBefore();
}
