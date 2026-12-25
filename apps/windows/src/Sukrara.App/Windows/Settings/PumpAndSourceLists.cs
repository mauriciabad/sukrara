// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>THE names and pictures of the pumps to choose from (PumpAndSourceLists.swift).</summary>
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

        /// <summary>What stands for it in a row named after it: its drawing; an app or a site for many pumps has its own
        /// icon.</summary>
        public RowPicture? Look =>
            pump.Drawing?.Image is { } drawing ? new RowPicture.Drawing(drawing, RowPicture.InRow)
            : pump switch
            {
                PumpSystem.Nightscout => new RowPicture.Service(AppService.Nightscout),
                PumpSystem.Sukrara => new RowPicture.Service(AppService.Sukrara),
                PumpSystem.Aaps => new RowPicture.Service(AppService.Aaps),
                _ => null,
            };
    }
}

/// <summary><i>Choose pump…</i>, and setup's <i>Do you use an insulin pump?</i> (Android <c>PumpList</c>): <i>No pump</i>, then three
/// groups by what the pump does to the glucose, each with its map. Following a Sukrara, their pump comes with their glucose: only
/// an account can add one.</summary>
static class PumpChoices
{
    /// <param name="answered">Somebody answered: what is in use says so.</param>
    /// <param name="pick">null = <i>No pump</i>.</param>
    /// <param name="asking">Setup asks a question: <i>No</i> answers it.</param>
    public static ValueList<SettingsSection> Sections(
        SettingsHost host, bool answered, Action<PumpSystem?> pick, bool asking = false)
    {
        if (host.App is not { } app) return [];
        var now = app.SourceNow;
        var state = new FlowState { Source = now.Kind is { } kind ? FlowSource.Of(kind) : null };
        var followed = Greyed.Unless(now.Kind != SourceKind.Sukrara, L10n.T("Comes from the phone you follow"));
        var phoneOnly = SourceChoices.PhoneOnly;
        PickRow Row(PumpSystem pump, string? detail, Greyed? own = null, Greyed? group = null, string? title = null) =>
            new(title ?? pump.Title, () => pick(pump))
            {
                Id = pump.RawValue,
                Detail = detail,
                Picture = pump.Look,
                // one that doesn't show never looks in use
                InUse = now.Pump == pump && now.Held is null,
                Greyed = group ?? own,
                Says = group is null,
            };
        return
        [
            new(
            [
                new PickRow(asking ? L10n.T("No") : L10n.T("No pump"), () => pick(null))
                {
                    Id = "none", Detail = L10n.T("You use pens, or no insulin"), InUse = answered && now.Pump is null,
                    Picture = Pictures.Find("PenLooks", "other") is { } pen ? new RowPicture.Drawing(pen, RowPicture.InRow) : null,
                },
            ]) { Id = "none" },
            new(
            [
                SourceChoices.Map(FlowList.PumpTogether, state, followed),
                Row(PumpSystem.MiniMed, L10n.T("With its own sensor: Instinct, Simplera Sync or Guardian 4"),
                    SourceChoices.Missing(app, SourceKind.MiniMed), followed),
                Row(PumpSystem.Nightscout, L10n.T("Or any pump the Nightscout site shows"),
                    SourceChoices.Missing(app, SourceKind.Nightscout), followed),
            ]) { Id = "together", Title = L10n.T("It brings the glucose too"), Greyed = followed },
            new(
            [
                SourceChoices.Map(FlowList.PumpApart, state),
                Row(PumpSystem.Omnipod5, L10n.T("From its app's notifications"), phoneOnly),
                Row(PumpSystem.Aaps, L10n.T("Dana, Omnipod DASH, Medtrum and others"), phoneOnly),
                Row(PumpSystem.Medtrum, L10n.T("From its EasyView account, needs internet"),
                    SourceChoices.Missing(app, PumpSystem.Medtrum)),
            ]) { Id = "apart", Title = L10n.T("The glucose comes separately") },
            new(
            [
                SourceChoices.Map(FlowList.PumpNothing, state, followed),
                Row(PumpSystem.Tandem, null, group: followed),
                Row(PumpSystem.TandemMobi, null, group: followed),
                Row(PumpSystem.Other, L10n.T("Any other pump"), group: followed, title: L10n.T("Pump not listed")),
            ])
            {
                Id = "nothing", Title = L10n.T("Only the glucose arrives"), Greyed = followed,
                Footer = L10n.T("Sukrara still counts your infusion set's days"),
            },
        ];
    }
}

/// <summary><i>Choose source…</i>, and setup's <i>Where does the glucose come from?</i>: the sources by how the glucose gets here,
/// each group with its map, each row with whether the pump comes too. What only a phone can read, and what this version can't yet, is
/// there, greyed with its reason.</summary>
static class SourceChoices
{
    /// <summary>Only a phone reads it: its Bluetooth, or its apps.</summary>
    public static Greyed PhoneOnly => new(L10n.T("Only on an Android phone"));

