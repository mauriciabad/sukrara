// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What Windows lets Sukrara do with the camera. It never asks for an app like this one: the camera is on for desktop
/// apps in its Settings, or it isn't.</summary>
enum CameraAccess { Denied, Allowed }

/// <summary>A camera the person can pick.</summary>
sealed record CameraChoice(string Id, string Name);

/// <summary>A picture of the camera, for the viewfinder: rows of blue, green, red, alpha.</summary>
sealed record CameraPicture(int Width, int Height, byte[] Bgra);

/// <summary>The camera behind the QR scanner: Windows' own (<c>SystemCamera</c>) in the installed app, a made-up one in debug
/// runs, a fake in the tests. Nothing runs until <see cref="Start"/>; <see cref="Stop"/> ends it. Everything it says, it says
/// on the UI thread.</summary>
interface QRCamera
{
    CameraAccess Access { get; }
    /// <summary>It has looked which cameras there are.</summary>
    bool Known { get; }
    /// <summary>The cameras connected now, the one Windows prefers first.</summary>
    ValueList<CameraChoice> Cameras { get; }
    /// <summary>The one <see cref="Start"/> uses: the person's pick, else the first.</summary>
    string? Current { get; }
    /// <summary>The person picked another one.</summary>
    void Select(string id);
    /// <summary>Shows <see cref="Current"/> and reads the QR codes in it. Again while it runs: goes over to the new one.
    /// </summary>
    /// <param name="picture">Each picture, for the viewfinder.</param>
    /// <param name="reading">The texts of the QR codes in one, none too.</param>
    /// <param name="failed">It can't start, or stopped by itself; true = Windows doesn't let it.</param>
    void Start(Action<CameraPicture> picture, Action<ValueList<string>> reading, Action<bool> failed);
    /// <summary>Turns it off: no picture any more, nothing read.</summary>
    void Stop();
    /// <summary>Cameras came or went, or are known now. Only while somebody listens is it looked for them.</summary>
    Action? Changed { get; set; }
}

enum ScanPhase
{
    /// <summary>This run doesn't use the camera (a trial run).</summary>
    Offline,
    /// <summary>Windows doesn't let Sukrara use it: how to turn it on.</summary>
    Denied,
    /// <summary>It is looking which cameras there are.</summary>
    Starting,
    /// <summary>There is none, or it couldn't start: it goes on as soon as one appears.</summary>
    NoCamera,
    /// <summary>The camera is on, looking for the invite.</summary>
    Scanning,
    /// <summary>The invite was read and the camera is off; the follow step looks it up.</summary>
    Found,
}

/// <summary>The follow step's QR scanner (QRScanner.swift): the camera's state for the view, and what it read. The camera runs
/// only while the scanner is on screen (<see cref="Appear"/>, <see cref="Disappear"/>; two windows can show it) in a window that
/// isn't minimized, may be used and exists. The first QR code that is a Sukrara invite ends the scan; any other says so, and the scan goes on. Used on
/// the UI thread.</summary>
sealed class QRScanner
{
    /// <summary>How long (s) a QR code that isn't an invite keeps the warning after it left the picture.</summary>
    internal const double WrongFor = 2;

    readonly QRCamera? camera;
    readonly Action<string> onInvite;
    readonly Func<double, CancellationToken, Task> sleep;
    /// <summary>In how many windows it is seen.</summary>
    int seen;
    bool closed, running;
    MainTask? wrong;

    /// <param name="camera">null = this run uses none.</param>
    public QRScanner(QRCamera? camera, Action<string> onInvite, Func<double, CancellationToken, Task>? sleep = null)
    {
        (this.camera, this.onInvite, this.sleep) = (camera, onInvite, sleep ?? Sleep.For);
        // known at once, no camera started: the first frame on screen is already the right one
        Look();
    }

    public ScanPhase Phase { get; private set; }
    /// <summary>A QR code that isn't a Sukrara invite is in view.</summary>
    public bool WrongCode { get; private set; }
    public ValueList<CameraChoice> Cameras { get; private set; } = [];
    public string? Current { get; private set; }

    /// <summary>What it shows changed, but for the picture.</summary>
    public event Action? Changed;
    /// <summary>A picture for the viewfinder.</summary>
    public event Action<CameraPicture>? Picture;

    void Look()
    {
        (Cameras, Current) = (camera?.Cameras ?? [], camera?.Current);
        Phase = camera switch
        {
            null => ScanPhase.Offline,
            { Access: CameraAccess.Denied } => ScanPhase.Denied,
            { Known: false } => ScanPhase.Starting,
            _ => Cameras.Count == 0 ? ScanPhase.NoCamera : ScanPhase.Scanning,
        };
    }

    /// <summary>A window shows it: the camera starts when it may.</summary>
    public void Appear()
    {
        if (closed || ++seen > 1) return;
        if (camera != null) camera.Changed = Refresh;
        Refresh();
    }

    /// <summary>A window shows it no more (closed, minimized, another step). With the last one the camera goes off.</summary>
    public void Disappear()
    {
        if (seen > 0 && --seen == 0) Rest();
    }

    /// <summary>Cancelled, or done: for good, in every window.</summary>
    public void Close()
    {
        (closed, seen) = (true, 0);
        Rest();
    }

    void Rest()
    {
        if (camera != null) camera.Changed = null;
        StopCamera();
        wrong?.Cancel();
        (wrong, WrongCode) = (null, false);
    }

    /// <summary>Looks again at what Windows allows and at the cameras (one came or went, the person comes back from Windows'
    /// settings), and starts or stops to match.</summary>
    public void Refresh()
    {
        if (Phase == ScanPhase.Found || camera is null) return;
        var before = (Phase, Current);
        Look();
        if (Phase == ScanPhase.Scanning && seen > 0)
        {
            // one that runs as it should isn't started again
            if (!running || before.Current != Current) StartCamera();
        }
        else StopCamera();
        Changed?.Invoke();
    }

    /// <summary>The person picked another camera.</summary>
    public void Select(string id)
    {
        if (id == Current) return;
        camera?.Select(id);
        Refresh();
    }

    /// <summary>The texts of the QR codes in one picture.</summary>
    public void Read(ValueList<string> texts)
    {
        if (Phase != ScanPhase.Scanning) return;
        if (QRImport.Invite(texts) is { } link)
        {
            Phase = ScanPhase.Found;
            wrong?.Cancel();
            (wrong, WrongCode) = (null, false);
            StopCamera();
            Changed?.Invoke();
            onInvite(link);
        }
        else if (texts.Count > 0)
        {
            // it stays while wrong codes keep coming
            wrong?.Cancel();
            wrong = MainActor.Start(async stop =>
            {
                await sleep(WrongFor, stop);
                WrongCode = false;
                Changed?.Invoke();
            });
            if (WrongCode) return;
            WrongCode = true;
            Changed?.Invoke();
        }
    }

    void StartCamera()
    {
        running = true;
        camera!.Start(p => Picture?.Invoke(p), Read, Failed);
    }

    void StopCamera()
    {
        if (!running) return;
        running = false;
        camera?.Stop();
    }

    void Failed(bool refused)
    {
        StopCamera();
        if (Phase != ScanPhase.Scanning) return;
        // Windows may say only as it starts that the camera isn't allowed
        Phase = refused ? ScanPhase.Denied : ScanPhase.NoCamera;
        Changed?.Invoke();
    }
}
