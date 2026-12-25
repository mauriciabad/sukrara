// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>Her infusion sets as Settings › Infusion set has them: the one she wears with its days (as the card counts
/// it), <i>My infusion sets</i> (<c>pump.sets</c>, this PC's own) and the change to correct. Logging goes through the
/// treatment window.</summary>
/// <param name="clock">null = the PC's.</param>
sealed class InfusionSetModel(
    AppModel app, TreatmentsModel treatments, SettingsStoring store, TimeSource? clock = null)
{
    readonly TimeSource clock = clock ?? new SystemClock();
    /// <summary>The set of the last <see cref="Remove"/> and her list before it; null = nothing to take back.</summary>
    (string Id, ValueList<MySet> From)? removed;

    /// <summary>What opens over the page: the catalogue, a custom set (a new one, or hers to change), one of the
    /// catalogue's.</summary>
    public abstract record Sheet
    {
        Sheet() { }
        public sealed record Add : Sheet;
        public sealed record Custom(MySet? Of) : Sheet;
        public sealed record Known(string Id) : Sheet;
    }

    /// <summary>Her list, or what is asked to open, changed.</summary>
    public event Action? Changed;

    /// <summary><i>Log change…</i> and <i>Edit…</i>: the treatment window on its set side, for a new change or the one
    /// it corrects.</summary>
    public Action LogChange { get; set; } = () => { };
    public Action<Treatment> EditChange { get; set; } = _ => { };

    /// <summary>What the page has to open; it takes it (null) as it opens it.</summary>
    public Sheet? Asked
    {
        get;
        set
        {
            field = value;
            Changed?.Invoke();
        }
    }

    long NowS => clock.Now.ToUnixTimeSeconds();

    /// <summary>The person shown is someone else: their sets are on their phone.</summary>
    public bool Theirs => app.FollowsSomeoneElse;
    public ValueList<MySet> Mine => Theirs ? [] : app.SetConfig.Sets;

    /// <summary>Why a change can't be logged here; null = it can.</summary>
    public string? LogBlocked => treatments.CanWrite
        ? null : AddTreatmentAvailability.Of(app).Reason ?? L10n.T("Only they can add treatments");

    /// <summary>The set she wears, as the card counts it; null = no change known.</summary>
    public PumpPart? Worn => app.WornSet(NowS);

    /// <summary>Whole days <paramref name="set"/> has left (0 = due today, below 0 late); null = no length
    /// known.</summary>
    public int? Left(PumpPart set) => set.LifeDays is { } life
        ? PumpDays.Left(set.Start, life, NowS, app.PumpParams.DayStartMin, app.PumpParams.Zone) : null;

    /// <summary>The day it is due (epoch day).</summary>
    public long? Due(PumpPart set) => set.LifeDays is { } life
        ? PumpDays.Due(set.Start, life, app.PumpParams.DayStartMin, app.PumpParams.Zone) : null;

    /// <summary>The log's newest change when it is the set she wears (the pump's own report of it at most some hours
    /// apart) and this PC may change it.</summary>
    public Treatment? Last =>
        Worn is { } worn && NewestRow is { } row && Math.Abs(row.Treatment.T - worn.Start) <= PumpSets.SameChangeS
        && treatments.CanChange(row) ? row.Treatment : null;

    /// <summary>The pump's sets to offer first.</summary>
    public string? PumpModel => app.Pump.Status?.Model ?? app.Pump.Source?.Model;

    /// <summary>"Extended · 5 days left", or only its name; null = no set known (the Insulin pump page's
    /// row).</summary>
    public string? Summary
    {
        get
        {
            if (Worn is not { } worn) return null;
            var left = Left(worn) is { } n ? SetWords.Left(n) : null;
            // a set nobody can name is *Infusion set*, which the row says already
            if (worn.Type == null || SetTypeLook.Picture(worn.Type, Mine) == null)
                return left == null ? null : SetWords.Sentence(left);
            var name = SetTypeLook.Name(worn.Type, Mine);
            return left == null ? name : $"{name} · {left}";
        }
    }

    // MARK: her list

    /// <summary>Puts <paramref name="set"/> on her list, or a changed one in its place. <i>Days it lasts</i> of the one
    /// she wears is also its change's, so its due day moves on every device (contracts/treatments SPEC "Set changed
    /// entries"); one that comes (back) onto the list while worn takes the days it was logged with.</summary>
    public async Task Put(MySet set)
    {
        removed = null;
        var sets = app.SetConfig.Sets;
        var worn = NewestRow is { } row && row.Treatment.St == set.Id ? row : null;
        if (sets.Any(s => s.Id == set.Id))
        {
            Save([.. sets.Select(s => s.Id == set.Id ? set : s)]);
            if (worn is { Treatment: var t } && t.Sd != set.Days)
                await treatments.Edit(worn, 0, t.N, t.T, (set.Id, set.Days));
        }
        else
        {
            Save([.. sets, worn?.Treatment.Sd is { } days ? set with { Days = days } : set]);
        }
    }

    /// <summary>Takes the set <paramref name="id"/> off her list; the changes logged with it stay. One she wears that
    /// only the pump reported gets its own entry first: nothing else says its days any more. <see cref="UndoRemove"/>
    /// puts the list back as it was.</summary>
    public async Task Remove(string id)
    {
        var sets = app.SetConfig.Sets;
        if (sets.All(s => s.Id != id)) return;
        if (Worn is { } worn && worn.Type == id && treatments.CanWrite
            && !app.SiteEntries.Any(
                e => !e.Deleted && e.Type == id && Math.Abs(e.T - worn.Start) <= PumpSets.SameChangeS))
        {
            await treatments.Add([new Treatment(
                Treatment.Kind.Site, 0, worn.Start, TreatmentsModel.Millis(clock.Now), Treatment.Origin.Mac,
                St: id, Sd: worn.LifeDays)]);
        }
        removed = (id, sets);
        Save([.. sets.Where(s => s.Id != id)]);
    }

    /// <summary>The name of the set <see cref="UndoRemove"/> puts back; null = nothing to take back.</summary>
    public string? Removed => removed is { } r ? SetTypeLook.Name(r.Id, r.From) : null;

    /// <summary><i>Undo</i> after <see cref="Remove"/>, until the list changes again.</summary>
    public void UndoRemove()
    {
        if (removed is not { From: var sets }) return;
        removed = null;
        Save(sets);
    }

    /// <summary>A catalogue's set added, or taken out again.</summary>
    public Task Toggle(CatalogSet set) =>
        Mine.Any(s => s.Id == set.Id) ? Remove(set.Id) : Put(new MySet(set.Id, set.Days));

    /// <summary>The newest set change of the log.</summary>
    TreatmentsModel.Row? NewestRow =>
        treatments.Rows.Where(r => r.Treatment.K == Treatment.Kind.Site && !r.Treatment.Del).MaxBy(r => r.Treatment.T);

    void Save(ValueList<MySet> sets)
    {
        var config = new SetConfig(sets);
        store.Set(config.Json, WindowsSettings.PumpSets);
        app.SetConfig = config;
        Changed?.Invoke();
    }
}

