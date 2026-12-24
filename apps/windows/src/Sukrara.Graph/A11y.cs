// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Text;
using Sukrara.Core;

namespace Sukrara.Graph;

/// <summary>Every word of a card, English and Spanish (A11y.swift): what it draws (<c>Drawn</c>: the pill, durations,
/// periods, the value's place) and what Narrator says (Android: core/graph <c>values*/strings.xml</c>, the same
/// wording; contracts/graph/words holds the drawn words of both languages, contracts/graph/spoken the sentences both
/// say). Kept in code, as on the Mac. Equal when they are the same language with the same number format.</summary>
public sealed record CardWords
{
    CardWords() { }

    /// <summary>The language: a sentence's capital letter, the decimal separator (<see cref="Current"/>: with this PC's
    /// region).</summary>
    internal CultureInfo Locale { get; private init; } = CultureInfo.InvariantCulture;

    /// <summary>What the card draws.</summary>
    internal DrawnWords Drawn { get; private init; } = null!;
    internal PumpSpokenWords Pump { get; private init; } = null!;

    /// <summary>The units as said (the Mac's <c>unit</c>; <see cref="Unit"/> picks one).</summary>
    internal (string Mgdl, string Mmol) UnitWords { get; private init; }
    internal Func<string, string> Below { get; private init; } = null!;
    internal Func<string, string> Above { get; private init; } = null!;
    internal string Old { get; private init; } = "";
    internal string InRange { get; private init; } = "";
    internal string JustNow { get; private init; } = "";
    internal Func<string, string> Ago { get; private init; } = null!;

    /// <summary>One word per arrow (contracts/graph/trend <c>words</c>; the Mac's <c>trend</c>).</summary>
    internal (string Unknown, string Steady, string Rising, string RisingFast, string RisingVeryFast, string Falling,
        string FallingFast, string FallingVeryFast) TrendWords
    { get; private init; }

    /// <summary>The range words the card draws (<see cref="RangeState"/>), in the sentence's lower case (the Mac's
    /// <c>range</c>).</summary>
    internal (string VeryLow, string Low, string High, string VeryHigh, string ExtremelyHigh) RangeWords { get; private init; }
    internal string NoReadings { get; private init; } = "";
    internal Func<string, string> NoReadingSince { get; private init; } = null!;

    /// <summary>LibreView's maintenance after "no reading since": with its end, or without one.</summary>
    internal Func<string, string> MaintenanceUntil { get; private init; } = null!;
    internal string Maintenance { get; private init; } = "";

    /// <summary>A card without a value: when its data is from (the graph widgets, <see cref="AgeMark"/>).</summary>
    internal Func<string, string> LastReading { get; private init; } = null!;

    /// <summary>The time left in a sentence: <c>one</c> = it is a single unit ("queda 1 h", "quedan 1 h 30
    /// min").</summary>
    internal Func<string, bool, string> WarmingUp { get; private init; } = null!;
    internal string AlmostReady { get; private init; } = "";
    internal string SensorEnded { get; private init; } = "";
    /// <summary>"Sensor ended. Replace it in …" (the app, <c>Drawn.App</c>).</summary>
    internal Func<string, string> SensorEndedInApp { get; private init; } = null!;
    /// <summary>"Sensor ended. Replace it on your pump" (MiniMed).</summary>
    internal string SensorEndedOnPump { get; private init; } = "";
    internal Func<string, string> SensorEnds { get; private init; } = null!;
    /// <summary>"Sensor 9 min past its end": it still sends (#343).</summary>
    internal Func<string, string> SensorPastEnd { get; private init; } = null!;
    internal Func<int, string> Days { get; private init; } = null!;
    internal Func<int, string> Hours { get; private init; } = null!;

    /// <summary>The status pill's sentence: the action an alert asks for, and the mutes with the time left.</summary>
    internal string EatCarbs { get; private init; } = "";
    internal string TakeInsulin { get; private init; } = "";
    internal string MutedForever { get; private init; } = "";
    internal Func<string, bool, string> MutedLeft { get; private init; } = null!;
    /// <summary>(low, left, one).</summary>
    internal Func<bool, string, bool, string> SideMuted { get; private init; } = null!;
    internal Func<bool, string> SideForever { get; private init; } = null!;
    internal Func<string, bool, string> LowAfterCarbs { get; private init; } = null!;
    internal Func<string, bool, string> HighAfterInsulin { get; private init; } = null!;

    /// <summary>A slot: the number it draws and its window.</summary>
    internal Func<string, string, string> SlotInRange { get; private init; } = null!;
    internal Func<string, string, string> SlotVeryGood { get; private init; } = null!;
    internal Func<string, string, string> SlotGmi { get; private init; } = null!;
    internal Func<string, string, string> SlotAverage { get; private init; } = null!;
    internal Func<string, string, string> SlotCv { get; private init; } = null!;

    /// <summary>An amount with its unit, singular for exactly one.</summary>
    internal Func<string, bool, string> Units { get; private init; } = null!;
    internal Func<string, bool, string> Grams { get; private init; } = null!;

    /// <summary>A treatment: its amount and its age.</summary>
    internal Func<string, string, string> LastRapid { get; private init; } = null!;
    internal Func<string, string, string> LastLong { get; private init; } = null!;
    internal Func<string, string, string> LastCarbs { get; private init; } = null!;
    internal Func<string, string> LastNote { get; private init; } = null!;

    /// <summary>(hours, in range, below, above).</summary>
    internal Func<int, int, int, int, string> Chart { get; private init; } = null!;
    internal Func<int, string> ChartEmpty { get; private init; } = null!;

