// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;

// The frame in the place of one that failed (AuraView.onUpdate, #365): the time and the value in the watch's own fonts,
// nothing of the graphics pool or the layout. The value only while it is current or late (its age beside it then), never
// in private: an old value has no strike-through here, so it doesn't show.
module AuraPlain {
    // Whatever fails here ends the frame with what is drawn by then, the time first: nothing leaves it.
    function draw(dc as Graphics.Dc) as Void {
        try {
            var low = AuraWatch.lowPower;
            // always-on's walk against burn-in, as the face's
            var at = low ? AuraWatch.shift() : [0, 0];
            var c = System.getClockTime();
            dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
            dc.clear();
            dc.setColor(low ? 0x7A7A80 : 0xFFFFFF, Graphics.COLOR_TRANSPARENT);
            text(dc, at, -50, Graphics.FONT_NUMBER_MEDIUM, AuraMath.hm(c.hour, c.min, System.getDeviceSettings().is24Hour));
            var s = value(Time.now().value());
            if (s != null) {
                text(dc, at, 50, Graphics.FONT_LARGE, s);
            }
        } catch (e) {
            e.printStackTrace();
        }
        AuraWatch.drew("p"); // the phone's log says it (docs/43 "The screen")
    }

    function value(now as Number) as String? {
        var x = Link.inputs(now);
        if (x == null || x.freshness > SukraraFace.LATE || AuraSettings.flag(SettingsSpec.PRIVATE())) {
            return null;
        }
        var s = x.text();
        return s != null && x.freshness == SukraraFace.LATE ? s + " · " + x.ageS / 60 + " min" : s;
    }

    function text(dc as Graphics.Dc, at as Array, y as Number, font as Graphics.FontDefinition, s as String) as Void {
        dc.drawText(dc.getWidth() / 2 + (at[0] as Number), dc.getHeight() / 2 + (at[1] as Number) + y, font, s, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }
}
