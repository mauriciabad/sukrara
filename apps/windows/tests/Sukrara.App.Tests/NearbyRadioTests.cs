// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>A phone that is connected, and does what the test says.</summary>
sealed class FakeConnection(Action gone) : NearbyConnection
{
    public int Mtu => 185;
    public List<byte[]> Written { get; } = [];
    public Queue<TaskCompletionSource<bool>> Answers { get; } = [];
    public bool Left { get; private set; }
    public Task<bool> Write(byte[] frame)
    {
        Written.Add(frame);
        var answer = new TaskCompletionSource<bool>();
        Answers.Enqueue(answer);
        return answer.Task;
    }
    public void Dispose()
    {
        Left = true;
        gone();
    }
}

/// <summary>A PC's Bluetooth with the phones the test puts near it.</summary>
sealed class FakeBluetooth : BluetoothPhones
{
    public NearbyState? Why { get; set; }
    public event Action? Changed;
    public Action<NearbyPhone>? Found;
    public Action<string>? Ended;
    public int Looks;
    public List<(NearbyPhone Phone, TaskCompletionSource<NearbyConnection?> Done, Action<byte[]> Received, Action Closed)>
        Asked
    { get; } = [];
    public int Held;

    public void Turn(NearbyState? why)
    {
        Why = why;
        Changed?.Invoke();
    }
    public Task<NearbyState?> WhyNot(CancellationToken stop) => Task.FromResult(Why);
    public IDisposable Look(Action<NearbyPhone> found, Action<string> ended)
    {
        (Found, Ended) = (found, ended);
        Looks++;
        return new Until(() => (Found, Ended) = (null, null));
    }
    public Task<NearbyConnection?> Connect(
        NearbyPhone phone, Action<byte[]> received, Action closed, CancellationToken stop)
    {
        var done = new TaskCompletionSource<NearbyConnection?>();
        stop.Register(() => done.TrySetCanceled(stop));
        Asked.Add((phone, done, received, closed));
        return done.Task;
    }
    public FakeConnection Answers()
    {
        Held++;
        var connection = new FakeConnection(() => Held--);
        Asked[^1].Done.SetResult(connection);
        return connection;
    }

    sealed class Until(Action end) : IDisposable { public void Dispose() => end(); }
}

/// <summary>The Bluetooth way to a phone, over phones that aren't there: which one it takes, what it moves, and that it goes
/// on looking whatever happens.</summary>
public class NearbyRadioTests
{
    static readonly NearbyPhone ana = new("0000000000A1", 0xA1, true), bea = new("0000000000B2", 0xB2, true);

    readonly FakeBluetooth bluetooth = new();
    readonly FakeClock clock = new();
    readonly List<string> told = [];
    readonly List<(double Seconds, TaskCompletionSource Over)> waits = [];

    NearbyRadio Radio() => new(bluetooth, e => told.Add(e switch
    {
        NearbyEvent.State s => $"{s.Now}",
        NearbyEvent.Open o => $"open {o.Phone[^2..]} {o.Mtu}",
        NearbyEvent.Closed c => $"closed {c.Phone[^2..]}",
        NearbyEvent.Frame f => $"frame {f.Phone[^2..]} {Convert.ToHexString(f.Bytes)}",
        NearbyEvent.Wrote w => $"wrote {w.Phone[^2..]} {w.Ok}",
        _ => throw new InvalidOperationException(),
    }), (seconds, stop) =>
    {
        var over = new TaskCompletionSource();
        stop.Register(() => over.TrySetCanceled(stop));
        waits.Add((seconds, over));
        return over.Task;
    }, clock);

    /// <summary>Everything that was started has run up to its next wait.</summary>
    static async Task Settled()
    {
        for (var i = 0; i < 20; i++) await Task.Yield();
    }

    /// <summary>The time a wait of <paramref name="seconds"/> takes goes by.</summary>
    async Task Passes(double seconds)
    {
        var (_, over) = waits.Last(w => w.Seconds == seconds && !w.Over.Task.IsCompleted);
        clock.Advance(seconds);
        over.SetResult();
        await Settled();
    }