    public static readonly CardWords En = new()
    {
        Locale = CultureInfo.GetCultureInfo("en"),
        Drawn = new DrawnWords
        {
            Durations = DurationWords.En,
            EatCarbs = "Eat carbs",
            CarbsShort = "Carbs",
            TakeInsulin = "Take insulin",
            InsulinShort = "Insulin",
            Muted = "Muted",
            ReplaceSensor = "Replace sensor",
            ReplaceSensorShort = "Sensor",
            SensorEndedPill = "Ended · Replace sensor",
            SensorEndedPillShort = "Ended",
            BackToNow = "Now",
            Now = "now",
            MutedFor = left => $"Muted · {left}",
            TimeLeft = (left, _) => $"{left} left",
            PeriodDays = n => $"{n}d",
            PeriodHours = n => $"{n}h",
            Average = "avg",
            Gmi = "GMI",
            Cv = "CV",
            NoReadingsYet = "No readings yet",
            NoReadingSince = "No reading since",
            SensorEnded = "Sensor ended",
            WarmingUp = "Warming up",
            AlmostReady = "Almost ready",
            WaitingReading = "Waiting for the first reading",
            ReadyAt = time => $"Ready at {time}",
            Maintenance = "LibreView maintenance",
            Until = time => $"until {time}",
            ReplaceInApp = app => $"Replace in {app}",
            SensorEndedInApp = app => $"Ended · Replace in {app}",
            AppLibre = "Libre app",
            AppDexcom = "Dexcom app",
            AppJuggluco = "Juggluco",
            AppIts = "its app",
            ReplaceOnPump = "Replace on your pump",
            SensorEndedOnPump = "Ended · Replace on your pump",
            PumpStopped = "stopped",
            PumpNoData = "no data",
            PumpOf = dose => $"of {dose}",
            PumpAgo = age => $"{age} ago",
            Pump = new PumpDrawnWords
            {
                Paused = "suspended",
                Limited = "limited",
                Manual = "manual",
                Extended = "extended",
                Modes = new Dictionary<string, string>
                {
                    ["boost"] = "Boost",
                    ["premeal"] = "Pre-Meal",
                    ["temptarget"] = "Temp Target",
                    ["activity"] = "Activity",
                    ["exercise"] = "Exercise",
                    ["easeoff"] = "Ease-off",
                    ["sleep"] = "Sleep",
                    ["more"] = "More insulin",
                    ["less"] = "Less insulin",
                },
                DeliveryStopped = "Delivery stopped",
                FlowBlocked = "Insulin flow blocked",
                InsulinStopped = "Insulin stopped",
                StoppedShort = "Stopped",
                BlockedShort = "Blocked",
                EnterBg = "Enter BG",
                EnterBgShort = "BG",
                LimitedPill = "Automation limited",
                LimitedShort = "Limited",
            },
        },
        Pump = new PumpSpokenWords
        {
            Stopped = "Insulin stopped by the pump",
            PauseOver = "Insulin still suspended",
            Paused = "Insulin suspended",
            Extended = "Extended bolus",
            Limited = "Automation limited",
            Manual = "Manual mode",
            More = "More insulin",
            Less = "Less insulin",
            Sleep = "Sleep",
            Bolus = (count, dose) => $"Bolus going in, {count} of {dose}",
            BolusShare = share => $"Bolus going in, {share}",
            ToCome = units => $"{units} still to come",
            Left = (head, left, _) => $"{head}, {left} left",
            Since = (head, time) => $"{head} for {time}",
            Rate = units => $"{units} per hour",
            Old = "old pump data",
            NoData = "No pump data",
        },
        UnitWords = ("milligrams per decilitre", "millimoles per litre"),
        Below = x => $"below {x}",
        Above = x => $"above {x}",
        Old = "old reading",
        InRange = "in range",
        JustNow = "just now",
        Ago = age => $"{age} ago",
        TrendWords = (
            "trend unknown", "steady", "rising", "rising fast", "rising very fast", "falling", "falling fast",
            "falling very fast"),
        RangeWords = ("very low", "low", "high", "very high", "extremely high"),
        NoReadings = "Glucose: no readings yet",
        NoReadingSince = time => $"Glucose: no reading since {time}",
        MaintenanceUntil = time => $"LibreView maintenance until {time}",
        Maintenance = "LibreView maintenance",
        LastReading = time => $"Glucose: last reading {time}",
        WarmingUp = (left, _) => $"Sensor warming up, {left} left",
        AlmostReady = "Sensor almost ready, waiting for the first reading",
        SensorEnded = "Sensor ended. Replace sensor",
        SensorEndedInApp = app => $"Sensor ended. Replace it in {app}",
        SensorEndedOnPump = "Sensor ended. Replace it on your pump",
        SensorEnds = left => $"Sensor ends in {left}",
        SensorPastEnd = since => $"Sensor {since} past its end",
        Days = n => n == 1 ? "1 day" : $"{n} days",
        Hours = n => n == 1 ? "1 hour" : $"{n} hours",
        EatCarbs = "Eat carbs",
        TakeInsulin = "Take insulin",
        MutedForever = "Alerts muted until you turn it off",
        MutedLeft = (left, _) => $"Alerts muted, {left} left",
        SideMuted = (low, left, _) => $"{(low ? "Low" : "High")} alerts muted, {left} left",
        SideForever = low => $"{(low ? "Low" : "High")} alerts muted until you turn it off",
        LowAfterCarbs = (left, _) => $"Low alerts muted after carbs, {left} left",
        HighAfterInsulin = (left, _) => $"High alerts muted after insulin, {left} left",
        SlotInRange = (n, period) => $"{n}% in range over {period}",
        SlotVeryGood = (n, period) => $"{n}% very good over {period}",
        SlotGmi = (n, period) => $"GMI {n}% over {period}",
        SlotAverage = (n, period) => $"Average {n} over {period}",
        SlotCv = (n, period) => $"Variability {n}% over {period}",
        Units = (n, one) => $"{n} {(one ? "unit" : "units")}",
        Grams = (n, one) => $"{n} {(one ? "gram" : "grams")}",
        LastRapid = (amount, age) => $"{age}, rapid insulin {amount}",
        LastLong = (amount, age) => $"{age}, long-acting insulin {amount}",
        LastCarbs = (amount, age) => $"{age}, carbs {amount}",
        LastNote = age => $"{age}, note",
        Chart = (hours, inRange, below, above) => $"Last {hours} hours: {inRange}% in range, {below}% below, {above}% above",
        ChartEmpty = hours => $"Last {hours} hours: no data",
    };

