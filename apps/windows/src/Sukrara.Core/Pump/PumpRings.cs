// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Whether an answer to <i>Where should your alerts ring?</i> still counts (contracts/alerts/SPEC.md §2 "Alert
/// sources"). It was about one pump: with another one, none, or one whose data stopped, nobody knows that the pump
/// rings, so Sukrara rings as set.</summary>
public static class PumpRings
{
    /// <summary><paramref name="answeredFor"/> = the pump it was given about (a <see cref="PumpSystem"/> id),
    /// <paramref name="pump"/> = the one in use now for her own glucose, <paramref name="read"/> = what the hub reads
    /// at
    /// <paramref name="now"/>. A pump Sukrara can't read (<c>PumpSystem.Unread</c>) never had data to stop.</summary>
    public static bool Holds(string answeredFor, PumpSystem? pump, PumpState read, long now)
    {
        if (pump is not { } p || answeredFor != p.RawValue) return false;
        if (p.Unread) return true;
        return read.Source is { } source && PumpSystem.Of(source.Id) == p && read.Link(now) == PumpLink.Fresh;
    }
}
