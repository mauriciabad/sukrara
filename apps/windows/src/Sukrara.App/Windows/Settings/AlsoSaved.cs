// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Settings › Source's <i>Also saved on this PC</i> (AlsoSaved.swift; docs/44 Appendix G finding 12; Android <i>Also saved
/// on this phone</i>): what this PC holds for sources it doesn't read now, and the histories of people it doesn't show, each with
/// its removal, without reconnecting anything. Not there while there is none.</summary>
static class AlsoSaved
{
    /// <summary>One thing this PC holds that isn't in use.</summary>
    public abstract record Item
    {
        Item() { }

        /// <summary>A sign-in, with the account's name: <i>Sign out…</i>.</summary>
        public sealed record Account(AccountKind Kind, string Name) : Item;
        /// <summary>A Nightscout site and its token, or a phone with Juggluco and its secret: <i>Forget…</i>.</summary>
        public sealed record Site(SourceKind Kind, string Host) : Item;
        /// <summary>A kept history: <i>Delete…</i>.</summary>
        public sealed record Kept(KeptPerson Person) : Item;
    }

    /// <summary>The accounts of the sources not read now, then the kept histories.</summary>
    public static ValueList<Item> Items(SourceSettings all)
    {
        var chosen = all.Store.Value(WindowsSettings.SourcePump);
        return
        [
            .. all.App.Sources.Where(a => a.Name != null && a.Kind.Source is { Connects: true } kind && kind != all.Running)
                .Select(a => a.Kind == SourceKind.Nightscout
                    ? (Item)new Item.Site(SourceKind.Nightscout, NightscoutSite.Parse(a.Name!).Host)
                    : a.Kind == SourceKind.LanJuggluco ? new Item.Site(SourceKind.LanJuggluco, a.Name!)
                    : new Item.Account(a.Kind, a.Name!)),
            .. all.App.PumpAccounts.Where(a => a.Name != null && chosen.Length > 0 && chosen != a.Kind.Id)
                .Select(a => new Item.Account(a.Kind, a.Name!)),
            .. all.App.Kept.Select(k => new Item.Kept(k)),
        ];
    }

    public static IEnumerable<SettingsSection> Section(SourceSettings all)
    {
        if (Items(all) is not { Count: > 0 } items) yield break;
        yield return new SettingsSection([.. items.Select(i => Row(all, i))])
        {
            Id = "also",
            Title = L10n.T("Also saved on this PC"),
            Footer = L10n.T("Kept for a source this PC doesn't read now. Removing one changes nothing in use."),
        };
    }

    static TextRow Row(SourceSettings all, Item item)
    {
        void Ask() => all.Ask(Confirmation(all, item));
        return item switch
        {
            Item.Account a => new TextRow(Service(a.Kind))
            {
                Id = $"account-{a.Kind}",
                Detail = a.Name,
                Picture = new RowPicture.Service(a.Kind.Source is { } kind ? AppService.Of(kind) : AppService.EasyView),
                Buttons = [new Act(L10n.T("Sign out…"), Ask) { Spoken = L10n.F($"{Service(a.Kind)}: Sign out") }],
            },
            Item.Site s => new TextRow(SourceChoiceModel.Title(s.Kind))
            {
                Id = $"site-{s.Kind.RawValue}",
                Detail = s.Host,
                Picture = new RowPicture.Service(AppService.Of(s.Kind)),
                Buttons = [new Act(L10n.T("Forget…"), Ask) { Spoken = L10n.F($"{s.Host}: Forget") }],
            },
            Item.Kept { Person: var person } => new TextRow(Name(person))
            {
                Id = $"kept-{person.Id}",
                Detail = Detail(person),
                Picture = person.Kind is { } kind ? new RowPicture.Service(AppService.Of(kind)) : null,
                Buttons = [new Act(L10n.T("Delete…"), Ask) { Spoken = L10n.F($"{Name(person)}: Delete") }],
            },
            _ => throw new ArgumentOutOfRangeException(nameof(item), item, "has no row"),
        };
    }

