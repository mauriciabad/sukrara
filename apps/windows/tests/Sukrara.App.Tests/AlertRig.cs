// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Xml.Linq;
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>Windows as far as notifications go, without a real one: what is on screen and in the list, what waits for its
/// time, and the person's clicks, read back from the very XML Windows would get.</summary>
sealed class FakeCenter(TimeSource? clock = null) : NotificationPosting
{
    static readonly AlertText words = new(AppLanguage.En);
    static readonly Dictionary<string, NotificationCategory> categories =
        Notifier.Categories(words).ToDictionary(c => c.Id);

    /// <summary>Every post, in order.</summary>
    public List<NotificationRequest> Added { get; } = [];
    /// <summary>Every id taken away, in order.</summary>
    public List<string> Removed { get; } = [];
    /// <summary>What shows now, by id: on screen or in the list.</summary>
    public Dictionary<string, NotificationRequest> Up { get; } = [];
    /// <summary>What waits for its time.</summary>
    public Dictionary<string, NotificationRequest> Scheduled { get; } = [];
    /// <summary>What came at its time by itself: Windows does this also with Sukrara dead.</summary>
    public List<NotificationRequest> CameByItself { get; } = [];
    /// <summary>What Windows dropped at its time without a word: it had never shown one of this app before (seen on
    /// Windows 11 build 26300, see <see cref="LastWord"/>).</summary>
    public List<NotificationRequest> Dropped { get; } = [];
    bool everShown;
    public NotificationState State { get; set; } = new(NotificationPermission.Allowed, TimeSensitive.On);
    /// <summary>How many of the next posts Windows refuses.</summary>
    public int Refuse { get; set; }
    /// <summary>The answers to give later, by hand; null = each comes at once.</summary>
    public List<Action<NotificationError?>>? Later { get; init; }
    /// <summary>A post took its place (its content and whether it was up before under that id).</summary>
    public event Action<NotificationRequest>? Posted;
    public event Action<string>? Gone;

    /// <summary>Whoever watched it is gone: another timeline begins.</summary>
    public void Forget() => (Posted, Gone) = (null, null);

    public static readonly NotificationError Refusal = new("COMException", unchecked((int)0x803E0111));

    public void Add(NotificationRequest request, Action<NotificationError?> done)
    {
        Added.Add(request);
        // what Windows couldn't read would be refused there and never seen here
        _ = Xml(request);
        if (Later != null)
        {
            Later.Add(done);
            return;
        }
        if (Refuse > 0)
        {
            Refuse--;
            done(Refusal);
            return;
        }
        if (request.At != null) Scheduled[request.Id] = request;
        else
        {
            everShown = true;
            Up[request.Id] = request;
            Posted?.Invoke(request);
        }
        done(null);
    }

    public static XElement Xml(NotificationRequest request) => XElement.Parse(ToastXml.Of(
        request, categories.GetValueOrDefault(request.Content.Category), words,
        request.Content.Picture == null ? null : @"C:\Sukrara\1.png"));

    public void RemoveDelivered(params IReadOnlyList<string> ids)
    {
        foreach (var id in ids)
        {
            Removed.Add(id);
            Up.Remove(id);
            Gone?.Invoke(id);
        }
    }

    public void RemoveScheduled(params IReadOnlyList<string> ids)
    {
        foreach (var id in ids) Scheduled.Remove(id);
    }

    /// <summary>The time has come to <paramref name="clock"/>'s now: Windows shows what was waiting.</summary>
    public void Pass()
    {
        var now = (clock ?? throw new InvalidOperationException("no clock")).Now;
        foreach (var r in Scheduled.Values.Where(r => r.At <= now).ToList())
        {
            Scheduled.Remove(r.Id);
            if (!everShown)
            {
                Dropped.Add(r);
                continue;
            }
            Up[r.Id] = r;
            CameByItself.Add(r);
        }
    }

    /// <summary>The person chooses the button <paramref name="action"/> of what shows under <paramref name="id"/>
    /// (<paramref name="choice"/> in its list), clicks on it (<c>Default</c>) or closes it (<c>Dismiss</c>). Windows takes
    /// it away and hands back the text in the XML. Null: it has no such button.</summary>
    public NotificationResponse? Answer(string id, string action, string? choice = null)
    {
        if (Up.GetValueOrDefault(id) is not { } request) return null;
        var toast = Xml(request);
        if (action == NotificationResponse.Dismiss)
        {
            // its × is Windows' own: the center says so for the categories that want to hear it
            Up.Remove(id);
            return categories.GetValueOrDefault(request.Content.Category)?.Dismissal == false ? null
                : new(id, action, request.Content.UserInfo);
        }
        var arguments = action == NotificationResponse.Default
            ? toast.Attribute("launch")!.Value
            : toast.Descendants("action").Select(a => a.Attribute("arguments")!.Value)
                .FirstOrDefault(a => NotificationResponse.Of(a, new Dictionary<string, string>())?.ActionID == action);
        if (arguments == null) return null;
        Up.Remove(id);
        var inputs = toast.Descendants("input").ToDictionary(
            i => i.Attribute("id")!.Value, i => choice ?? i.Attribute("defaultInput")!.Value);
        return NotificationResponse.Of(arguments, inputs);
    }
}

/// <summary>Sukrara's own sounds, without a sound: what plays for which notification now, and every ring.</summary>
sealed class FakePlayer : AlertPlaying
{
    public sealed record Ring(string Id, string Sound, bool UntilAnswered, Action<string> Failed, Action Heard);

