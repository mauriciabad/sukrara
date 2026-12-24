// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices.WindowsRuntime;
using Sukrara.Core;
using Windows.Devices.Enumeration;
using Windows.Graphics.Imaging;
using Windows.Media.Capture;
using Windows.Media.Capture.Frames;
using Windows.Media.MediaProperties;
using Windows.Security.Authorization.AppCapabilityAccess;

namespace Sukrara.App;

/// <summary>The PC's cameras for the QR scanner (SystemCamera.swift; docs/65: an iPhone as the camera has no counterpart).
/// Windows gives the pictures, <see cref="QRImport"/> reads the codes in them, on this PC: nothing is recorded, kept or sent.
/// Made only by <see cref="AppServices"/> when the launch plan allows <see cref="Service.Camera"/>, never in a trial or test
/// run; the camera runs only between <see cref="Start"/> and <see cref="Stop"/>, while the scanner is on screen. It is shared:
/// a call in another app keeps it. Used on the UI thread.</summary>
sealed class SystemCamera : QRCamera
{
    /// <summary>The widest picture asked for: enough for a code held up to it.</summary>
    const uint Widest = 1280;
    /// <summary>Codes are looked for about eight times a second.</summary>
    static readonly TimeSpan ReadEvery = TimeSpan.FromMilliseconds(125);

    static readonly Log log = new("camera");

    readonly SynchronizationContext ui =
        SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");
    readonly Dictionary<string, CameraChoice> found = [];
    DeviceWatcher? watcher;
    string? picked;
    Running? running;

    public SystemCamera(ServicesPlan plan)
    {
        if (!plan.Allows(Service.Camera)) throw new InvalidOperationException("this run uses no camera");
    }

    // MARK: which

    public bool Known { get; private set; }
    public ValueList<CameraChoice> Cameras => [.. found.Values];
    public string? Current => picked is { } id && found.ContainsKey(id) ? id : found.Keys.FirstOrDefault();
    public void Select(string id) => picked = id;

    /// <summary>Listened to only while the scanner is on screen: so are the cameras that come and go.</summary>
    public Action? Changed
    {
        get;
        set
        {
            field = value;
            if (value is null) Unwatch();
            else if (watcher is null) Watch();
        }
    }

    void Watch()
    {
        var mine = watcher = DeviceInformation.CreateWatcher(DeviceClass.VideoCapture);
        void Tell(Action change) => ui.Post(_ =>
        {
            if (watcher != mine) return;
            change();
            if (Known) Changed?.Invoke();
        }, null);
        mine.Added += (_, d) => Tell(() => found[d.Id] = new CameraChoice(d.Id, d.Name));
        mine.Removed += (_, d) => Tell(() => found.Remove(d.Id));
        mine.Updated += (_, _) => { };
        mine.EnumerationCompleted += (_, _) => Tell(() => Known = true);
        mine.Start();
    }

    void Unwatch()
    {
        if (watcher is not { } was) return;
        watcher = null;
        if (was.Status is DeviceWatcherStatus.Started or DeviceWatcherStatus.EnumerationCompleted) was.Stop();
    }

    // MARK: whether

    /// <summary>What Windows' Settings › Privacy &amp; security › Camera says. Before Windows 10 1903 it can't be asked: it
    /// shows as the camera starts.</summary>
    public CameraAccess Access
    {
        get
        {
            try
            {
                return OperatingSystem.IsWindowsVersionAtLeast(10, 0, 18362) && AppCapability.Create("webcam").CheckAccess()
                    is AppCapabilityAccessStatus.DeniedByUser or AppCapabilityAccessStatus.DeniedBySystem
                    ? CameraAccess.Denied : CameraAccess.Allowed;
            }
            catch (Exception e)
            {
                log.Error($"Windows didn't say whether the camera is allowed ({e.GetType().Name})");
                return CameraAccess.Allowed;
            }
        }
    }

    // MARK: the pictures

    public void Start(Action<CameraPicture> picture, Action<ValueList<string>> reading, Action<bool> failed)
    {
        Stop();
        if (Current is not { } id)
        {
            failed(false);
            return;
        }
        var mine = running = new Running(id, picture, reading);
        MainActor.Start(async () =>
        {
            bool refused;
            try
            {
                await mine.Open(() => ui.Post(_ => Failed(refused: false), null));
                return;
            }
            catch (Exception e)
            {
                refused = e is UnauthorizedAccessException;
                log.Error($"the camera didn't start ({e.GetType().Name}, 0x{e.HResult:X8})");
            }
            Failed(refused);
        });

        void Failed(bool refused)
        {
            if (running != mine) return;
            Stop();
            failed(refused);
        }
    }