    public static readonly CardWords Es = new()
    {
        Locale = CultureInfo.GetCultureInfo("es"),
        Drawn = new DrawnWords
        {
            Durations = DurationWords.Es,
            EatCarbs = "Come hidratos",
            CarbsShort = "Hidratos",
            TakeInsulin = "Ponte insulina",
            InsulinShort = "Insulina",
            Muted = "Silenciadas",
            ReplaceSensor = "Cambiar sensor",
            ReplaceSensorShort = "Sensor",
            SensorEndedPill = "Terminado · Cambiar sensor",
            SensorEndedPillShort = "Terminado",
            BackToNow = "Ahora",
            Now = "ahora",
            MutedFor = left => $"Silenciadas · {left}",
            TimeLeft = (left, one) => $"{Queda(one)} {left}",
            PeriodDays = n => $"{n} d",
            PeriodHours = n => $"{n} h",
            Average = "media",
            Gmi = "GMI",
            Cv = "CV",
            NoReadingsYet = "Aún no hay lecturas",
            NoReadingSince = "Sin lecturas desde",
            SensorEnded = "Sensor terminado",
            WarmingUp = "Calentando",
            AlmostReady = "Casi listo",
            WaitingReading = "Esperando la primera lectura",
            ReadyAt = time => $"Listo a las {time}",
            Maintenance = "Mantenimiento de LibreView",
            Until = time => $"hasta las {time}",
            ReplaceInApp = app => $"Cambiar en {app}",
            SensorEndedInApp = app => $"Terminado · Cambiar en {app}",
            AppLibre = "la app Libre",
            AppDexcom = "la app Dexcom",
            AppJuggluco = "Juggluco",
            AppIts = "su app",
            ReplaceOnPump = "Cambiar en tu bomba",
            SensorEndedOnPump = "Terminado · Cambiar en tu bomba",
            PumpStopped = "parada",
            PumpNoData = "sin datos",
            PumpOf = dose => $"de {dose}",
            PumpAgo = age => $"hace {age}",
            Pump = new PumpDrawnWords
            {
                Paused = "suspendida",
                Limited = "limitada",
                Manual = "manual",
                Extended = "extendido",
                Modes = new Dictionary<string, string>
                {
                    ["boost"] = "Boost",
                    ["premeal"] = "Precomida",
                    ["temptarget"] = "Obj. temporal",
                    ["activity"] = "Actividad",
                    ["exercise"] = "Ejercicio",
                    ["easeoff"] = "Ease-off",
                    ["sleep"] = "Sueño",
                    ["more"] = "Más insulina",
                    ["less"] = "Menos insulina",
                },
                DeliveryStopped = "Infusión detenida",
                FlowBlocked = "Flujo de insulina bloqueado",
                InsulinStopped = "Insulina detenida",
                StoppedShort = "Detenida",
                BlockedShort = "Bloqueado",
                EnterBg = "Introduce GS",
                EnterBgShort = "GS",
                LimitedPill = "Automatización limitada",
                LimitedShort = "Limitada",
            },
        },
        Pump = new PumpSpokenWords
        {
            Stopped = "Insulina detenida por la bomba",
            PauseOver = "Insulina aún suspendida",
            Paused = "Insulina suspendida",
            Extended = "Bolo extendido",
            Limited = "Automatización limitada",
            Manual = "Modo manual",
            More = "Más insulina",
            Less = "Menos insulina",
            Sleep = "Sueño",
            Bolus = (count, dose) => $"Bolo en curso, {count} de {dose}",
            BolusShare = share => $"Bolo en curso, {share}",
            ToCome = units => $"{units} por llegar",
            Left = (head, left, one) => $"{head}, {Queda(one)} {left}",
            Since = (head, time) => $"{head} desde hace {time}",
            Rate = units => $"{units} por hora",
            Old = "datos de la bomba antiguos",
            NoData = "Sin datos de la bomba",
        },
        UnitWords = ("miligramos por decilitro", "milimoles por litro"),
        Below = x => $"por debajo de {x}",
        Above = x => $"por encima de {x}",
        Old = "lectura antigua",
        InRange = "en rango",
        JustNow = "ahora mismo",
        Ago = age => $"hace {age}",
        TrendWords = (
            "tendencia desconocida", "estable", "subiendo", "subiendo rápido", "subiendo muy rápido", "bajando",
            "bajando rápido", "bajando muy rápido"),
        RangeWords = ("muy baja", "baja", "alta", "muy alta", "extremadamente alta"),
        NoReadings = "Glucosa: aún no hay lecturas",
        NoReadingSince = time => $"Glucosa: sin lecturas desde {time}",
        MaintenanceUntil = time => $"mantenimiento de LibreView hasta las {time}",
        Maintenance = "mantenimiento de LibreView",
        LastReading = time => $"Glucosa: última lectura {time}",
        WarmingUp = (left, one) => $"Sensor calentando, {Queda(one)} {left}",
        AlmostReady = "Sensor casi listo, esperando la primera lectura",
        SensorEnded = "Sensor terminado. Cambiar sensor",
        SensorEndedInApp = app => $"Sensor terminado. Cámbialo en {app}",
        SensorEndedOnPump = "Sensor terminado. Cámbialo en tu bomba",
        SensorEnds = left => $"El sensor termina en {left}",
        SensorPastEnd = since => $"El sensor lleva {since} en tiempo extra",
        Days = n => n == 1 ? "1 día" : $"{n} días",
        Hours = n => n == 1 ? "1 hora" : $"{n} horas",
        EatCarbs = "Come hidratos",
        TakeInsulin = "Ponte insulina",
        MutedForever = "Alertas silenciadas hasta que lo desactives",
        MutedLeft = (left, one) => $"Alertas silenciadas, {Queda(one)} {left}",
        SideMuted = (low, left, one) =>
            $"Alertas de glucosa {(low ? "baja" : "alta")} silenciadas, {Queda(one)} {left}",
        SideForever = low => $"Alertas de glucosa {(low ? "baja" : "alta")} silenciadas hasta que lo desactives",
        LowAfterCarbs = (left, one) => $"Alertas de glucosa baja silenciadas tras los hidratos, {Queda(one)} {left}",
        HighAfterInsulin = (left, one) => $"Alertas de glucosa alta silenciadas tras la insulina, {Queda(one)} {left}",
        SlotInRange = (n, period) => $"{n}% en rango durante {period}",
        SlotVeryGood = (n, period) => $"{n}% muy bien durante {period}",
        SlotGmi = (n, period) => $"GMI {n}% durante {period}",
        SlotAverage = (n, period) => $"Media {n} durante {period}",
        SlotCv = (n, period) => $"Variabilidad {n}% durante {period}",
        Units = (n, one) => $"{n} {(one ? "unidad" : "unidades")}",
        Grams = (n, one) => $"{n} {(one ? "gramo" : "gramos")}",
        LastRapid = (amount, age) => $"{age}, insulina rápida {amount}",
        LastLong = (amount, age) => $"{age}, insulina lenta {amount}",
        LastCarbs = (amount, age) => $"{age}, hidratos {amount}",
        LastNote = age => $"{age}, nota",
        Chart = (hours, inRange, below, above) =>
            $"Últimas {hours} horas: {inRange}% en rango, {below}% por debajo, {above}% por encima",
        ChartEmpty = hours => $"Últimas {hours} horas: sin datos",
    };

    static string Queda(bool one) => one ? "queda" : "quedan";

    /// <summary>The user's language among the two the app speaks (<c>AppLanguage</c>: the system's preferred order;
    /// English otherwise).</summary>
    public static CardWords Current
    {
        get
        {
            var language = AppLanguage.Current;
            var words = language == AppLanguage.Es ? Es : En;
            return words.Locale.Equals(language.Locale) ? words : words with { Locale = language.Locale };
        }
    }

