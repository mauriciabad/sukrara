// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

/// <summary>What the top of Settings › Insulin pump says under the pump's name (PumpHeader.swift; Android <c>PumpSays</c>):
/// what the pump does now, else what keeps Sukrara from saying it.</summary>
abstract record PumpSays
{
    PumpSays() { }

    /// <summary>No pump.</summary>
    public sealed record None : PumpSays;
    /// <summary>She has one; nothing says where its data comes from.</summary>
    public sealed record NoSource : PumpSays;
    /// <summary>Chosen and not shown, for a reason Settings › Source says (<see cref="SourceNow.Held"/>).</summary>
    public sealed record Held : PumpSays;
    /// <summary>Sukrara can't read it: its infusion set still counts.</summary>
    public sealed record Unread : PumpSays;
    /// <summary>Its source is there and hasn't said anything yet.</summary>
    public sealed record Waiting : PumpSays;
    /// <summary>Nothing new for this long: what it does now isn't known.</summary>
    /// <param name="Age">Seconds, as everywhere here.</param>
    public sealed record Old(long Age) : PumpSays;
    /// <summary>What isn't usual, most important first: stopped, suspended, limited, manual, a mode, with its end.</summary>
    public sealed record Doing(PumpCard.State State, long Age) : PumpSays;
    /// <summary>Auto mode doses by itself.</summary>
    public sealed record Auto(long Age) : PumpSays;
    /// <summary>Its data arrives and says no more.</summary>
    public sealed record Arrives(long Age) : PumpSays;

    /// <summary>A bolus comes and goes in minutes and is on the card: the page says the states that last.</summary>
    static readonly ValueSet<OverrideKind> passing =
        [OverrideKind.Bolus, OverrideKind.Extended, OverrideKind.Treatment];

    /// <param name="user">She uses a pump (<see cref="SettingsModel.PumpUser"/>).</param>
    /// <param name="chosen">The pump as Settings › Source knows it, which says why nothing of it is here.</param>
    /// <param name="now">Epoch s.</param>
    public static PumpSays Of(PumpState pump, PumpCard? card, bool user, SourceNow chosen, long now)
    {
        if (pump.Source is null)
            return chosen.Held != null ? new Held()
                : chosen.Pump is { Unread: true } ? new Unread()
                : user ? new NoSource() : new None();
        if (pump.Status is not { } status) return new Waiting();
        var age = Math.Max(0, now - status.T);
        if (pump.Link(now) != PumpLink.Fresh) return new Old(age);
        if (card?.States.FirstOrDefault(s => !passing.Contains(s.Kind)) is { } state) return new Doing(state, age);
        return status.Automation?.State == Automation.Automatic ? new Auto(age) : new Arrives(age);
    }
}

/// <summary>The words of the Insulin pump page.</summary>
static class PumpPaneText
{
    /// <summary>The pump's name, whose it is when it isn't this PC's person's ("Ana's MiniMed 780G"); not known: <i>Your
    /// pump</i>.</summary>
    /// <param name="whose">null = this PC's person's; blank = not known whose.</param>
    public static string Name(string? model, string? whose)
    {
        var name = model is null ? null : SetCatalog.Pumps.GetValueOrDefault(model) ?? PumpCatalog.Of(model)?.Name;
        return whose switch
        {
            null => name ?? L10n.T("Your pump"),
            "" => name ?? L10n.T("Their pump"),
            _ => name is null ? L10n.F($"{whose}'s pump") : L10n.F($"{whose}'s {name}"),
        };
    }

    /// <summary>A pump's own mode, in full (the card shortens it).</summary>
    public static string Mode(PumpNamedMode mode) => mode switch
    {
        PumpNamedMode.TempTarget => L10n.T("Temp Target"),
        PumpNamedMode.Activity => L10n.T("Activity"),
        PumpNamedMode.Exercise => L10n.T("Exercise"),
        PumpNamedMode.Hypo => L10n.T("Hypo"),
        PumpNamedMode.EatingSoon => L10n.T("Eating Soon"),
        PumpNamedMode.Sleep => L10n.T("Sleep"),
        _ => throw new ArgumentOutOfRangeException(nameof(mode), mode, "has no name"),
    };

