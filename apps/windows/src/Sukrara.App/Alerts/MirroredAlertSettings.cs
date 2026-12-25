// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>The rules this PC runs for each <i>Settings from</i> (Swift's extension of
/// <c>AlertSettings</c>).</summary>
static class MirroredAlertSettings
{
    extension(AlertSettings own)
    {
        /// <summary>The kinds whose on / alert level / repeat follow the wearer: every kind but the schema's
        /// <c>mirrorExcept</c> (no data is this PC's own alarm: a wearer's payload never changes or silences
        /// it).</summary>
        public static ValueList<AlertKind> MirroredKinds
        {
            get
            {
                var perKind = SettingsSpec.Settings.Where(s => s.Mirror && s.Wire?.Contains("{kind}") == true).ToList();
                return [.. AlertKind.AllCases.Where(kind => perKind.All(s => s.Mirrors(kind.RawValue)))];
            }
        }

        /// <summary>The rules this PC runs while following in "Settings from: Wearer": this PC's own settings with every
        /// value the schema marks <c>mirror</c> replaced by the wearer's (each kind's on / alert level / repeat, the
        /// quiet-after rules, the waits and margin near an alert level, the night set and its hours). What the wearer
        /// didn't send keeps the value it is applied to (<see cref="InUse"/> applies it to the defaults); what isn't
        /// mirrored (alerts on/off, alarm, sounds, no data, notification actions) is always this PC's, so a mirrored
        /// payload can't silence it.</summary>
        public AlertSettings Mirroring(WearerSettings wearer)
        {
            // one kind's rule from the wearer's ids under `at` ("alerts." or "alerts.night.")
            AlertRule Rule(AlertRule rule, string at, AlertKind kind) => rule with
            {
                On = wearer.Bool($"{at}kind.on", kind.RawValue) ?? rule.On,
                Threshold = wearer.Number($"{at}threshold.{kind.RawValue}") ?? rule.Threshold,
                RepeatMin = (int?)wearer.Number($"{at}kind.repeat", kind.RawValue) ?? rule.RepeatMin,
            };
            QuietRule Quiet(QuietRule rule, string id) =>
                new(wearer.Bool($"alerts.{id}.on") ?? rule.On, wearer.Number($"alerts.{id}.min") ?? rule.Min);
            int Whole(string id, int fallback) => (int?)wearer.Number(id) ?? fallback;

            var s = own with
            {
                MuteAfterInsulin = Quiet(own.MuteAfterInsulin, "muteAfterInsulin"),
                MuteFallingHigh = Quiet(own.MuteFallingHigh, "muteFallingHigh"),
                MuteRisingLow = Quiet(own.MuteRisingLow, "muteRisingLow"),
                MuteAfterCarbs = Quiet(own.MuteAfterCarbs, "muteAfterCarbs"),
                Persistence = new(
                    LowMin: Whole("alerts.persistence.lowMin", own.Persistence.LowMin),
                    HighMin: Whole("alerts.persistence.highMin", own.Persistence.HighMin),
                    MarginMgdl: Whole("alerts.persistence.marginMgdl", own.Persistence.MarginMgdl)),
            };
            foreach (var kind in AlertSettings.MirroredKinds) s = s.With(kind, Rule(s[kind], "alerts.", kind));

            // the night set the same way (#38): its switch, hours and each kind's on / alert level / repeat are the
            // wearer's; like an alarm and no data's night rule stay this PC's, and are as its day while its night was
            // never set here (#405)
            var mine = own.NightOrDay with
            {
                On = wearer.Bool("alerts.night.on") ?? own.Night.On,
                From = Whole("alerts.night.from", own.Night.From),
                To = Whole("alerts.night.to", own.Night.To),
            };
            var theirs = new NightSettings { On = mine.On };
            foreach (var kind in AlertSettings.MirroredKinds)
            {
                mine = mine.With(kind, Rule(mine[kind], "alerts.night.", kind));
                theirs = theirs.With(kind, Rule(theirs[kind], "alerts.night.", kind));
            }
            // never set on either: only the hours are the wearer's
            if (!theirs.IsSet && !own.Night.IsSet) return s with { Night = mine with { Rules = own.Night.Rules } };
            if (!theirs.IsSet)
            {
                // never set there: as their day
                foreach (var kind in AlertSettings.MirroredKinds)
                {
                    mine = mine.With(kind, s[kind] with { Alarm = own.Night[kind].Alarm });
                }
            }
            return s with { Night = mine with { Set = true } };
        }

        /// <summary>The rules this PC runs in "Settings from: Default": this PC's own settings with every mirrored value
        /// at Sukrara's default (each kind's on / alert level / repeat but no data's, the quiet-after rules), so choosing
        /// Default never overwrites this PC's own values (they come back with Custom).</summary>
        public AlertSettings WithMirroredDefaults()
        {
            var d = new AlertSettings();
            static AlertRule Rule(AlertRule rule, AlertRule standard) =>
                standard with { Alarm = rule.Alarm };

            var s = own with
            {
                MuteAfterInsulin = d.MuteAfterInsulin,
                MuteFallingHigh = d.MuteFallingHigh,
                MuteRisingLow = d.MuteRisingLow,
                MuteAfterCarbs = d.MuteAfterCarbs,
                Persistence = d.Persistence,
                // a night made here stays one when only its levels made it differ from the standard (#405)
                Night = own.Night with
                {
                    On = d.Night.On,
                    From = d.Night.From,
                    To = d.Night.To,
                    Set = own.Night.IsSet,
                },
            };
            foreach (var kind in AlertSettings.MirroredKinds)
            {
                s = s.With(kind, Rule(s[kind], d[kind])) with
                {
                    Night = s.Night.With(kind, Rule(s.Night[kind], d.Night[kind])),
                };
            }
            return s;
        }

        /// <summary>The rules in use for "Settings from" <paramref name="from"/>: Custom = this PC's own; Wearer = the
        /// wearer's mirrored values, the defaults until they arrive. What isn't mirrored is always this PC's own. A key
        /// the wearer didn't send is its default (PROTOCOL-v2 "Settings"), as for the card. <c>Source</c> follows
        /// <paramref name="from"/>, so whether this PC mirrors the wearer's alerts has one source of truth.</summary>
        public AlertSettings InUse(SettingsFrom from, WearerSettings? wearer)
        {
            if (from == SettingsFrom.Custom) return own with { Source = AlertSource.Own };
            var defaults = own.WithMirroredDefaults();
            return (wearer is { } w ? defaults.Mirroring(w) : defaults) with { Source = AlertSource.Wearer };
        }
    }
}