    /// <summary>The language's code ("en", "es").</summary>
    public string Language => Locale.TwoLetterISOLanguageName;

    public bool Equals(CardWords? other) => other is not null && Locale.Equals(other.Locale);
    public override int GetHashCode() => Locale.GetHashCode();
    public override string ToString() => Locale.Name;

    /// <summary>What Narrator says of an ended sensor, with where to replace it (the Mac's
    /// <c>sensorEnded(_:)</c>).</summary>
    internal string SensorEndedIn(SensorRenew renew) =>
        renew == SensorRenew.Pump ? SensorEndedOnPump : Drawn.App(renew) is { } app ? SensorEndedInApp(app) : SensorEnded;

    /// <summary>LibreView's maintenance as said after "no reading since 22:04": "LibreView maintenance until
    /// 23:00".</summary>
    internal string Paused(CardPause p) =>
        p.Until is { } t ? MaintenanceUntil(Clock.Time(DateTimeOffset.FromTimeIntervalSince1970(t))) : Maintenance;

    // MARK: drawn words

    /// <summary>A short duration as the card draws it: "now" under a minute, else <c>Durations.Compact</c> ("12m" / "12
    /// min"); <paramref name="up"/> rounds partial minutes up (time left: "1m" until it is over).</summary>
    internal string Duration(double s, bool up = false)
    {
        var sec = (long)Math.Max(0, s);
        var m = up ? (sec + 59) / 60 : sec / 60;
        return m < 1 ? Drawn.Now : Durations.Compact((int)m, Drawn.Durations);
    }

    /// <summary>The pill's time left of a mute ending in <paramref name="minutes"/>: "45m left" / "quedan 45
    /// min".</summary>
    internal string TimeLeft(int minutes) =>
        Drawn.TimeLeft(Durations.Compact(minutes, Drawn.Durations), Durations.CompactIsOne(minutes));

    /// <summary>A slot's window: "1d", "12h" ("1 d", "12 h").</summary>
    internal string Period(double window)
    {
        var s = (int)window;
        return s % 86_400 == 0 ? Drawn.PeriodDays(s / 86_400) : Drawn.PeriodHours(s / 3_600);
    }

    /// <summary>A slot kind's short name under its number ("avg", "GMI", "CV"; a ring has none).</summary>
    internal string Short(SlotKind kind) => kind switch
    {
        SlotKind.Gmi => Drawn.Gmi,
        SlotKind.Average => Drawn.Average,
        SlotKind.Cv => Drawn.Cv,
        _ => "",
    };

    /// <summary>The range word the card draws under an out-of-range value ("Low", "Very high" / "Baja", "Muy
    /// alta").</summary>
    internal string RangeWord(RangeState r) => Sentence(Range(r));

    string Range(RangeState r) => r switch
    {
        RangeState.VeryLow => RangeWords.VeryLow,
        RangeState.Low => RangeWords.Low,
        RangeState.High => RangeWords.High,
        RangeState.VeryHigh => RangeWords.VeryHigh,
        _ => RangeWords.ExtremelyHigh,
    };

    internal string Unit(GlucoseUnit u) => u == GlucoseUnit.Mgdl ? UnitWords.Mgdl : UnitWords.Mmol;

    /// <summary>The trend in words, one word per arrow (the trend's band, <c>Trend</c>; null = unknown).</summary>
    internal string Trend(int? band)
    {
        if (band is not { } b) return TrendWords.Unknown;
        return Core.Trend.FromBand(b) switch
        {
            Core.Trend.RisingVeryFast => TrendWords.RisingVeryFast,
            Core.Trend.RisingFast => TrendWords.RisingFast,
            Core.Trend.Rising => TrendWords.Rising,
            Core.Trend.Steady => TrendWords.Steady,
            Core.Trend.Falling => TrendWords.Falling,
            Core.Trend.FallingFast => TrendWords.FallingFast,
            _ => TrendWords.FallingVeryFast,
        };
    }

    /// <summary>The range in words (never by colour alone): the card's range word (<see cref="RangeState"/>), "in
    /// range" inside it.</summary>
    internal string Range(int sgv, Bands b) => RangeState.Of(sgv, b) is { } r ? Range(r) : InRange;

    /// <summary>"just now" under a minute, else "2 min ago" / "1 h 5 min ago".</summary>
    internal string Age(double s) => s < 60 ? JustNow : Ago(Durations.Text((int)(s / 60)));

    /// <summary>A number the card drew ("6.7") with this language's decimal separator, so it is read as one
    /// number.</summary>
    internal string Decimal(string number)
    {
        var sep = Locale.NumberFormat.NumberDecimalSeparator;
        return number.Replace(".", sep, StringComparison.Ordinal).Replace(",", sep, StringComparison.Ordinal);
    }

    /// <summary><paramref name="s"/> as a sentence: its first letter a capital.</summary>
    internal string Sentence(string s)
    {
        var first = StringInfo.GetNextTextElementLength(s);
        return s[..first].ToUpper(Locale) + s[first..];
    }

    /// <summary>A mode by its <paramref name="name"/> as it arrived, else by what its <paramref name="kind"/> does, as
    /// the card says it.</summary>
    public string ModeName(string? name, OverrideKind kind) => Drawn.PumpMode(name, kind);

    /// <summary>"80%", "80 %".</summary>
    public string Percent(int n) => this.Floor.Percent(n.ToString(CultureInfo.InvariantCulture));
}