    /// <summary>What a running <paramref name="state"/> is called: its title, and for a mode her name, else the pump's, never
    /// another pump's.</summary>
    public static string State(PumpCard.State state, PumpState pump, string? model, PumpLook look)
    {
        switch (state.Kind)
        {
            case OverrideKind.PauseOver: return L10n.T("Insulin still suspended");
            case OverrideKind.Stopped or OverrideKind.Paused or OverrideKind.Limited or OverrideKind.Manual:
                return PumpWords.Of(model).Status(state.Kind).Title;
        }
        if (look.ModeNames.TryGetValue(state.Kind, out var hers)) return hers;
        List<PumpNamedMode> own = pump.Source is { } source
            ? [.. PumpNamedMode.Of(source, model).Where(m => m.Kind == state.Kind)] : [];
        return own is [var only] ? Mode(only) : CardWords.Current.ModeName(state.Name, state.Kind);
    }

    /// <summary>The status as the renderer knows its icon; null = it has none on the line.</summary>
    public static FloorKind? Floor(OverrideKind kind) => kind switch
    {
        OverrideKind.Stopped => FloorKind.Stopped,
        OverrideKind.Paused or OverrideKind.PauseOver => FloorKind.Paused,
        OverrideKind.Limited => FloorKind.Limited,
        OverrideKind.Manual => FloorKind.Manual,
        OverrideKind.More => FloorKind.More,
        OverrideKind.Less => FloorKind.Less,
        OverrideKind.Sleep => FloorKind.Sleep,
        _ => null,
    };

    /// <summary>A status's icon in its own colour.</summary>
    public static RowPicture? Icon(OverrideKind kind, double side = 18) =>
        Floor(kind) is { } floor ? new RowPicture.StatusIcon(floor, side) : null;

    /// <summary>"2 min", "3 h 10 min", "3 days".</summary>
    public static string Age(long seconds) => seconds >= 2 * 86_400
        ? SetTypeLook.Days((int)(seconds / 86_400)) : Durations.Text((int)(seconds / 60));

    /// <summary>"Updated 2 min ago".</summary>
    public static string Updated(long seconds) =>
        seconds < 60 ? L10n.T("Updated just now") : L10n.F($"Updated {Age(seconds)} ago");

    /// <summary>"112u · about 2 days left", "80% · about 4 days left"; null = not known now.</summary>
    public static string? Left(PumpCard.Part? part)
    {
        if (part is null) return null;
        string amount;
        if (part.Kind == PartKind.Insulin)
        {
            // only a floor is known: no time stands beside it
            if (part.Units is not { } units) return part.AtLeast is { } floor ? $">{(int)floor}u" : null;
            amount = $"{(int)Math.Max(0, units)}u";
        }
        else
        {
            if (part.Pct is not { } charge) return null;
            amount = CardWords.Current.Percent((int)Math.Max(0, charge));
        }
        if (part.Charging) return L10n.F($"{amount} · charging");
        if (part.LeftS / 3600 is not (>= 1 and var hours)) return amount;
        if (hours < 24)
            return hours == 1 ? L10n.F($"{amount} · about 1 hour left") : L10n.F($"{amount} · about {hours} hours left");
        var days = hours / 24;
        return days == 1 ? L10n.F($"{amount} · about 1 day left") : L10n.F($"{amount} · about {days} days left");
    }
}

/// <summary>The pump as the settings' pages about it see it.</summary>
static class PumpInSettings
{
    extension(SettingsHost host)
    {
        /// <summary>Now, epoch s.</summary>
        public long NowS => (host.App?.Now ?? DateTimeOffset.Now).ToUnixTimeSeconds();

        /// <summary>The pump's model id, when its source says it.</summary>
        public string? PumpModel => host.Model.PumpState() is var pump ? pump.Status?.Model ?? pump.Source?.Model : null;

        /// <summary>Whose pump it is when this PC shows someone else's: their name, blank when it isn't known; null = this
        /// PC's person's.</summary>
        public string? PumpWhose => host.Model.FollowsSomeoneElse()
            ? host.Model.Wearer?.Wearer ?? host.App?.LinkName ?? "" : null;

