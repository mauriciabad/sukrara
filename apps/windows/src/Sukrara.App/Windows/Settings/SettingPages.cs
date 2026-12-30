// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

// The settings as data (SettingPages.swift): a page is a SettingsForm, made anew from the model each time something
// changes, of groups of rows; a row says what it is, what it is set to, why it is greyed, and what a change does. The
// windows draw a form with one control per kind of row (Sukrara/Settings/RowViews.cs), the search looks through the same
// forms, and the tests read them, so a page, what the search finds and what is tested can't differ.
//
// To add a page: write its form (…Pane.cs, …Pages.cs) and name it in SettingsForms.

/// <summary>A page inside one of the first level. A setting has one page and several doors (docs/SETTINGS.md §5).</summary>
abstract record SettingsPage
{
    SettingsPage() { }

    // General
    public sealed record About : SettingsPage;
    // Source
    /// <summary>A service that brings the glucose: how it goes, its account, whose glucose.</summary>
    public sealed record Service(SourceKind Kind) : SettingsPage;
    /// <summary>A source picked that isn't set up yet: the one in use goes on until this connects.</summary>
    public sealed record Connect(SourceKind Kind) : SettingsPage;
    /// <summary>The Medtrum Nano's EasyView account, and whose pump it is.</summary>
    public sealed record Medtrum : SettingsPage;
    public sealed record ChoosePump : SettingsPage;
    public sealed record ChooseSource : SettingsPage;
    // Alerts
    /// <summary>One alert: when it alerts, how it sounds, a test.</summary>
    public sealed record Alert(AlertKind Kind) : SettingsPage;
    /// <summary>The same alert at night.</summary>
    public sealed record AtNight(AlertKind Kind) : SettingsPage;
    /// <summary>One rule of <i>Automatic mute</i>.</summary>
    public sealed record AutomaticMute(QuietRuleKind Rule) : SettingsPage;
    public sealed record FineTuning : SettingsPage;
    // Graph
    public sealed record TimeShown : SettingsPage;
    public sealed record Treatments : SettingsPage;
    public sealed record Part(GraphPart Shown) : SettingsPage;
    // Metrics
    public sealed record Metric(MetricSlot Slot) : SettingsPage;
    public sealed record PumpStatus : SettingsPage;
    public sealed record LastTreatment : SettingsPage;
    public sealed record MetricsShown : SettingsPage;
    public sealed record MetricsOrder : SettingsPage;
    public sealed record Ring : SettingsPage;
    /// <summary><i>Active insulin shape</i>, from Metrics.</summary>
    public sealed record InsulinShape : SettingsPage;
    // Insulin pump
    public sealed record ModeNames : SettingsPage;
    // Source
    /// <summary><i>Follow someone</i>: an invite link, its QR code or a phone nearby.</summary>
    public sealed record Follow : SettingsPage;

    /// <summary>The page's name, its rows' too.</summary>
    public string Title => this switch
    {
        About => L10n.T("About Sukrara"),
        Service s => SourceChoiceModel.Title(s.Kind),
        Connect c => SourceChoiceModel.Title(c.Kind),
        Medtrum => PumpSystem.Medtrum.Title,
        ChoosePump => L10n.T("Choose pump"),
        ChooseSource => L10n.T("Choose source"),
        Alert a => AlertsRangesPane.KindName(a.Kind),
        AtNight a => L10n.F($"{AlertsRangesPane.KindName(a.Kind)} at night"),
        AutomaticMute m => m.Rule.Name,
        FineTuning => L10n.T("Fine-tuning"),
        TimeShown => L10n.T("Time shown"),
        Treatments => L10n.T("Treatments"),
        Part p => p.Shown.PageTitle,
        Metric m => m.Slot.Title,
        PumpStatus => L10n.T("Pump status"),
        LastTreatment => L10n.T("Last treatment"),
        MetricsShown => L10n.T("Metrics shown"),
        MetricsOrder => L10n.T("Metrics order"),
        Ring => L10n.T("Time in range ring"),
        InsulinShape => L10n.T("Active insulin shape"),
        ModeNames => L10n.T("Mode names"),
        Follow => L10n.T("Follow someone"),
        _ => throw new InvalidOperationException($"{this} has no name"),
    };