    string[] Told()
    {
        string[] now = [.. told];
        told.Clear();
        return now;
    }

    /// <summary>Started, and connected to <paramref name="phone"/>.</summary>
    async Task<(NearbyRadio, FakeConnection)> Connected(NearbyPhone phone)
    {
        var radio = Radio();
        radio.Start();
        await Settled();
        bluetooth.Found!(phone);
        await Settled();
        var connection = bluetooth.Answers();
        await Settled();
        Assert.Equal(["Searching", $"open {phone.Id[^2..]} 185"], Told());
        return (radio, connection);
    }

    [Fact]
    public Task FramesGoBothWaysInOrder() => MainThread.Run(async () =>
    {
        var (radio, phone) = await Connected(ana);
        Assert.Null(bluetooth.Found);
        bluetooth.Asked[0].Received([1, 2]);
        radio.Write(ana.Id, [10]);
        radio.Write(ana.Id, [11]);
        await Settled();
        Assert.Equal(["frame A1 0102"], Told());
        // Windows takes one at a time
        Assert.Equal([10], Assert.Single(phone.Written));
        phone.Answers.Dequeue().SetResult(true);
        await Settled();
        phone.Answers.Dequeue().SetException(new IOException("gone"));
        await Settled();
        Assert.Equal(2, phone.Written.Count);
        Assert.Equal(["wrote A1 True", "wrote A1 False"], Told());
        // nobody's: that phone isn't connected
        radio.Write(bea.Id, [12]);
        Assert.Equal(["wrote B2 False"], Told());
        await radio.Stop();
        Assert.True(phone.Left);
        Assert.Equal(["closed A1"], Told());
    });

    /// <summary>A phone that speaks before anyone knows that it is connected is still heard, after that.</summary>
    [Fact]
    public Task WhatComesEarlyComesAfterTheConnection() => MainThread.Run(async () =>
    {
        var radio = Radio();
        radio.Start();
        await Settled();
        bluetooth.Found!(ana);
        await Settled();
        bluetooth.Asked[0].Received([7]);
        Told();
        bluetooth.Answers();
        await Settled();
        Assert.Equal(["open A1 185", "frame A1 07"], Told());
        await radio.Stop();
    });

    /// <summary>The phone goes: what was on its way to it gets no word, and it is looked for again.</summary>
    [Fact]
    public Task AfterADisconnectionItLooksAgain() => MainThread.Run(async () =>
    {
        var (radio, phone) = await Connected(ana);
        radio.Write(ana.Id, [1]);
        radio.Write(ana.Id, [2]);
        await Settled();
        bluetooth.Asked[0].Closed();
        await Settled();
        phone.Answers.Dequeue().SetResult(true);
        bluetooth.Asked[0].Received([9]);
        await Settled();
        Assert.Equal(["closed A1"], Told());
        Assert.Single(phone.Written);
        Assert.Equal((1, 0), (bluetooth.Looks, bluetooth.Held));
        await Passes(NearbyRadio.Again);
        Assert.Equal(2, bluetooth.Looks);
        Assert.Equal(["Searching"], Told());
        bluetooth.Found!(ana);
        await Settled();
        Assert.Equal(2, bluetooth.Asked.Count);
        await radio.Stop();
    });

    /// <summary>Another person's phone is left: that one, for as long as the logic says, and only while it is the one
    /// connected.</summary>
    [Fact]
    public Task ThePhoneThatIsLeftIsAvoided() => MainThread.Run(async () =>
    {
        var (radio, phone) = await Connected(bea);
        radio.Leave(ana.Id, 600);
        await Settled();
        Assert.False(phone.Left);
        radio.Leave(bea.Id, 5);
        await Settled();
        Assert.True(phone.Left);
        await Passes(NearbyRadio.Again);
        bluetooth.Found!(bea);
        bluetooth.Found!(ana);
        await Settled();
        Assert.Single(bluetooth.Asked);
        clock.Advance(3);
        bluetooth.Found!(bea);
        await Settled();
        Assert.Equal(bea, bluetooth.Asked[^1].Phone);
        await radio.Stop();
    });

