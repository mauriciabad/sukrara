// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.ComponentModel;
using System.Diagnostics;
using System.IO.MemoryMappedFiles;
using System.Security.Cryptography;
using System.Text;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>One Sukrara at a time per person and data folder: two would ring twice for the same low. A second launch
/// asks the running one to open its window, and leaves once that one has answered from its UI thread. One that doesn't
/// answer may not alert either, so the person is asked whether to end it and open anew; one that is quitting is waited
/// for. A dev run has its own folder, so it runs beside the installed app.
/// <para>The website's version and the Microsoft Store's are one Sukrara here, though each has its own data: what holds the mutex
/// watches, so there are never two, nor none because each counts on the other. Opened by hand, the one that isn't running asks
/// whether it is to be the one from now on. Where both start with Windows, the one that was used last stays, without asking, if it has a
/// source.
/// Either way the other one quits in order and starts with Windows no more.</para>
/// <para>The first versions of the website know nothing of another one: they hear no wish for their place, and are closed as from
/// their own menu. They go on starting with Windows.</para></summary>
sealed class SingleInstance : IDisposable
{
    /// <summary>How long (s) a second launch waits for the running Sukrara: to answer; to come up, when it was only
    /// just opened (a slow PC at sign-in is no hang); to end, when it is quitting.</summary>
    internal readonly record struct Patience(double Answer, double Starting, double Quitting);

    static readonly Patience usual = new(Answer: 5, Starting: 60, Quitting: 30);
    /// <summary>A launch, to the one that runs: which version it is, whether Windows started it because the person signed in, when
    /// that version last ran, and what asks whether it is to take the other version's place from now on: nobody at a sign-in, and
    /// while the other one still watches. It is told whether the other one then starts with Windows no more; false = that one is a
    /// version that doesn't know how.</summary>
    internal sealed record Newcomer(
        Distribution Version, bool AtSignIn = false, DateTimeOffset LastUsed = default, Func<bool, bool>? TakesOver = null)
    {
        /// <summary>It has a source that should bring readings (<see cref="OtherVersion.IsSetUp"/>): without one it takes nobody's place
        /// at a sign-in, or nobody would alert.</summary>
        public bool IsSetUp { get; init; } = true;
        /// <summary>It has all that the other version has. For 0.1.4 alone, which takes the time of use in <see cref="Is.LastUsed"/> for that, and
        /// else asks before weeks of its own are replaced. Since then each keeps it with its data (<see cref="OtherVersion.HasAllOfThis"/>).</summary>
        public bool HasItAll { get; init; }
        /// <summary>Whether Windows starts a version that can't say so itself.</summary>
        public Func<bool>? StartsWithWindows { get; init; }
        /// <summary>Closes the version that runs as this process, as its own menu does.</summary>
        public Action<int> Close { get; init; } = TrayIcon.Close;
    }

    /// <summary>How long (ms) one that was ended may take to let go.</summary>
    const int Ending = 10_000;
    /// <summary>How long (ms) an answer has to hold: a busy Sukrara hears the launch first, and only then that the person
    /// quit it before.</summary>
    const int Holding = 1000;

    /// <summary>Whoever has it is the Sukrara that runs.</summary>
    readonly Mutex mutex;
    /// <summary>Whoever has it speaks to the running one, and to the person: never two messages.</summary>
    readonly Mutex asking;
    /// <summary>A launch asks for the window; the running one has heard it.</summary>
    readonly EventWaitHandle asked, heard;
    /// <summary>What the running one says of itself: it can answer, it is quitting, it is quitting for an update that
    /// opens it again.</summary>
    readonly EventWaitHandle ready, quitting, updating;
    /// <summary>The other version is told to give its place up.</summary>
    readonly EventWaitHandle giveUp;
    /// <summary>Which process it is: its number, and when it started; its version, 0.1.4's word for when it was last used
    /// (<see cref="Newcomer.HasItAll"/>), whether it started with Windows once it gives up its place, and when it was last used before this run,
    /// or chosen in it. The first versions of the website write only the first two
    /// (<see cref="Said"/>).</summary>
    readonly MemoryMappedFile who;
    /// <summary>The link the asking launch was to open: its length in bytes, then UTF-8. It goes as soon as it is read, for
    /// an invite has a key in it.</summary>
    readonly MemoryMappedFile link;
    internal const int LongestLink = 8 * 1024;
    readonly Newcomer me;
    bool mine;
    readonly List<RegisteredWaitHandle> waiting = [];