    /// <summary>What it is called in a place ("alerts/very_low"): never shown.</summary>
    public string Id => this switch
    {
        Service s => s.Kind.RawValue,
        Connect c => $"connect_{c.Kind.RawValue}",
        Alert a => a.Kind.RawValue,
        AtNight a => $"night_{a.Kind.RawValue}",
        AutomaticMute m => m.Rule.RawValue,
        Part p => p.Shown.RawValue,
        Metric m => m.Slot.RawValue,
        _ => char.ToLowerInvariant(GetType().Name[0]) + GetType().Name[1..],
    };

    /// <summary>The page of a place's part; null = there is none.</summary>
    public static SettingsPage? Of(string id) =>
        SettingsPane.AllCases.SelectMany(p => p.Pages).FirstOrDefault(p => p.Id == id);
}

static class SettingsPanes
{
    extension(SettingsPane pane)
    {
        public string Title => pane switch
        {
            SettingsPane.General => L10n.T("General"),
            SettingsPane.Taskbar => L10n.T("Taskbar"),
            SettingsPane.Source => L10n.T("Source"),
            SettingsPane.Alerts => L10n.T("Alerts"),
            SettingsPane.Readings => L10n.T("Readings"),
            SettingsPane.Graph => L10n.T("Graph"),
            SettingsPane.Metrics => L10n.T("Metrics"),
            SettingsPane.Pump => L10n.T("Insulin pump"),
            _ => L10n.T("Infusion set"),
        };

        /// <summary>What the page holds.</summary>
        public string Help => pane switch
        {
            SettingsPane.General => L10n.T("Settings from, reading aloud, start with Windows and updates"),
            SettingsPane.Taskbar => L10n.T("Where you see your glucose and how it looks there"),
            SettingsPane.Source => L10n.T(
                "Where the glucose comes from: another Sukrara, Juggluco on this network or an online account"),
            SettingsPane.Alerts => L10n.T("When to alert, night alerts, automatic mute, sounds and fine-tuning"),
            SettingsPane.Readings => L10n.T("The unit, the ranges and the trend arrow"),
            SettingsPane.Graph => L10n.T("Time shown, lines, treatments and the sensor on the graph"),
            SettingsPane.Metrics => L10n.T(
                "Time in range, GMI, average, variability and the last treatment beside the value"),
            SettingsPane.Pump => L10n.T(
                "Your insulin pump, its reservoir and battery, and your names for its modes"),
            _ => L10n.T("The set you wear, its days and the sets you use"),
        };

        /// <summary>Its picture on the start page.</summary>
        public RowPicture Picture => pane switch
        {
            SettingsPane.General => new RowPicture.Glyph("\uE713"),  // a gear
            SettingsPane.Taskbar => new RowPicture.Glyph("\uE90E"),  // a bar at the bottom of a screen
            SettingsPane.Source => new RowPicture.Glyph("\uEC05"),   // waves from an antenna
            SettingsPane.Alerts => new RowPicture.Glyph("\uEA8F"),   // a bell
            SettingsPane.Readings => new RowPicture.Glyph("\uEB42"), // a drop
            SettingsPane.Graph => new RowPicture.Glyph("\uE9D2"),    // a chart
            SettingsPane.Metrics => new RowPicture.Glyph("\uEC4A"),  // a gauge
            SettingsPane.Pump => new RowPicture.Pane(PaneIcon.Pump),
            _ => new RowPicture.Pane(PaneIcon.Set),
        };

