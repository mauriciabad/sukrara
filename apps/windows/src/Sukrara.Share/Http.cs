// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Authentication;
using Sukrara.Core;

namespace Sukrara.Share;

/// <summary>One request, as the Mac's <c>URLRequest</c>: it changes nothing when it is sent, so it can be sent again.
/// Only what is set here is sent (no User-Agent unless it is among the <see cref="Headers"/>).</summary>
public sealed record HttpRequest(Uri Url)
{
    public string Method { get; init; } = "GET";
    public ValueMap<string, string> Headers { get; init; } = ValueMap<string, string>.Empty;
    public byte[]? Body { get; init; }
    /// <summary>How long, in seconds, it waits for the answer to begin and then for each next piece of it (never for the
    /// whole answer), as <c>timeoutInterval</c>.</summary>
    public double Timeout { get; init; } = 30;
    /// <summary>May be plain http: only for an address of the home network (Juggluco).</summary>
    public bool AllowCleartext { get; init; }

    /// <summary>With the header <paramref name="name"/>.</summary>
    public HttpRequest With(string name, string value) => this with { Headers = Headers.With(name, value) };

    /// <summary>Nothing more: the path, the query, the headers and the body can hold a secret, the host can be the
    /// person's own.</summary>
    public override string ToString() => $"HttpRequest({Method})";
}

/// <summary>What a service answered.</summary>
/// <param name="Headers">Looked up without minding capitals; one sent several times is joined with ", ".</param>
public sealed record HttpAnswer(int Status, byte[] Body, IReadOnlyDictionary<string, string> Headers)
{
    /// <summary>Each <c>Set-Cookie</c> as it came: joined they can't be told apart (their dates have commas).</summary>
    public ValueList<string> SetCookies { get; init; } = [];

    /// <summary>Nothing more: the body holds the person's data, often a token.</summary>
    public override string ToString() => $"HttpAnswer({Status}, {Body.Length} bytes)";
}

/// <summary>Why a request has no answer.</summary>
public enum HttpFailure
{
    /// <summary>This PC has no network.</summary>
    Offline,
    /// <summary>The connection was cut before the answer ended.</summary>
    Lost,
    TimedOut,
    /// <summary>No safe connection: the server's certificate isn't valid, or it doesn't speak TLS.</summary>
    Tls,
    /// <summary>The answer is over <see cref="Http.MaxBody"/>.</summary>
    TooLarge,
    /// <summary>Never sent: it isn't https (or http where that is allowed), or a header can't be sent.</summary>
    NotSent,
    /// <summary>Anything else: no such host, nobody listening there…</summary>
    Failed,
}

/// <summary>A request without an answer. Its text never has the address, a header or the body, so it can be
/// logged.</summary>
public sealed class HttpException(HttpFailure why, string detail = "")
    : Exception(detail.Length == 0 ? $"no answer: {why}" : $"no answer: {why} ({detail})")
{
    public HttpFailure Why => why;
}

/// <summary>An answer that is still coming (<see cref="Http.Stream"/>). Disposing it ends the connection.</summary>
public sealed class HttpLive : IDisposable
{
    readonly HttpResponseMessage response;
    readonly Http.Patience patience;

    internal HttpLive(HttpResponseMessage response, Http.Patience patience)
    {
        (this.response, this.patience) = (response, patience);
        Headers = response.Headers.Concat(response.Content.Headers)
            .ToDictionary(h => h.Key, h => string.Join(", ", h.Value), StringComparer.OrdinalIgnoreCase);
        SetCookies = response.Headers.TryGetValues("Set-Cookie", out var cookies) ? [.. cookies] : [];
    }

    public int Status => (int)response.StatusCode;
    public IReadOnlyDictionary<string, string> Headers { get; }
    public ValueList<string> SetCookies { get; }

    /// <summary>The body's bytes as they come, until the server ends it. Silence for the request's <c>Timeout</c> ends it
    /// with <see cref="HttpFailure.TimedOut"/>.</summary>
    public async IAsyncEnumerable<byte[]> Body()
    {
        using var body = await patience.Wait(response.Content.ReadAsStreamAsync).ConfigureAwait(false);
        var buffer = new byte[16 * 1024];
        while (true)
        {
            var read = await patience.Wait(until => body.ReadAsync(buffer, until).AsTask()).ConfigureAwait(false);
            if (read == 0) yield break;
            yield return buffer[..read];
        }
    }