    /// <summary>This one took the other version's place, which started with Windows until now (true) or didn't; null = it took
    /// nobody's.</summary>
    public bool? TookOver { get; private set; }

    /// <summary>The person chose this one: it is the one used last, whatever starts after it.</summary>
    public void IsUsedNow() => Write(Is.Used, DateTimeOffset.UtcNow.UtcTicks);

    /// <summary>What the other version had came over (<see cref="Newcomer.HasItAll"/>).</summary>
    public void HasItAll() => Write(Is.LastUsed, DateTimeOffset.UtcNow.UtcTicks);

    /// <summary>What the Sukrara of <paramref name="data"/> is known by on this PC: its folder decides.</summary>
    internal static string NameOf(DataScope data)
    {
        var folder = Encoding.UTF8.GetBytes(data.Claim.ToUpperInvariant());
        return $"{data.SecretsService}.{Convert.ToHexString(SHA256.HashData(folder))[..16]}";
    }

    SingleInstance(DataScope data, Newcomer me)
    {
        this.me = me;
        // per session (Local\): each person signed in to the PC has their own
        var name = $@"Local\{NameOf(data)}";
        EventWaitHandle Said(string what, EventResetMode mode) => new(false, mode, $"{name}.{what}");
        mutex = new Mutex(false, name);
        asking = new Mutex(false, name + ".asking");
        (asked, heard) = (Said("open", EventResetMode.AutoReset), Said("heard", EventResetMode.AutoReset));
        ready = Said("ready", EventResetMode.ManualReset);
        quitting = Said("quitting", EventResetMode.ManualReset);
        updating = Said("updating", EventResetMode.ManualReset);
        giveUp = Said("give-up", EventResetMode.AutoReset);
        who = MemoryMappedFile.CreateOrOpen(name + ".who", (int)Is.All * sizeof(long));
        link = MemoryMappedFile.CreateOrOpen(name + ".link", sizeof(int) + LongestLink);
    }

    /// <summary>The claim, or null when there is nothing for this launch to do: another Sukrara runs and has heard it,
    /// or the person left it as it is.</summary>
    /// <param name="data">Whose data.</param>
    /// <param name="endIt">Asks the person whether to end the one that doesn't answer.</param>
    /// <param name="link">What this launch is to open: the running one opens it instead; null = its window.</param>
    /// <param name="patience">How long it is waited for.</param>
    /// <param name="end">Ends that process, with the programs of its own.</param>
    /// <param name="me">Which version this launch is; null = the website's, by hand.</param>
    /// <exception cref="LaunchException">It doesn't answer and Windows doesn't end it.</exception>
    public static SingleInstance? Claim(
        DataScope data, Func<bool> endIt, string? link = null, Patience? patience = null, Action<Process>? end = null,
        Newcomer? me = null)
    {
        var claim = new SingleInstance(data, me ?? new(Distribution.Github));
        try
        {
            if (claim.Take(0) || claim.TakeOver(link, endIt, patience ?? usual, end ?? WholeProgram.End)) return claim;
        }
        catch (LaunchException)
        {
            claim.Dispose();
            throw;
        }
        claim.Dispose();
        return null;
    }

    /// <summary>Is the Sukrara that runs from now on, if nobody else is within <paramref name="ms"/>.</summary>
    bool Take(int ms)
    {
        mine = Has(mutex, ms);
        if (!mine) return false;
        // what the last one said of itself isn't this one's
        foreach (var said in (EventWaitHandle[])[asked, heard, ready, quitting, updating, giveUp]) said.Reset();
        if (TookOver != null)
            TookOver = knowsOfTwo ? Said(Is.StartedWithWindows) != 0 : me.StartsWithWindows?.Invoke() == true;
        using var process = Process.GetCurrentProcess();
        Write(Is.Id, process.Id);
        Write(Is.Started, process.StartTime.ToFileTimeUtc());
        Write(Is.Version, (long)me.Version);
        Write(Is.LastUsed, me.HasItAll ? me.LastUsed.UtcTicks : 0);
        Write(Is.StartedWithWindows, 0);
        Write(Is.SaidBy, Read(Is.Started));
        Write(Is.Used, me.LastUsed.UtcTicks);
        Write(Is.SaidMoreBy, Read(Is.Started));
        return true;
    }

