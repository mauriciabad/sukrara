// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    import Foundation
    import SukraraKotlin

    /// `PumpCareRules` in Android's own code.
    final class KotlinPumpCareRules: PumpCareRules {
        func slots(
            start: Int64, lifeDays: Int, _ reminders: SetReminders, dayStartMin: Int, zone: TimeZone,
            now: Int64,
            reminded: Int64
        ) -> [Int64] {
            guard reminders.on else { return [] }
            return SetCareRules.shared.slots(
                start: start, lifeDays: Int32(clamping: lifeDays),
                reminders: reminders.reminders.map {
                    SetReminderTime(days: Int32(clamping: $0.days), minute: Int32(clamping: $0.minute))
                },
                daily: reminders.daily, dayStartMin: Int32(clamping: dayStartMin), zone: zone.identifier,
                now: now,
                reminded: reminded
            ).map(\.int64Value)
        }

        func snoozed(at now: Int64, night: Night, zone: TimeZone) -> Int64 {
            SetCareRules.shared.snoozed(
                now: now, nightFrom: Int32(clamping: night.from), nightTo: Int32(clamping: night.to),
                zone: zone.identifier)
        }

        func clock(
            _ pump: PumpClock?, _ asked: ClockAsked, phoneOffsetS: Int64, now: Int64, on: Bool,
            apartS: Int64
        ) -> ClockAsked {
            let said = SetCareRules.shared.clock(
                on: on, pumpOffsetS: pump?.offsetS ?? 0, pumpT: pump?.t ?? 0, phoneOffsetS: phoneOffsetS,
                now: now,
                said: ClockSaid(asked: asked.asked, seen: asked.seen, apartS: asked.apartS), atS: apartS)
            return ClockAsked(asked: said.asked, seen: said.seen, apartS: said.apartS)
        }
    }
#endif
