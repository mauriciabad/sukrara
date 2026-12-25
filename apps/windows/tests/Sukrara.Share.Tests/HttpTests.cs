// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.IO.Compression;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Share.Tests;

/// <summary>What every web service of the app is called through, over a server on this PC's loopback: what is sent, what
/// each way of not answering is, that a secret goes nowhere else.</summary>
public class HttpTests
{
    const string Head = "HTTP/1.1 200 OK\r\nConnection: close\r\n";

    static CancellationToken Test => TestContext.Current.CancellationToken;

    static HttpRequest To(LoopbackServer server, string path = "/") => new(server.Url(path)) { AllowCleartext = true };

    static async Task<HttpFailure> Failure(HttpRequest request) =>
        (await Assert.ThrowsAsync<HttpException>(() => Http.Send(request, Test))).Why;

    static Task Write(Stream o, string text, CancellationToken stop) =>
        o.WriteAsync(Encoding.UTF8.GetBytes(text), stop).AsTask();

    [Fact]
    public async Task SendsWhatIsSetAndNothingOfItsOwn()
    {
        var asked = "";
        await using var server = new LoopbackServer(request =>
        {
            asked = request;
            return "HTTP/1.1 429 Slow down\r\nConnection: close\r\nRetry-After: 60\r\n"
                + "Set-Cookie: a=1; Expires=Thu, 24 Dec 2026 10:00:00 GMT\r\nSet-Cookie: b=2\r\n\r\nwait";
        });
        var request = To(server, "/login?q=1").With("Content-Type", "application/x-www-form-urlencoded")
            .With("Cookie", "s=9") with
        { Method = "POST", Body = "user=a"u8.ToArray() };
        var answer = await Http.Send(request, Test);
        // any status is an answer
        Assert.Equal(429, answer.Status);
        Assert.Equal("wait", Encoding.UTF8.GetString(answer.Body));
        Assert.Equal("60", answer.Headers["retry-after"]);
        Assert.Equal<string>(["a=1; Expires=Thu, 24 Dec 2026 10:00:00 GMT", "b=2"], answer.SetCookies);
        var lines = asked.Split("\r\n");
        Assert.Equal("POST /login?q=1 HTTP/1.1", lines[0]);
        Assert.Equal("user=a", lines[^1]);
        Assert.Equal(
            ["Accept-Encoding", "Content-Length", "Content-Type", "Cookie", "Host"],
            lines[1..^2].Select(l => l.Split(':')[0]).Order(StringComparer.Ordinal));
    }

    [Fact]
    public async Task ACookieItGotIsNotSentBack()
    {
        var asked = new List<string>();
        await using var server = new LoopbackServer(request =>
        {
            asked.Add(request);
            return Head + "Set-Cookie: s=1\r\n\r\n";
        });
        for (var i = 0; i < 2; i++) await Http.Send(To(server), Test);
        Assert.Equal(2, asked.Count);
        Assert.DoesNotContain("Cookie", asked[1], StringComparison.OrdinalIgnoreCase);
    }

    [Fact]
    public async Task ARedirectIsTheAnswerAndIsNotFollowed()
    {
        var asked = 0;
        await using var server = new LoopbackServer(_ =>
        {
            asked++;
            return "HTTP/1.1 302 Found\r\nConnection: close\r\nLocation: /elsewhere\r\n\r\n";
        });
        var answer = await Http.Send(To(server), Test);
        Assert.Equal((302, "/elsewhere", 1), (answer.Status, answer.Headers["Location"], asked));
    }

    [Theory]
    [InlineData("gzip")]
    [InlineData("deflate")]
    [InlineData("br")]
    public async Task ACompressedAnswerIsUnpacked(string encoding)
    {
        var packed = new MemoryStream();
        using (Stream pack = encoding switch
        {
            "gzip" => new GZipStream(packed, CompressionLevel.Optimal, leaveOpen: true),
            "deflate" => new ZLibStream(packed, CompressionLevel.Optimal, leaveOpen: true),
            _ => new BrotliStream(packed, CompressionLevel.Optimal, leaveOpen: true),
        })
            pack.Write("a list of readings"u8);
        var asked = "";
        await using var server = new LoopbackServer(async (request, o, stop) =>
        {
            asked = request;
            await Write(o, Head + $"Content-Encoding: {encoding}\r\n\r\n", stop);
            await o.WriteAsync(packed.ToArray(), stop);
        });
        var answer = await Http.Send(To(server), Test);
        Assert.Equal("a list of readings", Encoding.UTF8.GetString(answer.Body));
        Assert.Contains(encoding, asked.Split("\r\n").Single(l => l.StartsWith("Accept-Encoding:", StringComparison.Ordinal)));
    }