    /// <summary>The numbers in <see cref="who"/>, in their places.</summary>
    enum Is { Id, Started, Version, LastUsed, StartedWithWindows, SaidBy, Used, SaidMoreBy, All }

    /// <summary>The one whose place is taken knows that there are two versions.</summary>
    bool knowsOfTwo;

    /// <summary>The one that runs wrote more than its first two numbers. The rest may be another's, from before it.</summary>
    bool KnowsOfTwo => Read(Is.SaidBy) == Read(Is.Started);

    /// <summary>0 = it didn't say: the website's, and nobody knows when it was used.</summary>
    long Said(Is what) => KnowsOfTwo ? Read(what) : 0;

    /// <summary>When the one that runs was last used, or chosen since it started.</summary>
    long ItsLastUse => Read(Is.SaidMoreBy) == Read(Is.Started) ? Read(Is.Used) : Said(Is.LastUsed);

    /// <summary>The one that runs is the other version.</summary>
    bool IsTheOther => Said(Is.Version) != (long)me.Version;

    /// <summary>Nobody opened this one, and it takes the other version's place all the same.</summary>
    bool TakesItUnasked => IsTheOther && me.IsSetUp && me.LastUsed.UtcTicks > ItsLastUse;

    long Read(Is what)
    {
        using var view = who.CreateViewAccessor();
        return view.ReadInt64((int)what * sizeof(long));
    }

    void Write(Is what, long value)
    {
        using var view = who.CreateViewAccessor();
        view.Write((int)what * sizeof(long), value);
    }

    static bool Has(Mutex mutex, int ms)
    {
        try { return mutex.WaitOne(ms); }
        catch (AbandonedMutexException) { return true; } // whoever had it was ended from outside: it is ours now
    }

    /// <summary>Speaks to the running one; true = it is gone, and this one is it now.</summary>
    bool TakeOver(string? opens, Func<bool> endIt, Patience patience, Action<Process> end)
    {
        // nobody asked for a window
        if (me.AtSignIn && !TakesItUnasked) return false;
        // two launches at once: the other one is already asking, and this one has nothing to add, unless it has a link: that one
        // waits for its turn, however long a Sukrara that is still starting takes, or an invite would be lost without a word
        if (!Has(asking, opens is null ? (int)(patience.Answer * 1000) : Timeout.Infinite)) return false;
        try
        {
            // while this one waited for its turn, another start of its version may have taken the place
            if (me.AtSignIn && !TakesItUnasked) return false;
            heard.Reset(); // an answer that came too late for the last one who asked
            knowsOfTwo = KnowsOfTwo;
            if (IsTheOther && opens is null
                && (me.AtSignIn || me.TakesOver?.Invoke(knowsOfTwo) == true))
            {
                TookOver = false; // until it has gone, which then says it
                if (knowsOfTwo) giveUp.Set();
                else me.Close((int)Read(Is.Id));
            }
            else
            {
                HandOver(opens);
                // the person started this one, so only this one may let the other come to the front
                Native.AllowSetForegroundWindow((uint)Read(Is.Id));
                asked.Set();
            }
            var (state, since) = (State(patience), Environment.TickCount64);
            long? answered = null;
            while (true)
            {
                if (Take(50)) return true;
                if (updating.WaitOne(0)) return false;
                if (heard.WaitOne(0)) answered ??= Environment.TickCount64;
                if (answered is { } at && !quitting.WaitOne(0))
                {
                    if (Environment.TickCount64 - at >= Holding) return false;
                    continue;
                }
                if (State(patience) is var now && now != state) (state, since) = (now, Environment.TickCount64);
                if (Environment.TickCount64 - since < state * 1000) continue;
                if (!endIt()) return false;
                // it may have come back, or gone, while the person read
                if (Take(0)) return true;
                if (heard.WaitOne(0))
                {
                    answered = Environment.TickCount64;
                    continue;
                }
                if (EndRunning(end) && Take(Ending)) return true;
                throw new LaunchException(new LaunchError.CannotEndTheOther());
            }
        }
        finally
        {
            // unheard until now, it must not be heard later: this launch is gone then
            if (!mine) giveUp.Reset();
            asking.ReleaseMutex();
        }
    }

