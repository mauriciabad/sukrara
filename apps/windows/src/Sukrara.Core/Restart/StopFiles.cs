// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text;

namespace Sukrara.Core;

/// <summary>One crash of Sukrara for Windows, kept on this PC (<see cref="StopFiles.Crashes"/>) so that a report can
/// include it (#335 builds the report). <paramref name="Text"/> is what a person reads before sending it: the error's
/// kind, functions, versions, times. Never a glucose value, an amount, a name or a serial number: an error's own words
/// may quote one, so they stay out.</summary>
/// <param name="At">When it was last.</param>
/// <param name="First">The same crash again adds to <paramref name="Times"/> and moves <paramref name="At"/>, so a loop
/// never pushes out what came before it.</param>
/// <param name="Kind">The error and where, the same for the same fault.</param>
public sealed record CrashEntry(DateTimeOffset At, DateTimeOffset First, string Kind, string Text, int Times = 1)
{
    /// <summary><see cref="Text"/> with when it happened, as it goes into a report.</summary>
    public string Summary =>
        $"crash\nat: {Iso(At)}\n" + (Times > 1 ? $"first: {Iso(First)}\ntimes: {Times}\n" : "") + Text;

    static string Iso(DateTimeOffset t) =>
        t.UtcDateTime.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'", CultureInfo.InvariantCulture);

    /// <summary>An error as <see cref="CrashRecord.Describe"/> says it, after <paramref name="about"/>.</summary>
    internal static CrashEntry Of(DateTimeOffset at, string about, string error) =>
        new(at, at, string.Join('\n', error.Split('\n').Take(9)), about + error);
}

/// <summary>What the crash record (<see cref="CrashRecord"/>) wrote while Sukrara was ending.</summary>
/// <param name="About">The lines that say what this was: how long it was up, the app's, the PC's, the thread.</param>
/// <param name="What">The error and its functions.</param>
sealed record CrashRaw(DateTimeOffset At, string About, string What)
{
    /// <summary>How the line of the error starts.</summary>
    public const string Error = "error: ";
    const string AtLine = "at: ";

    /// <summary>null = nothing was written, or only part of its first lines.</summary>
    public static CrashRaw? Of(string raw)
    {
        var line = raw.IndexOf('\n');
        var error = raw.IndexOf('\n' + Error, StringComparison.Ordinal) + 1;
        if (error == 0 || !raw.StartsWith(AtLine, StringComparison.Ordinal)
            || !long.TryParse(raw.AsSpan()[AtLine.Length..line], NumberStyles.None, CultureInfo.InvariantCulture, out var at)
            || at > DateTimeOffset.MaxValue.ToUnixTimeSeconds())
            return null;
        return new(DateTimeOffset.FromUnixTimeSeconds(at), raw[(line + 1)..error], raw[error..].TrimEnd('\n'));
    }

    public CrashEntry Entry => CrashEntry.Of(At, About, What);
}

/// <summary>What the panel says once Sukrara is back: when it stopped and since when it works again.</summary>
public sealed record StopNews(DateTimeOffset Stopped, DateTimeOffset Back)
{
    /// <summary>From this long on (s) a reading may have come and gone unseen. Below it the first reading after the
    /// start still rings, only later.</summary>
    const double Gap = 60;
    /// <summary>How long it is news, in seconds.</summary>
    const double Kept = 24 * 3600;

    public bool IsGap => Back.TimeIntervalSince(Stopped) >= Gap;

    public bool IsNews(DateTimeOffset now) =>
        now >= Back.AddingTimeInterval(-Gap) && now.TimeIntervalSince(Back) < Kept;

    /// <summary>What there is to say at a start; null = nothing new.</summary>
    /// <param name="stop">How it ended before.</param>
    /// <param name="now">This start.</param>
    /// <param name="signedIn">When the person signed in to Windows. Closed from outside before that was the PC shutting
    /// down, or a sign-out.</param>
    public static StopNews? After(AppStop? stop, DateTimeOffset now, DateTimeOffset? signedIn)
    {
        if (stop == null || stop.First > now) return null;
        var news = new StopNews(stop.First, now);
        if (stop.IsFault) return news;
        if (stop.At < signedIn) return null;
        // End task and opened again at once: the person was there
        return news.IsGap ? news : null;
    }
}

/// <summary>The files about how Sukrara ended, in <see cref="SukraraPaths.Stops"/>. The app's start and the helper
/// write them, never at the same time. A file that can't be read or written counts as nothing: none of this may keep
/// Sukrara from starting.</summary>
public sealed class StopFiles(string directory)
{
    /// <summary>How many different crashes are kept, as on Android.</summary>
    const int Kept = 3;

    readonly Lock gate = new();