    [Theory]
    [InlineData("gzip")]
    [InlineData("br")]
    public async Task AnAnswerThatDoesNotUnpackIsAFailure(string encoding)
    {
        await using var server = new LoopbackServer(_ => Head + $"Content-Encoding: {encoding}\r\n\r\nnot packed at all");
        Assert.Equal(HttpFailure.Failed, await Failure(To(server)));
    }

    [Fact]
    public async Task PlainHttpIsNeverAskedUnlessAllowed()
    {
        var asked = 0;
        await using var server = new LoopbackServer(_ =>
        {
            asked++;
            return Head + "\r\n";
        });
        Assert.Equal(HttpFailure.NotSent, await Failure(new HttpRequest(server.Url())));
        Assert.Equal(HttpFailure.NotSent, await Failure(new HttpRequest(server.Url(scheme: "ftp")) { AllowCleartext = true }));
        Assert.Equal(0, asked);
        Assert.Equal(200, (await Http.Send(To(server), Test)).Status);
    }

    [Fact]
    public async Task SilenceIsATimeoutHoweverTheAnswerBegan()
    {
        await using var silent = new LoopbackServer((_, _, stop) => Task.Delay(Timeout.Infinite, stop));
        Assert.Equal(HttpFailure.TimedOut, await Failure(To(silent) with { Timeout = 0.2 }));
        await using var half = new LoopbackServer(async (_, o, stop) =>
        {
            await Write(o, Head + "\r\nhalf", stop);
            await Task.Delay(Timeout.Infinite, stop);
        });
        Assert.Equal(HttpFailure.TimedOut, await Failure(To(half) with { Timeout = 0.2 }));
    }

    [Fact]
    public async Task ASlowAnswerThatGoesOnIsNoTimeout()
    {
        await using var slow = new LoopbackServer(async (_, o, stop) =>
        {
            await Write(o, Head + "\r\n", stop);
            for (var i = 0; i < 8; i++)
            {
                await Task.Delay(300, stop);
                await Write(o, "x", stop);
            }
        });
        // 2.4 s in all, never 2 s of silence
        Assert.Equal(8, (await Http.Send(To(slow) with { Timeout = 2 }, Test)).Body.Length);
    }

