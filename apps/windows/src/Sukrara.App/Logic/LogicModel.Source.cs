// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

sealed partial class LogicModel
{
    /// <summary>What <c>sources</c> said, as the settings read it.</summary>
    sealed record SourcesSaid(
        FromLogic.Sources? Of, bool Ready, ValueList<SourceAccount> Sources, ValueList<SourceAccount> Pumps,
        ValueList<KeptPerson> Kept);

    /// <summary>Made again only when it was said anew.</summary>
    SourcesSaid Said
    {
        get
        {
            if (field is { } made && ReferenceEquals(made.Of, states.Sources) && made.Ready == Ready) return made;
            var said = states.Sources;
            return field = new(said, Ready, Accounts(said?.List), Accounts(said?.Pumps),
                [.. (said?.Kept ?? []).Select(k => new KeptPerson(
                    k.Id, Core.SourceKind.FromRawValue(k.Kind), Named(k.Name), Moment(k.At)!.Value))]);
        }
    }

    public override ValueList<SourceAccount> Sources => Said.Sources;
    public override ValueList<SourceAccount> PumpAccounts => Said.Pumps;
    public override ValueList<KeptPerson> Kept => Said.Kept;
    /// <summary>Not said = deleted: then the question before it says so.</summary>
    public override bool KeepsApart => states.Sources?.KeepsApart == true;

    public override SensorLives.Sensor? SourceSensor => Ready && states.Sensor is { Start: { } start, End: { } end } s
        ? new(s.Id ?? "", (int)start, (int)(s.WarmUntil ?? start), (int)end,
            s.Manual ? SensorLives.From.Manual : SensorLives.From.Source) : null;

    static string? Named(string? name) => string.IsNullOrWhiteSpace(name) ? null : name;

    ValueList<SourceAccount> Accounts(ValueList<LogicSource>? said) => [.. (said ?? []).Select(s => new SourceAccount(s.Kind)
    {
        Name = Named(s.Account),
        // while nobody asks it, nothing it said is so any more
        State = Ready ? SourceHealth.State.FromRawValue(s.State) : null,
        Trouble = AccountTrouble.FromRawValue(s.Trouble),
        Until = Moment(s.Until),
        Ahead = s.Ahead is { } ahead ? new(Moment(ahead.Start)!.Value, Moment(ahead.End)!.Value) : null,
        Last = Moment(s.Last),
        People = [.. (s.People ?? []).Select(p => new SourcePerson(p.Id, p.Name ?? ""))],
        Reads = Named(s.Reads),
        Waits = s.Waits is { } w ? new(w.Id, w.Name ?? "", w.Glucose, w.Other, w.Declined) : null,
        Held = Named(s.Held),
        Region = Named(s.Region),
        Follows = s.Follows,
        Locked = s.Locked is { } l ? new(l.Account, Named(l.Region), Moment(l.Until)!.Value) : null,
        Token = s.Token,
        Treatments = s.Treatments ?? true,
        ReadOnly = s.ReadOnly,
        Found = s.Found?.Select(f => new FoundPhone(f.Address, f.Secret)).ToValueList(),
        Fill = s.Fill is { } f ? new(FillStatus.FromRawValue(f.State) ?? FillStatus.None, Moment(f.To)) : new(FillStatus.None),
    })];

    /// <summary>Asks for something of a source, and says how it went in the words of the settings.</summary>
    async Task<SourceAnswer> Asked(ToLogic.Ask question, double within = AnswerWithin) =>
        await guard.Ask(question, within) switch
        {
            FromLogic.Ok => SourceAnswer.Ok,
            FromLogic.Failed no => Refusal(question, no.Reason),
            _ => SourceRefusal.Failed,
        };

    static SourceAnswer Refusal(ToLogic.Ask question, string reason)
    {
        // a word of its own that no page says apart: `not_stored`, one of a newer logic
        if (SourceRefusal.FromRawValue(reason) is { } known) return known;
        log.Error($"{question.GetType().Name} not done: {reason}");
        return SourceRefusal.Failed;
    }

    /// <summary>A computer doesn't ask whose glucose it is (contracts/sources/sources.json <c>macKeying</c>): another Sukrara
    /// is someone's, and everything else is read by this PC's own rules, whoever it is.</summary>
    static string PersonOf(SourceKind kind) => (kind == Core.SourceKind.Sukrara ? Person.Theirs : Person.Yours).RawValue;

    public override Task<SourceAnswer> Choose(SourceKind kind, bool? same) =>
        Asked(new ToLogic.Choose(PersonOf(kind), kind, same, HistoryNow), LongAnswerWithin);

    public override Task<SourceAnswer> SignIn(AccountKind kind, SignInWith with) => Asked(
        with.RedirectedTo is { } ended ? new ToLogic.SignIn(kind, null, null, null, ended)
        : new ToLogic.SignIn(kind, with.Account, with.Password, with.Region), LongAnswerWithin);

    public override Task<SourceAnswer> CancelSignIn(AccountKind kind) => Asked(new ToLogic.CancelSignIn(kind));

    public override async Task<(SignInPage? Page, SourceAnswer Answer)> PageToSignIn(AccountKind kind, string? region)
    {
        var question = new ToLogic.SignInPage(kind, region);
        switch (await guard.Ask(question, LongAnswerWithin))
        {
            case FromLogic.Ok ok when ok.Answer<LogicAnswer.SignInPage>() is { } page:
                return (new SignInPage(page.Url, page.Redirect), SourceAnswer.Ok);
            case FromLogic.Failed no: return (null, Refusal(question, no.Reason));
            default: return (null, SourceRefusal.Failed);
        }
    }

    public override Task<SourceAnswer> SignOut(AccountKind kind) => Asked(new ToLogic.SignOut(kind), LongAnswerWithin);
    public override Task<SourceAnswer> Retry(AccountKind kind) => Asked(new ToLogic.Retry(kind), LongAnswerWithin);

    public override Task<SourceAnswer> Pick(AccountKind kind, string? id, bool? same) =>
        Asked(new ToLogic.Patient(kind, id, same, HistoryNow), LongAnswerWithin);

    public override Task<SourceAnswer> UseSite(
        AccountKind kind, string url, string? token, bool treatments, bool? same) =>
        Asked(new ToLogic.Site(kind, url, token, treatments, same, HistoryNow), LongAnswerWithin);

    public override Task<SourceAnswer> LookAround(AccountKind kind) => Asked(new ToLogic.Look(kind), LongAnswerWithin);

    public override Task<SourceAnswer> BringBack(AccountKind kind, bool on) => Asked(new ToLogic.BringBack(kind, on));
    public override Task<SourceAnswer> DeleteKept(string id) => Asked(new ToLogic.DeleteKept(id), LongAnswerWithin);
}
