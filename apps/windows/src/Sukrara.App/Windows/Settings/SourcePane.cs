// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The source as the settings choose it (SourcePane.swift's <c>SourceChoiceModel</c>): the stored answer, what
/// the PC runs on, and each source's name.</summary>
sealed class SourceChoiceModel(SettingsStoring store)
{
    /// <summary>Whether this PC follows someone now (the answer an unanswered PC runs on).</summary>
    public Func<bool> Following { get; set; } = () => false;

    /// <summary>The stored answer (null = not answered yet).</summary>
    public SourceSpec? Stored => SourceSpec.Stored(store);

    /// <summary>What the PC runs on: the answer, else following → their Sukrara.</summary>
    public SourceSpec? Running => SourceSpec.Running(store, Following());

    public static string Title(SourceKind kind) => kind switch
    {
        SourceKind.Sukrara => L10n.T("Sukrara on a phone"),
        SourceKind.LanJuggluco => L10n.T("Juggluco on this network"),
        SourceKind.Nightscout => "Nightscout",
        SourceKind.LibreLinkUp => "LibreLinkUp",
        SourceKind.DexcomShare => "Dexcom Share",
        _ => "MiniMed CareLink",
    };

    /// <summary>What it brings, in the list of sources.</summary>
    public static string Means(SourceKind kind) => kind switch
    {
        SourceKind.Sukrara => L10n.T("Glucose, pump, treatments and alerts"),
        SourceKind.LanJuggluco => L10n.T("Only glucose, from Libre 2 and the other sensors it reads"),
        SourceKind.Nightscout => L10n.T("Glucose and treatments, about 2 min late. The pump too, if it has one"),
        SourceKind.LibreLinkUp => L10n.T("Only glucose, from the Libre app, about 30 s late"),
        SourceKind.DexcomShare => L10n.T("What the Dexcom app shares, from any phone, iPhone too"),
        _ => L10n.T("Glucose and pump of a MiniMed 780G, about 2 min late"),
    };
}

/// <summary>Settings › Source (SourcePane.swift; #315, docs/44 "The model"; Android <c>SourcePageContent</c>): <i>Whose glucose</i>,
/// then the sensor and the pump as one thing: the map of how they reach this PC and a row per service with what it brings and its
/// age, each opening that service's page; <i>Choose pump…</i> and <i>Choose source…</i>; what this PC keeps for sources not in use;
/// <i>See also</i>. All of it from <see cref="SourceNow"/>, the logic's own answers.</summary>
static class SourcePane
{
    /// <summary>Empty without the app (a render, a test).</summary>
    public static SettingsForm Form(SettingsHost host) =>
        host.Sources is { } all ? new([.. Sections(host, all)]) : new([]);

    /// <summary>Whether <paramref name="page"/> can be come to now: a service's only while it is the one in use, and one that
    /// waits to connect only from the list it was picked in.</summary>
    public static bool HasPage(SettingsHost host, SettingsPage page) => page switch
    {
        SettingsPage.Service s => host.Sources?.Running == s.Kind,
        SettingsPage.Connect => false,
        SettingsPage.Medtrum => host.App?.SourceNow.Pump == PumpSystem.Medtrum,
        _ => true,
    };

    static IEnumerable<SettingsSection> Sections(SettingsHost host, SourceSettings all)
    {
        if (!all.App.ReadsGlucose)
        {
            if (all.App.Reason is { } why) yield return new([new NoticeRow(new(why.Title, why.Body))]) { Id = "cant-read" };
            yield break;
        }
        var now = all.App.SourceNow;
        foreach (var section in NotDone(all)) yield return section;
        // somebody asked to be followed while another source goes on, or who was left and hasn't been told
        foreach (var section in FollowingRows.Beside(host)) yield return section;
        if (now.Kind is null)
            yield return new([new NoticeRow(new(
                L10n.T("No source: Sukrara reads nothing until you pick where the glucose comes from."), Tone: NoticeTone.Warning)
            {
                Buttons = [new Act(L10n.T("Choose source…"), () => all.Choose(new SettingsPage.ChooseSource()))],
            })])
            { Id = "none" };
        yield return new([Whose(now)]) { Id = "whose" };
        yield return SensorAndPump(host, all, now);
        yield return Choosers(host, all, now);
        // what this PC holds for sources it doesn't read now, each removable (Appendix G finding 12)
        foreach (var section in AlsoSaved.Section(all)) yield return section;
        yield return SharedSections.SeeAlso(
            SharedSections.Link(
                host.Model, SettingsPane.Pump, L10n.T("Reservoir, battery and your names for its modes")),
            SharedSections.Link(host.Model, SettingsPane.InfusionSet, L10n.T("Its days and your sets")));
    }

    /// <summary>The last thing asked for didn't happen.</summary>
    public static ValueList<SettingsSection> NotDone(SourceSettings all) =>
        all.NotDone is { } text ? [new([new NoticeRow(new(text))]) { Id = "not-done" }] : [];

