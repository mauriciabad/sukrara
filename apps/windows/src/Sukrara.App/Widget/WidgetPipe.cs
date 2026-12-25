// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Diagnostics;
using System.IO.Pipes;
using System.Runtime.CompilerServices;
using System.Text;
using System.Threading.Channels;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>The way from the running Sukrara to its widgets' program, a pipe of this PC: a line of JSON for each
/// <see cref="WidgetSnapshot"/>, only from Sukrara. Instead of the file the Mac writes: nothing of the glucose is on the disk for
/// it, and when Sukrara ends, in whatever way, the pipe breaks and the widgets know at once.</summary>
static class WidgetPipe
{
    /// <summary>How long (s) to wait for a Sukrara that may be running, and how long until it is looked for again.</summary>
    static readonly TimeSpan patience = TimeSpan.FromMilliseconds(300), pause = TimeSpan.FromSeconds(1);

    /// <summary>One per person signed in to the PC and folder of data, as <see cref="SingleInstance"/>.</summary>
    public static string Name(DataScope data)
    {
        using var me = Process.GetCurrentProcess();
        return $"{SingleInstance.NameOf(data)}.widgets.{me.SessionId}";
    }

    // MARK: Sukrara's end

    /// <summary>Waits for the widgets' program and gives it what <paramref name="listener"/> says, until
    /// <paramref name="stop"/>.</summary>
    /// <param name="listener">Someone listens from now on, until its token is cancelled: what is written into the channel is
    /// told.</param>
    public static async Task Serve(
        string name, Action<Channel<WidgetSnapshot>, CancellationToken> listener, CancellationToken stop)
    {
        while (true)
        {
            var pipe = new NamedPipeServerStream(
                name, PipeDirection.InOut, NamedPipeServerStream.MaxAllowedServerInstances, PipeTransmissionMode.Byte,
                PipeOptions.Asynchronous | PipeOptions.CurrentUserOnly);
            try { await pipe.WaitForConnectionAsync(stop).ConfigureAwait(false); }
            catch
            {
                await pipe.DisposeAsync().ConfigureAwait(false);
                throw;
            }
            _ = Tell(pipe, listener, stop);
        }
    }

    static async Task Tell(
        NamedPipeServerStream pipe, Action<Channel<WidgetSnapshot>, CancellationToken> listener, CancellationToken stop)
    {
        await using var _ = pipe.ConfigureAwait(false);
        using var gone = CancellationTokenSource.CreateLinkedTokenSource(stop);
        try
        {
            // only the newest counts: a widget that reads slowly holds up nobody
            var channel = Channel.CreateBounded<WidgetSnapshot>(
                new BoundedChannelOptions(1) { FullMode = BoundedChannelFullMode.DropOldest });
            listener(channel, gone.Token);
            // it never says anything: this ends when it closes its end
            var left = pipe.ReadAsync(new byte[1], gone.Token).AsTask().ContinueWith(
                _ => gone.Cancel(), CancellationToken.None, TaskContinuationOptions.ExecuteSynchronously, TaskScheduler.Default);
            await foreach (var snapshot in channel.Reader.ReadAllAsync(gone.Token).ConfigureAwait(false))
            {
                await pipe.WriteAsync(Encoding.UTF8.GetBytes(snapshot.Encoded() + "\n"), gone.Token).ConfigureAwait(false);
                await pipe.FlushAsync(gone.Token).ConfigureAwait(false);
            }
            await left.ConfigureAwait(false);
        }
        catch (Exception e) when (e is OperationCanceledException or IOException) { } // the board is closed
        finally { await gone.CancelAsync().ConfigureAwait(false); }
    }

    // MARK: the widgets' end

    /// <summary>What Sukrara tells, from now on; null = no Sukrara runs (it is looked for again), or it speaks another format.
    /// </summary>
    public static async IAsyncEnumerable<WidgetSnapshot?> Listen(string name, [EnumeratorCancellation] CancellationToken stop = default)
    {
        while (true)
        {
            using (var pipe = new NamedPipeClientStream(
                ".", name, PipeDirection.InOut, PipeOptions.Asynchronous | PipeOptions.CurrentUserOnly))
            {
                if (await Connected(pipe, stop).ConfigureAwait(false))
                {
                    using var lines = new StreamReader(pipe, Encoding.UTF8);
                    while (await Line(lines, stop).ConfigureAwait(false) is { } line) yield return WidgetSnapshot.Decode(line);
                }
            }
            yield return null;
            await Task.Delay(pause, stop).ConfigureAwait(false);
        }
    }

    static async Task<bool> Connected(NamedPipeClientStream pipe, CancellationToken stop)
    {
        try
        {
            await pipe.ConnectAsync(patience, stop).ConfigureAwait(false);
            return true;
        }
        // another person's pipe of that name isn't Sukrara
        catch (Exception e) when (e is TimeoutException or IOException or UnauthorizedAccessException) { return false; }
    }

    static async Task<string?> Line(StreamReader lines, CancellationToken stop)
    {
        try { return await lines.ReadLineAsync(stop).ConfigureAwait(false); }
        catch (IOException) { return null; }
    }
}