/// <summary>The words the card draws (the Mac's <c>CardWords.Drawn</c>; Android <c>CardWords</c>: the <c>badge_*</c>,
/// <c>chart_*</c>, <c>duration_*</c>, <c>period_*</c>, <c>slot_*</c> and <c>card_*</c> strings).</summary>
sealed record DrawnWords
{
    public required DurationWords Durations { get; init; }
    public required string EatCarbs { get; init; }
    public required string CarbsShort { get; init; }
    public required string TakeInsulin { get; init; }
    public required string InsulinShort { get; init; }
    public required string Muted { get; init; }
    public required string ReplaceSensor { get; init; }
    public required string ReplaceSensorShort { get; init; }
    /// <summary>The pill beside an ended sensor's value while its readings keep arriving (#3).</summary>
    public required string SensorEndedPill { get; init; }
    public required string SensorEndedPillShort { get; init; }
    public required string BackToNow { get; init; }
    /// <summary>"now" for a duration under a minute (a treatment logged this minute).</summary>
    public required string Now { get; init; }
    /// <summary>"Muted · 1h 20m" (Mute all, timed).</summary>
    public required Func<string, string> MutedFor { get; init; }
    /// <summary>"45m left" / "quedan 45 min": <c>one</c> = a single unit of 1 ("queda 1 min").</summary>
    public required Func<string, bool, string> TimeLeft { get; init; }
    /// <summary>A slot's window: "1d", "12h" / "1 d", "12 h".</summary>
    public required Func<int, string> PeriodDays { get; init; }
    public required Func<int, string> PeriodHours { get; init; }
    public required string Average { get; init; }
    public required string Gmi { get; init; }
    public required string Cv { get; init; }
    public required string NoReadingsYet { get; init; }
    public required string NoReadingSince { get; init; }
    public required string SensorEnded { get; init; }
    public required string WarmingUp { get; init; }
    public required string AlmostReady { get; init; }
    public required string WaitingReading { get; init; }
    public required Func<string, string> ReadyAt { get; init; }
    /// <summary>LibreView's maintenance in the value's place (<c>CardPause</c>): "LibreView maintenance", "until
    /// 23:00". </summary>
    public required string Maintenance { get; init; }
    public required Func<string, string> Until { get; init; }
    /// <summary>Where a new sensor is started, named on the ended sensor's pill ("Replace in …", "Ended · Replace in
    /// …") with the app (<see cref="SensorRenew"/>): the Libre app, the Dexcom app, Juggluco, a site's uploader ("its
    /// app").</summary>
    public required Func<string, string> ReplaceInApp { get; init; }
    public required Func<string, string> SensorEndedInApp { get; init; }
    public required string AppLibre { get; init; }
    public required string AppDexcom { get; init; }
    public required string AppJuggluco { get; init; }
    public required string AppIts { get; init; }
    /// <summary>MiniMed's pump starts the new sensor: whole sentences ("on", not the app template's "in").</summary>
    public required string ReplaceOnPump { get; init; }
    public required string SensorEndedOnPump { get; init; }
    /// <summary>The active-insulin shape (<c>PumpShape</c>): alone and stopped; no pump data; a bolus's "of 6.5u"; old
    /// data's "22m ago".</summary>
    public required string PumpStopped { get; init; }
    public required string PumpNoData { get; init; }
    public required Func<string, string> PumpOf { get; init; }
    public required Func<string, string> PumpAgo { get; init; }
    /// <summary>A pump state's words in its header slot and the pump's action pills (<c>PumpSlots</c>,
    /// <c>StatusBadge.Pump</c>).</summary>
    public required PumpDrawnWords Pump { get; init; }

    /// <summary>The app <paramref name="renew"/> names; null = Sukrara itself (or the pump: its own
    /// sentences).</summary>
    public string? App(SensorRenew renew) => renew switch
    {
        SensorRenew.LibreApp => AppLibre,
        SensorRenew.DexcomApp => AppDexcom,
        SensorRenew.Juggluco => AppJuggluco,
        SensorRenew.ItsApp => AppIts,
        _ => null,
    };

    /// <summary>The ended sensor's action pill: "Replace sensor", or where ("Replace in Libre app", "Replace on your
    /// pump"). </summary>
    public string ReplaceIn(SensorRenew renew) =>
        renew == SensorRenew.Pump ? ReplaceOnPump : App(renew) is { } app ? ReplaceInApp(app) : ReplaceSensor;

    /// <summary>The pill beside a value past the sensor's end: "Ended · Replace sensor", or where.</summary>
    public string SensorEndedIn(SensorRenew renew) =>
        renew == SensorRenew.Pump ? SensorEndedOnPump : App(renew) is { } app ? SensorEndedInApp(app) : SensorEndedPill;

    public string PumpPaused => Pump.Paused;
    public string PumpLimited => Pump.Limited;
    public string PumpManual => Pump.Manual;
    public string PumpExtended => Pump.Extended;

    /// <summary>A mode's word: the <paramref name="name"/> her system sends, in this language when it is one of the
    /// systems' known words ("Temp Target" → "Obj. temporal"), her own names as they are; without one what the kind
    /// does (More insulin, Less insulin, Sleep) (Android <c>CardWords.pumpMode</c>).</summary>
    public string PumpMode(string? name, OverrideKind kind)
    {
        if (name != null)
        {
            var key = string.Concat(name.ToLowerInvariant().EnumerateRunes().Where(Rune.IsLetter));
            if (Pump.Modes.TryGetValue(key, out var known)) return known;
            if (!string.IsNullOrWhiteSpace(name)) return name;
        }
        return Pump.Modes[kind switch { OverrideKind.More => "more", OverrideKind.Sleep => "sleep", _ => "less" }];
    }
}

/// <summary>The pump's drawn words (the Mac's <c>CardWords.PumpDrawn</c>; Android <c>CardWords</c>: <c>pump_slot_*</c>,
/// <c>pump_mode_*</c>, <c>pump_pill_*</c>).</summary>
sealed record PumpDrawnWords
{
    public required string Paused { get; init; }
    public required string Limited { get; init; }
    public required string Manual { get; init; }
    public required string Extended { get; init; }
    /// <summary>The systems' own mode words by their English letters, lower case ("temptarget" → "Obj.
    /// temporal").</summary>
    public required IReadOnlyDictionary<string, string> Modes { get; init; }
    public required string DeliveryStopped { get; init; }
    public required string FlowBlocked { get; init; }
    public required string InsulinStopped { get; init; }
    public required string StoppedShort { get; init; }
    public required string BlockedShort { get; init; }
    public required string EnterBg { get; init; }
    public required string EnterBgShort { get; init; }
    public required string LimitedPill { get; init; }
    public required string LimitedShort { get; init; }
}

/// <summary>What Narrator says of a pump state in its slot (the Mac's <c>CardWords.PumpSpoken</c>; Android
/// <c>a11y_pump_*</c>).</summary>
sealed record PumpSpokenWords
{
    public required string Stopped { get; init; }
    public required string PauseOver { get; init; }
    public required string Paused { get; init; }
    public required string Extended { get; init; }
    public required string Limited { get; init; }
    public required string Manual { get; init; }
    public required string More { get; init; }
    public required string Less { get; init; }
    public required string Sleep { get; init; }
    /// <summary>(count, dose): "Bolus going in, 3.0 of 6.5 units".</summary>
    public required Func<string, string, string> Bolus { get; init; }
    /// <summary>"Bolus going in, 40%": a source that says only its share (AAPS).</summary>
    public required Func<string, string> BolusShare { get; init; }
    /// <summary>"1.6 units still to come".</summary>
    public required Func<string, string> ToCome { get; init; }
    /// <summary>(head, left, one): "Insulin paused, 40 min left" (<c>one</c>: a single unit, "queda 1 min").</summary>
    public required Func<string, string, bool, string> Left { get; init; }
    /// <summary>(head, time): "Insulin paused for 15 min".</summary>
    public required Func<string, string, string> Since { get; init; }
    /// <summary>The active-insulin shape (<c>A11y.PumpShape</c>): "0.8 units per hour", old data's "old pump data",
    /// lost data's "No pump data".</summary>
    public required Func<string, string> Rate { get; init; }
    public required string Old { get; init; }
    public required string NoData { get; init; }
}