        /// <summary>The pages under it, in their order.</summary>
        public ValueList<SettingsPage> Pages => pane switch
        {
            SettingsPane.General => [new SettingsPage.About()],
            SettingsPane.Source =>
            [
                .. SourceKind.OfferedCases.Select(k => new SettingsPage.Service(k)),
                .. SourceKind.OfferedCases.Where(k => k.Connects).Select(k => new SettingsPage.Connect(k)),
                new SettingsPage.Medtrum(), new SettingsPage.ChoosePump(), new SettingsPage.ChooseSource(),
                new SettingsPage.Follow(),
            ],
            SettingsPane.Alerts =>
            [
                .. AlertKind.AllCases.Select(k => new SettingsPage.Alert(k)),
                .. AlertKind.AllCases.Select(k => new SettingsPage.AtNight(k)),
                .. QuietRuleKind.AllCases.Select(r => new SettingsPage.AutomaticMute(r)),
                new SettingsPage.FineTuning(),
            ],
            SettingsPane.Graph =>
            [
                new SettingsPage.TimeShown(), .. GraphPart.AllCases.Select(p => new SettingsPage.Part(p)),
                new SettingsPage.Treatments(),
            ],
            SettingsPane.Metrics =>
            [
                .. MetricSlot.AllCases.Select(s => new SettingsPage.Metric(s)), new SettingsPage.PumpStatus(),
                new SettingsPage.LastTreatment(), new SettingsPage.MetricsShown(), new SettingsPage.MetricsOrder(),
                new SettingsPage.Ring(), new SettingsPage.InsulinShape(),
            ],
            SettingsPane.Pump => [new SettingsPage.ModeNames()],
            _ => [],
        };

        /// <summary>This version has the page.</summary>
        public bool Exists => SettingsForms.Has(pane);

    }
}

/// <summary>What each page shows: THE list of the settings' pages. A page of the first level that isn't written yet stands
/// greyed on the start page, with its reason.</summary>
static class SettingsForms
{
    public static bool Has(SettingsPane pane) => Maker(pane) != null;

    /// <summary>The form of a page of the first level; null = this version doesn't have it.</summary>
    public static SettingsForm? Of(SettingsPane pane, SettingsHost host) => Maker(pane)?.Invoke(host);

    static Func<SettingsHost, SettingsForm>? Maker(SettingsPane pane) => pane switch
    {
        SettingsPane.General => GeneralPane.Form,
        SettingsPane.Taskbar => MenubarSection.Form,
        SettingsPane.Source => SourcePane.Form,
        SettingsPane.Alerts => AlertsRangesPane.Form,
        SettingsPane.Readings => host => ReadingsPane.Form(host.Model),
        SettingsPane.Graph => GraphPane.Form,
        SettingsPane.Metrics => MetricsPane.Form,
        SettingsPane.Pump => PumpPane.Form,
        SettingsPane.InfusionSet => InfusionSetPane.Form,
        _ => null,
    };

    /// <summary>A page inside another, also reached from the search: when what it holds comes from their phone, it says so
    /// under its preview, with the ways to change that.</summary>
    public static SettingsForm Of(SettingsPage page, SettingsHost host)
    {
        var form = Made(page, host);
        var theirs = Greyed.Theirs(true)!.Reason;
        if (!form.Rows.Any(r => r.Greyed?.Reason == theirs) || form.Sections.Any(s => s.Greyed?.Reason == theirs)) return form;
        var top = form.Sections.TakeWhile(s => s.Rows is [PreviewRow]).ToList();
        return new SettingsForm(
            [.. top, .. SharedSections.SettingsFrom(host.Model), .. form.Sections.Skip(top.Count)]);
    }

    static SettingsForm Made(SettingsPage page, SettingsHost host) => page switch
    {
        SettingsPage.About => AboutView.Form(host),
        SettingsPage.Service s => ServicePage.Form(host, s.Kind),
        SettingsPage.Connect c => ConnectPage.Form(host, c.Kind),
        SettingsPage.Medtrum => MedtrumPage.Form(host),
        SettingsPage.ChoosePump => ChooserPage.Pump(host),
        SettingsPage.ChooseSource => ChooserPage.Source(host),
        SettingsPage.Alert a => AlertDetails.Form(host, a.Kind),
        SettingsPage.AtNight a => NightDetails.Form(host.Model, a.Kind),
        SettingsPage.AutomaticMute m => QuietDetails.Form(host.Model, m.Rule),
        SettingsPage.FineTuning => FineTuning.Form(host.Model),
        SettingsPage.TimeShown => TimeShownPage.Form(host.Model),
        SettingsPage.Treatments => TreatmentsOnGraphPage.Form(host.Model),
        SettingsPage.Part { Shown: GraphPart.Line } => StatusLinePage.Form(host.Model),
        SettingsPage.Part p => GraphPartPage.Form(host.Model, p.Shown),
        SettingsPage.Metric m => MetricPage.Form(host.Model, m.Slot),
        SettingsPage.PumpStatus => PumpStatusPage.Form(host.Model),
        SettingsPage.LastTreatment => LastTreatmentPage.Form(host.Model),
        SettingsPage.MetricsShown => MetricsShownPage.Form(host.Model),
        SettingsPage.MetricsOrder => MetricsOrderPage.Form(host.Model),
        SettingsPage.Ring => TirRingPage.Form(host.Model),
        SettingsPage.InsulinShape => InsulinShapePage.Form(host.Model),
        SettingsPage.ModeNames => ModeNamesPage.Form(host),
        SettingsPage.Follow => FollowStep.Form(host),
        _ => throw new InvalidOperationException($"{page} has no form"),
    };

