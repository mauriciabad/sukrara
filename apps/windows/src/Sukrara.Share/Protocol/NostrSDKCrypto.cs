// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Nostr.Sdk;
using Sukrara.Core;

namespace Sukrara.Share;

/// <summary><see cref="NostrCrypto"/> on rust-nostr 0.45.2 (the NuGet package Nostr.Sdk, the same core Android and the
/// Mac use). The only file that uses the library.</summary>
public sealed class NostrSDKCrypto : NostrCrypto
{
    public SecretKeyHex GenerateSecret()
    {
        using var keys = Keys.Generate();
        using var secret = keys.SecretKey();
        return SecretKeyHex.Unchecked(secret.ToHex());
    }

    public string PublicKey(SecretKeyHex of)
    {
        using var keys = KeysOf(of.Hex);
        using var key = keys.PublicKey();
        return key.ToHex();
    }

    public bool Verify(SignedEvent e)
    {
        try
        {
            using var parsed = Event.FromJson(e.Json());
            using var id = parsed.Id();
            return parsed.Verify() && id.ToHex() == e.Id;
        }
        catch (NostrSdkException) { return false; }
    }

    public SignedEvent Sign(
        ushort kind, string content, IEnumerable<ValueList<string>> tags, int createdAt, SecretKeyHex with)
    {
        using var signer = KeysOf(with.Hex);
        return Guarded(() =>
        {
            using var builder = new EventBuilder(new Kind(kind), content)
                .Tags([.. tags.Select(t => Tag.Parse([.. t]))])
                .CustomCreatedAt(Timestamp.FromSecs((ulong)Math.Max(0, createdAt)));
            using var signed = builder.Finalize(signer);
            return Of(signed);
        });
    }

    public string Nip44Encrypt(string plaintext, SecretKeyHex from, string to)
    {
        using var sender = KeysOf(from.Hex);
        return Guarded(() =>
        {
            using var secret = sender.SecretKey();
            using var receiver = Nostr.Sdk.PublicKey.Parse(to);
            return NostrSdkMethods.Nip44Encrypt(secret, receiver, plaintext, Nip44Version.V2);
        });
    }

    public string Nip44Decrypt(string payload, SecretKeyHex with, string from)
    {
        using var receiver = KeysOf(with.Hex);
        return Guarded(() =>
        {
            using var secret = receiver.SecretKey();
            using var sender = Nostr.Sdk.PublicKey.Parse(from);
            return NostrSdkMethods.Nip44Decrypt(secret, sender, payload);
        });
    }

    public SignedEvent GiftWrap(ushort kind, string content, SecretKeyHex from, string to, int expiration)
    {
        using var signer = KeysOf(from.Hex);
        return Guarded(() =>
        {
            using var author = signer.PublicKey();
            using var receiver = Nostr.Sdk.PublicKey.Parse(to);
            using var rumor = new EventBuilder(new Kind(kind), content).FinalizeUnsigned(author);
            // our own absolute expiration: the library's is counted from the wrap's backdated time
            using var wrap = NostrSdkMethods.Nip59MakeGiftWrap(
                signer, receiver, rumor, null, [Tag.Parse(["expiration", expiration.ToString(Text.Culture)])]);
            return Of(wrap);
        });
    }

    public Rumor Unwrap(SignedEvent wrap, SecretKeyHex with)
    {
        using var receiver = KeysOf(with.Hex);
        return Guarded(() =>
        {
            using var e = Event.FromJson(wrap.Json());
            using var gift = UnwrappedGift.FromGiftWrap(receiver, e);
            using var rumor = gift.Rumor();
            using var sender = gift.Sender();
            var at = rumor.CreatedAt().AsSecs();
            // sealed by a trusted key or not, a time past every clock is no time
            if (at > int.MaxValue) throw new CryptoError(CryptoError.Kind.Failed);
            return new Rumor(sender.ToHex(), rumor.Kind().AsU16(), rumor.Content(), (int)at);
        });
    }

    public SecretKeyHex NsecDecode(string nsec)
    {
        if (!nsec.StartsWith("nsec1", StringComparison.Ordinal)) throw new CryptoError(CryptoError.Kind.BadKey);
        using var keys = KeysOf(nsec);
        using var secret = keys.SecretKey();
        return SecretKeyHex.Unchecked(secret.ToHex());
    }

    public string NsecEncode(SecretKeyHex secret)
    {
        using var keys = KeysOf(secret.Hex);
        return Guarded(() =>
        {
            using var key = keys.SecretKey();
            return key.ToBech32();
        });
    }

    // helpers

    static Keys KeysOf(string text)
    {
        try { return Keys.Parse(text); }
        catch (NostrSdkException) { throw new CryptoError(CryptoError.Kind.BadKey); }
    }

    /// <summary>The library's exception is dropped on purpose (<see cref="CryptoError"/>).</summary>
    static T Guarded<T>(Func<T> body)
    {
        try { return body(); }
        catch (NostrSdkException) { throw new CryptoError(CryptoError.Kind.Failed); }
    }

    static SignedEvent Of(Event e) =>
        SignedEvent.Decode(e.AsJson()) ?? throw new CryptoError(CryptoError.Kind.Failed);
}
