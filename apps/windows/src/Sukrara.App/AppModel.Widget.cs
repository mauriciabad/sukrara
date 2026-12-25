// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;
using Sukrara.Graph;

namespace Sukrara.App;

abstract partial class AppModel
{
    /// <summary>What the widgets show now (the Mac's <c>feedWidget</c>): the card, its settings with the Widgets place's own, and
    /// why there is no value when there is none.</summary>
    public WidgetSnapshot WidgetSnapshot
    {
        get
        {
            var config = GraphConfig.Load(Settings, Wearer, GraphPlace.Widget) with { PumpArrows = PumpArrows };
            // the numbers of the widgets' own metrics, over all the readings held: the card's are only a day's
            var (data, all) = (CardData, PanelData);
            return new WidgetSnapshot
            {
                WrittenAt = Now.TimeIntervalSince1970,
                Data = data.Readings.Count == 0 ? data
                    : data with { Slots = SlotNumbers.Of(all.Readings, all.Now, [config]) },
                Config = config,
                Unit = Unit,
                Reason = NoDataReason,
            };
        }
    }
}