public static class CardTexts
{
    /// <summary>A value as the card writes it: in the card's language (<c>CardWords.Current</c>), "7.8" /
    /// "7,8".</summary>
    public static string CardText(this GlucoseUnit unit, int mgdl) => unit.Format(mgdl, CardWords.Current.Locale);
}

/// <summary>THE sentence Narrator says for the glucose card (#25; Android: graph/A11y.kt, the same sentence, both
/// checked by contracts/graph/spoken), on every surface that shows the card or its value: the tray icon, the panel and
/// the widgets. Most important first: the value with its unit (once), "old reading" when struck, the trend, the range
/// in words (never by colour alone), the age; the alert or mute the pill shows; the slots; the sensor's time left where
/// the card shows it; the chart summary. No symbols read as punctuation (arrows, "·", "&lt;"). Built from the decisions
/// the card draws with (<c>GlucoseCard.Face</c>, <c>StatusBadge.LookOf</c>, <c>SensorBadge.LookOf</c>,
/// <c>GlucoseCard.SlotItems</c>).</summary>
static class A11y
{
    /// <summary>A value with its unit, once: "112 milligrams per decilitre"; LO / HI as "below 40 …" / "above 400
    /// …".</summary>
    public static string Number(int sgv, GlucoseUnit unit, CardWords words)
    {
        string With(int mgdl) => $"{unit.Format(mgdl, words.Locale)} {words.Unit(unit)}";
        return GlucoseRange.IsLo(sgv) ? words.Below(With(GlucoseRange.Floor))
            : GlucoseRange.IsHi(sgv) ? words.Above(With(GlucoseRange.Ceiling)) : With(sgv);
    }

    /// <summary>A past reading as Narrator says it: the value with its unit and its trend's word, "142 milligrams per
    /// decilitre, rising" (no age, range or alert: the place says when it is from). <paramref name="band"/> = the
    /// reading's trend band.</summary>
    public static string Reading(int sgv, int? band, GlucoseUnit unit, CardWords words) =>
        Number(sgv, unit, words) + ", " + words.Trend(band);

    /// <summary>"112 milligrams per decilitre, falling, in range, 2 min ago" (or why there's no value), then the alert
    /// or mute the status pill says when a value is shown and the place draws the badge.</summary>
    public static string Value(CardData data, GlucoseUnit unit, CardSurface surface, CardStyle style, CardWords words)
    {
        var w = words;
        var look = GlucoseCard.Face(data, unit, surface);
        string glucose;
        switch (look.State)
        {
            case LookState.Ended or LookState.WarmingUp: glucose = SensorState(data, w); break;
            case LookState.None: glucose = w.NoReadings; break;
            case LookState.NoReadings:
                glucose = w.NoReadingSince(data.Latest is { } l ? Freshness.TimeText(l.T, data.Now) : "") + Pause(data, w);
                break;
            default:
                if (data.Latest is not { } r) return w.NoReadings;
                var bound = GlucoseRange.IsLo(r.Sgv) || GlucoseRange.IsHi(r.Sgv);
                glucose = Joined(
                    Number(r.Sgv, unit, w), look.Strike ? w.Old : null,
                    look.Strike ? null : w.Trend(look.Trend == TrendMark.Arrow ? look.Band : null),
                    bound ? null : w.Range(r.Sgv, style.Bands.Sane()), w.Age(data.Now - r.T));
                break;
        }
        // the pill the card draws: an alert's, or the pump's action pill in its own words (StatusBadge.Card)
        var pill = StatusBadge.Card(data.Alerts.Status, style.Pump, data.Now, w);
        var said = pill is null ? null
            : pill.Kind.StartsWith("pump-", StringComparison.Ordinal) ? pill.Text : Status(data.Alerts.Status, data.Now, w);
        var alert = style.Badge && look.State == LookState.Value ? said : null;
        // a sensor past its end (#343) or just ended: that and its pill's words after the value
        var over = look.Ended ? w.SensorEndedIn(look.Renew) : null;
        if (look.PastEnd && data.Sensor is { } sensor)
            over = Sentences([PastEnd(data.Now - sensor.End, w), w.Drawn.ReplaceIn(look.Renew)], w);
        return Sentences([glucose, alert, over], w);
    }

    /// <summary>"Last 12 hours: 82% in range, 3% below, 15% above" (or "no data"): the window the chart
    /// shows.</summary>
    public static string Chart(CardData data, GraphStyle g, CardWords words)
    {
        var hours = (int)(g.Window / 3600);
        var tir = GlucoseStats.TimeInRange(data.Readings, data.Now - g.Window, data.Now, g.Bands.Sane());
        if (tir.Empty) return words.ChartEmpty(hours);
        var (below, inRange, above) = GlucoseGraph.Pct3(tir.Below, tir.InRange, tir.Above);
        return words.Chart(hours, inRange, below, above);
    }

    /// <summary>The whole card: the glucose sentence (a card without a value says how old its chart is, as its pill
    /// does), the slots, the sensor's time left where the card shows it (in the chart's hour row or as the countdown
    /// ring over the main slot), then the chart summary. A glyph surface (the tray icon) says the glucose sentence
    /// only.</summary>
    public static string Card(CardData data, GlucoseUnit unit, CardSurface surface, CardStyle style, CardWords words)
    {
        var w = words;
        var first = style.Value || surface.Glyph() ? Value(data, unit, surface, style, w) : Age(data, surface, w);
        if (surface.Glyph()) return first ?? "";
        var slots = style.Value ? GlucoseCard.SlotItems(data, style, Slots.MaxCount) : [];
        var now = data.Now;
        var fr = Freshness.Of(data.Latest, now);
        string? Life()
        {
            if (SensorBadge.LookOf(style.Sensor, now, data.Latest?.T, w) is not { } s) return null;
            var inChart = GlucoseCard.SensorSpot(style, s, fr) == SensorSpot.Graph;
            // past its end the value's sentence says it already
            if (s.PastEnd) return !style.Value && inChart ? PastEnd(now - s.End, w) : null;
            var countdown = s.Warmup is null && !s.Ended && slots.Count > 0
                && SensorLife.CountdownFraction(s.End, now, style.CountdownHours) != null;
            return inChart || countdown ? SensorLeft(s.End - now, w) : null;
        }
        // the pump's parts where the chart's hour row shows their stack: one sentence per badge, after the sensor's
        var parts = style.Graph is { AxisLabels: true } g && data.Pump is { } card
            ? PumpBadges.Items(card.Parts, w, g).Select(i => (string?)i.Spoken) : [];
        var chart = style.Graph is { } graph ? Chart(data, graph, w) : null;
        // the chart's pump words after its summary; its active insulin only when no shape said it already
        var shape = slots.Any(s => s is SlotItem.Pump);
        var pump = style.Graph is { } drawn && data.Pump is { } p
            ? PumpArea.Spoken(
                p, now: (long)now, words: w, window: (long)drawn.Window, active: !shape && drawn.PumpArea,
                line: drawn.PumpLine)
            : null;
        return Sentences([first, .. slots.Select(s => Slot(s, now, unit, w)), Life(), .. parts, chart, pump], w);
    }

