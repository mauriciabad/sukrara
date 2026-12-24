// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Share;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>A camera that writes down what the scanner asks of it: no test opens the PC's.</summary>
sealed class FakeCamera : QRCamera
{
    public CameraAccess Access { get; set; } = CameraAccess.Allowed;
    public bool Known { get; set; } = true;
    public ValueList<CameraChoice> Cameras { get; set; } = [new("built-in", "Built-in")];
    public string? Current { get; private set; } = "built-in";
    public Action? Changed { get; set; }
    public int Starts { get; private set; }
    public bool Running { get; private set; }
    public Action<bool>? Failed { get; private set; }
    Action<ValueList<string>>? reading;

    public void Select(string id) => Current = id;

    public void Start(Action<CameraPicture> picture, Action<ValueList<string>> read, Action<bool> failed)
    {
        Starts++;
        (Running, reading, Failed) = (true, read, failed);
    }

    public void Stop() => (Running, reading) = (false, null);

    public void Sees(params string[] codes) => reading?.Invoke([.. codes]);

    public void Connect(params string[] ids)
    {
        Cameras = [.. ids.Select(i => new CameraChoice(i, i))];
        Current = ids.FirstOrDefault();
        Changed?.Invoke();
    }
}

/// <summary>The QR scanner's rules and the reader of pictures (QRScannerTests.swift).</summary>
[Collection(Pictures)]
public class QRScannerTests
{
    /// <summary>One picture is read at a time, in all of the app: so are its tests.</summary>
    internal const string Pictures = "pictures";

    static readonly Func<double, CancellationToken, Task> never = (_, stop) => Task.Delay(Timeout.Infinite, stop);

    static QRScanner Scanner(QRCamera? camera, List<string>? read = null) => new(camera, l => read?.Add(l), never);

    [Fact]
    public Task EachStateIsKnownBeforeTheCameraStarts() => MainThread.Run(() =>
    {
        Assert.Equal(ScanPhase.Offline, Scanner(null).Phase);
        Assert.Equal(ScanPhase.Denied, Scanner(new FakeCamera { Access = CameraAccess.Denied }).Phase);
        Assert.Equal(ScanPhase.Starting, Scanner(new FakeCamera { Known = false, Cameras = [] }).Phase);
        Assert.Equal(ScanPhase.NoCamera, Scanner(new FakeCamera { Cameras = [] }).Phase);
        var camera = new FakeCamera();
        Assert.Equal(ScanPhase.Scanning, Scanner(camera).Phase);
        // nothing runs until the scanner is on screen
        Assert.Equal(0, camera.Starts);
    });

    [Fact]
    public Task TheCameraRunsOnlyWhileTheScannerIsSeen() => MainThread.Run(() =>
    {
        var camera = new FakeCamera();
        var scanner = Scanner(camera);
        scanner.Appear();
        Assert.True(camera.Running);
        // one that runs isn't started again by whatever else changes
        scanner.Refresh();
        Assert.Equal(1, camera.Starts);
        scanner.Disappear(); // minimized
        Assert.Equal((false, ScanPhase.Scanning), (camera.Running, scanner.Phase));
        camera.Connect("built-in", "other");
        Assert.False(camera.Running);
        scanner.Appear();
        Assert.True(camera.Running);
        scanner.Disappear();
        Assert.Equal((false, null), (camera.Running, camera.Changed));
        scanner.Refresh();
        Assert.False(camera.Running);
    });

    /// <summary>Refused, it says how to turn it on, and goes on by itself once it is: also when Windows only says so as it
    /// starts.</summary>
    [Fact]
    public Task ACameraThatIsRefused() => MainThread.Run(() =>
    {
        var camera = new FakeCamera { Access = CameraAccess.Denied };
        var scanner = Scanner(camera);
        scanner.Appear();
        Assert.Equal((0, ScanPhase.Denied), (camera.Starts, scanner.Phase));
        camera.Access = CameraAccess.Allowed;
        scanner.Refresh();
        Assert.Equal((true, ScanPhase.Scanning), (camera.Running, scanner.Phase));
        camera.Failed!(true);
        Assert.Equal((false, ScanPhase.Denied), (camera.Running, scanner.Phase));
        scanner.Refresh();
        camera.Failed!(false);
        Assert.Equal((false, ScanPhase.NoCamera), (camera.Running, scanner.Phase));
    });