    /// <summary>What the settings show now: the start page, a page of the first level or one inside it.</summary>
    public static SettingsForm Shown(SettingsHost host) =>
        host.Model.Pages is [.., var page] ? Of(page, host)
        : host.Model.Pane is { } pane && Of(pane, host) is { } form ? form : Start(host.Model);

    /// <summary>The start page: a row per page, as Windows' Settings opens.</summary>
    static SettingsForm Start(SettingsModel model) => new(
    [
        .. model.StoreTrouble() is { } trouble
            ? [new SettingsSection([new NoticeRow(trouble)]) { Id = "trouble" }] : Array.Empty<SettingsSection>(),
        new SettingsSection([.. SettingsPane.AllCases.Select(p => new PageRow(p.Title, () => model.Go(p))
        {
            Detail = p.Help, Picture = p.Picture, Greyed = model.Missing(p),
        })]) { Id = "pages" },
    ]);
}

/// <summary>What a form is made from: the settings, and what only the running app has (its alerts, startup, updates, and
/// the ways out of the settings).</summary>
sealed record SettingsHost(SettingsModel Model)
{
    /// <summary>The running app; null = none (a test, a render).</summary>
    public AppModel? App { get; init; }
    /// <summary><i>Start with Windows</i>; null = this run may not touch it (a dev, fixture or test run).</summary>
    public LoginItem? Login { get; init; }
    /// <summary>The updater; null = this run has none.</summary>
    public Updates? Updates { get; init; }
    /// <summary>The other version of Sukrara for Windows; null = none here (a dev run, a test, a render).</summary>
    public OtherVersion? Other { get; init; }
    /// <summary>Her infusion sets; null = none here (a test, a render).</summary>
    public InfusionSetModel? Sets { get; init; }
    /// <summary>Following someone; null = none here (a test, a render).</summary>
    public FollowModel? Follow { get; init; }
    /// <summary>Leaving whoever is followed, and what is asked before; null = none here.</summary>
    public LeaveLinkModel? Leave { get; init; }
    /// <summary>Lets the person choose a picture's file; null = they chose none.</summary>
    public Func<Task<string?>> PickPicture { get; init; } = () => Task.FromResult<string?>(null);
    /// <summary>Opens the name and picture this PC has for whom it follows.</summary>
    public Action EditProfile { get; init; } = () => { };
    /// <summary>The sources: what is typed, chosen and asked about them; null = none here (a test, a render).</summary>
    public SourceSettings? Sources { get; init; }
    /// <summary>Plays an alert sound of a pack once (▶); null = this run makes no sound.</summary>
    public Action<string, AlertKind>? Play { get; init; }

    /// <summary><i>Send test alert</i>: how it went is said on the alert's page.</summary>
    public void SendTest(AlertKind kind)
    {
        if (App is not { } app) return;
        MainActor.Start(async () =>
        {
            var shown = await app.SendTestAlert(kind);
            Model.CheckNotifications();
            Model.TestSent(kind, shown);
        });
    }

    /// <summary><i>Let Sukrara through</i>: Windows asks the person at the first important notification. It is sent as they turn it on, or
    /// Windows would ask at the first alert, which waits meanwhile.</summary>
    public void LetThrough(bool on)
    {
        Model.Choose(on, WindowsSettings.ThroughFocus);
        if (Model.FocusStatus == FocusStatus.NotAsked) App?.AskImportantNotifications();
    }