    [Fact]
    public async Task StoppingItIsNotAFailure()
    {
        await using var silent = new LoopbackServer((_, _, stop) => Task.Delay(Timeout.Infinite, stop));
        using var stop = new CancellationTokenSource(TimeSpan.FromSeconds(0.2));
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => Http.Send(To(silent), stop.Token));
        // stopped before it began
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => Http.Send(To(silent), stop.Token));
    }

    [Fact]
    public async Task AnAnswerCutShortIsLost()
    {
        await using var cut = new LoopbackServer(_ => Head + "Content-Length: 100\r\n\r\nonly this");
        Assert.Equal(HttpFailure.Lost, await Failure(To(cut)));
        await using var none = new LoopbackServer(_ => "");
        Assert.Equal(HttpFailure.Lost, await Failure(To(none)));
    }

    [Fact]
    public async Task AnAnswerWithoutEndIsRefused()
    {
        await using var endless = new LoopbackServer(async (_, o, stop) =>
        {
            await Write(o, Head + "\r\n", stop);
            var piece = new byte[1024 * 1024];
            while (true) await o.WriteAsync(piece, stop);
        });
        Assert.Equal(HttpFailure.TooLarge, await Failure(To(endless)));
    }

    [Fact]
    public async Task NobodyListeningIsAFailure()
    {
        Uri gone;
        await using (var server = new LoopbackServer(_ => "")) gone = server.Url();
        Assert.Equal(HttpFailure.Failed, await Failure(new HttpRequest(gone) { AllowCleartext = true }));
    }

    [Fact]
    public async Task ACertificateNobodyVouchesForIsRefused()
    {
        using var key = RSA.Create(2048);
        var name = new CertificateRequest("CN=127.0.0.1", key, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
        using var made = name.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddDays(1));
        // Windows' TLS takes a key only from a key store: this one is temporary, gone with the certificate
        using var certificate = X509CertificateLoader.LoadPkcs12(made.Export(X509ContentType.Pfx), null);
        var asked = 0;
        await using var server = new LoopbackServer(
            (_, o, stop) =>
            {
                asked++;
                return Write(o, Head + "\r\n", stop);
            },
            async plain =>
            {
                var tls = new SslStream(plain);
                await tls.AuthenticateAsServerAsync(certificate);
                return tls;
            });
        Assert.Equal(HttpFailure.Tls, await Failure(new HttpRequest(server.Url(scheme: "https"))));
        Assert.Equal(0, asked);
    }

    [Fact]
    public async Task ALiveAnswerIsReadWhileItComes()
    {
        using var next = new SemaphoreSlim(0);
        await using var server = new LoopbackServer(async (_, o, stop) =>
        {
            await Write(o, Head + "Content-Type: text/event-stream\r\n\r\n", stop);
            foreach (var word in new[] { "one", "two" })
            {
                await next.WaitAsync(stop);
                await Write(o, word, stop);
            }
        });
        using var live = await Http.Stream(To(server), Test);
        Assert.Equal((200, "text/event-stream"), (live.Status, live.Headers["Content-Type"]));
        var heard = new List<string>();
        next.Release();
        await foreach (var piece in live.Body())
        {
            heard.Add(Encoding.UTF8.GetString(piece));
            // the second is sent only once the first was read
            next.Release();
        }
        Assert.Equal(["one", "two"], heard);
    }

    [Fact]
    public async Task ALiveAnswerThatFallsSilentTimesOut()
    {
        await using var server = new LoopbackServer(async (_, o, stop) =>
        {
            await Write(o, Head + "\r\nbeat", stop);
            await Task.Delay(Timeout.Infinite, stop);
        });
        // the limit is the connection's too, which a busy PC takes its time for
        using var live = await Http.Stream(To(server) with { Timeout = 3 }, Test);
        var heard = 0;
        var e = await Assert.ThrowsAsync<HttpException>(async () =>
        {
            await foreach (var piece in live.Body()) heard += piece.Length;
        });
        Assert.Equal((HttpFailure.TimedOut, 4), (e.Why, heard));
    }

    static HttpRequestException Failed(HttpRequestError error, SocketError socket) =>
        new(error, inner: new SocketException((int)socket));

    [Fact]
    public void EachWayOfNotAnsweringIsToldApart()
    {
        (Exception, bool Network, HttpFailure)[] all =
        [
            (Failed(HttpRequestError.NameResolutionError, SocketError.HostNotFound), true, HttpFailure.Failed),
            (Failed(HttpRequestError.NameResolutionError, SocketError.HostNotFound), false, HttpFailure.Offline),
            (Failed(HttpRequestError.ConnectionError, SocketError.NetworkUnreachable), true, HttpFailure.Offline),
            (Failed(HttpRequestError.ConnectionError, SocketError.ConnectionRefused), true, HttpFailure.Failed),
            (Failed(HttpRequestError.ConnectionError, SocketError.TimedOut), true, HttpFailure.TimedOut),
            (Failed(HttpRequestError.Unknown, SocketError.ConnectionReset), true, HttpFailure.Lost),
            (new HttpIOException(HttpRequestError.ResponseEnded), true, HttpFailure.Lost),
            // a certificate that isn't valid is said as such, whatever the network
            (new HttpRequestException(HttpRequestError.SecureConnectionError, inner: new AuthenticationException()), false,
                HttpFailure.Tls),
        ];
        foreach (var (e, network, why) in all) Assert.Equal((why, e), (Http.Failure(e, network).Why, e));
    }

    [Fact]
    public void NoSecretIsInWhatCanBeLogged()
    {
        var request = new HttpRequest(new Uri("https://a.example/token/secret?key=secret"))
        {
            Method = "POST",
            Body = "secret"u8.ToArray(),
        }.With("api-secret", "secret");
        Assert.Equal("HttpRequest(POST)", request.ToString());
        Assert.Equal("HttpAnswer(200, 6 bytes)", Answers.Text("secret").ToString());
        // .NET names the host it didn't find: it can be the person's own site
        var e = Http.Failure(
            new HttpRequestException(HttpRequestError.NameResolutionError, "No such host is known. (a.example:443)"), true);
        Assert.DoesNotContain("a.example", e.ToString());
    }

    [Theory]
    [InlineData("key\r\nCookie: a=1")]
    [InlineData("key\nCookie: a=1")]
    [InlineData("key\r")]
    public async Task ALineBreakInAHeaderIsNeverSent(string value)
    {
        var asked = 0;
        await using var server = new LoopbackServer(_ =>
        {
            asked++;
            return Head + "\r\n";
        });
        var e = await Assert.ThrowsAsync<HttpException>(() => Http.Send(To(server).With("api-secret", value), Test));
        Assert.Equal((HttpFailure.NotSent, 0), (e.Why, asked));
        Assert.DoesNotContain("key", e.ToString());
    }
}