    [Fact]
    public Task CamerasComeAndGo() => MainThread.Run(() =>
    {
        var camera = new FakeCamera { Cameras = [] };
        var scanner = Scanner(camera);
        scanner.Appear();
        Assert.Equal((ScanPhase.NoCamera, false), (scanner.Phase, camera.Running));
        camera.Connect("one", "two");
        Assert.Equal((ScanPhase.Scanning, true, "one"), (scanner.Phase, camera.Running, scanner.Current));
        scanner.Select("two");
        Assert.Equal((2, "two"), (camera.Starts, scanner.Current));
        scanner.Select("two");
        Assert.Equal(2, camera.Starts);
        camera.Connect();
        Assert.Equal((ScanPhase.NoCamera, false), (scanner.Phase, camera.Running));
    });

    [Fact]
    public Task AnotherCodeSaysSoAndTheInviteEndsTheScanOnce() => MainThread.Run(async () =>
    {
        var (camera, read, gone) = (new FakeCamera(), new List<string>(), new TaskCompletionSource());
        var scanner = new QRScanner(camera, read.Add, (_, _) => gone.Task);
        scanner.Appear();
        camera.Sees("https://example.com/menu");
        Assert.Equal((true, true), (scanner.WrongCode, camera.Running));
        // a picture without a code changes nothing; the warning goes some time after the last wrong one
        camera.Sees();
        Assert.True(scanner.WrongCode);
        gone.SetResult();
        await MainThread.Until(() => !scanner.WrongCode);
        camera.Sees("https://example.com", $" {FakeFollow.Link32}\n");
        Assert.Equal([FakeFollow.Link32], read);
        Assert.Equal((ScanPhase.Found, false), (scanner.Phase, camera.Running));
        scanner.Read([FakeFollow.Link32]);
        scanner.Refresh();
        Assert.Equal((1, ScanPhase.Found, false), (read.Count, scanner.Phase, camera.Running));
    });

    // MARK: pictures

    /// <summary>A code drawn, stored as a picture and read back: straight, small in a large screenshot, white on black.
    /// </summary>
    [Theory]
    [InlineData(6, 0, false)]
    [InlineData(3, 1500, false)]
    [InlineData(8, 40, true)]
    public async Task AnInviteInAPicture(int module, int around, bool inverted)
    {
        var file = Draw(FakeFollow.Link32, module, around, inverted);
        try { Assert.Equal(FakeFollow.Link32, (await QRImport.Read(file)).Link); }
        finally { File.Delete(file); }
    }

    /// <summary>Another code, no code, no picture, no file: no invite, and no error either.</summary>
    [Fact]
    public async Task WhatHasNoInvite()
    {
        var other = Draw("https://example.com/menu", 6, 20, false);
        var broken = Path.GetTempFileName();
        try
        {
            Assert.Null((await QRImport.Read(other)).Link);
            await File.WriteAllBytesAsync(broken, [0x89, 0x50, 0x4E, 0x47, 1, 2, 3], TestContext.Current.CancellationToken);
            Assert.Null((await QRImport.Read(broken)).Link);
            await File.WriteAllBytesAsync(broken, [], TestContext.Current.CancellationToken);
            Assert.Null((await QRImport.Read(broken)).Link);
        }
        finally
        {
            File.Delete(other);
            File.Delete(broken);
        }
        Assert.Null((await QRImport.Read(broken)).Link);
        Assert.Empty(QRImport.Texts(10, 10, []));
    }

#if DEBUG
    /// <summary>What a trial run's camera shows is read as a real one's.</summary>
    [Fact]
    public void TheMadeUpCamera()
    {
        var shown = SyntheticCamera.Phone(SyntheticCamera.Invite);
        Assert.Equal([SyntheticCamera.Invite], QRImport.Texts(shown.Width, shown.Height, shown.Bgra));
        Assert.Equal(SyntheticCamera.Invite, InviteLink.Of(SyntheticCamera.Invite));
    }
#endif

    static string Draw(string text, int module, int around, bool inverted)
    {
        var code = QRImport.Code(text);
        var side = code.GetLength(0) * module + 2 * around;
        using var bitmap = new SkiaSharp.SKBitmap(side, side);
        var (dark, light) = inverted
            ? (SkiaSharp.SKColors.White, SkiaSharp.SKColors.Black) : (SkiaSharp.SKColors.Black, SkiaSharp.SKColors.White);
        using (var canvas = new SkiaSharp.SKCanvas(bitmap))
        using (var ink = new SkiaSharp.SKPaint { Color = dark })
        {
            canvas.Clear(light);
            for (var x = 0; x < code.GetLength(0); x++)
                for (var y = 0; y < code.GetLength(1); y++)
                    if (code[x, y]) canvas.DrawRect(around + x * module, around + y * module, module, module, ink);
        }
        var file = Path.Combine(Path.GetTempPath(), $"sukrara-test-{Guid.NewGuid():N}.png");
        using var png = bitmap.Encode(SkiaSharp.SKEncodedImageFormat.Png, 100);
        File.WriteAllBytes(file, png.ToArray());
        return file;
    }
}