    /// <summary>Opens the card guide.</summary>
    public Action OpenGuide { get; init; } = () => { };
    /// <summary>Opens a page of Windows' Settings or of the web.</summary>
    public Action<string> OpenLink { get; init; } = _ => { };
    public Action Quit { get; init; } = () => { };
    /// <summary>Asks a question over the page.</summary>
    public Action<Question> Ask { get; init; } = _ => { };
}

/// <summary>What a page shows, top to bottom. Its name is the path's last.</summary>
sealed record SettingsForm(ValueList<SettingsSection> Sections)
{
    /// <summary>Told when the page comes on screen and when it goes, for one that works only there; null = nobody asks.
    /// </summary>
    public Action<bool>? OnScreen { get; init; }

    public IEnumerable<SettingsRow> Rows => Sections.SelectMany(s => s.Rows);
}

/// <summary>Tells a page that wants to know (<see cref="SettingsForm.OnScreen"/>) when it comes on screen and when it goes: once
/// each, whatever WinUI says and in whichever order, for a window that closes doesn't say of everything in it that it is
/// unloaded.</summary>
sealed class PageOnScreen
{
    Action<bool>? wants, told;
    bool loaded;

    /// <summary>What is shown now.</summary>
    public void Shows(SettingsForm form)
    {
        wants = form.OnScreen;
        Tell();
    }

    /// <summary>It is in a window that shows it, or not.</summary>
    public void Loaded(bool now)
    {
        loaded = now;
        Tell();
    }

    /// <summary>What it is told may change the page, which comes here again: whom to tell is settled before.</summary>
    void Tell()
    {
        var (before, now) = (told, loaded ? wants : null);
        // the same page made anew is told once
        if (before == now) return;
        told = now;
        before?.Invoke(false);
        now?.Invoke(true);
    }
}

/// <summary>A group of rows under its title.</summary>
sealed record SettingsSection(ValueList<SettingsRow> Rows)
{
    public string? Title { get; init; }
    /// <summary>The one reason everything in it is greyed for (docs/SETTINGS.md §2).</summary>
    public Greyed? Greyed { get; init; }
    /// <summary>What to know before its rows.</summary>
    public string? Intro { get; init; }
    /// <summary>What it all means, under the rows.</summary>
    public string? Footer { get; init; }
    /// <summary>Buttons after the footer.</summary>
    public ValueList<Act> Buttons { get; init; } = [];
    /// <summary>What it is among the page's groups: its title, unless it has none or it changes.</summary>
    public string Id { get => field ?? Title ?? ""; init; }
}

// MARK: rows

/// <summary>A row's words, with a picture before them: its title, what it is (never only its value), and why it can't be
/// used.</summary>
abstract record SettingsRow(string Title)
{
    public string? Detail { get; init; }
    public RowPicture? Picture { get; init; }
    /// <summary>Why it can't be used now.</summary>
    public Greyed? Greyed { get; init; }
    /// <summary>The reason stands on the row; false = the group's title or the row above says it.</summary>
    public bool Says { get; init; } = true;
    /// <summary>The settings it changes, by their ids in the schema (contracts/settings/settings.json).</summary>
    public ValueList<string> Settings { get; init; } = [];
    /// <summary>What it is among its group's rows: the same one after a change is the same control, so what is being typed
    /// and the keyboard's focus stay. Its title, unless that changes.</summary>
    public string Id { get => field ?? Title; init; }

    /// <summary>The reason as the row writes it.</summary>
    public string? Reason => Says ? Greyed?.Reason : null;
}

/// <summary>How something goes that isn't the person's to set (a source, a sign-in): its symbol, its words and what helps.
/// Narrator says it when it changes.</summary>
sealed record StatusRow(string Title) : SettingsRow(Title)
{
    /// <summary>It is on its way: a ring that turns, in the symbol's place.</summary>
    public bool Busy { get; init; }
    public ValueList<Act> Buttons { get; init; } = [];
}

/// <summary>How the glucose and the pump reach Sukrara, as the small map (<c>FlowLine</c>).</summary>
/// <param name="Dimmed">Nothing of it can be chosen.</param>
sealed record MapRow(FlowPicture Map, bool Dimmed = false) : SettingsRow(L10n.T("Map"));