    public void Dispose()
    {
        response.Dispose();
        patience.Dispose();
    }
}

/// <summary>THE way this app calls a web service (the Mac's <c>URLSession</c>, ephemeral): https with Windows' own check
/// of the certificate, through the system's proxy, compressed answers unpacked; no redirect is followed, no cookie, answer
/// or password is kept. A source has an interface of its own (<c>CareLinkHTTP</c>…) over this, so its tests never touch the network.</summary>
public static class Http
{
    /// <summary>The largest answer taken, unpacked. The largest one expected (days of a Nightscout site) is a few
    /// MB.</summary>
    public const int MaxBody = 32 * 1024 * 1024;

    static readonly HttpClient client = new(new SocketsHttpHandler
    {
        // a 3xx is an answer like any other: followed, it could carry a password or a token to another host
        AllowAutoRedirect = false,
        UseCookies = false,
        AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate | DecompressionMethods.Brotli,
        // else .NET may add a tracing header to a request
        ActivityHeadersPropagator = null,
        // after a sleep or on another network an old connection is dead, and nothing says so
        PooledConnectionLifetime = TimeSpan.FromMinutes(5),
        // HTTP/2 puts every request on one connection: found dead in 20 s while one waits, not after its time limit
        KeepAlivePingPolicy = HttpKeepAlivePingPolicy.WithActiveRequests,
        KeepAlivePingDelay = TimeSpan.FromSeconds(10),
        KeepAlivePingTimeout = TimeSpan.FromSeconds(10),
    })
    {
        // each request has its own (Patience)
        Timeout = System.Threading.Timeout.InfiniteTimeSpan,
        DefaultRequestVersion = HttpVersion.Version20,
        DefaultVersionPolicy = HttpVersionPolicy.RequestVersionOrLower,
    };

    /// <summary>The whole answer to <paramref name="request"/>, whatever its status.</summary>
    /// <exception cref="HttpException">There is none.</exception>
    /// <exception cref="OperationCanceledException"><paramref name="stop"/>, and only that.</exception>
    public static async Task<HttpAnswer> Send(HttpRequest request, CancellationToken stop = default)
    {
        using var live = await Stream(request, stop).ConfigureAwait(false);
        using var body = new MemoryStream();
        await foreach (var piece in live.Body().ConfigureAwait(false))
        {
            if (body.Length + piece.Length > MaxBody) throw new HttpException(HttpFailure.TooLarge);
            body.Write(piece);
        }
        return new HttpAnswer(live.Status, body.ToArray(), live.Headers) { SetCookies = live.SetCookies };
    }

    /// <summary>The answer to <paramref name="request"/> as soon as it begins, its body while it comes: a connection held
    /// open for as long as the server says something every <c>Timeout</c> seconds.</summary>
    /// <inheritdoc cref="Send" path="/exception"/>
    public static async Task<HttpLive> Stream(HttpRequest request, CancellationToken stop = default)
    {
        if (!Allowed(request)) throw new HttpException(HttpFailure.NotSent, "not https");
        var message = Message(request);
        var patience = new Patience(request.Timeout, stop);
        try
        {
            var response = await patience
                .Wait(until => client.SendAsync(message, HttpCompletionOption.ResponseHeadersRead, until))
                .ConfigureAwait(false);
            return new HttpLive(response, patience);
        }
        catch
        {
            patience.Dispose();
            throw;
        }
    }

    static bool Allowed(HttpRequest r) =>
        r.Url.IsAbsoluteUri
        && (r.Url.Scheme == Uri.UriSchemeHttps || r.AllowCleartext && r.Url.Scheme == Uri.UriSchemeHttp);

