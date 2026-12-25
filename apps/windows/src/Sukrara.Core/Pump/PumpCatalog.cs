// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// From contracts/pump/pumps.json, checked against it by the tests: tools/looks/gen.py writes only the Mac's and Android's for now.
namespace Sukrara.Core;

/// <summary>The drawing of an insulin pump (PumpLooks/&lt;RawValue&gt;.svg; one worn on the skin, <c>FromSet</c>: SetLooks/).
/// <c>Other</c> = no maker's, for a pump nobody can name: never a guess.</summary>
public enum PumpPicture
{
    Minimed,
    Flex,
    Tslim,
    Mobi,
    Ypsopump,
    [Raw("dana-i")] DanaI,
    [Raw("dana-rs")] DanaRs,
    Ilet,
    Twiist,
    Paradigm,
    Combo,
    Insight,
    Diaconn,
    Trucare,
    Other,
    Pod,
    [Raw("patch-small")] PatchSmall,
    [Raw("patch-window")] PatchWindow,
    [Raw("patch-tube")] PatchTube,
    [Raw("patch-smooth")] PatchSmooth,
    [Raw("patch-cartridge")] PatchCartridge,
    [Raw("patch-button")] PatchButton,
    [Raw("patch-ribs")] PatchRibs,
}

public static class PumpPictures
{
    extension(PumpPicture picture)
    {
        public bool FromSet => picture is PumpPicture.Pod or PumpPicture.PatchSmall or PumpPicture.PatchWindow or PumpPicture.PatchTube or
            PumpPicture.PatchSmooth or PumpPicture.PatchCartridge or PumpPicture.PatchButton or
            PumpPicture.PatchRibs;
    }
}

/// <summary>An insulin pump (contracts/pump/pumps.json): its model id as a source says it, its name (not translated), its
/// drawing.</summary>
public sealed record CatalogPump(string Id, string Brand, string Name, PumpPicture Look, SetStatus Status);

/// <summary>THE insulin pumps, in the catalogue's order.</summary>
public static class PumpCatalog
{
    public static readonly ValueList<CatalogPump> Pumps =
    [
        new("minimed_780g", "MiniMed", "MiniMed 780G", PumpPicture.Minimed, SetStatus.Current),
        new("minimed_flex", "MiniMed", "MiniMed Flex", PumpPicture.Flex, SetStatus.Current),
        new("tandem_tslim_x2", "Tandem", "t:slim X2", PumpPicture.Tslim, SetStatus.Current),
        new("tandem_mobi", "Tandem", "Tandem Mobi", PumpPicture.Mobi, SetStatus.Current),
        new("omnipod_5", "Omnipod", "Omnipod 5", PumpPicture.Pod, SetStatus.Current),
        new("omnipod_dash", "Omnipod", "Omnipod DASH", PumpPicture.Pod, SetStatus.Current),
        new("ypsopump", "mylife", "mylife YpsoPump", PumpPicture.Ypsopump, SetStatus.Current),
        new("medtrum_nano", "Medtrum", "TouchCare Nano", PumpPicture.PatchSmall, SetStatus.Current),
        new("dana_i", "Dana", "Dana-i", PumpPicture.DanaI, SetStatus.Current),
        new("dana_rs", "Dana", "Dana RS", PumpPicture.DanaRs, SetStatus.Current),
        new("kaleido", "Kaleido", "Kaleido", PumpPicture.PatchTube, SetStatus.Current),
        new("ilet", "Beta Bionics", "iLet", PumpPicture.Ilet, SetStatus.Current),
        new("twiist", "Twiist", "twiist", PumpPicture.Twiist, SetStatus.Current),
        new("equil", "Equil", "Equil", PumpPicture.PatchWindow, SetStatus.Current),
        new("diaconn_g8", "Diaconn", "Diaconn G8", PumpPicture.Diaconn, SetStatus.Current),
        new("carelevo", "CareMedi", "CareLevo", PumpPicture.PatchSmooth, SetStatus.Current),
        new("apex_trucare_iii", "Apex", "TruCare III", PumpPicture.Trucare, SetStatus.Current),
        new("ap550", "United Imaging", "AP550", PumpPicture.Other, SetStatus.Current),
        new("medisafe_with", "Terumo", "MEDISAFE WITH", PumpPicture.PatchSmooth, SetStatus.Current),
        new("pivot", "Modular Medical", "Pivot", PumpPicture.PatchSmooth, SetStatus.Current),
        new("minimed_770g", "MiniMed", "MiniMed 770G", PumpPicture.Minimed, SetStatus.Ended),
        new("minimed_670g", "MiniMed", "MiniMed 670G", PumpPicture.Minimed, SetStatus.Ended),
        new("minimed_640g", "MiniMed", "MiniMed 640G", PumpPicture.Minimed, SetStatus.Ended),
        new("minimed_630g", "MiniMed", "MiniMed 630G", PumpPicture.Minimed, SetStatus.Ended),
        new("minimed_paradigm", "MiniMed", "MiniMed Paradigm, Veo", PumpPicture.Paradigm, SetStatus.Ended),
        new("omnipod_eros", "Omnipod", "Omnipod (first system)", PumpPicture.Pod, SetStatus.Ended),
        new("dana_r", "Dana", "Dana R", PumpPicture.DanaRs, SetStatus.Ended),
        new("accu_chek_combo", "Accu-Chek", "Accu-Chek Spirit Combo", PumpPicture.Combo, SetStatus.Ended),
        new("accu_chek_insight", "Accu-Chek", "Accu-Chek Insight", PumpPicture.Insight, SetStatus.Ended),
        new("accu_chek_solo", "Accu-Chek", "Accu-Chek Solo", PumpPicture.PatchSmooth, SetStatus.Ended),
        new("eopatch", "EOFlow", "EOPatch, GlucoMen Day PUMP", PumpPicture.Pod, SetStatus.Ended),
        new("minimed_fit", "MiniMed", "MiniMed Fit", PumpPicture.PatchButton, SetStatus.Upcoming),
        new("tandem_mobi_tubeless", "Tandem", "Mobi Tubeless", PumpPicture.PatchCartridge, SetStatus.Upcoming),
        new("mint", "Beta Bionics", "Mint", PumpPicture.PatchRibs, SetStatus.Upcoming),
        new("omnipod_6", "Omnipod", "Omnipod 6", PumpPicture.Pod, SetStatus.Upcoming),
    ];

    public static CatalogPump? Of(string? model) => Pumps.FirstOrDefault(p => p.Id == model);

    /// <summary>The drawing of <paramref name="model"/>; one nobody can name: the plain pump.</summary>
    public static PumpPicture Look(string? model) => Of(model)?.Look ?? PumpPicture.Other;
}
