// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Desktop;

/// <summary>Where the updater is: what its window shows, with the ways out of each (<see cref="UpdateView"/>).</summary>
abstract record UpdateStep
{
    UpdateStep() { }

    /// <summary>Nothing to show.</summary>
    public sealed record Idle : UpdateStep;
    public sealed record Checking : UpdateStep;
    public sealed record UpToDate : UpdateStep;
    /// <summary>There is one; the person decides.</summary>
    public sealed record Offered(FeedItem Update) : UpdateStep;
    /// <param name="Share">How much has come, 0 to 1.</param>
    public sealed record Downloading(FeedItem Update, double Share) : UpdateStep;
    /// <summary>Its signature is being checked, and it is kept beside the version that runs.</summary>
    public sealed record Preparing(FeedItem Update) : UpdateStep;
    /// <summary>Checked and whole: it goes in place when the person restarts Sukrara for it, never by itself.</summary>
    public sealed record Ready(Version Version) : UpdateStep;
    /// <summary>The person asked for it and an alert is up: once there is none they are asked again
    /// (<see cref="Ready"/>).</summary>
    public sealed record Held(Version Version) : UpdateStep;
    public sealed record Restarting(Version Version) : UpdateStep;
    /// <summary>The Microsoft Store has one, and can't put it in place while Sukrara runs.</summary>
    /// <param name="Version">null = the Store didn't say which.</param>
    /// <param name="Alerting">The person asked for it and an alert is up: once there is none they are asked again.</param>
    public sealed record InTheStore(Version? Version, bool Alerting = false) : UpdateStep;
    /// <summary>Sukrara opens the Store's page and quits.</summary>
    public sealed record Leaving : UpdateStep;
    public sealed record Failed(UpdateFailure Why) : UpdateStep;
    /// <summary>Sukrara quit for an update and this version runs again: Windows held the files, or the person went back.
    /// </summary>
    /// <param name="Version">The update's.</param>
    public sealed record NotInPlace(string Version) : UpdateStep;

    /// <summary>It is at work: a check can't begin.</summary>
    public bool IsBusy => 
        this is Checking or Downloading or Preparing or Held or Restarting or Leaving or InTheStore { Alerting: true };
}