    public string Directory { get; } = directory;

    /// <summary>Where the crash record writes (<see cref="CrashRecord"/>).</summary>
    public string Raw => File("crash.txt");
    string CrashesFile => File("crashes.json");
    string SurvivedFile => File("survived.json");
    string StopFile => File("stop.json");
    string NewsFile => File("news.json");
    string File(string name) => Path.Combine(Directory, name);

    public void Prepare() =>
        StoreFiles.Attempt("no folder for how Sukrara ended", () => System.IO.Directory.CreateDirectory(Directory));

    /// <summary>The kept crashes, newest first.</summary>
    public ValueList<CrashEntry> Crashes => Read<ValueList<CrashEntry>>(CrashesFile) ?? [];

    /// <summary>Errors in work nobody waited for, which Sukrara went on after, newest first. Apart from the crashes, so
    /// one that comes back every minute never pushes a crash out.</summary>
    public ValueList<CrashEntry> Survived => Read<ValueList<CrashEntry>>(SurvivedFile) ?? [];

    public StopNews? News => Read<StopNews>(NewsFile);

    /// <summary>false = the disk took it in no way, so <see cref="Holds"/> can't tell anything of it.</summary>
    public bool Save(AppStop stop) => Write(stop, StopFile);

    public void Save(StopNews? news)
    {
        if (news != null) Write(news, NewsFile);
        else Remove(NewsFile);
    }

    /// <summary>Whether <paramref name="stop"/> is still waiting for the next start. Not any more only when the file is
    /// gone, or holds the stop of a later run: one that can't be read now (a virus scanner holds it) says nothing, and
    /// taking it for an open Sukrara would leave the person without one.</summary>
    public bool Holds(AppStop stop)
    {
        StoreIssue? issue = null;
        if (!StoreFiles.TryRead(StopFile, ref issue, out var data)) return true;
        return data != null && (StoreFiles.Decode<AppStop>(data) is not { } held || held == stop);
    }

    /// <summary>The last run didn't end in order, and no start has read it yet.</summary>
    public bool HasStop => System.IO.File.Exists(StopFile);

    /// <summary>The last stop, read once.</summary>
    public AppStop? TakeStop()
    {
        // there was none: one that is written right now is for whoever comes next, and mustn't go unread
        if (!System.IO.File.Exists(StopFile)) return null;
        var stop = Read<AppStop>(StopFile);
        Remove(StopFile);
        return stop;
    }

    /// <summary>The run that ended wrote down its crash, all of it.</summary>
    public bool HasCrash => Recorded() != null;

    CrashRaw? Recorded() =>
        StoreFiles.ReadIfPossible(Raw) is { } raw ? CrashRaw.Of(Encoding.UTF8.GetString(raw)) : null;

    /// <summary>Keeps the crash that was written, and a fault that couldn't be (one in Windows' own code, or its stack
    /// ran out).</summary>
    public void Collect(AppStop? stop, string about)
    {
        var raw = Recorded();
        Remove(Raw);
        if (raw != null) Keep(raw.Entry, CrashesFile);
        else if (stop is { IsFault: true })
            Keep(CrashEntry.Of(stop.At, about, CrashRaw.Error + stop.Reason), CrashesFile);
    }

    /// <summary>Keeps an error Sukrara goes on after (<see cref="Survived"/>).</summary>
    public void Survive(Exception error, DateTimeOffset at, string about) =>
        Keep(CrashEntry.Of(at, about, CrashRecord.Describe(error)), SurvivedFile);

    void Keep(CrashEntry entry, string file)
    {
        lock (gate)
        {
            var all = (Read<ValueList<CrashEntry>>(file) ?? []).ToList();
            var i = all.FindIndex(e => e.Kind == entry.Kind);
            if (i >= 0)
            {
                entry = entry with { First = all[i].First, Times = all[i].Times + 1 };
                all.RemoveAt(i);
            }
            Write<ValueList<CrashEntry>>([entry, .. all.Take(Kept - 1)], file);
        }
    }

    static T? Read<T>(string file) where T : class =>
        StoreFiles.ReadIfPossible(file) is { } data ? StoreFiles.Decode<T>(data) : null;

    static bool Write<T>(T value, string file)
    {
        var data = StoreFiles.Encode(value);
        // a folder that takes no temporary file beside this one still takes the file itself
        return StoreFiles.Attempt("written in place instead", () => StoreFiles.Write(data, file))
            || StoreFiles.Attempt("how Sukrara ended isn't kept", () => System.IO.File.WriteAllBytes(file, data));
    }

    static void Remove(string file) =>
        StoreFiles.Attempt("an old note of how Sukrara ended stays", () => StoreFiles.Remove(file));
}
