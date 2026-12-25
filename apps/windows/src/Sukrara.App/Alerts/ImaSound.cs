// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Buffers.Binary;

namespace Sukrara.App;

/// <summary>Reads the alert sounds as the Mac has them: a CAF file with IMA ADPCM ("ima4"), one channel. Windows can't
/// play that, and a codec of its own is one more thing that can be missing on the PC that has to wake someone (a Vorbis
/// one is, on some), so Sukrara turns it into plain samples itself.
/// <para>The sound comes in packets of 34 bytes, 64 samples each: two bytes with the decoder's state (the last sample's
/// upper 9 bits and its step), then a difference of 4 bits per sample. The state in every packet is also a proof: it must
/// be where the packet before ended (<see cref="Disagreements"/>).</para></summary>
sealed record ImaSound(short[] Samples, int Rate, int Disagreements)
{
    const int PacketBytes = 34, PacketSamples = 64;

    static ReadOnlySpan<short> Steps =>
    [
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107,
        118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963,
        1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894,
        6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794,
        32767,
    ];

    static ReadOnlySpan<sbyte> StepMoves => [-1, -1, -1, -1, 2, 4, 6, 8];

    public double Seconds => (double)Samples.Length / Rate;

    /// <summary>The samples of <paramref name="caf"/>.</summary>
    /// <exception cref="InvalidDataException">It isn't such a sound.</exception>
    public static ImaSound Decode(ReadOnlySpan<byte> caf)
    {
        if (caf.Length < 8 || !caf.StartsWith("caff"u8)) throw new InvalidDataException("not a CAF file");
        var rate = 0;
        long samples = 0, lead = 0;
        var sound = ReadOnlySpan<byte>.Empty;
        for (var at = 8; at + 12 <= caf.Length;)
        {
            var name = caf.Slice(at, 4);
            var size = BinaryPrimitives.ReadInt64BigEndian(caf[(at + 4)..]);
            at += 12;
            // the last part may say "to the end"
            if (size < 0) size = caf.Length - at;
            if (size > caf.Length - at) throw new InvalidDataException("cut short");
            var part = caf.Slice(at, (int)size);
            if (name.SequenceEqual("desc"u8)) rate = RateOf(part);
            else if (name.SequenceEqual("pakt"u8) && part.Length >= 24)
            {
                samples = BinaryPrimitives.ReadInt64BigEndian(part[8..]);
                lead = BinaryPrimitives.ReadInt32BigEndian(part[16..]);
            }
            // its first four bytes count edits
            else if (name.SequenceEqual("data"u8) && part.Length > 4) sound = part[4..];
            at += (int)size;
        }
        var held = (long)(sound.Length / PacketBytes) * PacketSamples;
        if (rate == 0 || samples <= 0 || lead < 0 || lead + samples > held)
            throw new InvalidDataException("no sound in it");
        var all = Unpack(sound, out var disagreements);
        return new(all.AsSpan((int)lead, (int)samples).ToArray(), rate, disagreements);
    }

    /// <summary>The sample rate of a <c>desc</c> part that describes one channel of ima4.</summary>
    static int RateOf(ReadOnlySpan<byte> desc)
    {
        if (desc.Length < 32 || !desc.Slice(8, 4).SequenceEqual("ima4"u8)
            || BinaryPrimitives.ReadInt32BigEndian(desc[16..]) != PacketBytes
            || BinaryPrimitives.ReadInt32BigEndian(desc[20..]) != PacketSamples
            || BinaryPrimitives.ReadInt32BigEndian(desc[24..]) != 1)
            throw new InvalidDataException("another kind of sound");
        return (int)BinaryPrimitives.ReadDoubleBigEndian(desc);
    }

    static short[] Unpack(ReadOnlySpan<byte> packets, out int disagreements)
    {
        var o = new short[packets.Length / PacketBytes * PacketSamples];
        int value = 0, step = 0, n = 0;
        disagreements = 0;
        for (var at = 0; at + PacketBytes <= packets.Length; at += PacketBytes)
        {
            var state = BinaryPrimitives.ReadInt16BigEndian(packets[at..]);
            var (upper, itsStep) = (state & ~0x7F, Math.Min(state & 0x7F, Steps.Length - 1));
            // the state it writes lacks the sample's low 7 bits: where they agree, the exact one goes on
            var agrees = itsStep == step && Math.Abs(upper - value) <= 0x7F;
            if (!agrees)
            {
                if (at > 0) disagreements++;
                (value, step) = (upper, itsStep);
            }
            foreach (var pair in packets.Slice(at + 2, PacketBytes - 2))
            {
                o[n++] = Next(pair & 15, ref value, ref step);
                o[n++] = Next(pair >> 4, ref value, ref step);
            }
        }
        return o;
    }

    static short Next(int code, ref int value, ref int step)
    {
        int size = Steps[step], change = size >> 3;
        if ((code & 4) != 0) change += size;
        if ((code & 2) != 0) change += size >> 1;
        if ((code & 1) != 0) change += size >> 2;
        value = Math.Clamp((code & 8) != 0 ? value - change : value + change, short.MinValue, short.MaxValue);
        step = Math.Clamp(step + StepMoves[code & 7], 0, Steps.Length - 1);
        return (short)value;
    }

    /// <summary>The same as a WAV file, which every player reads: 16-bit samples, one channel.</summary>
    public SoundClip Clip
    {
        get
        {
            var bytes = Samples.Length * sizeof(short);
            using var o = new MemoryStream(44 + bytes);
            using var w = new BinaryWriter(o);
            w.Write("RIFF"u8);
            w.Write(36 + bytes);
            w.Write("WAVEfmt "u8);
            w.Write(16);
            w.Write((short)1); // plain samples
            w.Write((short)1); // one channel
            w.Write(Rate);
            w.Write(Rate * sizeof(short));
            w.Write((short)sizeof(short));
            w.Write((short)16);
            w.Write("data"u8);
            w.Write(bytes);
            foreach (var s in Samples) w.Write(s);
            return new(o.ToArray(), Seconds);
        }
    }
}
