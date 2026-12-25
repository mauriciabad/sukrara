// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What a dev run over a real logic does with its alerts: it writes them down. Its glucose is made up, and whoever
/// is near that PC would take a sound, a notification or the notice left with Windows for a real one.
/// <c>SUKRARA_DEV_ALERTS=1</c> lets them out, to try Windows' own.</summary>
static class DevAlerts
{
    static readonly Log log = new("dev alerts");

    public static bool Silent(LaunchPlan plan, Func<string, string?> env) =>
        plan.IsOffline && env("SUKRARA_DEV_ALERTS") != "1";

    /// <summary>Every sound begins and ends at once, for whoever waits for it.</summary>
    internal sealed class Sounds : SoundOutput
    {
        readonly SynchronizationContext ui =
            SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");
        object? playing;

        public event Action<bool>? OutputChanged { add { } remove { } }

        public void Play(SoundClip clip, Action started, Action<string?> ended)
        {
            var mine = playing = new();
            log.Info($"a sound of {clip.Seconds:0.#} s");
            ui.Post(_ =>
            {
                if (playing != mine) return;
                started();
                ended(null);
            }, null);
        }

        public void Stop() => playing = null;
    }

    internal sealed class Notifications : NotificationPosting
    {
        public NotificationState State => new(NotificationPermission.Allowed, TimeSensitive.On);

        public void Add(NotificationRequest request, Action<NotificationError?> done)
        {
            var (what, at) = (request.Content, request.At is { } later ? $" at {Clock.Time(later)}" : "");
            log.Info($"{request.Id}{at}: {what.Title} | {what.Body} ({what.Level})");
            done(null);
        }

        public void RemoveDelivered(params IReadOnlyList<string> ids) { }
        public void RemoveScheduled(params IReadOnlyList<string> ids) { }
    }
}
#endif