    static string Service(AccountKind kind) => kind.Source is { } source ? SourceChoiceModel.Title(source) : "EasyView";

    /// <summary>A kept history's name: the person's as the source gave it, else the source's.</summary>
    public static string Name(KeptPerson kept) =>
        kept.Name ?? (kept.Kind is { } kind ? SourceChoiceModel.Title(kind) : L10n.T("Kept history"));

    /// <summary>Its second line: where it came from and when it was kept.</summary>
    static string Detail(KeptPerson kept)
    {
        var day = SourceDates.Day(kept.At);
        return kept.Kind is { } kind ? L10n.F($"{SourceChoiceModel.Title(kind)} · kept {day}") : L10n.F($"Kept {day}");
    }

    /// <summary>What is asked before a removal. Signing out loses nothing; forgetting and deleting do.</summary>
    public static Question Confirmation(SourceSettings all, Item item)
    {
        // one that is read again by then, or has gone, isn't "also saved" any more
        Action Do(Func<Task<SourceAnswer>> asked) => StillSo.Answer(
            () => (Items(all).Contains(item), all.App.KeepsApart), () => all.Do(asked()), () =>
            {
                if (Items(all).Contains(item)) all.Ask(Confirmation(all, item));
            });
        switch (item)
        {
            case Item.Account a:
                var (title, text) =
                    a.Kind == SourceKind.LibreLinkUp ? (L10n.T("Sign out of LibreLinkUp?"),
                        L10n.T("Sukrara forgets this account's sign-in on this PC. The account and whom it follows stay as they are in LibreLinkUp."))
                    : a.Kind == SourceKind.DexcomShare ? (L10n.T("Sign out of Dexcom Share?"),
                        L10n.T("Sukrara forgets this account's sign-in on this PC. The account and its followers stay as they are in the Dexcom app."))
                    : a.Kind == SourceKind.MiniMed ? (L10n.T("Sign out of CareLink?"),
                        L10n.T("Sukrara ends its CareLink session and forgets the sign-in on this PC. The account stays as it is in CareLink."))
                    : (L10n.T("Sign out of EasyView?"),
                        L10n.T("Sukrara forgets this account's sign-in on this PC. The account and whom it follows stay as they are in EasyView."));
                return new(title, text, [new(L10n.T("Sign out"), Do(() => all.App.SignOut(a.Kind)))]);
            case Item.Site { Kind: SourceKind.LanJuggluco }:
                return new(
                    L10n.T("Forget Juggluco on this network?"),
                    L10n.T("Sukrara forgets the phone's address and Juggluco's API secret on this PC."),
                    [new(L10n.T("Forget"), Do(() => all.App.SignOut(SourceKind.LanJuggluco)), Destructive: true)]);
            case Item.Site:
                return new(
                    L10n.T("Forget this Nightscout site?"),
                    all.App.KeepsApart
                        ? L10n.T("Sukrara forgets the site's address and token on this PC. The site itself stays as it is, and the glucose and treatments it brought stay here as a kept history.")
                        : L10n.T("Sukrara forgets the site's address and token on this PC. The site itself stays as it is."),
                    [new(L10n.T("Forget"), Do(() => all.App.SignOut(SourceKind.Nightscout)), Destructive: true)]);
            case Item.Kept { Person: var person }:
                var name = Name(person);
                return new(
                    // a site's history is no one's by name
                    person.Kind == SourceKind.Nightscout
                        ? L10n.F($"Delete the history of {name}?") : L10n.F($"Delete {name}'s history?"),
                    L10n.T("The glucose and treatments kept on this PC are deleted. This can't be undone."),
                    [new(L10n.T("Delete"), Do(() => all.App.DeleteKept(person.Id)), Destructive: true)]);
            default: throw new ArgumentOutOfRangeException(nameof(item), item, "has no question");
        }
    }
}
