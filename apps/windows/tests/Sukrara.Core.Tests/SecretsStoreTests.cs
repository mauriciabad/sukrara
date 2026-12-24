// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;

namespace Sukrara.Core.Tests;

/// <summary>Secrets encrypted by Windows in a throwaway folder (never the app's).</summary>
public sealed class SecretsStoreTests : IDisposable
{
    readonly string directory = Path.Combine(Path.GetTempPath(), "sukrara-secrets-" + Guid.NewGuid().ToString("N"));
    readonly SecretsStore store;
    static readonly byte[] one = Encoding.UTF8.GetBytes("nsec-one"), two = Encoding.UTF8.GetBytes("nsec-two");

    public SecretsStoreTests() => store = new SecretsStore(directory);

    public void Dispose()
    {
        if (Directory.Exists(directory)) Directory.Delete(directory, recursive: true);
    }

    string Follower => Path.Combine(directory, "follower.secret");

    [Fact]
    public void RoundTripUpdateAndDelete()
    {
        Assert.Null(store.Read(SecretsStore.FollowerAccount)); // missing item = not following
        store.Write(one, SecretsStore.FollowerAccount);
        store.Write(two, SecretsStore.FollowerAccount); // update in place
        Assert.Equal(two, new SecretsStore(directory).Read(SecretsStore.FollowerAccount));
        Assert.Null(store.Read("nightscout"));
        store.Write([], "empty");
        Assert.Empty(store.Read("empty")!);
        store.Delete(SecretsStore.FollowerAccount);
        Assert.Null(store.Read(SecretsStore.FollowerAccount));
        store.Delete(SecretsStore.FollowerAccount); // deleting a missing item is fine
    }

    [Fact]
    public void TheFileNeverHoldsTheSecretItself()
    {
        store.Write(one, SecretsStore.FollowerAccount);
        Assert.Equal(-1, File.ReadAllBytes(Follower).AsSpan().IndexOf(one));
        Assert.Equal([Follower], Directory.GetFiles(directory));
    }

    /// <summary>A dev run pointed at the app's folder can't open its keys.</summary>
    [Fact]
    public void AnotherServiceCantOpenIt()
    {
        store.Write(one, SecretsStore.FollowerAccount);
        var error = Assert.Throws<SecretsError>(
            () => new SecretsStore(directory, SukraraIDs.SecretsService + ".dev").Read(SecretsStore.FollowerAccount));
        Assert.True(SecretsError.IsRefusal(error));
    }

    /// <summary>Damaged for good: an error only the person can mend, never "no item".</summary>
    [Fact]
    public void ADamagedFileIsARefusalAndCanBeWrittenAnew()
    {
        store.Write(one, SecretsStore.FollowerAccount);
        var bytes = File.ReadAllBytes(Follower);
        bytes[^1] ^= 1;
        foreach (var damaged in new[] { bytes, bytes[..60], new byte[bytes.Length], [], [1, 2, 3] })
        {
            File.WriteAllBytes(Follower, damaged);
            Assert.True(SecretsError.IsRefusal(Assert.Throws<SecretsError>(() => store.Read(SecretsStore.FollowerAccount))));
        }
        store.Write(two, SecretsStore.FollowerAccount);
        Assert.Equal(two, store.Read(SecretsStore.FollowerAccount));
    }

    /// <summary>A file another program holds: an error to try again after, and it says nothing of whose it is.</summary>
    [Fact]
    public void AHeldFileIsReadAgainLater()
    {
        store.Write(one, SecretsStore.FollowerAccount);
        using (new FileStream(Follower, FileMode.Open, FileAccess.Read, FileShare.None))
        {
            var error = Assert.Throws<SecretsError>(() => store.Read(SecretsStore.FollowerAccount));
            Assert.False(SecretsError.IsRefusal(error));
            Assert.DoesNotContain("follower", error.ToString().Split('\n')[0]);
            Assert.DoesNotContain(directory, error.ToString());
            Assert.Throws<SecretsError>(() => store.Write(two, SecretsStore.FollowerAccount));
            Assert.Throws<SecretsError>(() => store.Delete(SecretsStore.FollowerAccount));
        }
        Assert.Equal(one, store.Read(SecretsStore.FollowerAccount));
    }

    [Theory]
    [InlineData("")]
    [InlineData("../follower")]
    [InlineData("ana@example.org")]
    public void AnAccountIsAPlainName(string account) => Assert.Throws<ArgumentException>(() => store.Read(account));
}
