# contracts/history — bringing history back

What a file (or a service) brought back by *Import history* becomes on the phone, and the automatic fill that brings
missing days back by itself. The readers are **Android only**: the Mac has no Import history (the wearer's Mac follows
her phone, docs/52 D11); when it gets one, it reads these same cases. That is why these files are not under `sources/`
or `export/`, whose parity groups need both apps. `fill.json` is read by **both** apps (its own parity group,
`history-fill`): the Nightscout and Juggluco sources of both apps fill by the same rules.

| File | What | Read by |
|---|---|---|
| `carelink-csv.json` (+ `generate.py`, `python3 -I generate.py`) | CareLink's *Data export (CSV)* → readings, the manual boluses and the wizard's carbs, the pump's own history for the hub (`pump`: automatic doses, stops, parts, alarms, bolus details), and what is counted instead (daily totals, other pump rows, sensor rows without a reading); each pump's clock anchored by the readings already stored, else the live CareLink channel's pump clock (`live`), else the phone's zone; New Device Time changes walked; the allow-list of manual bolus sources; files never read as CareLink's (docs/52) | `CareLinkCsvTest`, `CareLinkImportTest` (Android `:integrations`) |
| `fill.json` (hand-written: rules and small cases) | the automatic fill (#299, docs/52 "Automatic"): which days of the kept history miss readings (older than the live 24 hours, under 80 % of their 5-minute stretches, not settled), when a fill may start by itself (a stop sticks, the back-off, 30 min between starts), which days an ask settles, what a source that keeps more than the 90 days reads next (`plan`: its whole history once, going on where it got to, then missing days; the person's ask), and what the person sees (`FillStatus`, when home's tip may show) | `HistoryFillTest` (Android `:integrations`), `HistoryFillTests` (Mac `CoreTests`) |
| `tidepool-pump.json` (hand-written, made-up datums in the shape of Tidepool's documented examples) | the Tidepool download's pump records → the imported pump history: `basal` → intervals, `automated` boluses → automatic doses, her boluses' pump details, `deviceEvent` (reservoir and set changes, alarms, a pause by hand, overrides) → parts, alarms, modes, `dosingDecision` → active insulin; unknown types left out (docs/54 I7) | `TidepoolPumpTest` (Android `:integrations`) |
| `tandem-source.json` (hand-written, made-up events in the shape tconnectsync documents) | the Tandem Source download (docs/54 I6): a window of the pump log (`events[]`: `eventCode`, `pumpDateTime` on the pump's clock, `eventProperties`) → readings (HI / LO), her boluses (an extended bolus whole) and carbs, Control-IQ's automatic boluses as automatic doses, basal intervals with a stop's why, her stop as a pause, parts, alarms, Sleep / Exercise / Eating Soon; the window's own days kept (asked for with a day more on each side) | `TandemHistoryTest`, `TandemSourceTest` (Android `:integrations`) |
| `carelink-reports.json` (the same `generate.py`) | the online import (docs/52 H2): CareLink's report API calls and their example answers, generateReport's body, the period as 14-day windows newest first, snapshotTimelinesRange's days, reportStatus's word and its waits, what each answer means, and whole imports against a fake CareLink (every outcome: done, refused, signed out, unavailable, too slow; a refresh, busy waits, continued windows, a window without data) | `CareLinkReportsTest` (`:core:data`), `CareLinkOnlineTest` (`:integrations`) |

Every export is synthetic (`Example;Alex`, made-up serials) in the layout measured on a real 780G export (UTF-8 BOM,
`;`, `.` decimals, CRLF, `YYYY/MM/DD`, the header block, Pump / Aggregated Auto Insulin Data / Sensor sections, newest
first, a bolus as its programmed row then its programmed + delivered row with one `Bolus Number`). The expectations
are the generator's scenario (each event's true time, written through the pump's clock), not a second parser. Edit
the generator, never its output.
