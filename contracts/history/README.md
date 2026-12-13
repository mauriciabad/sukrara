# contracts/history — Import history's readers

What a file (or, later, a service) brought back by *Import history* becomes on the phone. Read by **Android only**:
the Mac has no Import history (the wearer's Mac follows her phone, docs/52 D11); when it gets one, it reads these same
cases. That is why these files are not under `sources/` or `export/`, whose parity groups need both apps.

| File | What | Read by |
|---|---|---|
| `carelink-csv.json` (+ `generate.py`, `python3 -I generate.py`) | CareLink's *Data export (CSV)* → readings, the manual boluses and the wizard's carbs, and what is counted instead (automatic doses, pump events, sensor rows without a reading); each pump's clock anchored by the readings already stored, else the phone's zone; New Device Time changes walked; the allow-list of manual bolus sources; files never read as CareLink's (docs/52) | `CareLinkCsvTest`, `CareLinkImportTest` (Android `:integrations`) |
| `carelink-reports.json` (the same `generate.py`) | the online import (docs/52 H2): CareLink's report API calls and their example answers, generateReport's body, the period as 14-day windows newest first, snapshotTimelinesRange's days, reportStatus's word and its waits, what each answer means, and whole imports against a fake CareLink (every outcome: done, refused, signed out, unavailable, too slow; a refresh, busy waits, continued windows, a window without data) | `CareLinkReportsTest` (`:core:data`), `CareLinkOnlineTest` (`:integrations`) |

Every export is synthetic (`Example;Alex`, made-up serials) in the layout measured on a real 780G export (UTF-8 BOM,
`;`, `.` decimals, CRLF, `YYYY/MM/DD`, the header block, Pump / Aggregated Auto Insulin Data / Sensor sections, newest
first, a bolus as its programmed row then its programmed + delivered row with one `Bolus Number`). The expectations
are the generator's scenario (each event's true time, written through the pump's clock), not a second parser. Edit
the generator, never its output.