    static HttpRequestMessage Message(HttpRequest r)
    {
        var message = new HttpRequestMessage(new HttpMethod(r.Method), r.Url);
        if (r.Body != null) message.Content = new ByteArrayContent(r.Body);
        foreach (var (name, value) in r.Headers)
        {
            // a line break would end the header and begin another one (a key pasted with something behind it)
            if (value.AsSpan().ContainsAny('\r', '\n', '\0')) throw new HttpException(HttpFailure.NotSent, name);
            // .NET keeps the headers of a body (Content-Type) with the body
            if (message.Headers.TryAddWithoutValidation(name, value)) continue;
            message.Content ??= new ByteArrayContent([]);
            if (!message.Content.Headers.TryAddWithoutValidation(name, value))
                throw new HttpException(HttpFailure.NotSent, name);
        }
        return message;
    }

    /// <summary>Whether this PC has a way out: a connection that is up and leads somewhere (what a virtual machine or a
    /// WSL adds is up too, with no way out).</summary>
    public static bool HasNetwork
    {
        get
        {
            try
            {
                return NetworkInterface.GetAllNetworkInterfaces().Any(
                    i => i.OperationalStatus == OperationalStatus.Up
                        && i.NetworkInterfaceType != NetworkInterfaceType.Loopback
                        && i.GetIPProperties().GatewayAddresses.Count > 0);
            }
            // Windows doesn't say: nothing shows that there is none
            catch (NetworkInformationException) { return true; }
        }
    }

    /// <summary>Why a call failed with <paramref name="e"/> on a PC that has a network or not.</summary>
    internal static HttpException Failure(Exception e, bool network)
    {
        var chain = new List<Exception>();
        for (var x = e; x != null; x = x.InnerException) chain.Add(x);
        var socket = chain.OfType<SocketException>().FirstOrDefault()?.SocketErrorCode;
        var http = chain.OfType<HttpRequestException>().FirstOrDefault()?.HttpRequestError
            ?? chain.OfType<HttpIOException>().FirstOrDefault()?.HttpRequestError;
        var why = chain.Any(x => x is AuthenticationException) ? HttpFailure.Tls
            : !network || socket is SocketError.NetworkDown or SocketError.NetworkUnreachable ? HttpFailure.Offline
            : socket is SocketError.TimedOut ? HttpFailure.TimedOut
            : socket is SocketError.ConnectionReset or SocketError.ConnectionAborted
                || http is HttpRequestError.ResponseEnded ? HttpFailure.Lost
            : HttpFailure.Failed;
        // never the exceptions' own texts: some quote what was sent
        var codes = new[] { http?.ToString(), socket?.ToString() }.OfType<string>().ToList();
        return new HttpException(why, string.Join(", ", codes.Count > 0 ? codes : chain.Select(x => x.GetType().Name)));
    }

    /// <summary>One request's time limit: each wait may last <paramref name="seconds"/>, however many there
    /// are.</summary>
    internal sealed class Patience(double seconds, CancellationToken stop) : IDisposable
    {
        readonly CancellationTokenSource limit = CancellationTokenSource.CreateLinkedTokenSource(stop);

        /// <summary><paramref name="call"/>'s value; what stops it, told apart.</summary>
        public async Task<T> Wait<T>(Func<CancellationToken, Task<T>> call)
        {
            limit.CancelAfter(TimeSpan.FromSeconds(seconds));
            try
            {
                return await call(limit.Token).ConfigureAwait(false);
            }
            catch (Exception e) when (e is OperationCanceledException or HttpRequestException or IOException || Garbled(e))
            {
                // a connection cut because we stopped waiting fails in more than one way
                stop.ThrowIfCancellationRequested();
                throw limit.IsCancellationRequested
                    ? new HttpException(HttpFailure.TimedOut) : Failure(e, HasNetwork);
            }
            finally
            {
                // between two waits its time isn't the server's
                limit.CancelAfter(System.Threading.Timeout.InfiniteTimeSpan);
            }
        }

        /// <summary>A compressed answer that doesn't unpack: each of .NET's formats says it another way.</summary>
        static bool Garbled(Exception e) =>
            e is InvalidDataException or InvalidOperationException and not ObjectDisposedException;

        public void Dispose() => limit.Dispose();
    }
}
