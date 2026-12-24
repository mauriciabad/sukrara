// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>THE names and pictures of the pumps to choose from (PumpAndSourceLists.swift; the lists themselves come with
/// Settings › Source).</summary>
static class PumpSystemLook
{
    extension(PumpSystem pump)
    {
        /// <summary>Makers' and apps' names, not translated (Android <c>PumpSystem.nameRes</c>).</summary>
        public string Title => pump switch
        {
            PumpSystem.MiniMed => "MiniMed 780G",
            PumpSystem.Nightscout => "Loop, Trio",
            PumpSystem.Sukrara => "Sukrara",
            PumpSystem.Omnipod5 => "Omnipod 5",
            PumpSystem.Aaps => "AAPS",
            PumpSystem.Medtrum => "Medtrum Nano",
            PumpSystem.Tandem => "Tandem t:slim X2",
            PumpSystem.TandemMobi => "Tandem Mobi",
            _ => L10n.T("Your pump"),
        };

        /// <summary>Its drawing; null = an app or a site for many pumps.</summary>
        public PumpPicture? Drawing => pump switch
        {
            PumpSystem.MiniMed => PumpPicture.Minimed,
            PumpSystem.Omnipod5 => PumpPicture.Pod,
            PumpSystem.Medtrum => PumpPicture.PatchSmall,
            PumpSystem.Tandem => PumpPicture.Tslim,
            PumpSystem.TandemMobi => PumpPicture.Mobi,
            PumpSystem.Other => PumpPicture.Other,
            _ => null,
        };
    }
}