    /// <summary>A card without a value says how old its chart is, as the picture does (<see cref="AgeMark"/>): "last
    /// reading 9:50" at every age, "old reading" too from 5 min, "no reading since 9:50" from 20 min (and once the
    /// chart is gone), "no readings yet" without any; a sensor that ended or is warming up says so, as the value's
    /// place does.</summary>
    public static string? Age(CardData data, CardSurface surface, CardWords words)
    {
        var face = GlucoseCard.Face(data, GlucoseUnit.Mgdl, surface);
        // past its end: the reading's time, as any other
        if (face.State is LookState.Ended or LookState.WarmingUp || face.Ended) return SensorState(data, words);
        if (data.Latest is not { } latest) return words.NoReadings;
        var time = Freshness.TimeText(latest.T, data.Now);
        return Freshness.Of(latest, data.Now).AgeMark switch
        {
            AgeMark.None => null,
            AgeMark.Time => words.LastReading(time),
            AgeMark.Dimmed => $"{words.LastReading(time)}, {words.Old}",
            _ => words.NoReadingSince(time) + Pause(data, words),
        };
    }

    static string Pause(CardData data, CardWords w) => data.Pause is { } p ? ", " + w.Paused(p) : "";

    /// <summary>What the status pill says, in full words: the action an alert asks for, or the mute and its time left.
    /// Nothing when the card draws no pill (<c>StatusBadge.LookOf</c>: none, or a mute that has ended).</summary>
    public static string? Status(AlertStatus s, double now, CardWords words)
    {
        var w = words;
        switch (s.Current(now))
        {
            case AlertStatus.Needed n:
                return n.Side == AlertStatus.Side.Low ? w.EatCarbs : w.TakeInsulin;
            case AlertStatus.Taken t:
                var (left, one) = Left(t.Until - now);
                return t.Treatment.K == "carbs" ? w.LowAfterCarbs(left, one) : w.HighAfterInsulin(left, one);
            case AlertStatus.Paused p:
                var low = p.Side == AlertStatus.Side.Low;
                if (p.Until >= AlertStatus.Never) return w.SideForever(low);
                (left, one) = Left(p.Until - now);
                return w.SideMuted(low, left, one);
            case AlertStatus.Muted m:
                if (m.Until >= AlertStatus.Never) return w.MutedForever;
                (left, one) = Left(m.Until - now);
                return w.MutedLeft(left, one);
            default:
                return null;
        }
    }

    /// <summary>A drawn slot in words (<c>Metric</c>, <c>Last</c>); null for a ring without data (the card draws none).
    /// </summary>
    static string? Slot(SlotItem item, double now, GlucoseUnit unit, CardWords w) => item switch
    {
        SlotItem.Metric { M.Empty: true } => null,
        SlotItem.Metric(var spec, var m, _) => Metric(
            spec.Kind, spec.Range, spec.Window,
            spec.Kind == SlotKind.Tir ? TirRing.Text(m.Tir, spec) : MetricGauge.Text(spec.Kind, m, unit, w.Locale).Number, w),
        SlotItem.Last(var info) => Last(info, now, w),
        SlotItem.Pump(var face, _, var card) => PumpShape(face, card, (long)now, w),
        SlotItem.State(var slot, _) => PumpState(slot, w),
        _ => null,
    };

    static string UnitsOf(string n, CardWords w) => w.Units(n, n == "1");

    /// <summary>The active-insulin shape (contracts/graph/spoken/slots.json <c>shape</c>; A11y.pumpShape on Android;
    /// docs/50 "The active-insulin shape"): what it shows, in the order it is read: the active insulin ("Active insulin
    /// 2.4 units"; a minus as the source sends it), then what goes in now ("0.8 units per hour", 0 while held, paused
    /// or stopped), or, on the shape alone, the state it wears (its icon or the stop: "insulin paused", "more
    /// insulin"); old data "old pump data, 22 min ago"; lost data "No pump data". The outside ring of the shape alone
    /// as a sentence of its own: a bolus by its count-up, an extended bolus by its time left.</summary>
    public static string PumpShape(PumpFace face, PumpCard p, long now, CardWords words)
    {
        var w = words;
        if (face.Body == FaceBody.Missing) return w.Pump.NoData;
        // "−0.3" as the source sends it: a screen reader says "minus" for the plain sign
        string Amount(double v) => UnitsOf(PumpAmount.Of(v, w.Locale).Replace(PumpAmount.Minus, "-", StringComparison.Ordinal), w);
        var f = w.Floor;
        var state = face switch
        {
            { Strike: true } => w.Pump.Old + ", " + w.Age(now - p.NumberT),
            { Body: FaceBody.Stopped } => f.Stopped,
            { Icon: { } icon } => icon switch
            {
                OverrideKind.Paused => f.Paused,
                OverrideKind.Limited => f.Limited,
                OverrideKind.Manual => f.Manual,
                OverrideKind.More => f.More,
                OverrideKind.Less => f.Less,
                _ => f.Sleep,
            },
            { UnderKind: FaceUnder.Rate } => w.Pump.Rate(Amount(p.Flow == PumpFlow.Flowing ? p.Rate ?? 0 : 0)),
            _ => null,
        };
        string? ring = null;
        if (face.RingKind == OverrideKind.Bolus && p.Bolus is { } b)
        {
            ring = b.Percent is { } pct ? w.Pump.BolusShare(w.Percent(Num.Int(pct)))
                : w.Pump.Bolus(
                    w.Decimal(b.Delivered.ToString("F1", CultureInfo.InvariantCulture)),
                    UnitsOf(PumpAmount.Of(b.Programmed, w.Locale), w));
        }
        else if (face.RingKind == OverrideKind.Extended && p.Extended is { } e)
        {
            var (left, one) = Left(Math.Max(0, e.End - now));
            ring = w.Pump.Left(w.Pump.Extended, left, one);
        }
        return Sentences([Joined(f.Active(Amount(p.Iob ?? 0)), state), ring], w);
    }

