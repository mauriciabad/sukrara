// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Net;
using System.Net.Sockets;
using System.Text;

namespace Sukrara.Testing;

/// <summary>A web server on this PC's loopback, on a port of its own, for what a fake can't show: what really goes over
/// a connection, silence, a cut, an answer in pieces. <c>serve</c> gets each request's head and body as text and writes
/// the whole answer, its status line too; the connection ends with it.</summary>
public sealed class LoopbackServer : IAsyncDisposable
{
    readonly TcpListener listener = new(IPAddress.Loopback, 0);
    readonly CancellationTokenSource stop = new();
    readonly Func<string, Stream, CancellationToken, Task> serve;
    readonly Func<Stream, Task<Stream>> open;
    readonly Task running;

    /// <param name="open">Turns a connection into what the request is read from (a TLS one); null = as it is.</param>
    public LoopbackServer(
        Func<string, Stream, CancellationToken, Task> serve, Func<Stream, Task<Stream>>? open = null)
    {
        (this.serve, this.open) = (serve, open ?? Task.FromResult);
        listener.Start();
        running = Run();
    }

    /// <summary>One that answers each request with a text: status line, headers, an empty line, body.</summary>
    public LoopbackServer(Func<string, string> answer)
        : this((request, o, stop) => o.WriteAsync(Encoding.UTF8.GetBytes(answer(request)), stop).AsTask()) { }

    /// <summary>The address of <paramref name="path"/> on it.</summary>
    public Uri Url(string path = "/", string scheme = "http") =>
        new($"{scheme}://127.0.0.1:{((IPEndPoint)listener.LocalEndpoint).Port}{path}");

    async Task Run()
    {
        var answers = new List<Task>();
        try
        {
            while (true) answers.Add(Answer(await listener.AcceptTcpClientAsync(stop.Token)));
        }
        catch (OperationCanceledException) { }
        await Task.WhenAll(answers);
    }

    async Task Answer(TcpClient client)
    {
        using (client)
        {
            try
            {
                var o = await open(client.GetStream());
                await serve(await Request(o), o, stop.Token);
            }
            // the client went away, or the test is over: both end a connection
            catch (Exception e) when (e is IOException or OperationCanceledException) { }
        }
    }

    /// <summary>A request as it came: its head, and the body its <c>Content-Length</c> says.</summary>
    async Task<string> Request(Stream i)
    {
        var read = new StringBuilder();
        var one = new byte[1];
        while (!read.ToString().EndsWith("\r\n\r\n", StringComparison.Ordinal))
        {
            if (await i.ReadAsync(one, stop.Token) == 0) return read.ToString();
            read.Append((char)one[0]);
        }
        var length = read.ToString().Split("\r\n")
            .Where(l => l.StartsWith("Content-Length:", StringComparison.OrdinalIgnoreCase))
            .Select(l => int.Parse(l.Split(':')[1], CultureInfo.InvariantCulture)).FirstOrDefault();
        var body = new byte[length];
        await i.ReadExactlyAsync(body, stop.Token);
        return read.Append(Encoding.UTF8.GetString(body)).ToString();
    }

    public async ValueTask DisposeAsync()
    {
        await stop.CancelAsync();
        await running;
        listener.Stop();
        stop.Dispose();
    }
}
