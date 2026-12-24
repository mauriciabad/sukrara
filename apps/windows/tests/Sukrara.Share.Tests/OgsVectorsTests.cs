// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.Json;
using Sukrara.Core;
using Sukrara.Testing;

namespace Sukrara.Share.Tests;

/// <summary>The OGS vectors (contracts/protocol/ogs/ogs-draft1.json): events made by the Python reference. What they pin
/// of the protocol here so far: the tags, the keys, signatures, NIP-44 and NIP-59 through Nostr.Sdk.</summary>
public class OgsVectorsTests
{
    static readonly string[] keyNames = ["I", "D", "F", "W", "X", "G1", "G2"];

    readonly Json v = Contracts.Object("protocol/ogs/ogs-draft1.json");
    readonly NostrSDKCrypto crypto = new();

    int Now => (int)v.Number("now")!;
    string Sid => v.String("sid")!;
    Json Derivations => v.Child("derivations");
    string Pub(string name) => v.Child("keys").Child(name).String("pub")!;
    SecretKeyHex Secret(string name) => SecretKeyHex.Of(v.Child("keys").Child(name).String("sec")!)!;
    SignedEvent Event(string name) => SignedEvent.Decode(v.Child("events").Child(name).Element.GetRawText())!;

    [Fact]
    public void TagDerivations()
    {
        var d = Derivations;
        Assert.Equal(d.String("H('cgm2:glucose:'+sid)"), Wire.GlucoseC(Sid));
        var chunk = d.Child("d_chunk(sid, hour)");
        Assert.Equal(chunk.String("d"), Wire.ChunkD(Sid, (int)chunk.Number("hour")!));
        Assert.Equal(d.String("d_roster(sid)"), Wire.RosterD(Sid));
        Assert.Equal(d.String("c_treatments(sid)"), Wire.TreatmentsC(Sid));
        Assert.Equal(d.String("d_backup(I)"), Wire.BackupD(Pub("I")));
        Assert.Equal(d.String("gk(G1)"), Wire.Gk(Pub("G1")));
        Assert.Equal(d.String("gk(G2)"), Wire.Gk(Pub("G2")));
        Assert.Equal(d.String("nsec(G1)"), crypto.NsecEncode(Secret("G1")));
        Assert.Equal(Secret("G1"), crypto.NsecDecode(d.String("nsec(G1)")!));
    }

    [Fact]
    public void KeysMatchTheirPublicKeys() =>
        Assert.All(keyNames, name => Assert.Equal(Pub(name), crypto.PublicKey(Secret(name))));

    [Fact]
    public void TheInviteKeyAndTheMatchCode()
    {
        var invite = Derivations.Child("invite");
        var key = Derive.InviteKey(Hex.Decode(invite.String("secret")!));
        Assert.Equal(invite.String("invite_key_sec"), key.Hex);
        Assert.Equal(invite.String("invite_key_pub"), crypto.PublicKey(key));
        Assert.Equal(invite.String("match_code(F)"), Wire.MatchCode(Pub("F"), invite.String("token")!));
    }

    /// <summary>Every event the reference signed verifies (the tampered one doesn't), and each opens to its plaintext:
    /// gift wraps with their recipient's key (NIP-59), data with the epoch's (NIP-44).</summary>
    [Fact]
    public void EveryEventVerifiesAndOpensToItsPlaintext()
    {
        var names = v.Child("events").Keys.ToList();
        Assert.True(names.Count > 20);
        Assert.All(names, name =>
        {
            var e = Event(name);
            Assert.Equal(name != "live-tampered", crypto.Verify(e));
            if (name == "live-tampered") return;
            var plain = v.Child("plaintexts").Child(name);
            if (plain["rumor"] is not null)
            {
                var opened = crypto.Unwrap(e, Recipient(plain.String("recipient")!));
                Assert.Equal(plain.String("seal_signer"), opened.Sender);
                Assert.Equal(plain.Child("rumor").Number("kind"), opened.Kind);
                Assert.Equal(plain.Child("rumor").String("content"), opened.Content);
            }
            else
            {
                Assert.Equal(
                    plain.String("content"),
                    crypto.Nip44Decrypt(e.Content, Group(plain.String("read_key")!), e.Pubkey));
            }
        });
    }

    [Fact]
    public void WhatWeSignVerifiesAndAChangeBreaksIt()
    {
        var signed = crypto.Sign(Wire.KindData, "né \"quoted\" / 😀", [["d", "x"], ["gk", "00"]], Now, Secret("D"));
        Assert.Equal((Pub("D"), Now, Wire.KindData), (signed.Pubkey, signed.CreatedAt, signed.Kind));
        Assert.Equal("x", signed.Tag("d"));
        Assert.True(crypto.Verify(signed));
        Assert.True(crypto.Verify(SignedEvent.Decode(signed.Json())!));
        Assert.False(crypto.Verify(signed with { Content = "other" }));
        Assert.False(crypto.Verify(signed with { CreatedAt = Now + 1 }));
        Assert.False(crypto.Verify(signed with { Pubkey = Pub("X") }));
    }

    [Fact]
    public void AWrapOpensForItsRecipientAloneAndExpiresWhenSaid()
    {
        var wrap = crypto.GiftWrap(Wire.KindToOwner, "{}", Secret("F"), Pub("I"), Now + 60);
        Assert.Equal((Wire.KindWrap, Pub("I"), Now + 60), (wrap.Kind, wrap.Tag("p"), wrap.Expiration));
        Assert.NotEqual(Pub("F"), wrap.Pubkey);
        var opened = crypto.Unwrap(wrap, Secret("I"));
        Assert.Equal((Pub("F"), Wire.KindToOwner, "{}"), (opened.Sender, opened.Kind, opened.Content));
        Assert.Throws<CryptoError>(() => crypto.Unwrap(wrap, Secret("X")));
    }

