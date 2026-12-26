// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Share;

namespace Sukrara.Desktop;

/// <summary>The feed and the packages, over the network (<see cref="WebDownloads"/>).</summary>
interface UpdateDownloads
{
    /// <exception cref="UpdateException">There is no feed to be had now.</exception>
    Task<byte[]> Feed(Uri feed, CancellationToken stop);

    /// <summary>A package of exactly <paramref name="length"/> bytes; <paramref name="got"/> hears how many there are, on any
    /// thread.</summary>
    /// <exception cref="UpdateException">It didn't come whole.</exception>
    Task<byte[]> Package(Uri package, long length, Action<long> got, CancellationToken stop);
}

/// <summary>Over the app's own HTTP (<see cref="Http"/>), which follows no redirect by itself; GitHub answers a release's file
/// with one. Nothing about the person or the PC is sent.</summary>
/// <param name="cleartext">Plain http too: only for a test's server on this PC.</param>
sealed class WebDownloads(bool cleartext = false) : UpdateDownloads
{
    const int MostRedirects = 5;
    const int LargestFeed = 4 * 1024 * 1024;

    public async Task<byte[]> Feed(Uri feed, CancellationToken stop)
    {
        var whole = new MemoryStream();
        try
        {
            using var answer = await Ask(feed, stop).ConfigureAwait(false);
            if (answer.Status != 200) throw new UpdateException(UpdateFailure.NoAnswer, $"status {answer.Status}");
            await foreach (var piece in answer.Body().ConfigureAwait(false))
            {
                if (whole.Length + piece.Length > LargestFeed) throw new UpdateException(UpdateFailure.BadFeed, "too long");
                whole.Write(piece);
            }
        }
        catch (HttpException e) { throw new UpdateException(UpdateFailure.NoAnswer, e.Why.ToString()); }
        return whole.ToArray();
    }

    public async Task<byte[]> Package(Uri package, long length, Action<long> got, CancellationToken stop)
    {
        var whole = new byte[length];
        var at = 0;
        try
        {
            using var answer = await Ask(package, stop).ConfigureAwait(false);
            if (answer.Status != 200) throw new UpdateException(UpdateFailure.BrokenDownload, $"status {answer.Status}");
            await foreach (var piece in answer.Body().ConfigureAwait(false))
            {
                if (at + piece.Length > whole.Length) throw new UpdateException(UpdateFailure.BrokenDownload, "too long");
                piece.CopyTo(whole, at);
                got(at += piece.Length);
            }
        }
        catch (HttpException e) { throw new UpdateException(UpdateFailure.BrokenDownload, e.Why.ToString()); }
        return at == whole.Length ? whole : throw new UpdateException(UpdateFailure.BrokenDownload, "too short");
    }

    async Task<HttpLive> Ask(Uri url, CancellationToken stop)
    {
        for (var left = MostRedirects; ; left--)
        {
            var answer = await Http.Stream(new HttpRequest(url) { AllowCleartext = cleartext }, stop).ConfigureAwait(false);
            if (left == 0 || answer.Status is not (301 or 302 or 303 or 307 or 308)
                || !answer.Headers.TryGetValue("Location", out var to) || !Uri.TryCreate(url, to, out var next))
                return answer;
            answer.Dispose();
            url = next;
        }
    }
}
