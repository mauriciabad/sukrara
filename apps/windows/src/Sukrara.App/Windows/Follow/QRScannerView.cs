// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The scanner's own row: the camera's picture with a frame to fit the code in, or why it can't look.</summary>
sealed record ScannerRow(QRScanner Scanner) : SettingsRow(L10n.T("Scan the invite QR code"))
{
    public required string Text { get; init; }
    /// <summary>What it sees, over the picture; null = there is no picture.</summary>
    public string? Caption { get; init; }
    public ValueList<Act> Buttons { get; init; } = [];
    public required Act Escape { get; init; }
}

/// <summary>What the QR scanner says (QRScannerView.swift): the live camera with a frame, or why it can't look yet with the way
/// on: Windows' page for the camera (refused), another camera (none). <i>Cancel</i> in every state.</summary>
static class QRScannerView
{
    /// <summary>Windows' Settings › Privacy &amp; security › Camera.</summary>
    internal const string CameraSettings = "ms-settings:privacy-webcam";

    public static ScannerRow Row(QRScanner scanner, FollowModel follow, SettingsHost host)
    {
        var cancel = new Act(L10n.T("Cancel"), follow.StopScanning);
        var other = L10n.T("You can also paste the link or choose a picture of the code.");
        return new ScannerRow(scanner)
        {
            Id = "scanner",
            Text = scanner.Phase switch
            {
                ScanPhase.Starting or ScanPhase.Scanning or ScanPhase.Found => L10n.T(
                    "Hold their phone up to the camera with its invite QR code showing (Sukrara › Share › Invite). It's read on this PC: nothing is recorded or sent."),
                ScanPhase.Denied => L10n.T(
                    "Windows doesn't let Sukrara use the camera. In Windows' Settings › Privacy & security › Camera, turn on camera access and “Let desktop apps access your camera”, then come back here.")
                    + " " + other,
                ScanPhase.NoCamera => L10n.T(
                    "No camera found, or another app is using it. Connect one: scanning starts as soon as it is there.")
                    + " " + other,
                _ => L10n.T("This is a trial run: it doesn't use the camera.") + " " + other,
            },
            Caption = scanner.Phase switch
            {
                ScanPhase.Starting => L10n.T("Starting the camera…"),
                ScanPhase.Found => L10n.T("Invite read"),
                ScanPhase.Scanning when scanner.WrongCode => L10n.T("That QR code isn't a Sukrara invite"),
                ScanPhase.Scanning => L10n.T("Fit the QR code inside the frame"),
                _ => null,
            },
            Buttons = scanner.Phase switch
            {
                ScanPhase.Denied =>
                    [new Act(L10n.T("Open Windows' camera settings"), () => host.OpenLink(CameraSettings)), cancel],
                ScanPhase.NoCamera => [new Act(L10n.T("Try again"), scanner.Refresh), cancel],
                _ => [cancel],
            },
            Escape = cancel,
        };
    }
}