    public void Stop()
    {
        running?.Close();
        running = null;
    }

    /// <summary>One camera from its start to its end. Its pictures come on threads of Windows' own.</summary>
    sealed class Running(string id, Action<CameraPicture> picture, Action<ValueList<string>> reading)
    {
        readonly SynchronizationContext ui = SynchronizationContext.Current!;
        MediaCapture? capture;
        MediaFrameReader? reader;
        volatile bool closed;
        /// <summary>1 = the last picture is still on its way to the screen, or being read: this one is left out.</summary>
        int showing, looking;
        long lastRead;

        public async Task Open(Action stopped)
        {
            var mine = capture = new MediaCapture();
            await mine.InitializeAsync(new MediaCaptureInitializationSettings
            {
                VideoDeviceId = id,
                StreamingCaptureMode = StreamingCaptureMode.Video,
                MemoryPreference = MediaCaptureMemoryPreference.Cpu,
                SharingMode = MediaCaptureSharingMode.SharedReadOnly,
            });
            // called off while it opened
            if (closed)
            {
                Close();
                return;
            }
            mine.Failed += (_, _) => stopped();
            var source = mine.FrameSources.Values
                .Where(s => s.Info.SourceKind == MediaFrameSourceKind.Color)
                .OrderBy(s => s.Info.MediaStreamType == MediaStreamType.VideoPreview ? 0 : 1)
                .FirstOrDefault() ?? throw new NotSupportedException("a camera without pictures");
            var (w, h) = (source.CurrentFormat.VideoFormat.Width, source.CurrentFormat.VideoFormat.Height);
            var scale = Math.Min(1, Widest / (double)Math.Max(w, 1));
            // even sides: some formats of cameras have no others
            var frames = reader = await mine.CreateFrameReaderAsync(
                source, MediaEncodingSubtypes.Bgra8,
                new BitmapSize { Width = (uint)(w * scale) & ~1u, Height = (uint)(h * scale) & ~1u });
            frames.AcquisitionMode = MediaFrameReaderAcquisitionMode.Realtime;
            frames.FrameArrived += Arrived;
            var status = closed ? MediaFrameReaderStartStatus.Success : await frames.StartAsync();
            if (closed) Close();
            else if (status != MediaFrameReaderStartStatus.Success) throw new InvalidOperationException($"{status}");
        }

        void Arrived(MediaFrameReader from, MediaFrameArrivedEventArgs e)
        {
            if (closed || Interlocked.Exchange(ref showing, 1) == 1) return;
            CameraPicture? now = null;
            try
            {
                using var frame = from.TryAcquireLatestFrame();
                using var bitmap = frame?.VideoMediaFrame?.SoftwareBitmap;
                if (bitmap != null)
                {
                    var bytes = new byte[bitmap.PixelWidth * bitmap.PixelHeight * 4];
                    bitmap.CopyToBuffer(bytes.AsBuffer());
                    now = new CameraPicture(bitmap.PixelWidth, bitmap.PixelHeight, bytes);
                }
            }
            // one picture of many, or the last one as it closes
            catch (Exception error) { log.Error($"a picture wasn't taken ({error.GetType().Name})"); }
            if (now is null)
            {
                Volatile.Write(ref showing, 0);
                return;
            }
            Look(now);
            ui.Post(_ =>
            {
                if (!closed) picture(now);
                Volatile.Write(ref showing, 0);
            }, null);
        }

        void Look(CameraPicture at)
        {
            if (TimeSpan.FromMilliseconds(Environment.TickCount64 - Volatile.Read(ref lastRead)) < ReadEvery
                || Interlocked.Exchange(ref looking, 1) == 1) return;
            Volatile.Write(ref lastRead, Environment.TickCount64);
            _ = Task.Run(() =>
            {
                var texts = QRImport.Texts(at.Width, at.Height, at.Bgra);
                Volatile.Write(ref looking, 0);
                ui.Post(_ =>
                {
                    if (!closed) reading(texts);
                }, null);
            });
        }

        /// <summary>The camera goes off, its light with it. Again is nothing.</summary>
        public void Close()
        {
            closed = true;
            var (frames, mine) = (reader, capture);
            (reader, capture) = (null, null);
            if (frames != null) frames.FrameArrived -= Arrived;
            // off the UI thread: some cameras take a second to stop
            if (frames != null || mine != null)
                _ = Task.Run(() =>
                {
                    try
                    {
                        frames?.Dispose();
                        mine?.Dispose();
                    }
                    catch (Exception e) { log.Error($"the camera wasn't let go as it should ({e.GetType().Name})"); }
                });
        }
    }
}