/// <summary>A row that opens a page: its words, the value it has now and a chevron. Greyed it still opens, so people see
/// what is there (docs/SETTINGS.md §2).</summary>
sealed record PageRow(string Title, Action Open) : SettingsRow(Title)
{
    /// <summary>The value in words ("12 h", "On") and as Narrator says it ("12 hours").</summary>
    public string? Value { get; init; }
    public string? Spoken { get; init; }
    /// <summary>Its detail says what stopped: in red.</summary>
    public bool Broken { get; init; }
    /// <summary>What it names was chosen and doesn't show: its picture is dimmed, so it never looks in use.</summary>
    public bool Unused { get; init; }
}

/// <summary>A switch with its description. With <see cref="Open"/> the row also opens the page with its options, as
/// Windows' Settings has them (the Mac's <c>ToggleDetailsRow</c>).</summary>
sealed record SwitchRow(string Title, bool IsOn, Action<bool> Set) : SettingsRow(Title)
{
    public Action? Open { get; init; }
    /// <summary>Where a switch this PC shows but doesn't decide comes from: it stands in words then (<i>On — from
    /// Marta</i>). Null = this PC's own.</summary>
    public string? From { get; init; }
}

/// <summary>One of several that go together: a check box.</summary>
sealed record CheckRow(string Title, bool IsOn, Action<bool> Set) : SettingsRow(Title);

/// <summary>A value in words, or only buttons.</summary>
sealed record TextRow(string Title) : SettingsRow(Title)
{
    public string? Value { get; init; }
    /// <summary>Where a value this PC doesn't decide comes from ("from Marta").</summary>
    public string? From { get; init; }
    public ValueList<Act> Buttons { get; init; } = [];
}

/// <summary>The top of a page about something she wears (WornHeader.swift; docs/SETTINGS.md §5: one component): its picture,
/// what it is, how it is doing now as the card says it, and what is done about it.</summary>
sealed record WornRow(string Title) : SettingsRow(Title)
{
    /// <summary>The side of its picture, points.</summary>
    public const double Side = 64;

    /// <summary>How it is doing now, in words.</summary>
    public string? State { get; init; }
    /// <summary>The card's own icon of it, before the words; null = nothing to point out.</summary>
    public RowPicture? StateIcon { get; init; }
    /// <summary>The words' colour, as on the card.</summary>
    public CareLevel Level { get; init; } = CareLevel.Ok;
    public Act? Button { get; init; }
}

/// <summary>A text typed in the row, saved as it is typed.</summary>
sealed record FieldRow(string Title, string Text, Action<string> Set) : SettingsRow(Title)
{
    /// <summary>Whether a text can be typed at all (its length): one that can't is refused at the key.</summary>
    public Func<string, bool>? Accepts { get; init; }
    /// <summary>Why what is typed isn't saved, said in red under the field; null = it is.</summary>
    public Func<string, string?>? Wrong { get; init; }
    /// <summary>Where a text this PC doesn't decide comes from: it stands in words then. Null = this PC's own.</summary>
    public string? From { get; init; }
    /// <summary>Enter in it.</summary>
    public Action? Submit { get; init; }
    /// <summary>What it holds is on its way.</summary>
    public bool Locked { get; init; }

    /// <summary>Not what is typed: it may be somebody's address, with a token in it.</summary>
    public override string ToString() => $"{nameof(FieldRow)} {Id}";
}

/// <summary>What is typed where nobody may read it: it is in no form, no setting and no log, only here until it is sent.
/// </summary>
sealed class SecretText
{
    public string Text { get; private set; } = "";
    public bool IsEmpty => Text.Length == 0;

    public void Type(string text) => Text = text;
    public void Forget() => Text = "";

    public override string ToString() => IsEmpty ? "" : "(not shown)";
}

/// <summary>A password or a key typed in the row.</summary>
/// <param name="Edited">Something was typed.</param>
sealed record SecretRow(string Title, SecretText Typed, Action Edited) : SettingsRow(Title)
{
    /// <summary>Enter in it.</summary>
    public Action? Submit { get; init; }
    /// <summary>Counts how often it was asked for: the cursor goes into it then.</summary>
    public int Asked { get; init; }
    /// <summary>What it holds is on its way.</summary>
    public bool Locked { get; init; }
}