    /// <summary>How long (s) the running one may take, by what it says of itself.</summary>
    double State(Patience patience) =>
        quitting.WaitOne(0) ? patience.Quitting : ready.WaitOne(0) ? patience.Answer : patience.Starting;

    /// <summary>For the running one to open once it hears this launch.</summary>
    void HandOver(string? opens)
    {
        var text = Encoding.UTF8.GetBytes(opens ?? "");
        // no link of ours is so long: whatever it is, only the window opens
        if (text.Length > LongestLink) text = [];
        using var view = link.CreateViewAccessor();
        view.WriteArray(sizeof(int), text, 0, text.Length);
        view.Write(0, text.Length);
    }

    /// <summary>What the asking launch handed over, once; null = nothing.</summary>
    string? HandedOver()
    {
        using var view = link.CreateViewAccessor();
        var text = new byte[Math.Clamp(view.ReadInt32(0), 0, LongestLink)];
        view.ReadArray(sizeof(int), text, 0, text.Length);
        view.Write(0, 0);
        view.WriteArray(sizeof(int), new byte[text.Length], 0, text.Length);
        return text.Length == 0 ? null : Encoding.UTF8.GetString(text);
    }

    /// <summary>false = Windows didn't let it.</summary>
    bool EndRunning(Action<Process> end)
    {
        var (id, started) = (Read(Is.Id), Read(Is.Started));
        try
        {
            using var process = Process.GetProcessById((int)id);
            // its number may be another program's by now: that one isn't ours to end
            if (process.StartTime.ToFileTimeUtc() == started) end(process);
            return true;
        }
        catch (Exception e) when (e is ArgumentException or InvalidOperationException) { return true; } // it has ended
        catch (Win32Exception) { return false; }
    }

    /// <summary>From now on each launch that asks is answered.</summary>
    /// <param name="post">Runs something on the UI thread: from there it is answered, so an answer means that thread
    /// lives.</param>
    /// <param name="open">Opens the link it was started with, or the window without one; there too.</param>
    /// <param name="startsNoMore">The other version is the person's from now on: this one starts with Windows no more, and says
    /// whether it did; there too.</param>
    /// <param name="quit">Quits it then, in order.</param>
    public void WhenAsked(
        Action<Action> post, Action<string?> open, Func<bool>? startsNoMore = null, Action? quit = null)
    {
        void Answer()
        {
            // on its way out: whoever asks waits for the end and starts
            if (quitting.WaitOne(0) || updating.WaitOne(0)) return;
            var opens = HandedOver();
            heard.Set();
            open(opens);
        }
        void GiveUp()
        {
            // whoever wanted the place has left again: without this one nobody would watch
            if (Has(asking, 0))
            {
                asking.ReleaseMutex();
                return;
            }
            Write(Is.StartedWithWindows, startsNoMore?.Invoke() == true ? 1 : 0);
            quit?.Invoke();
        }
        void On(EventWaitHandle said, Action then) => waiting.Add(ThreadPool.RegisterWaitForSingleObject(
            said, (_, _) => post(then), null, Timeout.Infinite, false));
        On(asked, Answer);
        On(giveUp, GiveUp);
        ready.Set();
    }

    /// <summary>This Sukrara is quitting: a launch from now on waits for its end and starts, or leaves at once when an
    /// update <paramref name="opensAgain"/>.</summary>
    public void Quits(bool opensAgain) => (opensAgain ? updating : quitting).Set();

    public void Dispose()
    {
        foreach (var wait in waiting) wait.Unregister(null);
        if (mine) mutex.ReleaseMutex();
        IDisposable[] all = [mutex, asking, asked, heard, ready, quitting, updating, giveUp, who, link];
        foreach (var held in all) held.Dispose();
    }
}