    /// <summary>A pump state's slot (contracts/graph/spoken/slots.json <c>state</c>; A11y.pumpState on Android): the
    /// state, its value or word, then its time left ("Less insulin, 150, 1 h 30 min left") or since ("Insulin paused
    /// for 15 min"); a bolus by its count-up ("Bolus going in, 3.0 of 6.5 units"); an extended bolus with what is still
    /// to come.</summary>
    public static string PumpState(PumpSlot s, CardWords words)
    {
        var w = words;
        var p = w.Pump;
        string title;
        switch (s.Kind)
        {
            case OverrideKind.Stopped: title = p.Stopped; break;
            case OverrideKind.PauseOver: title = p.PauseOver; break;
            case OverrideKind.Paused: title = p.Paused; break;
            case OverrideKind.Bolus:
                var count = s.Detail ?? s.Main;
                return w.Sentence(s.Dose is { } dose ? p.Bolus(count, UnitsOf(dose, w)) : p.BolusShare(count));
            case OverrideKind.Extended: title = p.Extended; break;
            case OverrideKind.Limited: title = p.Limited; break;
            case OverrideKind.Manual: title = p.Manual; break;
            case OverrideKind.More: title = p.More; break;
            case OverrideKind.Less: title = p.Less; break;
            case OverrideKind.Sleep: title = p.Sleep; break;
            default: return "";
        }
        var detail = s.Detail is not { } d ? null
            : s.Kind == OverrideKind.Extended ? p.ToCome(UnitsOf(d, w))
            : string.Equals(d, title, StringComparison.OrdinalIgnoreCase) ? null : d;
        var head = Joined(title, detail);
        if (s.LeftS is { } l)
        {
            var (left, one) = Left(l);
            return w.Sentence(p.Left(head, left, one));
        }
        return w.Sentence(s.SinceS is >= 60 and var since ? p.Since(head, Durations.Text((int)(since / 60))) : head);
    }

    /// <summary>A report slot by the number it draws (<paramref name="text"/>: "86", "6.7"): "86% in range over 1 day",
    /// "GMI 6.7% over 14 days", "Average 141 over 1 day" (the unit is said once, by the value), "Variability 37% over 1
    /// day". </summary>
    public static string Metric(SlotKind kind, TirRange range, double window, string text, CardWords words)
    {
        var w = words;
        var number = w.Decimal(text);
        var s = (int)window;
        var period = s % 86_400 == 0 ? w.Days(s / 86_400) : w.Hours(s / 3_600);
        return w.Sentence(kind switch
        {
            SlotKind.Tir => range == TirRange.Tight ? w.SlotVeryGood(number, period) : w.SlotInRange(number, period),
            SlotKind.Gmi => w.SlotGmi(number, period),
            SlotKind.Average => w.SlotAverage(number, period),
            SlotKind.Cv => w.SlotCv(number, period),
            // active insulin has its own sentence (PumpShape)
            _ => "",
        });
    }

    /// <summary>The last-treatment slot: "10 min ago, rapid insulin 3 units", then the carbs drawn inside it.</summary>
    public static string Last(LastTreatment.Info info, double now, CardWords words)
    {
        string Said(GraphMark m) => Treatment(m.K, m.A, now - m.T, words);
        return Sentences([Said(info.Tr), info.Carbs is { } c ? Said(c.Tr) : null], words);
    }

    /// <summary>One treatment, its age first as the slot draws it (#206), then its kind and amount ("just now, carbs 45
    /// grams", "10 min ago, note"); <c>Last</c> makes it a sentence.</summary>
    public static string Treatment(string k, double amount, double age, CardWords words)
    {
        var w = words;
        var ago = w.Age(age);
        var one = amount == 1;
        return k switch
        {
            "rapid" => w.LastRapid(w.Units(AmountText.Of(amount, w.Locale), one), ago),
            "long" => w.LastLong(w.Units(AmountText.Of(amount, w.Locale), one), ago),
            "carbs" => w.LastCarbs(w.Grams(AmountText.Grams(amount), one), ago),
            _ => w.LastNote(ago),
        };
    }

    /// <summary>"Sensor ends in 13 days" (whole days from 24 h, as the badge), "… in 5 h", "… in 45 min".</summary>
    static string SensorLeft(double s, CardWords w) => w.SensorEnds(Span((int)Math.Max(0, s) / 60, w));

    /// <summary>"Sensor 9 min past its end", <paramref name="s"/> seconds after it (at least 1 min: its badge says "0m"
    /// then). </summary>
    static string PastEnd(double s, CardWords w) => w.SensorPastEnd(Since(s, w));

    /// <summary>The time since a sensor's end, <paramref name="s"/> seconds after it, in words: "9 min", "2 days"; at
    /// least 1 min.</summary>
    public static string Since(double s, CardWords w) => Span(Math.Max(1, (int)s / 60), w);

    /// <summary>"13 days" (whole days from 24 h), "5 h 20 min", "45 min".</summary>
    static string Span(int min, CardWords w) => min >= 1440 ? w.Days(min / 1440) : Durations.Text(min);

    /// <summary>The sensor's own states where the value goes: warming up (its time left) or ended.</summary>
    static string SensorState(CardData data, CardWords w)
    {
        if (SensorBadge.LookOf(data.Sensor, data.Now, data.Latest?.T, w) is not { Ended: false } s)
            return w.SensorEndedIn(data.Sensor?.Renew ?? SensorRenew.Here);
        if (s.Waiting(data.Now)) return w.AlmostReady;
        var (left, one) = Left(s.ReadyAt - data.Now);
        return w.WarmingUp(left, one);
    }

    /// <summary>The time left of <paramref name="s"/> seconds, partial minutes rounded up ("1 min" until it is over),
    /// and whether it is a single unit, for the plural it agrees with ("queda 1 h" / "quedan 1 h 30 min"; Android's
    /// <c>Durations.textQuantity</c>).</summary>
    static (string Text, bool One) Left(double s)
    {
        var m = BadgeCopy.LeftMin(s);
        return (Durations.Text(m), (m >= 60 && m % 60 == 0 ? m / 60 : m) == 1);
    }

    static string Joined(params ReadOnlySpan<string?> parts)
    {
        var said = new List<string>();
        foreach (var p in parts) if (p != null) said.Add(p);
        return string.Join(", ", said);
    }

    static string Sentences(IEnumerable<string?> parts, CardWords w) =>
        string.Join(". ", parts.OfType<string>().Select(w.Sentence));
}