    /// <summary><i>Whose glucose</i>: the person as the source in use says it. This PC doesn't ask (the owner, 2026-11-18), so
    /// nothing is chosen here: another account, site or phone is another person.</summary>
    static TextRow Whose(SourceNow now)
    {
        var (value, detail) = SourceWords.Whose(now);
        return new(L10n.T("Whose glucose")) { Value = value, Detail = detail, Picture = new RowPicture.Glyph(SourceStatuses.Someone) };
    }

    /// <summary>The map, then a row per service in use.</summary>
    static SettingsSection SensorAndPump(SettingsHost host, SourceSettings all, SourceNow now)
    {
        var rows = new List<SettingsRow> { new MapRow(FlowMap.Of(now.Flow(all.Now.ToUnixTimeSeconds()))) };
        if (now.Kind is { } kind)
        {
            var line = SourceWords.Glucose(now, all.Now, SourceWords.GlucoseWhy(all, now));
            rows.Add(new PageRow(SourceWords.Title(now, kind), () => host.Model.Open(new SettingsPage.Service(kind)))
            {
                Id = "glucose",
                Detail = line.Text,
                Broken = line.Broken,
                Picture = new RowPicture.Service(AppService.Of(kind)),
                Settings = ["source.kind"],
            });
        }
        if (now is { Pump: { } pump and not PumpSystem.Sukrara, Together: false })
        {
            var line = SourceWords.Pump(now, all.Now);
            rows.Add(new PageRow(pump.Title, () => OpenPump(host, all, pump))
            {
                Id = "pump",
                Detail = line.Text,
                Broken = line.Broken,
                Picture = pump.Look,
                Settings = ["source.pump"],
                Unused = now.Held != null || pump.Unread,
            });
        }
        return new([.. rows]) { Id = "sensor-and-pump", Title = L10n.T("Sensor and pump") };
    }

    static void OpenPump(SettingsHost host, SourceSettings all, PumpSystem pump)
    {
        switch (pump)
        {
            case PumpSystem.Medtrum: host.Model.Open(new SettingsPage.Medtrum()); break;
            // read only as the glucose's source: there it is chosen
            case PumpSystem.MiniMed or PumpSystem.Nightscout: all.Choose(new SettingsPage.ChooseSource()); break;
            // nothing of it arrives: its set is what Sukrara keeps
            default: host.Model.Go(SettingsPane.InfusionSet); break;
        }
    }

    /// <summary><i>Choose pump…</i>, first (it decides how the glucose can arrive), and <i>Choose source…</i>; a pump just taken
    /// off with its way back.</summary>
    static SettingsSection Choosers(SettingsHost host, SourceSettings all, SourceNow now) => new(
    [
        .. all.RemovedPump is { } removed
            ? [new StatusRow(L10n.F($"{removed.Title} stops showing"))
            {
                Id = "removed", Picture = new RowPicture.Glyph(SourceStatuses.Done),
                Buttons = [new Act(L10n.T("Undo"), all.UndoRemovedPump)],
            }] : Array.Empty<SettingsRow>(),
        new TextRow(L10n.T("Insulin pump"))
        {
            Id = "choose-pump", Detail = PumpDetail(now), Greyed = Comes(now), Settings = ["source.pump"],
            Buttons = [new Act(L10n.T("Choose pump…"), () => all.Choose(new SettingsPage.ChoosePump())) { Greyed = Comes(now) }],
        },
        new TextRow(L10n.T("Source"))
        {
            Id = "choose-source", Detail = SourceDetail(now), Settings = ["source.kind"],
            Buttons = [new Act(L10n.T("Choose source…"), () => all.Choose(new SettingsPage.ChooseSource()))],
        },
    ])
    { Id = "choosers" };

    /// <summary>Their pump comes with their glucose.</summary>
    static Greyed? Comes(SourceNow now) => now is { Kind: SourceKind.Sukrara, Together: true, PumpAt: not null }
        ? new Greyed(now.Name is { } name ? L10n.F($"Comes with {name}'s glucose") : L10n.T("Comes with their glucose")) : null;

    static string PumpDetail(SourceNow now) =>
        now.Pump is null || now.Kind == SourceKind.Sukrara ? L10n.T("Its active insulin and status, beside the glucose")
        : now.Together ? L10n.T("Another one, or none. The glucose comes with this one") : L10n.T("Another one, or none");

    static string SourceDetail(SourceNow now) => now switch
    {
        { Kind: null } => L10n.T("A phone, an app or an online account"),
        { Kind: SourceKind.Sukrara } =>
            now.Name is { } name ? L10n.F($"Another way to get {name}'s glucose") : L10n.T("Another way to get it"),
        { Kind: SourceKind.Nightscout, Together: true } => L10n.T("Nightscout brings the glucose and the pump"),
        { Kind: SourceKind.MiniMed, Together: true } => L10n.T("The pump brings the glucose"),
        _ => L10n.T("Another phone, app or account"),
    };
}
