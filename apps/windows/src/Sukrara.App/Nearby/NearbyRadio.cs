// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>What the radio tells the logic (docs/67). A phone goes by <c>Phone</c>, the address it has now: Android changes
/// it, so it names a connection and nobody.</summary>
abstract record NearbyEvent
{
    NearbyEvent() { }

    /// <summary>There is no phone now, and why.</summary>
    public sealed record State(NearbyState Now) : NearbyEvent;

    /// <summary>Connected and listening. Nobody knows yet whose phone it is: that is the logic's to find out.</summary>
    /// <param name="Mtu">The ATT MTU: a frame may have <c>min(Mtu − 3, 512)</c> bytes.</param>
    public sealed record Open(string Phone, int Mtu) : NearbyEvent;

    /// <summary>The connection is over. What was still to be written is lost, with no word of each.</summary>
    public sealed record Closed(string Phone) : NearbyEvent;

    /// <summary>A frame of the phone's, as it came.</summary>
    public sealed record Frame(string Phone, byte[] Bytes) : NearbyEvent;

    /// <summary>The oldest frame not answered yet reached the phone, or didn't.</summary>
    public sealed record Wrote(string Phone, bool Ok) : NearbyEvent;
}

/// <summary>What Windows says of Bluetooth.</summary>
enum NearbyState
{
    /// <summary>Phones are looked for.</summary>
    [Raw("searching")] Searching,
    /// <summary>The person can turn it on; following goes on over the internet.</summary>
    [Raw("off")] Off,
    /// <summary>Windows doesn't let Sukrara use it (Settings › Privacy &amp; security).</summary>
    [Raw("refused")] Refused,
    /// <summary>This PC has none that finds phones.</summary>
    [Raw("missing")] Missing,
}

/// <summary>A phone that offers the share link now.</summary>
/// <param name="RandomAddress">The phone made the address up; null = not known.</param>
readonly record struct NearbyPhone(string Id, ulong Address, bool? RandomAddress);

/// <summary>The PC's Bluetooth, as far as the share link needs it (<see cref="WindowsBluetooth"/>; tests fake it).
/// Everything is called and answers on the UI thread.</summary>
interface BluetoothPhones
{
    /// <summary>null = it is on and usable.</summary>
    Task<NearbyState?> WhyNot(CancellationToken stop);

    /// <summary>It was turned on or off.</summary>
    event Action? Changed;

    /// <summary>Looks for phones with the share link until it is disposed.</summary>
    /// <param name="found">Again and again for each, while it is near.</param>
    /// <param name="ended">Windows stopped looking by itself: why.</param>
    IDisposable Look(Action<NearbyPhone> found, Action<string> ended);

    /// <summary>Connects and listens. null = it is no share link after all.</summary>
    /// <param name="received">Each frame, also one that comes before this returns.</param>
    /// <param name="closed">The phone is gone.</param>
    Task<NearbyConnection?> Connect(
        NearbyPhone phone, Action<byte[]> received, Action closed, CancellationToken stop);
}

/// <summary>A phone that is connected; disposing it leaves it.</summary>
interface NearbyConnection : IDisposable
{
    int Mtu { get; }

    /// <summary>Writes one frame; false = the phone didn't take it.</summary>
    Task<bool> Write(byte[] frame);
}