    /// <summary>Every ring, in order.</summary>
    public List<Ring> Rings { get; } = [];
    /// <summary>What sounds again and again now.</summary>
    public Dictionary<string, Ring> Going { get; } = [];
    public List<string> Stopped { get; } = [];
    /// <summary>Why the next ones fail at once; null = they play.</summary>
    public string? Fails { get; set; }
    /// <summary>A sound takes a moment to start, as a real one does: it is heard once <see cref="Ring.Heard"/> says
    /// so.</summary>
    public bool Later { get; set; }

    public void Play(
        string id, string sound, bool untilAnswered, AlertTurn turn, Action<Unplayed> unplayed, Action heard)
    {
        void failed(string why) => unplayed(new(why, Told: false));
        var ring = new Ring(id, sound, untilAnswered, failed, heard);
        if (Fails is { } why)
        {
            failed(why);
            return;
        }
        Rings.Add(ring);
        if (untilAnswered) Going[id] = ring;
        if (!Later) heard();
    }

    public void Stop(string id)
    {
        Stopped.Add(id);
        Going.Remove(id);
    }

    public event Action? OutputFound;
    public void FindsOutput() => OutputFound?.Invoke();
}

/// <summary>Speakers that answer when the test says so.</summary>
sealed class Speakers : SoundOutput
{
    public List<double> Played { get; } = [];
    public int Stops { get; private set; }
    public Action? Started { get; private set; }
    public Action<string?>? Ended { get; private set; }
    public Exception? Throws { get; set; }
    /// <summary>False: there are none.</summary>
    public bool Plays { get; set; } = true;
    public event Action<bool>? OutputChanged;

    public void Play(SoundClip clip, Action started, Action<string?> ended)
    {
        if (Throws is { } e) throw e;
        if (!Plays)
        {
            ended("no speakers or headphones");
            return;
        }
        Played.Add(clip.Seconds);
        (Started, Ended) = (started, ended);
    }

    public void Stop()
    {
        Stops++;
        (Started, Ended) = (null, null);
    }

    public void ChangeOutput() => OutputChanged?.Invoke(Plays);
}

/// <summary>What the alerts keep, in memory, through the same text as the file's.</summary>
sealed class MemoryAlertStore : AlertStateStoring
{
    byte[]? saved;

    public AlertState? State
    {
        get => saved == null ? null : AlertJson.Decode<AlertState>(saved)
            ?? throw new InvalidOperationException("the saved state can't be read back");
        set => saved = value == null ? null : AlertJson.Encode(value);
    }

    public AlertState? Load() => State;
    public void Save(AlertState state) => State = state;
}

/// <summary>The alerts' timer: when it was last set for.</summary>
sealed class RecordingWake : WakeScheduling
{
    public DateTimeOffset? At { get; private set; }
    public void Schedule(DateTimeOffset? at, Action fire) => At = at;
}

/// <summary>One PC's whole alerts over the fakes: the controller, the notifier, the answers' way back and the notice for a
/// stopped Sukrara, all the real ones. What outlives the process (Windows, the saved state) stays when it is opened
/// again.</summary>
sealed class AlertRig
{
    public readonly TimeSource Clock;
    public readonly FakeCenter Center;
    public readonly FakePlayer Player = new();
    public readonly MemoryAlertStore Store = new();
    public readonly RecordingWake Wake = new();
    /// <summary>The event log's lines.</summary>
    public readonly List<string> Lines = [];
    /// <summary>A line as it is written.</summary>
    public event Action<string>? Logged;
    readonly Func<TimeZoneInfo>? zone;
    readonly bool wearersOwn;
    readonly Action<double, Action> later;

    public AlertController Alerts { get; private set; } = null!;
    public Notifier Notifier { get; private set; } = null!;
    public NotificationResponder Responder { get; private set; } = null!;
    /// <summary>What a click on a notification opened.</summary>
    public int PanelsOpened { get; private set; }

    /// <param name="later">What to do with the notice's short wait; null = it is over at once.</param>
    public AlertRig(
        TimeSource clock, AlertSettings? settings = null, Func<TimeZoneInfo>? zone = null, bool wearersOwn = false,
        Action<double, Action>? later = null)
    {
        this.later = later ?? ((_, body) => body());
        (Clock, Center, this.zone, this.wearersOwn) = (clock, new FakeCenter(clock), zone, wearersOwn);
        Open(settings ?? new());
    }

    /// <summary>Sukrara starts, over what Windows and the disk still have.</summary>
    public void Open(AlertSettings settings)
    {
        // the process that ended took its sounds along
        Player.Going.Clear();
        AlertController? alerts = null;
        var words = new AlertText(AppLanguage.En);
        Notifier = new Notifier(
            Center, Player, () => alerts?.RingSettings ?? settings, words, Clock, zone: zone)
        {
            EventLog = line =>
            {
                Lines.Add(line);
                Logged?.Invoke(line);
            },
        };
        Alerts = alerts = new AlertController(
            settings, Clock, Store, Notifier, Wake, new LastWord(Center, Clock, words, later), zone, wearersOwn);
        Responder = new NotificationResponder
        {
            Notifier = Notifier,
            Ask = alerts.Perform,
            Settings = () => alerts.Settings,
            OpenPanel = () => PanelsOpened++,
        };
    }

    /// <summary>The person answers on the notification; false = there is no such one or no such button.</summary>
    public bool Answers(string id, string action, string? choice = null)
    {
        if (Center.Answer(id, action, choice) is not { } answer) return false;
        Responder.Respond(answer);
        return true;
    }
}