    /// <summary>For no time: only this connection ends, and the same phone may come again (docs/67 <c>leave</c>).</summary>
    [Fact]
    public Task LeftForNoTimeItIsConnectedAgain() => MainThread.Run(async () =>
    {
        var (radio, phone) = await Connected(bea);
        radio.Leave(bea.Id, 0);
        await Settled();
        Assert.True(phone.Left);
        await Passes(NearbyRadio.Again);
        bluetooth.Found!(bea);
        await Settled();
        Assert.Equal(2, bluetooth.Asked.Count);
        Assert.Equal(bea, bluetooth.Asked[^1].Phone);
        await radio.Stop();
    });

    /// <summary>One that never connects, one without the share link and one that fails leave the way to another; a connection
    /// that comes too late is let go.</summary>
    [Fact]
    public Task APhoneThatDoesntAnswerIsntWaitedForForEver() => MainThread.Run(async () =>
    {
        var radio = Radio();
        radio.Start();
        await Settled();
        bluetooth.Found!(ana);
        await Settled();
        await Passes(NearbyRadio.ConnectsWithin);
        await Passes(NearbyRadio.Again);
        bluetooth.Found!(ana);
        await Settled();
        Assert.Single(bluetooth.Asked);
        bluetooth.Found!(bea);
        await Settled();
        bluetooth.Asked[^1].Done.SetResult(null);
        await Settled();
        await Passes(NearbyRadio.Again);
        bluetooth.Found!(bea);
        await Settled();
        Assert.Equal(2, bluetooth.Asked.Count);
        clock.Advance(NearbyRadio.AvoidedFor);
        bluetooth.Found!(bea);
        await Settled();
        bluetooth.Asked[^1].Done.SetException(new IOException("Unreachable"));
        await Settled();
        await Passes(NearbyRadio.Again);
        bluetooth.Found!(bea);
        bluetooth.Found!(ana);
        await Settled();
        Assert.Equal(ana, bluetooth.Asked[^1].Phone);
        Assert.Equal(["Searching"], Told());
        await radio.Stop();
        Assert.Equal(0, bluetooth.Held);
    });

    [Fact]
    public Task OffAndOnAgain() => MainThread.Run(async () =>
    {
        bluetooth.Why = NearbyState.Off;
        var radio = Radio();
        radio.Start();
        await Settled();
        Assert.Equal((0, "Off"), (bluetooth.Looks, Assert.Single(Told())));
        bluetooth.Turn(null);
        await Settled();
        await Passes(NearbyRadio.Again);
        Assert.Equal("Searching", Assert.Single(Told()));
        bluetooth.Found!(ana);
        await Settled();
        var phone = bluetooth.Answers();
        await Settled();
        bluetooth.Turn(NearbyState.Off);
        await Settled();
        Assert.True(phone.Left);
        await Passes(NearbyRadio.Again);
        Assert.Equal(["open A1 185", "closed A1", "Off"], Told());
        // one that is plugged in later says nothing: it is asked for
        bluetooth.Why = null;
        await Passes(NearbyRadio.AskedAgain);
        await Passes(NearbyRadio.Again);
        Assert.Equal(["Searching"], Told());
        // Windows stops looking by itself
        bluetooth.Ended!("RadioNotAvailable");
        await Settled();
        await Passes(NearbyRadio.Again);
        Assert.NotNull(bluetooth.Found);
        await radio.Stop();
        Assert.Null(bluetooth.Found);
        // and it can begin anew
        radio.Start();
        await Settled();
        Assert.Equal(["Searching"], Told());
        await radio.Stop();
    });

    /// <summary>A run that isn't the installed app's never listens for a phone.</summary>
    [Fact]
    public Task OnlyTheInstalledAppUsesBluetooth() => MainThread.Run(() =>
        Assert.Throws<InvalidOperationException>(() => new WindowsBluetooth(ServicesPlan.None)));
}