/// <summary>A moment: a day and a time of day.</summary>
sealed record MomentRow(string Title, DateTimeOffset Moment, Action<DateTimeOffset> Set) : SettingsRow(Title)
{
    public DateTimeOffset? Earliest { get; init; }
    public DateTimeOffset? Latest { get; init; }
    /// <summary>What it leads to, or why it can't be, under it.</summary>
    public string? Note { get; init; }
    public bool Wrong { get; init; }
}

/// <summary>THE number input (<see cref="NumberEntry"/>).</summary>
sealed record NumberRow(string Title, NumberSpec Format, double Number, Action<double> Set) : SettingsRow(Title)
{
    /// <summary>The unit a glucose format is shown and typed in.</summary>
    public GlucoseUnit Unit { get; init; } = GlucoseUnit.Mgdl;
    /// <summary>Where a value this PC doesn't decide comes from: it stands in words then. Null = this PC's own.</summary>
    public string? From { get; init; }
    /// <summary>What a value means, under the row ("Low: 56–69 mg/dL"): the value set, or while typing a valid one, that
    /// one.</summary>
    public Func<double, string?>? Span { get; init; }
    /// <summary>A place that can follow the panel (docs/38): the panel's value. The format's <c>same_as_app</c> value is then
    /// the first choice, "Same as the panel (12 h)".</summary>
    public double? Follows { get; init; }
    /// <summary>Why a value can't be chosen (another metric has it); said under the row, and the value stays as it was.
    /// </summary>
    public Func<double, string?>? Refuse { get; init; }
    /// <summary>A button after the number (<i>Add</i>): it waits while what is typed isn't a value the row takes.</summary>
    public Act? Button { get; init; }
    /// <summary>The numbers are confirmed together with a button: a right one counts from the key that makes it right, and
    /// the button waits for a wrong one. Null = each is set by itself, on Enter or as the cursor leaves.</summary>
    public NumberDraft? Draft { get; init; }
}

/// <summary>A choice from a list that opens (a combo box).</summary>
/// <param name="Selected">The one in use, by its place in <paramref name="Choices"/>; -1 = none.</param>
sealed record PickerRow(string Title, ValueList<string> Choices, int Selected, Action<int> Pick) : SettingsRow(Title)
{
    /// <summary>Where a choice this PC doesn't make comes from: it stands in words then. Null = this PC's own.</summary>
    public string? From { get; init; }
    /// <summary>What Narrator says of the choice in use, where its name isn't enough.</summary>
    public string? Spoken { get; init; }
    /// <summary>A button after the list (▶).</summary>
    public Act? Button { get; init; }

    /// <summary>A list of <paramref name="values"/>, each by its <paramref name="name"/>.</summary>
    public static PickerRow Of<T>(
        string title, IReadOnlyList<T> values, Func<T, string> name, T selected, Action<T> set) =>
        new(title, [.. values.Select(name)], Place(values, selected), i => set(values[i]));

    internal static int Place<T>(IReadOnlyList<T> values, T selected)
    {
        for (var i = 0; i < values.Count; i++)
            if (EqualityComparer<T>.Default.Equals(values[i], selected)) return i;
        return -1;
    }
}

/// <summary>One of a <see cref="OptionsRow"/>.</summary>
sealed record RowOption(string Title)
{
    public string? Detail { get; init; }
    /// <summary><i>Recommended</i>, right after the title.</summary>
    public string? Mark { get; init; }
    /// <summary>Why this one can't be chosen.</summary>
    public Greyed? Greyed { get; init; }
    /// <summary>Its look.</summary>
    public ValueList<RowPicture> Pictures { get; init; } = [];
}

/// <summary>THE single choice whose options are all in sight, each with what it is and its look (the Mac's
/// <c>RadioChoice</c> and <c>PictureChoice</c>): radio buttons.</summary>
sealed record OptionsRow(string Title, ValueList<RowOption> Options, int Selected, Action<int> Pick) : SettingsRow(Title)
{
    /// <summary>Where each option's pictures stand: before its words, or under them.</summary>
    public bool Before { get; init; }
    /// <summary>Its title stands over the options: false where the group's title is the same.</summary>
    public bool Titled { get; init; } = true;

    public static OptionsRow Of<T>(
        string title, IReadOnlyList<T> values, Func<T, RowOption> option, T selected, Action<T> set) =>
        new(title, [.. values.Select(option)], PickerRow.Place(values, selected), i => set(values[i]));
}

