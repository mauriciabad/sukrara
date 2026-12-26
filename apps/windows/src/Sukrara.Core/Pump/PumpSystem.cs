// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>How a pump's glucose arrives (contracts/sources/sources.json <c>pumpSystems</c> <c>glucose</c>).</summary>
public enum PumpWith
{
    /// <summary>With the pump: one source brings both.</summary>
    With,
    /// <summary>On its own way: another source, chosen apart.</summary>
    Separate,
}

/// <summary>A pump as a person chooses it (schema <c>source.pump</c>; contracts/sources/sources.json
/// <c>pumpSystems</c>, in the lists' order): what it does to the glucose, the source that brings both, the pump sources
/// it feeds.</summary>
public enum PumpSystem { MiniMed, Nightscout, Sukrara, Omnipod5, Aaps, Medtrum, Tandem, TandemMobi, Other }

public static class PumpSystems
{
    extension(PumpSystem system)
    {
        /// <summary>The stored answer <i>No pump</i> (<c>FromRawValue</c> null = not answered).</summary>
        public static string None => "none";

        public PumpWith Glucose => system.Source != null ? PumpWith.With : PumpWith.Separate;

        /// <summary>The glucose source that brings this pump too; null = the glucose comes separately.</summary>
        public SourceKind? Source => system switch
        {
            PumpSystem.MiniMed => SourceKind.MiniMed,
            PumpSystem.Nightscout => SourceKind.Nightscout,
            PumpSystem.Sukrara => SourceKind.Sukrara,
            _ => null,
        };

        /// <summary>The pump sources that are this system's (<see cref="PumpPerson"/>'s ids, before the
        /// <c>:</c>).</summary>
        public ValueList<string> Pumps => system switch
        {
            PumpSystem.MiniMed => ["minimed", "carelink"],
            PumpSystem.Nightscout => ["nightscout"],
            PumpSystem.Sukrara => ["sukrara"],
            PumpSystem.Omnipod5 => ["omnipod5"],
            PumpSystem.Aaps => ["aaps"],
            PumpSystem.Medtrum => ["medtrum"],
            PumpSystem.Tandem or PumpSystem.TandemMobi => ["tandem-source"],
            _ => ["tidepool"],
        };

        /// <summary>The system pump source <paramref name="pump"/> belongs to.</summary>
        public static PumpSystem? Of(string pump)
        {
            foreach (var s in PumpSystem.AllCases)
                if (s.Pumps.Contains(PumpPerson.Base(pump))) return s;
            return null;
        }

        /// <summary>The pump in use: the one that comes with the glucose (<paramref name="glucose"/>: MiniMed's, a
        /// followed Sukrara's), the one chosen (<paramref name="chosen"/>, the stored answer), or with none chosen the
        /// one that shows (<paramref name="read"/>, the hub's source). null = none, or not answered. One that brings
        /// its own glucose stays in use beside another source's, and doesn't show then (<c>Apart</c>).</summary>
        public static PumpSystem? InUse(string chosen, SourceKind? glucose, string? read)
        {
            var speaking = read == null ? null : PumpSystem.Of(read);
            if (glucose == SourceKind.MiniMed) return PumpSystem.MiniMed;
            if (glucose == SourceKind.Sukrara && speaking == PumpSystem.Sukrara) return PumpSystem.Sukrara;
            var stored = PumpSystem.FromRawValue(chosen);
            return stored is null or PumpSystem.Sukrara ? speaking : stored;
        }

        /// <summary>Sukrara can't read it: nothing of it arrives live, its infusion set counts.</summary>
        public bool Unread => system is PumpSystem.Tandem or PumpSystem.TandemMobi or PumpSystem.Other;

        /// <summary>Only a phone can read it: its app's notifications, or its broadcast (sources.json <c>pumps</c>: an
        /// app of the phone).</summary>
        public bool PhoneOnly => system is PumpSystem.Omnipod5 or PumpSystem.Aaps;

        /// <summary>It brings its own glucose and <paramref name="glucose"/> comes from elsewhere: Sukrara reads it
        /// only as the glucose's source.</summary>
        public bool Apart(SourceKind? glucose) => system.Source != null && system.Source != glucose;
    }
}