/// <summary>The words of an infusion set (Android <c>SetText</c>).</summary>
static class SetWords
{
    /// <summary>"5 days left", "change today", "2 days late".</summary>
    public static string Left(int n) => n switch
    {
        1 => L10n.T("1 day left"),
        > 1 => L10n.F($"{n} days left"),
        0 => L10n.T("change today"),
        -1 => L10n.T("1 day late"),
        _ => L10n.F($"{-n} days late"),
    };

    /// <summary>A line's first word with its capital.</summary>
    public static string Sentence(string s) =>
        s.Length == 0 ? s : char.ToUpper(s[0], AppLanguage.Current.Locale) + s[1..];

    /// <summary>"Straight": how it sits on the body, in a list.</summary>
    public static string Kind(SetKind k) => k switch
    {
        SetKind.Straight => L10n.T("Straight"),
        SetKind.Angled => L10n.T("Angled"),
        SetKind.Steel => L10n.T("Steel needle"),
        SetKind.Short => L10n.T("Short tube, for Mobi"),
        SetKind.ShortPatch => L10n.T("Short tube"),
        _ => L10n.T("No tube"),
    };

    /// <summary>The whole of it: "Straight, soft, with a tube".</summary>
    public static string Type(SetKind k) => k switch
    {
        SetKind.Straight => L10n.T("Straight, soft, with a tube"),
        SetKind.Angled => L10n.T("Angled, soft, with a tube"),
        SetKind.Steel => L10n.T("Steel needle, with a tube"),
        SetKind.Short => L10n.T("Straight, soft, with a 12 cm tube"),
        SetKind.ShortPatch => L10n.T("Straight, soft, with a short tube to its pump"),
        SetKind.Tubeless => L10n.T("Angled, soft, without a tube"),
        SetKind.Pod => L10n.T("Without a tube, thrown away whole"),
        _ => L10n.T("Without a tube, part of it is used again"),
    };

    /// <summary>"MiniMed 780G, Flex, 770G": a maker's name once.</summary>
    public static string Pumps(IEnumerable<string> models)
    {
        var maker = "";
        var names = new List<string>();
        foreach (var model in models)
        {
            if (!SetCatalog.Pumps.TryGetValue(model, out var name)) continue;
            var first = name.Split(' ')[0];
            names.Add(first == maker && name.Length > first.Length ? name[(first.Length + 1)..] : name);
            maker = first;
        }
        return string.Join(", ", names);
    }

    /// <summary>What Narrator calls a custom set's drawing.</summary>
    public static string Look(string look) => look switch
    {
        "wings" => L10n.T("Clip with two arms"),
        "grip" => L10n.T("Clip with a wide grip"),
        "spin" => L10n.T("Round, with a cap that turns"),
        "bell-clear" => L10n.T("With a grey inserter"),
        "bell-blue" => L10n.T("With a blue inserter"),
        "tower" => L10n.T("With a purple inserter"),
        "angled" => L10n.T("Angled, like an arrow"),
        "steel" => L10n.T("Two round pads"),
        "pod" => L10n.T("Pod"),
        "patch-small" => L10n.T("Small patch"),
        "patch-tube" => L10n.T("Patch with a short tube"),
        _ => L10n.T("Round, with a ring"),
    };
}