/// <summary>A time of day, minutes after midnight.</summary>
sealed record TimeRow(string Title, int Minute, Action<int> Set) : SettingsRow(Title);

/// <summary>A warning or a tip among the rows.</summary>
sealed record NoticeRow(NoticeContent Content) : SettingsRow(Content.Title);

/// <summary>THE preview of a page (docs/SETTINGS.md §3): what it changes, by the renderer, with made-up data or their own.
/// It keeps its height whatever the rows below change.</summary>
/// <param name="Shown">Its picture, of the example or theirs.</param>
/// <param name="Yours"><i>Your data</i> is chosen, and there is some.</param>
sealed record PreviewRow(RowPicture Shown, bool Yours, Action<bool> SetYours) : SettingsRow(L10n.T("Preview"))
{
    /// <summary>One line about it, under it.</summary>
    public string? Note { get; init; }
    /// <summary>Why there is nothing of theirs to show.</summary>
    public Greyed? YoursGreyed { get; init; }
}

/// <summary>A drawing alone, across the row (the rewards, how to read the shape).</summary>
/// <param name="Spoken">What it says to Narrator; null = the rows beside it say it.</param>
sealed record PictureRow(string Title, RowPicture Shown, string? Spoken = null) : SettingsRow(Title);

/// <summary>Which parts of each kind's marks show under the graph, as one table of check boxes.</summary>
sealed record MarksRow(string Title, MarkShow Marks, Action<string, string, bool> Set) : SettingsRow(Title);

/// <summary>An order to change by dragging, or with a row's menu and keys.</summary>
sealed record OrderRow(string Title, ValueList<Band> Order, Action<ValueList<Band>> Set) : SettingsRow(Title);

// MARK: groups several pages share

static class SharedSections
{
    /// <summary>A page's last thing: its reset.</summary>
    public static SettingsSection Reset(string label, Greyed? why, Action reset) => new([])
    {
        Id = "reset",
        Buttons = [new Act(label, reset) { Greyed = why }],
    };

    /// <summary>THE first row of a page that needs a pump (Android <c>ChoosePumpRow</c>), while its data doesn't come.
    /// </summary>
    public static ValueList<SettingsSection> ChoosePump(SettingsModel model) => model.PumpNeeds is not { } needs ? [] :
    [
        new SettingsSection(
        [
            new TextRow(L10n.T("Insulin pump"))
            {
                Detail = model.PumpUser ? needs.Reason : L10n.T("This page needs one"),
                Buttons = model.PumpUser ? [] : [PumpHeader.Choose(model)],
            },
        ]) { Id = "choose-pump" },
    ];

    /// <summary><i>See also</i>: the other places of the same thing, at a page's end.</summary>
    public static SettingsSection SeeAlso(params ReadOnlySpan<SettingsRow> links) =>
        new(ValueList.Create(links)) { Title = L10n.T("See also") };

    public static PageRow Link(SettingsModel model, SettingsPane pane, string detail) =>
        new(pane.Title, () => model.Go(pane)) { Detail = detail, Greyed = model.Missing(pane) };

    public static PageRow Link(SettingsModel model, SettingsPage page, string detail) =>
        new(page.Title, () => model.Open(page)) { Detail = detail };

    /// <summary>The preview, a page's first group.</summary>
    public static SettingsSection Preview(PreviewRow preview) => new([preview]) { Id = "preview" };

    /// <summary>Where the page's settings come from outside Custom (everything mirrored below it is greyed), with the ways
    /// to change that.</summary>
    public static ValueList<SettingsSection> SettingsFrom(SettingsModel model) => model.Editable ? [] :
    [
        new SettingsSection(
        [
            new TextRow(L10n.T("Settings from"))
            {
                Value = SettingsFromPicker.Name(model.SettingsFrom, model),
                Detail = model.InUse + " " + L10n.T("To change these on this PC, choose This PC's own."),
                Buttons =
                [
                    new Act(L10n.T("Use my own settings"), model.UseOwn),
                    new Act(L10n.T("Change…"), () => model.Go(SettingsPane.General)),
                ],
            },
        ]) { Id = "settings-from" },
    ];
}