    /// <summary>Whatever goes wrong, neither the error nor any of its causes holds the key or the text it was
    /// given.</summary>
    [Fact]
    public void AKeyIsNeverInAnError()
    {
        var bad = new string('f', 64); // over the curve's order: no key
        var nsec = crypto.NsecEncode(Secret("F"));
        var broken = nsec[..^1] + (nsec[^1] == 'q' ? 'p' : 'q');
        var payload = crypto.Nip44Encrypt("secret text", Secret("D"), Pub("G1"));
        (string Given, Action Call)[] calls =
        [
            (bad, () => crypto.PublicKey(SecretKeyHex.Of(bad)!)),
            (broken, () => crypto.NsecDecode(broken)),
            (Secret("X").Hex, () => crypto.Nip44Decrypt(payload, Secret("X"), Pub("D"))),
            (Secret("D").Hex, () => crypto.Nip44Encrypt("secret text", Secret("D"), "not a key")),
        ];
        Assert.All(calls, c =>
        {
            var error = Assert.Throws<CryptoError>(c.Call);
            Assert.Null(error.InnerException);
            Assert.DoesNotContain(c.Given, error.ToString(), StringComparison.OrdinalIgnoreCase);
            Assert.DoesNotContain("secret text", error.ToString(), StringComparison.Ordinal);
        });
        Assert.DoesNotContain(Secret("F").Hex, $"{Secret("F")}", StringComparison.Ordinal);
    }

    SecretKeyHex Recipient(string pub) =>
        keyNames.FirstOrDefault(n => Pub(n) == pub) is { } name ? Secret(name)
        : pub == Derivations.Child("invite").String("invite_key_pub")
            ? SecretKeyHex.Of(Derivations.Child("invite").String("invite_key_sec")!)! : throw new KeyNotFoundException(pub);

    SecretKeyHex Group(string readKey) =>
        Secret(new[] { "G1", "G2" }.First(n => Pub(n) == readKey || Secret(n).Hex == readKey));
}

/// <summary>contracts/protocol/ble/nearby-pairing.json: the commitment, the pairing code and an offer's
/// expiry.</summary>
public class NearbyPairingVectorsTests
{
    readonly Json fx = Contracts.Object("protocol/ble/nearby-pairing.json");

    [Fact]
    public void CommitmentAndCode()
    {
        Assert.Equal(fx.String("commit"), NearbyPairing.Commit(fx.String("nb")!));
        var codes = fx.Array("codes").ToList();
        Assert.NotEmpty(codes);
        Assert.All(codes, c =>
        {
            Assert.Equal(c.String("c"), NearbyPairing.Commit(c.String("nb")!));
            Assert.Equal(c.String("code"), NearbyPairing.Code(
                c.String("i")!, c.String("f")!, c.String("t")!, c.String("na")!, c.String("nb")!));
        });
        Assert.Equal("021 472", NearbyPairing.Spaced("021472"));
        Assert.True(Hex.IsKey(NearbyPairing.Nonce()));
    }

    [Fact]
    public void OfferExpiry() => Assert.All(fx.Array("offer_expiry"), c =>
        Assert.Equal(c.Bool("listed"), NearbyPairing.OfferExpiryOK((int)c.Number("x")!, (int)fx.Number("now")!)));
}

/// <summary>contracts/protocol/identity/profile-v1.json: names, v1 normalisation, editor ops, wire
/// acceptance.</summary>
public class ProfileFixtureTests
{
    readonly Json fx = Contracts.Object("protocol/identity/profile-v1.json");

    static void Same(JsonElement? expected, Avatar? avatar) =>
        Assert.Equal(expected is { } e ? JSONText.Encode(e) : null, avatar?.Json);

    IEnumerable<Json> Cases(string key)
    {
        var cases = fx.Array(key).ToList();
        Assert.NotEmpty(cases);
        return cases;
    }

    [Fact]
    public void Names()
    {
        Assert.All(Cases("names"), c =>
            Assert.Equal(c.String("name"), Profile.NormalisedName(c.String("typed")!, c.String("previous")!)));
        Assert.All(Cases("received"), c => Assert.Equal(c.String("name"), Profile.FromWire(c["in"])?.Name));
        Assert.All(Cases("shown"), c => Assert.Equal(c.String("shown"), Profile.ShownName(c.String("name"))));
    }

    [Fact]
    public void Avatars()
    {
        Assert.All(Cases("v1"), c => Same(c["avatar"], Avatar.V1(
            (int)c.Number("c")!, c.String("s")!, (int)c.Number("a")!, c["n"]!.Value.GetInt64())));
        Assert.All(Cases("wire"), c => Same(c["avatar"], Avatar.FromWire(c["in"])));
        Assert.All(Cases("ops"), c =>
        {
            var from = Avatar.FromWire(c["from"])!;
            Same(c["avatar"], c.String("op") switch
            {
                "turn" => from.Turned(),
                "shape" => from.With(shape: c.String("value")),
                "colors" => from.With(colors: (int)c.Number("value")!),
                var op => throw new KeyNotFoundException(op),
            });
        });
    }

    [Fact]
    public void AProfileComesBackFromAFile()
    {
        var profile = new Profile("Ana", Avatar.V1(3, "rings", 30, 5));
        Assert.Equal(profile, Coding.Decode<Profile>(Coding.Encode(profile)));
    }
}