    /// <summary>Why <paramref name="kind"/> can't be chosen: this version doesn't read it yet; null = it does.</summary>
    public static Greyed? Missing(AppModel app, AccountKind kind) =>
        Greyed.Unless(app.Account(kind) != null, L10n.T("Not in this version yet"));

    /// <summary>A list's map: how that group's glucose and pump arrive, in general.</summary>
    public static MapRow Map(FlowList list, FlowState state, Greyed? greyed = null) =>
        new(FlowMap.List(list, state), Dimmed: greyed != null) { Id = "map" };

    /// <param name="withoutSukrara">Setup without another Sukrara: the question before this one said there is none.</param>
    public static ValueList<SettingsSection> Sections(
        SettingsHost host, Action<SourceKind> pick, bool withoutSukrara = false)
    {
        if (host.App is not { } app) return [];
        var (now, state) = (app.SourceNow, new FlowState());
        // the pump chosen brings its own glucose, and that isn't the one in use: it goes first
        var pump = now.Pump is { } chosen && chosen.Apart(now.Kind) ? now.Pump : null;
        PickRow Row(SourceKind kind, string? tag = null) => new(SourceChoiceModel.Title(kind), () => pick(kind))
        {
            Id = kind.RawValue,
            Detail = SourceChoiceModel.Means(kind),
            Tag = tag,
            InUse = now.Kind == kind,
            Picture = new RowPicture.Service(AppService.Of(kind)),
            Greyed = Missing(app, kind),
        };
        PickRow Sensor(string title, string detail, SensorLook look, string? instead = null) => new(title, () => { })
        {
            Detail = detail,
            Picture = look.Image is { } drawing ? new RowPicture.Drawing(drawing, RowPicture.InRow) : null,
            // with how this PC reads that sensor
            Greyed = instead is null ? PhoneOnly : new Greyed(instead),
            Says = instead != null,
        };
        SourceKind[] online = [SourceKind.LibreLinkUp, SourceKind.DexcomShare, SourceKind.MiniMed, SourceKind.Nightscout];
        return
        [
            .. pump is { Source: { } brings }
                ? [new([Row(brings)]) { Id = "with-pump", Title = L10n.F($"With your {pump.Value.Title}") }]
                : Array.Empty<SettingsSection>(),
            .. withoutSukrara ? [] : new SettingsSection[]
            {
                new([Map(FlowList.Other, state), Row(SourceKind.Sukrara, L10n.T("Recommended"))])
                {
                    Id = "other", Title = L10n.T("Another Sukrara"),
                },
            },
            new(
            [
                Map(FlowList.Online, state),
                // no Dexcom has been read with it yet
                .. online.Where(k => k != pump?.Source)
                    .Select(k => Row(k, k == SourceKind.DexcomShare ? L10n.T("Untested") : null)),
            ]) { Id = "online", Title = L10n.T("An online account · needs internet") },
            new([Map(FlowList.App, state), Row(SourceKind.LanJuggluco)])
            {
                Id = "app", Title = L10n.T("An app on this network · works offline"),
            },
            new(
            [
                Map(FlowList.Sensor, state, PhoneOnly),
                Sensor("FreeStyle Libre 3, 3 Plus", L10n.T("Every minute, offline, no other app"), SensorLook.Libre3),
                Sensor(
                    "Dexcom G7, ONE+, Stelo, G6",
                    L10n.T("Every 5 min, offline, with the readings you missed. A G6, without the Dexcom app"),
                    SensorLook.DexcomG7,
                    app.Account(SourceKind.DexcomShare) is null ? null
                        : L10n.T("Only on an Android phone. On this PC, a G6, G7 or ONE+ comes through Dexcom Share")),
                Sensor(L10n.T("Another sensor"), "Accu-Chek SmartGuide, AiDEX X, LinX", SensorLook.Other),
            ]) { Id = "sensor", Title = L10n.T("Sukrara reads the sensor"), Greyed = PhoneOnly },
        ];
    }
}

/// <summary>The pages of <i>Choose pump…</i> and <i>Choose source…</i> (the Mac's one sheet): the first goes on to the sources when
/// the pump left brought the glucose. Going back changes nothing.</summary>
static class ChooserPage
{
    public static SettingsForm Pump(SettingsHost host) => host.Sources is not { } all ? new([]) : new(
    [
        new([]) { Id = "intro", Intro = L10n.T("Sukrara shows its active insulin and status. It never controls it.") },
        .. PumpChoices.Sections(host, all.Store.Value(WindowsSettings.SourcePump).Length > 0, all.PickPump),
    ]);

    public static SettingsForm Source(SettingsHost host) => host.Sources is not { } all ? new([]) : new(
    [
        new([])
        {
            Id = "intro",
            Intro = all.Leaving is { } pump
                ? L10n.F($"The glucose came with your {pump.Title}. Choose where it comes from now: nothing changes until it connects.")
                : L10n.T("Where the glucose comes from. Each one says if the pump comes too."),
        },
        .. SourceChoices.Sections(host, all.PickSource),
    ]);
}