        /// <summary>The pump as the card has it: its states, its parts with their time left; null = nothing heard of one.
        /// </summary>
        public PumpCard? CardPump => host.Model.CardData()?.Pump
            ?? PumpCard.Of(host.Model.PumpState(), host.NowS, host.Model.PumpParams());

        /// <summary>The glucose and the pump as they arrive; nothing without the app.</summary>
        public SourceNow Source => host.App?.SourceNow ?? new SourceNow();
    }
}

/// <summary>The top of Settings › Insulin pump (#315; Android <c>PumpHeader</c>): which pump it is, then, smaller, what it
/// does now with the status's own icon (nothing to point out: in words alone) and how old its data is. <i>Source…</i> goes to
/// where it comes from; when the data doesn't come or there is no pump, the button that helps.</summary>
static class PumpHeader
{
    public static WornRow Row(SettingsHost host)
    {
        var model = host.Model;
        var (now, source, pump) = (host.NowS, host.Source, model.PumpState());
        var says = PumpSays.Of(pump, host.CardPump, model.PumpUser, source, now);
        // nothing of it is here: it is the one chosen
        var chosen = pump.Source is null ? source.Pump : null;
        return new WornRow(
            says is PumpSays.None ? L10n.T("No insulin pump")
            : chosen?.Title ?? PumpPaneText.Name(host.PumpModel, host.PumpWhose))
        {
            Id = "pump",
            Picture = (chosen?.Drawing ?? PumpCatalog.Look(host.PumpModel)).Image is { } drawing
                ? new RowPicture.Drawing(drawing, WornRow.Side) : null,
            State = says switch
            {
                PumpSays.NoSource or PumpSays.Waiting => L10n.T("Nothing from your pump yet"),
                PumpSays.Held => L10n.T("Not shown"),
                PumpSays.Unread => L10n.T("Sukrara can't read it"),
                PumpSays.Old => L10n.T("No new data"),
                PumpSays.Doing d => Doing(d.State, host),
                PumpSays.Auto => L10n.F($"{PumpWords.Of(host.PumpModel).Auto} on"),
                _ => null,
            },
            StateIcon = says is PumpSays.Doing doing ? PumpPaneText.Icon(doing.State.Kind) : null,
            // the reason it says nothing, or how old what it says is
            Detail = says switch
            {
                PumpSays.None => L10n.T("This page needs one"),
                PumpSays.NoSource => L10n.T("Choose where its data comes from"),
                PumpSays.Unread => L10n.T("It still counts your infusion set's days"),
                PumpSays.Held => SourceWords.Reason(source),
                PumpSays.Old o => L10n.F($"Last data {PumpPaneText.Age(o.Age)} ago"),
                PumpSays.Doing d => PumpPaneText.Updated(d.Age),
                PumpSays.Auto a => PumpPaneText.Updated(a.Age),
                PumpSays.Arrives a => PumpPaneText.Updated(a.Age),
                _ => null,
            },
            Button = says switch
            {
                PumpSays.None => Choose(model),
                PumpSays.NoSource => ToSource(model, L10n.T("Choose source…"), new SettingsPage.ChooseSource()),
                PumpSays.Waiting or PumpSays.Old => ToSource(model, L10n.T("Check source…")),
                _ => ToSource(model, L10n.T("Source…")),
            },
        };
    }

    /// <summary><i>Choose pump…</i>, on every page that needs one: the pumps to choose from are Settings › Source's.</summary>
    public static Act Choose(SettingsModel model) =>
        ToSource(model, L10n.T("Choose pump…"), new SettingsPage.ChoosePump());

    /// <param name="list">What to choose from; null = the page itself.</param>
    static Act ToSource(SettingsModel model, string label, SettingsPage? list = null) => new(label, () =>
    {
        model.Go(SettingsPane.Source);
        if (list != null) model.Open(list);
    })
    { Greyed = model.Missing(SettingsPane.Source) };

    /// <summary>"Temp Target until 21:30".</summary>
    static string Doing(PumpCard.State state, SettingsHost host)
    {
        var name = PumpPaneText.State(state, host.Model.PumpState(), host.PumpModel, host.Model.Graph.Pump);
        if (state.End is not { } end || end <= host.NowS) return name;
        var until = Clock.Time(DateTimeOffset.FromUnixTimeSeconds(end));
        return L10n.F($"{name} until {until}");
    }
}