/// <summary>The Bluetooth way to the wearer's phone: finds one, connects, and moves frames both ways (NearbyCentral.swift's
/// half that is Windows'). What a frame means, whose phone it is, when to greet it again and when to leave it are the
/// logic's.
/// <para>One phone at a time. One that doesn't connect within <see cref="ConnectsWithin"/> or isn't a share link is avoided
/// for <see cref="AvoidedFor"/>; after a disconnection it looks again <see cref="Again"/> later. Whatever goes wrong here is
/// logged and tried again: following goes on over the internet. Used on the UI thread.</para></summary>
/// <param name="tell">Hears everything, in order.</param>
sealed class NearbyRadio(
    BluetoothPhones bluetooth, Action<NearbyEvent> tell, Func<double, CancellationToken, Task>? sleep = null,
    TimeSource? clock = null)
{
    /// <summary>Seconds.</summary>
    internal const double ConnectsWithin = 25, AvoidedFor = 60, Again = 3;
    /// <summary>After an error, so that another phone gets its turn (s).</summary>
    internal const double AvoidedAfterError = 5;
    /// <summary>How often it is asked whether Bluetooth is there by now (s): one that is plugged in says nothing.</summary>
    internal const double AskedAgain = 60;

    static readonly Log log = new("nearby");
    readonly Func<double, CancellationToken, Task> sleep = sleep ?? Sleep.For;
    readonly TimeSource clock = clock ?? new SystemClock();
    readonly Dictionary<string, DateTimeOffset> avoided = [];
    MainTask? running;
    NearbyState? said;
    Link? open;

    /// <summary>The phone that is connected.</summary>
    sealed class Link(string phone, NearbyConnection connection, TaskCompletionSource closed)
    {
        public string Phone => phone;
        public NearbyConnection Connection => connection;
        /// <summary>Ends it.</summary>
        public void Close() => closed.TrySetResult();
        /// <summary>The frames on their way, one after the other: Windows takes one at a time.</summary>
        public Task Writes = Task.CompletedTask;
    }

    /// <summary>Begins to look for phones, once what was before has let go.</summary>
    public void Start()
    {
        if (running is { IsCancelled: false }) return;
        var before = running?.Done ?? Task.CompletedTask;
        running = MainActor.Start(async stop =>
        {
            await before;
            stop.ThrowIfCancellationRequested();
            said = null;
            await Run(stop);
        });
    }

    /// <summary>Leaves the phone and looks no more; it can start again.</summary>
    public Task Stop()
    {
        running?.Cancel();
        return running?.Done ?? Task.CompletedTask;
    }

    /// <summary>Leaves <paramref name="phone"/> and avoids it for <paramref name="seconds"/>. Only that one: the connection
    /// may be another phone's by now.</summary>
    public void Leave(string phone, double seconds)
    {
        Avoid(phone, seconds);
        if (open?.Phone == phone) open.Close();
    }

    /// <summary>Writes <paramref name="frame"/> to <paramref name="phone"/>, after those before it. Each is answered with
    /// <see cref="NearbyEvent.Wrote"/>, unless the connection ends first.</summary>
    public void Write(string phone, byte[] frame)
    {
        if (open is not { } link || link.Phone != phone) tell(new NearbyEvent.Wrote(phone, false));
        else link.Writes = WriteAfter(link.Writes, link, frame);
    }

    async Task WriteAfter(Task before, Link link, byte[] frame)
    {
        await before;
        if (open != link) return;
        var ok = false;
        try { ok = await link.Connection.Write(frame); }
        // Windows' own errors come as many kinds; to the logic each is a frame that didn't arrive
        catch (Exception e) { log.Error("a frame wasn't written", e); }
        if (open == link) tell(new NearbyEvent.Wrote(link.Phone, ok));
    }

    async Task Run(CancellationToken stop)
    {
        while (true)
        {
            try { await FindAndServe(stop); }
            catch (OperationCanceledException) when (stop.IsCancellationRequested) { throw; }
            // nothing of Bluetooth's may end the app, and its alerts with it
            catch (Exception e) { log.Error("Bluetooth failed; it is tried again", e); }
            await sleep(Again, stop);
        }
    }

    /// <summary>One phone, from looking for it to its going; or a wait for Bluetooth.</summary>
    async Task FindAndServe(CancellationToken stop)
    {
        using var turn = CancellationTokenSource.CreateLinkedTokenSource(stop);
        var changed = new TaskCompletionSource();
        void Change() => changed.TrySetResult();
        bluetooth.Changed += Change;
        try
        {
            if (await bluetooth.WhyNot(stop) is { } why)
            {
                Say(why);
                await Task.WhenAny(changed.Task, sleep(AskedAgain, turn.Token));
                stop.ThrowIfCancellationRequested();
                return;
            }
            Say(NearbyState.Searching);
            if (await Find(changed.Task, stop) is { } phone) await Serve(phone, changed.Task, turn);
        }
        finally
        {
            bluetooth.Changed -= Change;
            End(turn);
        }
    }

    /// <summary>Ends the waits that lost, here and now: what they hold (a scan, a connection on its way) is let go before
    /// anything else begins.</summary>
    static void End(CancellationTokenSource turn) => turn.Cancel();

    void Say(NearbyState now)
    {
        if (said == now) return;
        said = now;
        tell(new NearbyEvent.State(now));
    }

    /// <summary>The first phone that isn't avoided; null = Bluetooth changed, or Windows stopped looking.</summary>
    async Task<NearbyPhone?> Find(Task changed, CancellationToken stop)
    {
        var found = new TaskCompletionSource<NearbyPhone?>();
        using var called = stop.Register(() => found.TrySetCanceled(stop));
        using var looking = bluetooth.Look(
            phone => { if (!Avoided(phone.Id)) found.TrySetResult(phone); },
            why =>
            {
                log.Error($"Windows stopped looking for phones: {why}");
                found.TrySetResult(null);
            });
        return await Task.WhenAny(found.Task, changed) == found.Task ? await found.Task : null;
    }

    async Task Serve(NearbyPhone phone, Task changed, CancellationTokenSource turn)
    {
        var closed = new TaskCompletionSource();
        // what comes before the logic knows of the connection waits for it
        List<byte[]>? early = [];
        void Got(byte[] frame)
        {
            if (early != null) early.Add(frame);
            else if (open?.Phone == phone.Id) tell(new NearbyEvent.Frame(phone.Id, frame));
        }

        var connecting = bluetooth.Connect(phone, Got, () => closed.TrySetResult(), turn.Token);
        var first = await Task.WhenAny(connecting, changed, sleep(ConnectsWithin, turn.Token));
        if (first != connecting)
        {
            _ = LeaveLate(connecting);
            turn.Token.ThrowIfCancellationRequested();
            if (first == changed) return;
            log.Info("a phone didn't connect in time: avoided for a while");
            Avoid(phone.Id, AvoidedFor);
            return;
        }
        NearbyConnection? connection;
        try { connection = await connecting; }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            Avoid(phone.Id, AvoidedAfterError);
            throw;
        }
        if (connection is null)
        {
            Avoid(phone.Id, AvoidedFor);
            return;
        }
        using (connection)
        {
            open = new Link(phone.Id, connection, closed);
            said = null; // once it goes, that phones are looked for is news again
            try
            {
                tell(new NearbyEvent.Open(phone.Id, connection.Mtu));
                var waited = early;
                early = null;
                foreach (var frame in waited) Got(frame);
                using var called = turn.Token.Register(() => closed.TrySetResult());
                await Task.WhenAny(closed.Task, changed);
            }
            finally
            {
                open = null;
                tell(new NearbyEvent.Closed(phone.Id));
            }
        }
    }

    /// <summary>A connection that comes after nobody waits for it any more is left at once: the phone has few.</summary>
    static async Task LeaveLate(Task<NearbyConnection?> connecting)
    {
        try { (await connecting)?.Dispose(); }
        catch (Exception e) { log.Info($"the late connection failed: {e.GetType().Name}"); }
    }

    void Avoid(string phone, double seconds)
    {
        foreach (var over in avoided.Where(a => a.Value <= clock.Now).Select(a => a.Key).ToList()) avoided.Remove(over);
        avoided[phone] = clock.Now.AddSeconds(seconds);
    }

    bool Avoided(string phone) => avoided.TryGetValue(phone, out var until) && clock.Now < until;
}
