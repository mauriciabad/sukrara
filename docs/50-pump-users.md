# 50 — Sukrara for pump users: the design

*2026-12-14 · design record, decided by the owner over rounds 1–17 (2026-12-12 → 14) · pictures and the drawing
prototype: the local backup `~/sukrara-backups/pump-users-design/` (outside the repo) and the design artifact
(private) · every picture of Sukrara there is drawn by Sukrara's own renderer (a throwaway prototype in the Mac's
SukraraGraph), with made-up or anonymised data · research: [53](53-more-pumps.md) (other pumps, data sources, storage,
sharing) and the [Research](#research) appendix below · the plan: [54](54-pump-implementation-plan.md) · builds on
[28](28-insulin-pump.md), [49](49-minimed.md), [51](51-minimed-source.md) · the first user is a friend with a MiniMed
780G: no names, serials or values here*

**In one paragraph.** A pump user sees the same card, with **active insulin as the main slot**: the pump's own number
on a **drop** (or a cookie), whose **fill** says how much insulin is active and whose **point** says how much the pump
is giving right now, with the rate under the number. **Slot 2** shows a state she could forget (stopped, paused,
automation limited, a mode, a bolus still going in) as a **ring when it will end** and a **filled square when it
won't**, else time in range. The chart gains **active insulin as an area** at the panel's bottom, a **floor line**
that marks only what isn't normal, **bands** for modes, and the pump's **parts** stacked on the sensor badge. Sukrara
stays a viewer: no dose advice, no pump commands, no active insulin of its own.

## The person's life

- **What she checks at a glance:** her glucose and where it's going; how much insulin is still working (before
  eating, during sport, in a low, a parent at night; 0u counts too); whether the pump is in a state she could forget
  (sport, a pause, stopped by itself, automation limited, a slow bolus still running). Time in range matters least.
- **Her week:** a new infusion set every 2–3 days, or a 7-day Extended set (real wear 6.1 ± 2.3 d,
  [review](https://doi.org/10.3390/diabetology7110217)); a pod every 72 h + 8 h grace; a 15-day sensor. A 3-day set and
  a 15-day sensor fall on the same day every 15 days. Changes happen mostly in the evening.
- **Her pump works all day without her:** a 780G gives about 150 auto-basal doses and about 25 auto corrections a day
  ([49](49-minimed.md)), 17–29 % of all insulin
  ([EDN](https://www.elsevier.es/es-revista-endocrinologia-diabetes-nutricion-13-articulo-the-medtronic-780g-advanced-hybrid-S2530016422002567)).
  Its active insulin counts boluses only, so for long stretches it reads 0 while the pump is busy: the shape's point is
  then the only sign it is working.
- **When insulin stops**, ketones follow in 2–4 h and no long-acting insulin is there to catch it
  ([Alberta Health](https://myhealth.alberta.ca/Health/Pages/conditions.aspx?hwid=custom.ab_dka_ipt_prev_adult_ac)).
- **A low** is treated with 5–10 g on automated delivery, and those carbs don't go in the pump
  ([Bradford NHS](https://www.bradfordhospitals.nhs.uk/wp-content/uploads/2022/09/MINIMED-780G-SYSTEM-MANAGING-EXERCISE_MMOL.pdf)).
- **Alarms:** the pump and its app already ring and repeat; 37 % of automated-delivery users often ignore alarms
  ([JMIR Diabetes 2026](https://diabetes.jmir.org/2026/1/e97122/XML)). Sukrara adds sound only where nobody helps.
- **Hard moments:** night (a failed set, an empty reservoir, a flat battery), sensor and set due the same day, a meal
  out, the phone locked, a hurry.
- **What pump users ask for**, most first: widgets, watch and lock screen that stay fresh; followers who see insulin;
  apps that don't drop the pump; fewer alarms; site rotation (app reviews and forums; Reddit couldn't be reached).
- **Never** (a viewer stays out of device rules, [FDA 2019](https://www.fda.gov/media/109622/download),
  [MDCG 2019-11](https://health.ec.europa.eu/document/download/b45335c5-1679-4c71-a91c-fc7a4d37f12b_en?filename=md_mdcg_2019_11_guidance_qualification_classification_software_en.pdf)):
  dose advice or a bolus calculator; pump commands or a remote bolus; an active insulin Sukrara computed or summed;
  ringing the pump's alarms again on the wearer; a pump value without its age.

## The card header

### Slots and their priority

- **The main slot is active insulin**, at the header's right end, always (0u too): the shape below.
- **Slot 2** holds the most important **override**, else **time in range over 7 days at full strength**. An override
  is a state with its own time:

  | Priority | Override | Icon · colour | Ring (ends) / square (no end) |
  |---|---|---|---|
  | 1 | Pump stopped (an alarm) | octagon · red | square, time since, "stopped" |
  | 2 | Pause over, not restarted | ❙❙ · red | square, time since, "stopped" |
  | 3 | Paused by her | ❙❙ · grey | ring with time left when it has an end; square with time since ("15m" · "paused") when not |
  | 4 | A bolus going in | ▼ · insulin blue | ring filling to the dose: "3.0" · "of 6.5u" (the pump's own count-up) |
  | 5 | An extended bolus still going in (the slow part) | ▼ with its stretch · insulin blue | ring emptying with the time left: "1h 2m" · "+1.6u" (insulin still to come) |
  | 6 | Automation limited (Safe Basal, Omnipod 5 Limited, a phone loop that lost the pump) | half-shield · soft-ink grey | ring "2h 15m · limited" when it ends; square when not |
  | 7 | Manual mode | hand · soft-ink grey | square |
  | 8 | More insulin (Boost, Pre-Meal, Eating soon, override > 100 %) | rocket · amber (#B38600 light / #FFD045 dark; words in a deeper gold for 4.5:1) | ring with an end; square without |
  | 9 | Less insulin (sport: Temp Target, Activity, Exercise, Ease-off, override < 100 %) | runner · violet | ring with an end; square without |
  | 10 | A treatment logged in Sukrara | its kind | today's last-treatment slot (time since + mute ring) |
  | 11 | Sleep (Tandem Sleep, Diabeloop Night) | moon · indigo | ring / square |
  | — | none | — | time in range, 7 days |

  - **Boluses in the order (round 17):** a stop or a pause cancels any bolus on every pump, so 1–3 never compete with
    4–5. An extended bolus is extra insulin for hours that she can still cancel, if she sees it (a slow bolus she
    forgot can cause a low, the owner), so it ranks over automation limited and manual, which keep their band, floor
    segment and pill. A normal bolus takes the slot too, for its minute or two: the shape then keeps showing active
    insulin instead of hiding it.
  - **The shape always shows active insulin** (fill, number, rate) while a bolus or an extended bolus goes in, when a
    slot shows that bolus. With **one slot** (the shape alone): a bolus keeps the decided "A · outside" progress on
    the shape; an extended bolus becomes the shape's outside ring (time left) around the active insulin, its number
    and rate. A dual-wave on the two-slot panel: the bolus part in slot 2 during its first minute, the slow part on
    the shape's outside ring until the bolus ends, then in slot 2.
  - Pump boluses never take the treatment place: the shape covers them. Carbs logged during sport leave the slot to
    sport (the pill counts down the carbs' mute).
- **Slot 3** (only where a third slot fits: the 332×138 widget; the panel and the notification fit two) shows the
  **second most important override**, else the 7-day ring slot 2 gave up, else the 30-day ring (dimmed). An alarm
  pill wins over slot 3 on the small widget.
- **In a slot:** the time is the main number ("1h 15m", "15m"); under it the mode's **value when it has one** ("150",
  "+35%"), else the system's own word ("Boost", "Pre-Meal"; renamable, short by default); the ring is the share of
  the time left.
- **The slot rule** (the owner's, for the whole app, [#303](https://github.com/mauriciabad/sukrara/issues/303)): a
  **circular ring = this ends**; a **rounded square, no border, simply filled** in the state's colour = this lasts
  until someone acts.

### The active-insulin shape

**The body is a drop** (default) or a **cookie**, the person's choice (Settings, not mirrored to followers). The same
states, layers and layout; only the outline differs.

- **The number** is the pump's active insulin, with no label: 2 decimals under 1u, 1 from 1u (0.25, 2.4, 12.6), the
  source's minus sign when it sends one ("−0.3", hollow). **The number and the rate are as large as the shape lets them**
  (#315: the rate at 7 dp couldn't be read): both fitted into its round body, a margin clear of the edge, less at a
  border and least inside a bolus's ring, the number always the main one. Where the rate would go under 7 dp, it goes
  ([contracts/graph](../contracts/graph/README.md) "The words on the shape").
- **The fill = active insulin**, from the card's ground at 0u to the full insulin blue (the light theme's saturated
  blue, on both themes), on a log curve: strength = ln(1 + v/a) ÷ ln(1 + top/a), a = her typical peak ÷ 10,
  top = 2.5 × the peak. Her typical peak = the median of the last 7 days' highest daily active insulin (the pump's own
  numbers), at least 2u, 5u until 7 days exist. Each doubling adds about the same strength, so 4, 8 and 12.6u stay
  apart.
- **0u is hollow:** an outline in the insulin tone (accent 50 % over the ground); the border fades out with
  1 − smoothstep(v ÷ 0.45u).
- **The point (drop) or the ruffle (cookie) = what the pump is giving now:** a round bead at 0; the point grows (the
  body shrinks to make room), or a 9-lobe ruffle deepens, as the rate rises to **full** (twice her usual by default).
- **The rate line** under the number, "0.57/h" (the number above is units too, so the "u" isn't said; the Live Update and
  the settings write "0.57u/h"), a step quieter than the number, the unit in the same ink as its digits.
- **Text on the fill:** near-black navy (`#02060D`) or white, whichever has the higher APCA |Lc|; the big number keeps
  WCAG ≥ 3:1 (the fill deepens where white wins but misses it), the line under it ≥ 4.5:1 (or Lc 60). Light: white from about 0.6 × her typical peak; dark: white always.
- **One band width for every border:** max(2.2 dp, 0.13 r), an exact region on the outline (not a clipped stroke);
  progress and track share it; the drop's progress starts on its apex with a round cap and the tip stays sharp; every
  colour opaque (no double opacity); icons centred by their ink, not their image box.

**States**

| State | The shape |
|---|---|
| Fresh | the fill, the point, the rate |
| 0u / negative | hollow; "−0.3" when the source sends a minus |
| A bolus going in | with a slot showing the bolus (slot 2, priority 4): the shape keeps its active-insulin face. Alone (one slot): "A · outside": the fill steps back by a band and a gap, the band runs on the edge as its own ring (grey track, insulin-blue progress, 100 % = that bolus) |
| An extended bolus | the shape keeps showing active insulin for its whole length; the slow part lives in slot 2 (priority 5) and on the floor line. Alone: the outside ring shows the time left around the active insulin |
| Pump holding basal back (the algorithm working) | the round body, the insulin fill, "0/h"; no icon, no pill |
| Paused / stopped / pause over, beside its slot | an **octagon** (not normal operation: her action, or one she must take) on the insulin fill, no coloured border, "0/h" |
| Paused, alone (only one slot fits) | the grey octagon and the pause icon, which sits above the number in place of the rate line (no "0/h", as a mode's icon alone) |
| Stopped / pause over, alone | the red octagon, "stopped" |
| A mode, alone | its icon on the insulin fill, its ink fitted to 0.56 R (clearly bigger than an icon there usually is), in the rate line's place, over the number; modes never tint the fill |
| Old data | grey, the number struck, "22m ago" |
| No data | one dashed ring on the outer edge (half the band wide, a whole dash centred on the apex), "--"; light fill `#F0F0F1`, gaps `#E8E8E9`, dashes `#A6A6A9`; dark `#323234`, `#3A3A3C`, `#6D6D71` |
| No live rate (Omnipod 5 via Glooko, CamAPS, iLet) | the neutral medium point / ruffle, no rate line |
| No active insulin sent (iLet) | no shape; the rings take the places |

**The fill always means active insulin.** The pump's state shows in its slot, and on the shape only when the shape
is alone.

### The rate: what counts as "going in"

- **The source's own current basal rate** where it reports one (Loop, AAPS, Trio, Tandem, Medtrum), never windowed,
  **plus each automatic bolus spread over the window** (30 min by default; Control-IQ's hourly auto-bolus always over
  1 h). A source that sends only doses (780G) counts all automatic insulin of the window.
- **Why 30 min:** Loop turns a dose into a rate over its 30-minute temp basal; an oref1 SMB is at most 30 minutes of
  basal ([LoopDocs](https://loopkit.github.io/loopdocs/operation/algorithm/auto-adjust/),
  [OpenAPS](https://openaps.readthedocs.io/en/latest/docs/Customize-Iterate/oref1.html)). Shorter windows show the
  pump's rounding (one 0.025u pulse moves a 5-min rate by 0.30u/h), not more truth.
- **Holding** comes from the pump's state, or from ≥ 15 min (three empty 5-min slots) with no automatic insulin;
  never from the windowed rate or one empty slot. Paused, stopped and holding override at once, whatever the window.
- **Her usual** = all automatic insulin over the last 7 days ÷ 168 h. **Full** = twice her usual, or a fixed rate.
- Reading traps: a temp basal with `duration: 0` is a cancel (back to scheduled), a 0 temp is not a suspend, use
  AAPS's absolute rate for percent temps ([53](53-more-pumps.md) §1.4).

## The chart

- **Active insulin as an area**, in insulin blue, in a padding band of its own at the plot panel's bottom (it never
  covers the range bands or the readings), drawn only from **the pump's own numbers stored as they arrive** (about
  every 5 min); a gap stays a gap; never a model. Its current value sits in the right column at the band's level,
  never over an axis label. Where the plot would drop under 56 dp (the 332×138 widget) the band gives way and the slot
  keeps the number.
- **Automatic doses are never markers.** Her boluses stay ▼; carbs ride on their bolus's ▼ (● only for carbs alone).
- **The floor line** (the band's base) marks **only what isn't normal**, each segment with its icon:

  | Segment | Look | Icon |
  |---|---|---|
  | The pump holds basal back by itself (≥ 15 min) | the pause's capsule as an outline, quiet | hollow ❙❙ with a small sparkle |
  | Paused by her | grey | ❙❙ |
  | Pump stopped (an alarm), pause over | red | octagon |
  | Automation limited | grey | half-shield |
  | Manual mode | grey, with a manual temp basal's % | hand |
  | Less insulin | violet | runner, at its start |
  | More insulin | amber | rocket |
  | Sleep | — | moon |
  | An extended bolus still going in | a stretch drawn like a treatment's mute line: 2 dp, round caps, insulin colour (0xB0 pre-blended opaque), from its ▼ to the slow part's end; a chevron at the plot edge while it runs, a tick where it ended | ▼ (the marker itself) |
  | Insulin flowing normally | a solid line, **off by default** | — |
  | No data | nothing | — |

- **Bands** tint the chart's background (range areas, grid; never the readings or marks) over a state's time, with a
  blend mode that exists on Android and the Mac; where the background isn't solid (the Mac's tinted widgets) a plain
  tint:

  | State | Band | Default |
  |---|---|---|
  | Less insulin | hue blend in violet, plus a very faint violet outside the range areas | on |
  | More insulin | the same hue blend in amber | on |
  | Paused, pump stopped | the range areas fade, faint hatching in each area's colour; red hatching when the pump stopped itself; a pause over: grey hatching until its set end, then red | on |
  | Automation limited, manual | a **dot screen**: hexagonal dots in each range row's colour, soft ink outside; no tint and no fade, so it can't read as a pause | on, both |
  | Sleep | a faint indigo band | off |
  | The pump holding basal back | a half-strength fade, no blue | off |

- **Alert icons on the treatment row** (the marker row appears whenever an icon falls in the window): only what the
  curve can't show: the pump stopping (flow blocked, delivery stopped, a bolus not delivered), a lost sensor signal,
  the automation asking for something (BG required, a delivery timeout). Lows, highs and care reminders are already
  the curve and the badges. **No link-lost mark:** on a pump-run system (780G, Omnipod 5, Tandem) the data fills back;
  on a phone-run loop the lasting effect shows as *automation limited*.
- **The treatment mute line is off by default for pump users** (the active-insulin area says the same).
- **The dent:** the pump's badges stack on the sensor badge (bottom left) and take room **only from the bottom part**
  (the band, the event row, the hour row) in steps, each row as wide as the badge beside it; the plot and its %
  column keep their normal left edge; the band fades in at its edge; nothing is drawn inside the notch. On pump cards,
  an hour-row treatment label slides clear of the sensor badge instead of being cut.

## Badges and parts

### Every pump: the parts she looks after

Every pump has a **site** (a set, a pod or a patch), **insulin** (a reservoir, a cartridge or the pod) and maybe a
**battery**; a phone that runs the algorithm is a **controller** part, shown only when low or out of touch
([53](53-more-pumps.md) §1.1). A part with a life counts whole days; a part without one shows its level. The source
names the pump; otherwise it's asked once.

| Pump | Site | Insulin | Battery | Badges |
|---|---|---|---|---|
| MiniMed 780G | tubed set: 3-day or Extended 7 d | reservoir | AA | set (types), drop, battery |
| MiniMed Fit | tubeless patch, up to 7 d | 300 u built in | not public | pod, drop |
| Omnipod 5, DASH | the pod: 72 h + 8 h grace, stops at 80 h | 200 u, ">50u" only when no amount is sent | none | pod, drop |
| Tandem Mobi | tubed 3 d or tubeless up to 7 d (two set types) | cartridge, 3 d of its own | rechargeable | set, drop with its days, battery with charging |
| t:slim X2 | tubed set | cartridge | rechargeable | set, drop, battery |
| Medtrum Nano | patch on a reusable base, 3 d | 200 u | inside the patch (low = change early) | pod, drop |
| Accu-Chek Solo | holder + cannula 3 d | reservoir 4 d, battery inside | inside | set, drop with its days |
| Loops via Nightscout | Nightscout's cannula, insulin, battery ages | devicestatus | devicestatus | the same badges |

- **Icons:** set **D** (a soft round pad with a curved tube from a hub at its edge; also for tubeless sets that clip
  on, like Mobi tubeless and Accu-Chek Solo); **Pod A** (the device on its adhesive; true pods only: Omnipod, Medtrum,
  MiniMed Fit); the **drop** for insulin left; **Battery A** (the bolt beside it, calm cyan while charging). No battery
  badge where there's nothing to look after.
- **Up to 4 items** in the stack (no pump needs a 5th; a follower's view can reach 5 when the wearer's phone battery is
  low, and then a fine pump battery drops out). Where fewer rows fit (the small widget, the notification: 2) the most
  urgent keep them; ties: set, then insulin, then battery. Rows never shrink.
- **Insulin left and battery** show both, units first: "112u · 2d", "80% · 4d"; hours under a day, minutes under an
  hour. A setting: both · units · time · time first. Insulin time left = the sooner of the supply at her 7-day average
  daily dose and the reservoir's or cartridge's own life; battery time left from its recent drop, or the pump's
  typical life. Warning and error colours at the **pump's own thresholds** where known.
- **Tap** opens the Pump page: each part, when it changed, where the data comes from and what the active insulin
  counts ("From MiniMed Mobile · bolus insulin only · 2 min ago").

### The infusion set: time left, late, one tap

- **The badge** counts whole days: "3d" … "0d" on the due day (warning colour), then "−1d", "−2d" (error colour).
  Day 0 is the day it went in; a day starts when **THE night window** ends (`alerts.night.to`, 07:00 by default), so a
  change at 00:47 counts as the evening before. Due = day 0 + the type's days.
- **My infusion sets** (#315; it was *Sets I use* with generic types): the real ones, from a catalogue with our own drawings
  (contracts/pump/sets.json), each with the days it lasts her; a custom one has a name, days and a drawing. One: never asked.
  Two or more: a change starts with the one used last; the confirmation names it ("Set changed 20:14 · Extended, 7 days").
  What she changes about the one she wears moves its due day at once, on every device (contracts/treatments SPEC §1).
- **Saying it's changed:** *Log change* on the reminder (one tap); the set's page (*Log change*: a sheet with when and
  which set, and the day the next one is due; undo; the last one can be corrected, #315); *Set* in the quick actions dialog
  (the other side of *Treatment*); the Mac menu; a writer follower.
- **Detection:** the pump's own change event when the source carries it; otherwise the reservoir jumping full asks
  *New reservoir: new set too?* (the first button follows the set: *Set changed too* on a 3-day set, *Only the
  reservoir* late in an Extended set). A reservoir-only change never restarts the set's clock.
- **The entry** is a treatment kind, *Set changed*, with its type and length: it syncs to followers, uploads to
  Nightscout as `Site Change`, and has the list's edit and undo (a treatment-format change).

## Modes across pumps

Sukrara uses **the vendor's own word** and its **value when set**; the person can rename a mode (Settings › Pump ›
Mode names).

| Kind | Systems and their words | Value | Slot | Line · band |
|---|---|---|---|---|
| **Less insulin** | 780G Temp Target, Omnipod 5 Activity, Control-IQ Exercise, CamAPS Ease-off, Diabeloop Zen, twiist Workout, Loop / Trio overrides < 100 %, AAPS activity target | "150", "70%" | runner, **violet** (the long-acting colour, which pump users rarely log) | violet + runner · hue band |
| **More insulin** | CamAPS Boost, Loop / twiist Pre-Meal, AAPS Eating soon, overrides > 100 %, DBLG2 fat meal | "+35%", a target | **rocket, amber** | amber + rocket · hue band |
| **Sleep** | Tandem Sleep, Diabeloop Night, AAPS Sleep | — | moon, indigo | moon · band off |
| **Automation limited** | 780G Safe Basal, Omnipod 5 Limited, CamAPS Attempting, Control-IQ inactive, iLet BG-run, AAPS LGS, a phone loop without its pump | — | half-shield, soft-ink grey | grey · dot screen |
| **Manual** | auto off, every system | a manual temp basal's % | hand, soft-ink grey | grey + % · dot screen |
| **Pause** | a manual suspend; Omnipod 5 pause 0.5–2 h, Tandem Stop insulin, Loop suspend, AAPS Disconnect | its end, if set | ❙❙, grey | grey · fade + hatching |
| **Pause over** | a pause whose time ran out, not restarted | — | ❙❙, red | red · red hatching |
| **Stopped by the pump** | occlusion, empty, flat battery, pod expired, an alarm | — | octagon, red | red · red hatching |
| **Holding** (the algorithm) | 780G before a low, Control-IQ suspend, Medtrum predictive suspend, AAPS zero temp | — | none (the shape's "0/h") | hollow capsule + sparkle · fade off |

Colours never alone (every state has its icon and words). Amber shares its family with high glucose and carbs: the
rocket and the hue band carry it. [53](53-more-pumps.md) §1.2 has each system's data.

## Treatments

- **Pump boluses are read-only** (*From your pump*, a lock instead of edit and delete); a stopped bolus shows
  delivered of programmed ("2.1 of 4u"). Amounts exactly as the pump gives them ("1.725u").
- **Automatic doses never become treatments** and never quiet an alert. The list never shows one row per dose (a
  grouped run per stretch, "Automatic: 9 doses, 2.4u, 14:20–15:05", from round 1).
- **An unconfirmed bolus** (Omnipod 5 estimated, Loop cancelling, uncertain delivery): a ▼ made of a **3-2-1 pile of
  small balls** (radius 0.25 of the marker's) in the rapid colour, labelled "1.5u?", **an icon of the treatment set** beside the ▼ and the carbs dot
  (not a one-off). It never counts as delivered or as nothing.
- **Meals announced by size** (iLet, Medtrum, Diabeloop: "less", "usual", "more"): **an icon per size** with the word
  as its label. The icon is **the level** (the owner's pick, 2026-12-14): a plate ring in the carbs colour, filled
  from the bottom a third ("less"), two thirds ("usual") or full ("more"). It says "announced, not grams" and stays
  inside the marker's box. Drawn and not picked: a plate with a portion dot, one dot at three sizes ("usual" equalled
  a normal carbs dot), a bowl (unreadable at chart size).
- **Carbs for a low** use the normal carbs dot.
- **An extended bolus** (part now, part over time, e.g. 3u now + 3u over 2h for pizza): one marker with the total, a
  floor-line stretch for the slow part, and the slot-2 ring while it runs (round 17).
- **Add treatment** is the pen user's form for everyone, starting in Carbs while a pump is linked (her boluses come in by
  themselves); the set change is its other side, *Treatment* | *Set* ([In Sukrara](#in-sukrara), "The quick actions
  dialog"). A dose next to a pump bolus asks first, so nothing is counted twice.

## Pills: only for actions

The pill under the value is **only for something she must do**:

- *Delivery stopped* / *Insulin flow blocked* (red): fix the pump or change the set;
- *Insulin stopped* (red): a pause that doesn't restart itself ran past its set time: resume insulin (the slot counts
  the time since meanwhile);
- *Enter BG* (grey): only when a fingerstick restores automation (its time left is in the slot's ring);
- *Automation limited* only when an action restores it;
- the existing glucose pills (*Eat carbs*, a mute's countdown, *Very high*).

No pill for holding, a mode, a pause with time left, old data or a bolus: the shape and the slots say those.
*Take insulin* doesn't show while the pump is automatic, nor while nobody knows whether it is (old data, or a pump that
never says it, as Medtrum's through EasyView): a dose on top of the pump's own would be a double one.

## Alerts and prompts

- **Automatic doses never quiet alerts**; only boluses she gave do (today any rapid dose mutes highs 60 min,
  `muteAfterInsulin`). An alert-rule change: timeline scenarios first, with the owner's OK.
- **Where the alarms ring** (the pump already rings its low and high): asked in the setup wizard's pump step, changed
  in Settings › Alerts › *Alert sources* (the pump / the official app / Sukrara / a mix), a one-time home banner only
  when a pump is linked after setup. The pump and the official app get a short explanation and a button that opens
  that app's alert settings; Sukrara gets presets per mix (e.g. no alarm-volume alerts, or silent, when the pump rings).
- **Pump alarms never ring again on the wearer.** For followers, only the three "insulin isn't going in" alarms sound
  by default (delivery stopped, flow blocked, no insulin); device status and reminders are off (follower alarms are
  close to the FDA's CGM secondary alarms, [Federal Register](https://public-inspection.federalregister.gov/2021-07860.pdf)).
- **The unexplained-high prompt:** a checklist (site, tubing, ketones), never a dose, can be turned off; for a high
  that isn't coming down after insulin on a set past day 1 ([PMC6154252](https://pmc.ncbi.nlm.nih.gov/articles/PMC6154252)).
- **Silent hints:** sensor and set due the same day; a new time zone (the 780G's clock is set by hand and drives its
  basal).
- **The trend follows the pump** (its arrow, algorithm and arrow style), Sukrara's as the fallback.

## Live Update, the chip, Android 16, the Mac menu bar

- **Android 17 Live Update card (A, the header in text):** glucose first, then active insulin labelled with its rate
  (`2.4u` / `0.85u/h`), then slot 2: a state that ends is a live countdown (`TimeDifference.forTimer`, "Sport ends
  in", "Resumes in"), one with no end a stopwatch ("Paused for", "Stopped for"); old pump data `2.4u` / "22m ago", none
  `--` / "No pump data". Colours from Android's semantic styles (danger red for a stop, info blue for sport).
- **A state of an hour or more:** the `1:12:03` chronometer, driven by Android's own timer (no app-side ticking).
- **The chip, the status bar and the Mac's menu bar:** glucose alone by default; a setting adds active insulin
  ("124 2.4u"; in the chip only where both fit, `ChipRoom`).
- **Android 16 (no metrics card):** active insulin beside the glucose with a clean separator ("124 → · 2.4u"); a
  second line only during something special (a pause, a stop, a mode, a bolus); no time in range, no rate.
- **TalkBack** reads the metrics' words as written (MetricStyle strips spans): labels are phrases, every label in
  `MetricLabelFitTest`; room measured at run time (`MetricRoom`): insulin never gives way.
- Found on the way, not decided: on Android 16 people without a pump see none of the card's slots in the Live Update.

## Settings

> **Changed by #315:** *Full at* became the shape's *Scale*; the badge format is the reservoir's and the battery's own; the
> line's icons, the bands and insulin flowing became *Pump status line* (which statuses, and which also shade the graph), all
> in Settings › Graph and *Active insulin shape*. What the apps do now: [FEATURES.md](FEATURES.md) "Insulin pump".

| Where | Row | Options · default | Mirrored |
|---|---|---|---|
| Pump › Active insulin | *Shape* | drop · cookie (tiles drawn by the renderer, with a "How to read it" grid: active insulin across, the pump's delivery down) · drop | no (a person's own look) |
| Pump › Active insulin | *Automatic corrections* | on ("Counted in the rate"; "SMBs counted in the rate" for an AAPS-style source, its own word) · off ("Basal only"); hidden where the pump can't separate them · on | yes |
| Pump › Active insulin | *Time counted* | 15 min · 30 min · 1 h · 30 min | yes |
| Pump › Active insulin | *Full at* | twice your usual (the value shown) · a fixed rate (NumberDialog, u/h, step 0.05; shows her usual and the pump's maximum, or that the source doesn't send it; pre-filled with twice usual) · twice usual | yes |
| Pump | *My infusion sets*, set reminders | above | no |
| Pump | *Pump's clock* (the new-time-zone prompt; CareLink only, Android) | on | no |
| Pump | Insulin left and battery show | both (units first) · units · time · time first | yes |
| Pump | *Mode names* | the system's word, short; renamable per mode | yes |
| Chart › Pump states on the line | *Show icons*, then one switch per kind | all on | yes |
| Chart | bands per state | as the bands table | yes |
| Chart | insulin flowing as a line | off | yes |
| Treatments on the graph | the mute line | off for pump users (set when a pump is linked) | yes |
| Metrics beside the value | time in automation as a ring kind | available, not a default | yes |
| Status bar (Android) · Menu bar (Mac) | what the text shows: glucose, or active insulin after it or first | glucose | no |
| Alerts › Alert sources | pump · official app · Sukrara · a mix, with presets | asked in setup | no |
| Alerts | the unexplained-high prompt | on | — |
| Following | pump alarms that sound | delivery stopped, flow blocked, no insulin on; device status, reminders off | no |

Every row goes in THE schema (`contracts/settings/settings.json`, then `tools/settings/gen.py`). The first-run
question *Do you use an insulin pump?* sets the pump defaults.

## Followers and the protocol: in the first implementation

The Mac follows the phone through the sharing protocol, followers are the gap every vendor leaves (CareLink Connect
logs out at night, Omnipod 5 has no follower), and a protocol format is the costliest thing to change twice.

- **A `pump` event**, replaceable like the source status, sent on change and with the heartbeat (≈ 0.5 kB): the model
  family (never a serial), the source and where the algorithm runs, the data's own time; active insulin {amount, time,
  what it counts}; automation and delivery state; the temporary mode (kind, name, value, start, expected end); each
  part {value, time}; and, for the shape, **the reported basal rate {u/h, time} and her usual (u/h)**, because the
  5-min delivery rows carry only delivered units and a follower who joined today lacks 7 days of history.
- **Delivery per 5 min in the hour chunks** beside the readings (state, why, units given automatically), so history
  requests, backfill and the Bluetooth backlog carry it; the active-insulin series rides the same way.
- **Modes and part changes** as entries; **boluses stay treatments** with the pump as origin, programmed and delivered,
  the extended part, how it ended, unconfirmed.
- **Pump alarms** through the alert event as new kinds (delivery stopped, occlusion, insulin low / empty, battery,
  automation exit…), fire and clear; each follower's settings decide the sound.
- **Rules:** one sharing-format version (and the treatment format's) in Android and the Mac together; pump data
  keeps its own time (a follower strikes it separately from glucose); only the first Sukrara to get the data shares
  it; the mirrored settings above follow *Settings from: Wearer*. Out: pump settings, serials.
- **Shapes** follow the OGS proposal in [53](53-more-pumps.md) §5.3 (`pump`, `delivery`, `mode`, `part`), so the
  format doesn't fork the open standard. The Garmin watch payload gains active insulin (with its age) and the mode.

## Help and guides

The card now holds many marks, so the app gets a guide and a new-user banner that suggests it
([#303](https://github.com/mauriciabad/sukrara/issues/303)). Its rules: a ring ends, a filled square doesn't; the
fill means active insulin and the state shows on the shape only when it's alone; an octagon is not normal operation;
pills only for actions; colours (blue insulin, violet less insulin, amber more insulin, red stop, grey paused /
limited) never alone.

## In Sukrara

[54](54-pump-implementation-plan.md) is the plan, and this section records what lands as its milestones do; MiniMed (I2)
is the first pump source a person reaches. Already in Sukrara from the MiniMed work (#216): doses written exactly as dosed, the pump's arrow
style (#295), CareLink's history in *Import history*. The drawing reference is the prototype in the backup (`proto/macos/Sources/SukraraGraph/Pump*.swift`),
ported, never copied in as is.

**A1, the model (landed, no UI):** [`contracts/pump/`](../contracts/pump/README.md) with Android `:core:model` `pump/`
and Mac `SukraraCore/Pump/` passing the same cases (rate, holding and the flow, her usual, *Full at*, the daily dose,
her typical peak, set days, time left, amounts, the slot order, the reading traps). Details the design left open,
decided for her:

- **The window** counts a 5-min slot when its start is in (now − window, now]; holding needs three *whole* empty slots
  before the last contact (data after it is unknown, not empty) and something known before them; a reported rate
  above 0 is never holding.
- **No live rate** for a dose-only source in manual or off (its scheduled basal isn't sent: a 0 would be false) and for
  a source with no rate and no automatic dose in 24 h; paused, stopped and holding still say 0, the state knows.
- **Her usual counts what the rate counts** (corrections off → basal only), so *Full at* stays on the rate's scale; it
  divides by the hours the data covers until 7 days exist, and there is none under a day (then *Full at* needs the
  fixed rate, or the shape takes the neutral form).
- **Her typical peak** uses the same day as set days (it starts at `alerts.night.to`), only whole days before today,
  the latest 7 with data within 14 days (a day without data is skipped, not a reset to 5u).
- **Amounts** drop trailing zeros (0.5, 2, 0: as the doc's "0u/h" and "−0.3"), round half away from zero, and write the
  minus as U+2212, never on 0; doses stay `AmountText`'s.
- **Time left** rounds down ("2d" for 2.9 days: it never promises more), written as the sensor badge writes its
  time left (`Durations.whole`). Battery: the drop since the last rise over the
  last 72 h, at least 6 h of it, else the typical life × the level.
- **Overrides:** a pause over counts from its set end; Safe Basal and manual come from the pump's automation too
  (automation off is manual); a mode past its set end with no end said is over; a bolus or an extended bolus takes its
  place (4, 5) only while insulin flows or holds (a stop or a pause cancels it).
- **Reading traps** as code: `PumpDelivery.fromTemps` (a cancel, a 0 temp, absolute over percent, Nightscout's percent
  as a change from scheduled).

**A2, the data path (landed, no UI):** a `PumpSource` (id, model family, where the algorithm runs, rank, its cadence
and delay, capabilities) emits `PumpUpdate`s; the pump hub (Android `:monitor` `PumpHubImpl`, Mac `AppModel.pump`)
reads one source at a time and computes the A1 logic on it ([`contracts/pump/`](../contracts/pump/README.md) "The
hub"). The debug builds' synthetic pump drives every state (`synthetic.json`). Decided for her:

- **The hub keeps only what a source can say:** a dose-only source's rates and a rate source's auto basal pulses go
  (never the same insulin twice); without the split every automatic dose is basal; a minus, a live bolus, the maximum
  and active insulin only when the source sends them.
- **Pump freshness is the pump's own:** old from `max(5 min, cadence + delay + 1 min)` (glucose's rule), lost from
  1 h (Nightscout's urgent "Last Clock") or twice that for a slow source. Old data keeps **the last rate known**,
  struck with its age, instead of a rate emptied by the missing data; a pause still runs out by the clock.
- **One source at a time:** the highest-ranked fresh one (the readings' order: the pump, an app on the phone, an
  online service, history-only, another Sukrara, imported); none fresh: the one heard last. Re-picked every minute,
  so a quiet MiniMed Mobile hands over to a fresh Nightscout within a minute.
- **15 days in memory** per source (her typical peak looks back 14), each part's newest session always; A3 stores everything.
- **Defaults until S1:** window 30 min, corrections on, *Full at* = twice her usual, the day from 07:00.

**A3, the stores (landed, no UI):** every update the hub reads is stored and replayed
([`contracts/pump/`](../contracts/pump/README.md) "The stores": Android `pump.db`, Mac `pump/`), so the pump's state and
day survive a restart. Decided for her:

- **A database of its own, not a bump of the main one** ([54](54-pump-implementation-plan.md) "A3: a database of its
  own"): Sukrara is in production with `sukrara.db` at version 3; a bump would wipe every user's history and the
  treatments logged only in Sukrara. The plan's single destructive bump is dropped.
- **Kept as readings:** no row is deleted for its age; the hub reads 15 days. A change of whose glucose deletes the pump
  rows with the readings and treatments. A source removed leaves the hub but its rows stay as history.
- **Replayed at start:** the sources attached when the app last ran come back before they speak, so the card has its
  day; a source attaching starts from its rows.
- **Automatic doses stored one by one**, not summed per slot as [53](53-more-pumps.md) §4.3 drew: a source re-sends
  doses, and a slot's sum can't tell a repeat from a new dose; the chart groups them when it reads them.
- **The pump's bolus details** (programmed, the extended part, how it ended, unconfirmed, the record id hashed with the
  source) sit in the pump stores keyed by the treatment's id, so treatments keep their format; parts too.
- **For later:** Sukrara's own export (`contracts/export`) doesn't carry pump data yet; a pump user's export should
  (delivery, automatic doses, active insulin, modes), decided with the first surface that shows them. The Mac's
  sources keep a person's history aside on a change of whose glucose (`KeptHistory`); the pump rows join that when a
  Mac source sends pump data (I1, I2). A follower stores none until sharing version 4 (P1).

**G1, the active-insulin shape (landed, reachable through the debug synthetic pump):** Android `:core:graph` and Mac
`SukraraGraph` draw the drop / cookie from `PumpCard` (the renderer's pump input, built from the pump hub's state by
`PumpCard.of`; Android's app panel and every Mac card read it) in the card's main slot, the rightmost, with every state of the table above; both decide every
case of [`contracts/graph/pump/shape.json`](../contracts/graph/pump/shape.json) the same (tone, contrast, faces).
Details decided for her:

- **Old and lost:** the hub's freshness (A2): struck with "22m ago" once old, "no data" once lost (1 h by default):
  a struck number from hours ago says nothing safe about insulin aboard now.
- **No live rate vs no scale:** no live rate takes the neutral form and drops the rate line; a known rate with no
  *Full at* yet (under a day of data, no fixed rate) keeps the neutral form but shows the rate, since the number is
  still true.
- **Alone until G2:** no slot shows a pump state yet, so the shape carries every state itself (the octagons' fills,
  "stopped", a mode's icon, a bolus's outside ring). The icon of a mode alone sits over the number in place of the
  rate line, as the prototype draws it; its ink fits 0.5 R.
- **Icons:** Material Symbols Rounded, filled, on both apps (pause, `directions_run`, `front_hand`, `bedtime`,
  `rocket_launch`, a half-filled `shield`), so the two apps draw the same marks; drawn by their ink.
- **The bolus's number** keeps one decimal ("3.0"), the pump's own count-up; "of 6.5u" is written as active insulin.
- **Words** ("stopped", "no data", "of 6.5u", "22m ago") are the card's (`words.json`, en / es: "parada", "sin
  datos", "de 6,5u", "hace 22 min").
- **Not yet:** the rate shortening on the smallest slots is drawn but not pinned (font-dependent); the shape isn't in
  the Live Update's texts (S5). (Its spoken sentence and every Android surface came with G7, below.)

**G2, the header slots and the pills (landed, reachable through the debug synthetic pump):** both apps put the pump's
states in the slots beside the shape and its action pills under the value, deciding every case of
[`contracts/graph/pump/slots.json`](../contracts/graph/pump/slots.json) and the pump cases of
[`status.json`](../contracts/graph/status.json) the same; the layout scenes `pump-one`, `pump-two`, `pump-stopped` pin
the slots on every surface (three on the 332×138 widget, two on the panel and the notification). Details decided for
her:

- **Slot 3 is the metric slot 2 gave up**, then her next one, dimmed: the user's own metrics in their order (7 and 30
  days by default), so a person who chose other metrics keeps them; the 7-day ring keeps full strength in slot 3.
- **Old pump data shows no state and no pump pill:** a pump state is never shown without its age; the shape strikes
  it and the rings come back until fresh data arrives.
- **A ring with no known start** (a pause whose start the source doesn't send) is full and empties to its end; a state
  with neither a start nor an end shows its word alone in the square.
- **Values and words:** a temp target in her glucose unit ("150", "8.3"), more insulin as "+35%", less as "70%", a
  manual temp basal's "50%"; the systems' own words written in her language when Sukrara knows them ("Temp Target" →
  "Obj. temporal", "Activity" → "Actividad", "Pre-Meal" → "Precomida"; Boost and Ease-off stay), her own names as she
  wrote them; with no name, Boost / Exercise / Sleep.
- **The treatment's place on a pump card:** carbs, notes and other treatments she logged in Sukrara; rapid insulin
  never (her boluses are the pump's and the shape covers them), its carbs riding along take its place. *Pen (pump
  off)* doses are S4's to place.
- **A dual wave** (a bolus going in with a slow part to come) lists both states; on the panel the bolus takes slot 2
  and the slow part rides the shape's outside ring (full until it starts), where three fit both get a slot. The model
  takes it from the bolus's `extUnits` / `extMinutes` (contracts/pump overrides cases); the synthetic pump's `dual`.
- **The pills' priority:** *Eat carbs* first (a low is the danger now), then the red pump pills (insulin isn't going
  in), then *Take insulin*, then *Enter BG* / *Automation limited*, then a mute's countdown (an action over
  information). *Enter BG* comes from a new alarm kind, `bg_required` (the 780G's "BG required"); *Automation limited*
  shows only with an alarm that an action answers (`pump_link_lost`, `automation_exit`). The pills use the pump's own
  words (its screen shows the steps); their exit is on the pump, and S3's Pump page will link the steps.
- **VoiceOver / TalkBack** read each state's slot ("Less insulin, 150, 1 h 30 min left", "Insulin paused for 15 min");
  a pump pill is read in its words after the glucose. The shape's own sentence came with G7.
- **Not yet:** the Live Update's texts are S5's (`Slots.text` gives a state's "40m" · "paused"). (The floor-line
  stretch of an extended bolus came with G3, Android's other surfaces with G7.)

**G3, the chart's band and floor line (landed, reachable through the debug synthetic pump):** both apps draw the
active-insulin area under the plot from the stored series and the floor line from the hub's intervals, modes, automatic
doses and status (`PumpFloor.chart`, carried by `PumpCard.chart`), deciding every case of
[`contracts/graph/pump/floor.json`](../contracts/graph/pump/floor.json) the same (segments, icon positions, the
15-minute rule, the extended stretch, where the band fits on each surface size, the spoken words). Details decided for
her:

- **When the band gives way:** from the chart's size alone, as if the marker lane and the hour row were there (the
  prototype's rule): the plot must keep 56 dp beside the band's 30.25 dp, so the band never comes and goes with the
  data. Android's 320×170 and 320×90 combined widgets, the notification's chart and the lock widget give way; so do
  the Mac's 138 and 332×138 combined widgets. A graph-only widget keeps it.
- **The value is the shape's number** at the window's end (the pump's own number now; the stored series' point when
  the chart is scrolled back), in insulin blue, under the lowest range label, a step smaller when the column is
  narrow; none past a gap. The area's scale is the window's highest, at least 3u, so a quiet day stays low.
- **A gap** is more than 15 min (or the source's own stale step) between stored points; no model fills it.
- **What decides each stretch, in order:** stopped (a stop, a fault) and a pause past its set end (both red, the
  octagon), paused (her pause or suspend; also a set change's few minutes: the delivery was off), automation limited,
  manual (from the mode, or the status's automation since it changed; a temp's percent from the mode or the temp
  interval), more, less, sleep, then holding. Holding is the pump's own suspend before a low or by the controller, or
  known 5-min slots with no automatic insulin while it runs automatically (and some insulin known before); only a
  hold of 15 min or more is drawn. Where nothing is known (no stored point, dose or interval) nothing is drawn. A
  mode outranks holding: a hold during sport shows as sport, as the prototype draws it.
- **Icons once per state:** where it first shows, also when it began hidden under another (sleep after sport shows
  its moon where the sport ends); not where it resumes after a pause inside it, nor for a new percent of the same
  manual stretch. A stretch cut by the window's left edge shows its icon there.
- **Icons:** the Material Symbols the shape already uses (pause, half-shield, hand, rocket, runner, moon) and
  `report` for the octagon, each centred by its ink; the hollow ❙❙ with its sparkle drawn as a path in one layer. All
  colours opaque, pre-blended over the card; the area's fill stays translucent so the hour grid shows through it.
- **The extended bolus's stretch** comes from the status's bolus (running, or finished with its slow part up to where
  it ended); boluses before the last one need the pump's bolus details, which nobody stores yet (S4 / I2).
- **Mute lines and insulin flowing** are renderer switches (`GraphStyle.pumpMuteLines`, `pumpFlow`, both off for
  pump cards); S1 makes them settings.
- **VoiceOver / TalkBack** add "Active insulin 6.2 units, pump holding insulin back" after the chart's summary.
- **Since:** the bands landed with G4, the treatment row's marks with G5, the badge stack and the dent with G6 (below,
  with the area's fade-in at the dent's edge), Android's widgets, notification and lock screen with G7.

**G4, the mode bands (landed, reachable through the debug synthetic pump):** both apps tint the chart's background
over each state's time as the bands table says, deciding every case of
[`contracts/graph/pump/bands.json`](../contracts/graph/pump/bands.json) the same (each state's own spans, the rank,
the switches, the bands' place on the plot, the blended colours). Details decided for her:

- **The blend is computed, not composited:** each range area's colour goes through the same hue / saturation formula
  as Core Graphics' and Android's blend modes (W3C / PDF non-separable), drawn at the area's own opacity. On a neutral
  card that is the prototype's picture to the pixel, and it needs no solid ground: the Android panel sits on the
  screen's own background (Material You's too), the Mac panel on a translucent module, where blending over a guessed
  ground would have left a visible box. The pixel tests check both platforms' own blend modes against it: Android's
  `BlendMode` within 1/255, `CGBlendMode` within 2/255 (the tolerance: 2/255 per channel). Only the Mac's tinted
  widgets (a mask, colours dropped) take a plain tint for less / more; Android has no surface that needs it.
- **Overlaps: one band at a time, the highest switched on.** The rank is the floor line's (stopped, paused, limited,
  manual, more, less, sleep, holding); a band switched off lets the state under it show (a pause inside sport with
  the pause band off shows sport). Holding is a band only where the floor line shows it (15 min and more, nothing else
  running).
- **The pause's fade reaches the hour grid** (as the prototype's luminosity pass did); the dashed level lines stay.
  Hatching and dots keep one phase from the plot's left, so a pause running past its end turns from grey to red
  without a jump. Bands sit on whole pixels (no seam at their edges); a band shorter than 2.5 dp widens about its
  middle like the floor line's stretches.
- **Amber and colour blindness:** simulated (Machado 2009, full deutan / protan) amber is the same as high glucose's
  orange in light (ΔE00 1.5–2.6) and close to the carbs colour in dark (4–6); the more-insulin band reads only as a
  faint warm wash. The rocket on the floor line and in the slot, and the words, carry it, as decided; the red of a
  stop also nears the rows' olive under deutan, where the octagon carries it. Nothing changed.
- **Switches:** `GraphStyle.pumpBands` on both apps (defaults above); S1 makes them settings.

**G6, the badge stack and the dent (landed, reachable through the debug synthetic pump):** both apps stack the
parts on the sensor badge (`PumpCard.parts` from the hub, `PumpBadges`, `PumpDent`), deciding every case of
[`contracts/graph/pump/badges.json`](../contracts/graph/pump/badges.json) (items, order, texts in English and Spanish,
colours, fills, spoken words) and the `dent` cases of [`place.json`](../contracts/graph/place/place.json) the same; a
pump card's hour-row label slides clear of the sensor badge (`labels.json`, `hourDent`). Details decided for her:

- **Thresholds:** the pump's own alarm sets the colour where it fires (`insulin_low` / `battery_low` a warning,
  `insulin_empty` / `battery_empty` / `pod_expired` an error); otherwise Sukrara's: insulin at 20u or under a day left,
  a battery at 20 % or under a day left (warning), empty or 5 % (error). A charging battery never warns: it's being
  fixed. The sensor badge has no thresholds of its own (only *ended*), so these follow the prototype's numbers; S1
  can make them settings if a pump's own aren't sent.
- **Texts:** insulin in whole units rounded down ("112u" for 112.7: never more than is there), its time only beside
  an amount the pump sent (">50u" says nothing about time) and none once empty ("0u"); a battery's level in the card's
  percent ("80%", Spanish "80 %", as the floor line writes "50 %"); the set's days in the card's duration words, so
  Spanish writes "−1 d" as the sensor badge writes "13 d".
- **Time left:** insulin from the status's own time (an old status counts down), her average daily dose counting the
  boluses on the card; a battery's drop from the part's start (a new or charged battery is full then), read as a
  straight line inside the 72 h the rule looks back, since the hub keeps only the newest level.
- **The drop's fill** is the time left over a reservoir's usual 3 days (no source sends the reservoir's size); a
  battery's is its level.
- **Room from the geometry alone:** a pump card with badges keeps its marker row (as the band's rule assumes), so the
  stack's rows never come and go with the treatments; three rows over the sensor badge with the band, one without (one
  more with no sensor badge), four items at most. Widths are the text model's (as the sensor badge's room), so both
  apps dent the same.
- **The phone that runs the loop** shows only at 20 % or less and not charging, after the battery; with four items
  already, the least urgent goes.
- **Spoken:** every item after the sensor's sentence, also those a small widget has no row for (TalkBack and VoiceOver
  read the card's facts, not its layout).
- **Tapping:** the stack does what the chart does today; its box is in the layout record (`chart.pump.badges`), where
  S3's Pump page will open.
- **Not yet:** the reminders, *Changed now* and the Pump page (S3); a setting for what the drop and battery say (S1).
  (Android's widgets, notification and lock screen show the stack since G7.)

**G5, the treatment row's pump marks (landed, reachable through the debug synthetic pump):** both apps draw the
unconfirmed bolus's ball pile, the meal sizes' level icons with their words and the alarm icons on the treatment row,
deciding every case of [`contracts/graph/pump/marks.json`](../contracts/graph/pump/marks.json) and the pump cases of
`labels/labels.json` the same; both join the treatment icon set (the list badges draw them). Decided for her:

- **Pump entries, not treatments.** The pile and a meal's size come from the pump's status (`PumpBolus.phase` /
  `ended` uncertain, the new `PumpBolus.meal`: `mealSize` less / usual / more) as the chart's `PumpChart.entries`;
  they never become treatments, so nothing counts them, the last-treatment slot never shows them and no alert rule
  can be quieted by them (L1's guard holds by construction: alerts read only treatments). An entry with a
  treatment's id replaces that treatment's marker, the way for S4 / I2 to show a stored bolus as unconfirmed.
- **The pile's label is what she asked for** (programmed, else the estimate delivered so far) with a "?", "?" alone
  when nothing is known; its words and a meal's word show wherever the entry shows, even with the kind's amounts or
  labels off, since they are what the mark says.
- **The alarm icons** (Material Symbols `report`, `sensors_off`, `remove_moderator`, matching the app's other
  Material icons rather than the prototype's SF Symbols): the pump stopping insulin is every alarm that stops it
  (delivery stopped, occlusion, no insulin, an empty battery, a detached site, an expired pod), red; the sensor's
  signal lost (a new alarm kind, `sensor_signal`: the 780G reads the sensor itself) and the automation asking (BG
  required, automation exited) in soft grey. Icons under one icon apart merge, the most serious kept; each steps right
  past the row's markers (an icon on a bolus would hide it). The row appears for them even with no treatment in the
  window, also where the surface hides treatments.
- **Carbs ride only on pump cards** (within 3 min of a bolus, a pile too); everyone else's chart keeps both markers.
- **VoiceOver / TalkBack** add the newest unconfirmed bolus and the most serious alarm in the chart's window.
- **Not yet:** older unconfirmed boluses and meals need the stored bolus details (S4 / I2); CareLink's unknown-type
  boluses stay off the chart until I2 shows them as piles (an `UNDETERMINED` record becomes an entry, never a
  treatment).

**S1, the settings schema and its plumbing (landed; the page is S2):** the `pump` section of
[`settings.json`](../contracts/settings/settings.json) holds every row of "Settings" above, both apps read it into
their card config (`PumpLook`) and the pump logic's `PumpParams`, and every setting changes the card or the rate on
both (`PumpSettingsTest(s)`). Decided for her:

- **The mute line is the one she already has.** *Treatments on the graph* (`graph.marks`) keeps it; the pump defaults
  (her yes to *Do you use an insulin pump?*, or later a pump linked) take every kind's line off, and a no puts them
  back as Sukrara starts them. The renderer's own pump switch (G3's `pumpMuteLines`) is gone: two settings for one line
  would make the Treatments page lie on a pump card.
- **Paused and stopped are one band switch** (the bands table has one row for them); the stored list keeps `paused`
  and the renderer adds the pump stopping.
- **Mode names per kind** (less insulin, more insulin, sleep): a slot shows her name where her system's word would
  show; a mode's value ("150", "+35%") still wins, as the owner asked. Limited and manual keep their words: they are
  states of the pump, not modes she sets.
- **Badges:** *units* and *time* fall back to the other when a badge has only one ("0u", "12%" while charging); the
  spoken words always say both.
- **Mirrored as the table says;** the shape, the pump chosen (`source.pump`) and active insulin beside the glucose are each
  device's own. Wire keys in PROTOCOL-v2 "Settings".
- **Not yet:** time in automation as a metric kind. A ring needs the automation history over the ring's period (7–90
  days) and the pump hub keeps 15 days; it comes with the stored history's reader (with S5 or a metrics milestone),
  not as a setting that offers a ring nobody can fill.

**G7, every surface, the spoken words and the motion (landed, reachable through the debug synthetic pump):** every
card surface of [`surfaces.json`](../contracts/graph/surfaces/surfaces.json) is a pump card: Android's app panel, the
three home-screen widgets, the notification's card and the lock-screen widget all build it with one function
(`PumpCard.forCard`, at the picture's own time), the Mac's menu-bar card and its widgets from `AppModel.cardData`
(the widget's snapshot carries it). The layout matrix renders a pump card with its chart and badges (`pump-day`) and
with old pump data (`pump-old`) on every surface and size, in English and Spanish (Android's `CardLayoutTest` gained
the Spanish pass the Mac had); [`freshness.json`](../contracts/graph/freshness/freshness.json) `pump` pins its own
steps; [`spoken/`](../contracts/graph/spoken) the shape's sentence and a pump card's whole sentence. Decided for her:

- **A kept picture strikes old pump data by its own age, with no wake-up of its own:** the pump's next change (old,
  lost, a state's end while the data is fresh: an end after that changes nothing drawn) joins the one step the glucose
  already plans: Android's widget redraw alarm and the notification's non-waking freshness step, the Mac widget's
  timeline entries. While readings come, they redraw anyway and the step is replaced before it fires; only when
  everything goes quiet does a pump step fire, twice at most (old, then lost). Without it a widget would have shown
  insulin data up to 20 min old as current (the glucose's next step after 5 min is at 20).
- **A pump change redraws the kept pictures:** the pump hub's state is one of the widgets' and the notification's
  inputs. The Mac widget reloads at once when a state starts or ends, and its active insulin rides the 5-minute
  deferral the value already has (the daily reload budget).
- ***Take insulin* follows the pump everywhere:** the widgets, the lock screen and the notification's card take the
  card's pill (`StatusBadge.card`), and the glucose alert's notification drops *Take insulin* from its line while the
  pump corrects, or may (`StatusBadge.shown`); the alert itself rings as before.
- **The spoken order:** the value (and its pill), then the shape as its own sentence ("Active insulin 2.4 units, 0.8
  units per hour"; 0 while held, paused or stopped), each state's slot, the sensor and the parts, the chart's summary,
  then the chart's pump words without what the header already said: the active insulin and the state now (a slot or
  the shape alone said it; "pump holding insulin back" stays, since the shape says only 0 units per hour), so nothing
  is read twice. Alone, the shape says the state it wears ("insulin
  paused", "more insulin"), the floor line's words; its outside ring is a sentence of its own ("Bolus going in, 3.0 of
  6.5 units", "Extended bolus, 1 h 2 min left"). Old data: "old pump data, 22 min ago"; lost: "No pump data". A minus
  is the plain sign ("-0.3"), which screen readers say as "minus".
- **Motion only where the card is alive:** the app panel and the Mac's menu-bar card; a widget or a notification is a
  picture. The number counts with the value's own spring (the fill's tone and the point follow the counted value), the
  slots move with Material's emphasized-decelerate curve over 450 ms on Android (the chart's critically damped glide
  spring, 0.6 s, on the Mac, `ChartEase`): in, a slot grows
  from 0.6 and fades in; out, it shrinks and fades where it was, under the others; the rest slide. A pause and the same
  pause past its end are one slot, so the ring turns into the red square in place. The renderer keeps what it drew
  last (`SlotTrack`), so a change caught mid-way starts from where the slots are. Off under reduced motion; no haptic
  (the card changes on its own, never from a tap).
- **Glance text:** nothing changed on the text surfaces (the status bar, the tile, read aloud, the Live Update and
  the Android 16 line show glucose); the pump's words there are S5's (below).

**S2, the pages and the setup question (landed in debug builds, behind the synthetic pump):** Settings › Insulin
pump on Android and Settings › Pump on the Mac with every row of "Settings" above, the pictures drawn by the renderer
(`PumpPreview` on both apps; the prototype's style picker ported), and *Do you use an insulin pump?* in both apps'
first run. Decided for her:

- **Where the page shows.** Android: a row beside the sensor and the pens while a pump is linked or she says she uses
  one; after a no the settings search ("pump") finds the page, whose switch turns it on (the way in costs no space for
  the people without a pump). The Mac: a Pump pane always in the settings toolbar, its switch at the top (a settings
  window's panes don't come and go, Apple HIG "Settings"). A linked pump needs no switch.
- **The question comes before the alerts** (after the sensor on Android, after Follow / Connect on the Mac): it is one
  tap, *No* costs nothing, and L2's *Where the alarms ring* belongs to it. Only for her own glucose: a follower's pump
  settings come with the wearer's, and their pump appears when its data does (P1). An install that finished setup
  before the question isn't sent back for it (as the pens step); *Skip* leaves no banner.
- **Not in releases yet** (`PUMP_OFFERED` / `SettingsModel.pumpOffered`: debug builds): before I1 a yes would show a
  page whose rows change a card nobody can see and take her mute lines away with nothing in their place, so the
  question doesn't make sense on its own; it ships with I1 (`Changes-skip` until then).
- **The tiles** are a shared designsystem component (`PreviewTiles`), the pattern for any choice whose options are
  looks; the badge format shows each option's text as its preview ("112u · 2d").
- **Words:** the corrections' summary says the pump's own word (MiniMed: auto corrections; a phone loop: SMBs;
  otherwise automatic boluses), as [Medtronic](https://www.medtronicdiabetes.com/),
  [AAPS](https://androidaps.readthedocs.io/) and
  [Tandem](https://www.tandemdiabetes.com/) call them. Her mode
  names stay short (16 characters: a slot is narrow).
- **Every card takes the look:** the widgets, the notification and the lock-screen card (G7's pump cards) take the
  shape, *Full at* and her mode names from the same config as the panel.
- **Mute lines on the Pump page** are the same setting as *Treatments on the graph*'s lines, all kinds at once (a
  second place, docs/35 §7), so a pump user finds what the pump question changed where she looks for pump things.

**L1, automatic doses and *Take insulin* (landed; the guard reaches people now through MiniMed, Nightscout and the
Tidepool import):** automatic doses never quiet an alert and *Take insulin* hides while the pump corrects
([alerts SPEC](../contracts/alerts/SPEC.md) §2 "Automatic doses", timelines `scenarios/pump.txt`; the pill's cases in
[`status.json`](../contracts/graph/status.json)). Decided for her:

- **One guard where every path meets:** `AutomaticDose` (contracts/pump/cases/automatic.json) is asked by every source
  before an insulin record becomes a treatment; only treatments quiet, and a pump source's automatic doses go to the
  hub, which no alert rule reads. It closed paths open before: Loop's `automatic: true` boluses and Control-IQ's
  *Automatic Bolus* through tconnectsync came in from Nightscout as treatments (each quieted highs for an hour, so a
  loop held them all day), and Tidepool's `automated` boluses through *Import history*.
- **Unknown is automatic** where a source names its delivery types (CareLink `activationType`, its CSV's *Bolus
  Source*, Tidepool's `subType`): a bolus missing from the chart costs her less than a high silenced by a dose she
  never gave. Nightscout only flags the loop's doses, so an unflagged one is hers (else every xDrip+ or careportal
  bolus would be lost).
- ***Take insulin* with old or no pump data (#315): hidden**, the other way round from what was first decided. A pump that
  corrected
  when last heard most likely still does, and a dose on top of its own is a double one; *High* without the pill only
  leaves the advice out.
- ***Take insulin* and an automation nobody said (#339): hidden**, for the same reason (the owner, 2026-12-17): a source
  that never says it (Medtrum through EasyView) or says a word Sukrara doesn't know.
- ***Take insulin* shows only when the pump surely doesn't correct now:** fresh data (by the source's cadence, the state's
  own time, else the status's) that says limited (Safe Basal, Omnipod 5 Limited: no auto corrections), manual, off or a
  pause. The high alert itself is unchanged; *Enter BG* takes the pill when the pump asks.
- **Elsewhere:** the unexplained-high checklist is L3's and where the alarms ring L2's (below). (Android's widgets, notification and
  lock screen, and the glucose alert's notification, hide *Take insulin* too since G7.)

**I2, MiniMed into the pump hub (landed: the first pump source a person reaches, both apps):** each CareLink answer
becomes one update of the `minimed` pump source (`contracts/sources/carelink/pump.json`, Android `CareLinkPumpMap` +
`MiniMedPumpSource`, Mac `CareLinkPumpMap` + `AppModel`), one per person; Settings › Insulin pump and the setup question
are on for everyone. Details decided for her:

- **CareLink every 5 min, notification or not.** The pump's doses, states and boluses come only from CareLink, so its
  slow 15-min poll while MiniMed Mobile's notification is live (poll.json `slow_s`) is gone: a 15-min-old dose history
  would strike the card most of the time and hide a hold. The notification still ranks first for glucose (docs/51 D2).
- **The pump's time is the pump's last status on the server's clock** (`lastMedicalDeviceDataUpdateServerTime`):
  freshness, the rate's window and holding count from it, so data the answer can't know yet is never read as "no
  automatic insulin". Active insulin keeps its own anchored time; markers go through the same clock anchoring and pins
  as treatments (docs/51 "Clocks"); a doubtful clock makes the answer speak for no span.
- **Mapping** (shield / banner names: xDrip+ `PumpBannerState` / `TherapyAlgorithmState`, paul1956/CareLink
  `UserMessageConstants`): `AUTO_BASAL` = automatic "SmartGuard", `SAFE_BASAL` = limited "Safe Basal" (a mode),
  `FEATURE_OFF` = manual (a mode); `TEMP_TARGET` = less insulin "Temp Target" 150 mg/dL with its end from the time left;
  `SUSPENDED_BEFORE_LOW` / `_ON_LOW` = suspended for a low (holding); `DELIVERY_SUSPEND` / `LOAD_RESERVOIR` (or
  `pumpSuspended` alone) = paused by her; `NO_DELIVERY` = stopped by the pump with *Delivery stopped*; `BG_REQUIRED` =
  *Enter BG*. A state starts at the first answer that says it and ends at the first that doesn't (CareLink sends no
  start); `LOW_GLUCOSE_SUSPENDED` markers give the suspends' history as intervals. Dose-only, auto corrections apart,
  active insulin counting boluses, the maximum from the auto basal's `maxAutoBasalRate`, no live rate, no live bolus.
- **Boluses:** hers stay read-only treatments with their details as hub rows (`PumpBolusDetail`: delivered of
  programmed, the extended part, how it ended, the record id hashed), so an older extended bolus keeps its floor
  stretch; any other or missing `activationType` is an unconfirmed bolus row: the ball pile, never a treatment, never
  an automatic dose, so it never quiets an alert (L1's guard unchanged). `covers` now clears only what an answer lists in
  full (doses, intervals, bolus details); active insulin, modes and alarms are said as seen.
- **Never a lost end:** a state's or alarm's end is said once, so an answer the hub hasn't taken yet is never dropped
  (Android's channel held 64, about 5 h, then dropped the oldest, and a pause ended in a dropped one stayed open):
  untaken answers come as one update that leaves the hub as taking each in turn would (`coalesce`). The Mac feeds each
  answer as it comes (its CareLink runs only while it is the source).
- **Parts:** the reservoir, the pump battery and the phone's from every answer; a pump battery rising 20 points at once
  starts a battery part (its drop since then); CareLink sends no set change (S3's *Changed now*, docs/53).
- **The setup question:** the first time the MiniMed pump speaks, if she never answered *Do you use an insulin pump?*,
  Sukrara takes it as a yes (the pump defaults) and marks it answered: a 780G is a pump.
- **A change of person:** Android deletes the pump rows with the readings (as before); the Mac keeps them with that
  person's history (`KeptHistory` `pump.json`) and brings them back when they are read again.
- **Not yet (then):** MiniMed Mobile's *Pump Notifications* (#288, read since: below); CareLink's `lastAlarm` /
  `notificationHistory` aren't mapped (their codes unseen). The notification's own active insulin and shield don't feed
  the pump yet (CareLink's answer carries both with the doses, a pump source mixing two cadences would infer false holds).
  Since #315 its active insulin does, as points with their own time (the status keeps its own), and another shield only
  makes Sukrara ask CareLink ([51](51-minimed-source.md) "How fresh the pump's data is").
  Automation history before linking (`AUTO_MODE_STATUS` markers) isn't rebuilt.

**#288, the pump's alerts from MiniMed Mobile (landed, Android; not yet seen live):** MiniMed Mobile mirrors the
pump's alarms and alerts as alerting posts (layout `alarm_alert_notification_big`, its title in `notification_header`).
The same listener now reads them (`MiniMedAlerts`, [`contracts/sources/minimed/alerts.json`](../contracts/sources/minimed/alerts.json)):

- **Which title is which kind:** 36 of MiniMed's string resources (`BC_SID_INSULIN_FLOW_BLOCKED` → occlusion,
  `BC_SID_LOW_RESERVOIR_TEXT` → insulin low, `BC_SID_SMART_GUARD_EXIT` → automation exit, `BC_SID_ENTER_BG_NOW` → BG
  required, `BC_TITLE_LOW_SG` (*Low SG %s*) → a glucose alert…), their meanings from the 780G / 770G system user guides'
  alarm tables ([EN 780G Guardian 4](https://www.minimed.com/content/dam/documents/en-us/MiniMed-780G-system-user-guide-with-Guardian-4-sensor.pdf.coredownload.inline.pdf)
  pp. 289–307, [ES](https://www.minimed.com/content/dam/documents/en-us/minimed-780g-con-el-sensor-guardian-4-gu%C3%ADa-del-usuario-del-sistema.pdf)
  pp. 305–326, [EN 770G](https://www.minimed.com/content/dam/documents/en-us/MiniMed_770G_System_User_Guide.pdf)). The
  texts come from the installed app by name in every language it carries, like the status words: nothing in Sukrara is
  a table of MiniMed's words. The names were read from MiniMed Mobile 3.3.0's own resources (`aapt2 dump`, the
  string table only, an APK the owner downloaded); the cases use its English and Spanish titles.
- **Why the app's words, not the guide's:** the English titles match the guide; the Spanish ones often don't (the app
  says *Salida de SmartGuard*, *Error de pila*, *SG baja %s*; the 2024 guide *Salir de SmartGuard*, *Fallo pila*,
  *Gluco. sensor baja*). A table from the guides would have missed half the Spanish alerts.
- **The rule:** the header's text, normalised, equal to a title, or a title that ends in its value (*Low SG %s*)
  followed by a number and at most one unit word → its kind. A glucose alert or a low suspend's message is no pump
  alarm (Sukrara rings its own). Anything else (a title not in the mapping, an abbreviation, words after a value) is a
  **generic pump alarm** (`other`, MiniMed's words kept as its code): stored and sent to followers, no icon, no pill, no
  ring. Never a guess at a kind. A text two kinds share is dropped.
- **Its life:** raised at the post's time (the alert's own `notification_time` isn't parsed), cleared when the post
  goes (dismissed on the phone or by MiniMed); posts that went while the listener was unbound end at its next connect.
  Read only from a MiniMed version whose self-check passed, never for *CareLink alone*.
- **Into the hub:** the MiniMed pump source merges them with CareLink's updates (`MiniMedPumpAlarms`): rows by kind and
  time (badges' own levels, the chart's alarm icons, followers' pump alarms, SPEC §8), and the status's alarm is the
  newest open of both (a generic one only when no known one is open): *Enter BG* shows as its pill, and a stop CareLink
  says reads *Insulin flow blocked* when the alert was an occlusion. The source is attached while CareLink is signed in (as before): offline
  alone, the alarms wait in the source's state.
- **Diagnostics:** any MiniMed post neither reader recognises (an unknown alert title, a post without the alert layout,
  an ongoing post that isn't the status) writes one line to the diagnostic log: its channel id, title, text and every
  text its layout shows by MiniMed's view id, every digit masked as `#`, once per distinct line. Local; it leaves the
  phone only when the person sends the report. The first real alert then confirms or corrects the mapping.
- **Known gaps:** an empty reservoir's blocked flow has the occlusion's title (only the body differs), so it reads as
  an occlusion, the pump's own words; several alarms at once reach the phone as one (guide p. 301); channel ids are in
  MiniMed's code, not its resources (the channel's name, *MiniMed™ Pump Notifications*, is), so the reader keys on the
  layout. No demo mode shows these alerts without a pump (MiniMed Mobile's guides; Medtronic's virtual pump is a web
  tour), and the MiniMed fake (`tools/minimed-fake`, `--es alert`) stands in on the emulator.

**I2, the trend follows the pump (#289, landed on both apps):** with readings from a pump that sends its own arrow
(MiniMed: the notification's arrows or CareLink's `lastSGTrend`, ±1.5 / 2.5 / 3.5 as the reading's rate, [51](51-minimed-source.md)
D3; on a follower, a wearer whose source status says `miniMed`) every arrow, word and fast alert shows the pump's
arrow at the band it shows, ⇈ with its first 3 arrows, in MiniMed's look (a number of arrows), judged as it is (two arrows
reach the default 2.0; timelines in `scenarios/rate.txt`). Decided for her:

- **One parent over both** (#315, in place of a `pump` value in each of the two settings): *Same as your pump*
  (`glucose.trendSame`), on until she says otherwise, over *How the trend is calculated* and *How the arrow looks*. Two
  settings with a *like the pump* each could half agree, and the choice was only there with a pump. Without a pump it is
  *Same as your sensor's app*, off until chosen. Off, her own two choices come back.
- **A reading without the pump's arrow** has her own calculation, Balanced until she chooses: never no trend.
- **Followers** mirror the three settings as they are and work out whether the readings are a pump's from what they follow
  (the source status's `src`), so a follower's arrows, looks and alerts match the wearer's.
- **The pump's band as it shows it:** no hysteresis and no 2-min hold before ⇈ (they are for a computed rate's
  noise), and `held` is the arrow as it is, like *By your sensor*: holding a 5-min pump's arrow for 5 min would ring
  after the pump already shows it.
- **Discarded:** the pump's arrow as THE trend only through *By your sensor* (docs/51 D3; it held ⇈ back a reading
  and left no fallback), and a trend that follows the pump whatever the setting (she could no longer pick Sukrara's).

**P1, followers see the pump (sharing format 4; landed: a MiniMed wearer's followers reach it):** the wearer's
phone shares what its pump hub reads ([PROTOCOL-v2 "Pump"](../contracts/protocol/PROTOCOL-v2.md), `sync/pump.json`);
an Android follower and the Mac give it to their own pump hub as one source, `sukrara` (rank `sukrara`), store it like
any source and draw the same pump card on every surface. Decided for her:

- **The hub's own rows, not 5-minute state rows:** the hour chunk's `p` carries active insulin, automatic doses, basal
  intervals (with their rates: the floor line), modes, parts and alarms as the hub keeps them; OGS's `delivery` row
  ([53](53-more-pumps.md) §5.3) would lose an interval's rate and a dose's kind. A bridge can still derive it.
- **Modes and parts as rows, not events of their own:** each rides in the chunk of its start hour (an end puts that
  hour out again), so backfill, history requests and the Bluetooth backlog carry them with no new mechanism; the
  `pump` event also carries the modes running and each part's newest session, so a set started a week ago or a mode
  that runs past 24 h is never missing.
- **What the card needs now is in the event:** her usual and typical peak (the follower who joined today lacks her
  week; a status field `usual` / `peak` the hub takes as sent, contracts/pump `cases/hub.json` `said`), the reported
  basal rate, and the last 75 min of doses and intervals (the rate's longest window and holding's 15 min), so the
  rate, holding and the shape are worked out on the follower with its own (mirrored) *Time counted* and *Automatic
  corrections*, before any chunk, whose current hour waits for the *Upload interval*. The windowed rate itself is not
  sent: a follower on *Settings from: Custom* gets its own window. Her usual counts what her own setting counts.
- **Struck by the wearer's source's cadence** (`src.every` / `delay`, from the pump's own `t`): the follower strikes
  the pump at the moment the wearer's card does, apart from glucose; a phone that died shows it old, then no data.
- **"No pump" only after a pump:** `{"v":4,"type":"pump"}` goes once the hub drops its last source while the app runs;
  a start before the hub replayed says nothing, so a pump unlinked while the app was closed reaches followers as old,
  then no data (an hour later).
- **Kept and forgotten as glucose:** the follower's record keeps the newest event (the source comes back at the next
  start); following someone else forgets the pump stores, *Stop following* without the history too.
- **Versions:** sharing 3 → 4 (and the alert event's `v`, which follows it): an older app meeting 4, or a 4 meeting 3,
  names the app to update; Android and the Mac release together (`tools/formats/release_check.py`).
- **Since:** the Garmin watch payload (P3 below); pump alarms on followers (P2 below).

**P2, pump alarms for followers (landed; [alerts SPEC](../contracts/alerts/SPEC.md) §8, scenarios
`pump-followers.txt`):** a phone or Mac that follows someone rings the wearer's pump alarms that stop insulin (E7):
*Insulin stopped* (delivery stopped; an empty battery, an expired pod and a set that came off too, the cause in the
body), *Insulin flow blocked*, *No insulin left*, each once with what the wearer does on the pump; *Insulin low*,
*Pump battery low*, *Automation off* and *Fingerstick needed* exist off (Settings › Alerts › *Their pump*, each device's
own, never mirrored). Decided for her:

- **From the pump event, not the alert event** (the plan said new alert kinds through the alert event): the alert
  event is ephemeral (relays don't keep it, a follower ignores one older than 10 min, one with its own rules ignores
  them all), so a follower that connects during an occlusion would never hear of it; the pump event is replaceable,
  carries the pump's own time and already rode to every follower (P1). It now also lists every alarm open (and those
  ended in the last 75 min) in its `rows`, and the newest event is the whole truth of now: an alarm it doesn't list
  as open is over, so a clear the follower missed can't leave a notice up for good. The wearer's phone sends them and
  never rings them; the follower's settings decide (either *Settings from*).
- **One ring per alarm, no repeats:** an alarm is its kind and start; the same one in every event, after a restart
  or a reconnect never rings again, a new one after it does (also when the end was missed). The pump repeats its own
  alarm; the follower's notice stays until it ends. Another cause while one is up only changes its words.
- **Old pump data never rings and never clears** (the safe option): an alarm up when the data goes old stays as it was,
  without sound, until fresh data says it ended; one first seen in old data doesn't ring until fresh data still has it.
  Clearing would read as fixed while insulin may still not be going in; ringing on old data could be an alarm already
  dealt with. The card says the data's age; the follower's own no data says when nothing arrives.
- **Grouped by what the follower needs to know:** an empty battery, an expired pod and a detached set stop insulin, so
  they ring as *Insulin stopped* (the chart's red icon groups the same alarms, G5); a lost pump link and the sensor's
  signal aren't followed (the card's old pump data and the follower's no data say them), nor `other` (nothing to act on).
- **Its own notification:** Android a notification per kind on *Pump alarms* (notification volume, the pack's no-data
  sound until the packs get a pump sound; Do Not Disturb as the person sets it), never through the glucose
  notification; the Mac a notification per kind. Mute all holds them (what is still up rings when it ends); a swipe
  keeps one away until its next ring. No actions: the wearer acts on the pump.
- **Discarded:** repeats (the pump repeats; a follower's notice that stays is enough, and alarm fatigue is why people
  stop wearing devices), alarm volume (a follower's notice beside the pump's own alarm, as the FDA treats a CGM's
  secondary display), and the wearer's name in the body (the follower follows one person; the notification's sub text
  names them on Android).
- **Not yet:** the debug pump's own alarms now keep their start and end when its state changes (a real pump does);
  a Mac following its owner's own phone is a follower and rings by default (turn them off in its *Their Pump*: Sukrara
  can't tell her Mac from a parent's).

**S5, the Live Update and the glance text (landed; reaches people with I2's MiniMed source):** one decision for
every place that only writes text, `GlucoseCard.pumpGlance` (Android `:core:graph` `PumpGlance`, Mac `SukraraGraph`
`PumpGlance`), from the card's pump input and its freshness; Android 17's row through `GlucoseCard.liveMetrics`.
Decided for her (FEATURES.md "Insulin pump"):

- **Labels that fit, never another mode's word:** every label is checked at a third of the card (`MetricLabelFitTest`,
  every state × every known mode word, en / es). A mode name too long for "<name> ends in" (*Exercise*, *Temp Target*,
  *Obj. temporal* all are, at 8 em) gets the bare *Ends in* / *On for* and the title names it ("In range · Temp
  Target"), as it does when the state's metric has no room; using the kind's default word instead would call her Temp
  Target "Exercise". Spanish no-rate label *Activa* (*Insulina activa* is 8.6 em).
- **Colours:** a stop (and a pause past its end) danger, less insulin info, more insulin caution (yellow, close to
  the rocket's amber), a pause, limited, manual, sleep and an extended bolus plain: blue stays sport's. Active insulin
  is plain (its blue would read as sport).
- **The mute's countdown** goes after the insulin, behind a stop, before any other state: both are timers she acts on,
  a stop is the more urgent one; the slots give way first.
- **A bolus** is the insulin's label ("4.0 of 6.5u", the pump's own count-up; *of 25u* when the count doesn't fit),
  not a metric of its own, so the state after it still has its place.
- **The chronometer from an hour** (the owner): the switch needs a post, so the content carries it and the pump's step
  alarm adds the moment a count-up reaches an hour (no ticking; a countdown passing under an hour keeps `0:59:59` until
  the next post).
- **Android 16 counts nothing:** its second line writes clock times ("Paused until 22:10", "Pump stopped since
  21:51") instead of the research's header chronometer: right without Android counting, nothing ticking on the lock
  screen, and the header's time stays the late reading's. The title's active insulin is there by default (16 has no
  other place for it); the setting is only for the chip, the status bar and the menu bar.
- **Beside the glucose, freshness as the glucose's:** struck while old where the place can strike (the System UI
  module's text, the Mac menu bar), gone once lost; the chip can't strike, so it drops it as soon as it is old. Beside
  a value only (no readings, a warm-up: glucose's own words). It is the pump's, so it takes the bar's / the clock's
  ink, never the value's range colour, and comes last, after the value's arrow and sparkline (they are the glucose's).
- **Not yet:** the root status bar's system-icon placement shows no active insulin (it
  would need a slot icon of its own); the always-on display, Android 17.1's wider values and Samsung's Now Bar are
  unproven (no emulator has them).

**I7, the pump's history from Tidepool (landed, Android: the Mac has no Import history):** *Import history*'s
Tidepool download now also reads `basal`, `deviceEvent` and `dosingDecision` and brings the pump back with the
readings and treatments ([`contracts/history/tidepool-pump.json`](../contracts/history/tidepool-pump.json), from
[Tidepool's data model](https://developer.tidepool.org/data-model/device-data/types/basal/) and
[API](https://developer.tidepool.org/TidepoolApi/)): basal intervals by `deliveryType`, `automated` boluses as automatic
doses, her boluses' details (interrupted: delivered of programmed; the slow part), reservoir and set changes as parts,
alarms, a suspend by hand as a pause, overrides as modes, a loop's active insulin. Decided for her:

- **An imported history, never a second live source:** the rows are a pump source of rank *imported*, stored in
  `pump.db` and replayed, never picked; they go under the live source only before its first insulin row
  ([contracts/pump](../contracts/pump/README.md) "Imported history"). One source per moment, so a dose Tidepool and
  Nightscout both carry never counts twice; the keys make a second import change nothing. Matching row by row across
  sources was dropped: Tidepool and a live source don't share ids, and time matching would guess.
- **Active insulin only where Tidepool has it:** a loop's `dosingDecision.insulinOnBoard` (Loop, Trio, twiist). A pump
  uploaded by Tidepool Uploader has none, so no area for those days; a bolus calculator's `insulinOnBoard` (one point per
  calculation) was dropped: a few points would draw a false curve. No modelled curve, as above.
- **Never guessed:** an unknown basal type stays *unknown*, an unknown bolus subType and alarm type are left out, a
  suspend's reason is hers only when Tidepool says `manual`, why an interrupted bolus stopped isn't said. Imported alarms
  are history: cleared at their own time (Tidepool doesn't say when), so an old *low insulin* never colours a badge.
- **Primes:** a tubing prime and the cannula prime after it are one set change (one site part).
- **Not read:** `pumpSettings` (the maximum and schedules aren't history) and `pumpStatus` (the pump now). Overrides
  other than sleep / exercise / pre-meal (`custom`) are left out.
- **Left:** without a live pump source nothing pump is drawn (the card's pump part needs a status); the hub keeps 15
  days, so older imported days wait for the stored history's reader; the import's card doesn't count pump rows (logged).

**I6, Tandem Source (landed, Android: the Mac has no Import history; the owner chose to ship it with the warning, 2026-12-14).** Two problems stay, the same kind that keeps Glooko out (docs/54): Tandem's [terms of use](https://www.tandemdiabetes.com/legal/terms-of-use) forbid "unauthorized third-party applications", bots and scraping, and the sign-in borrows Tandem Source's own web client id and redirect. The note before sign-in says Tandem could block the account ([#309](https://github.com/mauriciabad/sukrara/issues/309)). *Import history* › *Tandem Source* brings a
t:slim X2 or Mobi pump's history back, as [tconnectsync](https://github.com/jwoglom/tconnectsync/blob/96627162f7344f058e02e77bbb4461e6df5f2336/tconnectsync/api/tandemsource.py) reads it (MIT): a note
first, then Tandem's own sign-in page in Sukrara, then the pump log
([`contracts/history/tandem-source.json`](../contracts/history/tandem-source.json), made-up events in the shape of
tconnectsync's [event models](https://github.com/jwoglom/tconnectsync/blob/96627162f7344f058e02e77bbb4461e6df5f2336/tconnectsync/eventparser/events.json) and its
[end-to-end slice](https://github.com/jwoglom/tconnectsync/blob/96627162f7344f058e02e77bbb4461e6df5f2336/tests/sync/tandemsource/test_e2e_process.py)). Decided for her:

- **Said before linking, in one note:** what comes back, that it is history (the pump uploads a few times a day or when
  the Tandem app syncs), and Tandem's terms of use, which forbid "unauthorized third-party applications" and bots
  ([terms](https://www.tandemdiabetes.com/legal/terms-of-use)): Tandem could block her account. Opt-in: nothing happens
  until she taps *Sign in to Tandem*.
- **Browser sign-in, nothing kept:** tconnectsync posts the password to Tandem's login API; Sukrara instead opens
  Tandem's own page (OpenID Connect with PKCE and a state, [Tandem Source's web client and redirect](https://github.com/jwoglom/tconnectsync/blob/96627162f7344f058e02e77bbb4461e6df5f2336/tconnectsync/api/tandemsource.py#L194-L217))
  and catches the redirect in a WebView (an Auth Tab can't catch another domain's https address). No refresh token: the
  access token lives in memory for one download, so there is nothing to unlink; imported data stays like any import's.
  Unverified: that Tandem's sign-in page completes the authorize redirect in a WebView (no real account was used).
- **Events read** ([events.json](https://github.com/jwoglom/tconnectsync/blob/96627162f7344f058e02e77bbb4461e6df5f2336/tconnectsync/eventparser/events.json)): CGM 256 / 399 / 372 → readings
  (`import-tandem`, deduplicated by THE import path); bolus 64–66 + 20 / 21 by `bolusId` → her boluses (rapid insulin,
  an extended bolus's two parts as one with its minutes and how it ended, carbs beside) or, when `options` is
  Control-IQ's automatic bolus (3), Eating Soon (6) or missing, automatic doses (the guard, `AutomaticDose.tandem`,
  cases in `contracts/pump/cases/automatic.json`, both apps); 279 → basal intervals (until the next record); 11 / 12 → a
  suspend's why and her stop as a pause; 33 / 61 / 63 → parts (fills within an hour one set change); 5 / 28 and the
  low insulin / low power alerts 4 / 26 → alarms ([names](https://github.com/jwoglom/tconnectsync/blob/96627162f7344f058e02e77bbb4461e6df5f2336/tconnectsync/eventparser/static_dicts.py); the resume
  reminder isn't one, as tconnectsync); 229 → Sleep / Exercise (timed: its end) / Eating Soon as modes.
- **Discarded:** `LID_BASAL_RATE_CHANGE` (3) and its `maxBasalRate` (docs/54 "Risks": not known to be the pump's
  maximum; 279 carries the same rates); Control-IQ's state changes (230); active insulin at each bolus (sparse points
  draw a false curve, as Tidepool's calculator points); the battery (once a day); the pump's settings; the CGM `rate`
  (its unit isn't documented).
- **Times:** the pump's clock has no zone ([raw_event.py](https://github.com/jwoglom/tconnectsync/blob/96627162f7344f058e02e77bbb4461e6df5f2336/tconnectsync/eventparser/raw_event.py)): read in the
  phone's zone, its daylight-saving rule per date. A pump clock set to another zone would shift everything; unverified
  on a real log.
- **Left:** a bolus Sukrara also got through Nightscout (tconnectsync stamps it at its end, Sukrara at its start) may
  count twice when the two are over 2 minutes apart; the Mac reads none of it (no Import history).

**L2, alert sources (landed; reaches people with MiniMed since I2):** *Where should your alerts ring?* on both
apps (setup's pump step after a yes, Settings › Alerts › *Alert sources*, a one-time home / panel tip when a pump is
linked to her own glucose unanswered), presets in [SPEC](../contracts/alerts/SPEC.md) §2 "Alert sources", one timeline
per preset in `scenarios/sources.txt`. Decided for her:

- **Check boxes, any mix, nothing ticked = not chosen.** Her words are "where do I want to hear it": the pump, its app,
  Sukrara. Sukrara can't turn the others off, so the pump and the app are intentions with a note on how (the pump's
  menu; Android opens the app's notification settings, `ACTION_APP_NOTIFICATION_SETTINGS` on the first installed
  package of `MoveRules.LOOP_APPS`, official apps before AAPS; no new `<queries>`). Not answered = every alert as set
  ([51](51-minimed-source.md) D6): an answer is never assumed, also not by the setup step's *Continue*.
- **Three presets, one rule each:** as set (not chosen, Sukrara alone); *beside* (Sukrara and the pump or its app):
  never like an alarm; *quiet* (the pump or its app, not Sukrara): shown without sound or vibration and never on the
  wrist, as a new alert (a swipe doesn't hide the next episode). "Beside" changes nothing at the defaults (only very
  low and extremely high ring like an alarm, and those stay): it takes away alarm volume she added to the others.
- **The safety net never moves:** very low, extremely high and no data ring as she set them in every preset (the same
  kinds that never wait, SPEC §1). Urgent low: the 780G's *Low SG* alarm can't be silenced, Dexcom G7 mutes urgent low
  only by a timed *Silence All*, Guardian Connect still vibrates, Loop keeps it unchanged (SPEC §2 cites them); a second
  ring there costs less than a missed one, and a silent very low would send her followers false "no response"
  escalations (she answers the pump, not Sukrara). Silencing it stays her own explicit act on very low's own switch,
  which already asks and says what it costs: no second, preset-made way. Extremely high: a pump's high alerts are
  optional (often off) and a failed set at night is the risk. No data: Sukrara losing its data still matters with the
  pump ringing (followers, watch, Mac lose her glucose; nobody else says it).
- **Her own glucose only:** the wearer's phone's own notifications and a Mac showing her own glucose (each its own
  answer, never mirrored). A Mac that follows someone else (another Sukrara, a MiniMed read as a care partner) neither
  asks nor applies it (review, 2026-12-14: a parent's Mac with *Your pump* ticked would have shown the child's lows
  without sound), as a follower phone never does; the followers' run, the `alert` events and the escalation never read it (followers' pump alarms are P2's,
  "Followers" above). The rules don't change: episodes, repeats, quiet rules, headlines, history.
- **No preset outlives its row:** choosing *No pump* clears the answer; the row shows while she uses a
  pump, one is linked or an answer exists, and each quieted alert's own summary says *Without sound (Alert sources)*.
- **Dropped:** a separate "silence very low too" switch (noise, and the escalation problem above); checking whether the
  app she ticked is installed before quieting Sukrara (left: the pump rings anyway, and the page names the app it
  found).

**L3, the unexplained-high checklist (landed, both apps; [SPEC](../contracts/alerts/SPEC.md) §9, timelines
`scenarios/prompts.txt`):** a pump wearer's high that isn't coming down after her bolus asks once to check the site,
the tubing or pod, and ketones; never a dose. Android `:core:alerts` `HighCheck` (run by the alert runtime on her own
phone, the *Pump care* channel), Mac `SukraraAlerts` `HighCheck` (on the Mac's own rules). Decided for her:

- **The trigger is the rule clinics teach**, so she knows why it asked: at or above **250 mg/dL** (or a HI; Tandem, UW
  Medicine, Mercy's "unexplained 250", ISPAD's 14 mmol/L for ketones), **90 min to 4 h** after her newest bolus (the
  guides' "1–2 h after a correction"; 90 min lets a working dose start, 4 h is a rapid dose's end), **not coming down**
  (not 10 mg/dL below the reading 15 min before; a gap waits), on a set **past day 1** (day 0 = the day it went in;
  docs/50's "day 2+"). An unknown set asks (it can't be ruled out); not a pump user never asks. Studies' detectors
  (PMC6154252, PMC5298734) reach 73–88 % with glucose and insulin models; a teachable rule beats a black box here.
- **Her boluses only:** rapid treatments, which never hold an automatic dose (L1), so a 780G's auto corrections during
  the high don't count as "after insulin".
- **Once per high, at notification volume:** asks again only after a reading under the high alert's threshold. Its own
  channel (*Pump care*), never alarm volume, silent when her *Alert sources* quiet highs, never on the wrist, never to
  followers. Mute all holds it; Mute of the highs doesn't (it is about the set, asked once).
- **Exits:** *Set changed* (logs a new set: the likeliest fix), *Turn off* (`alerts.highCheck`; on again in Settings ›
  Alerts › *High that won't come down*, pump users only), a swipe (away for that high), the high ending, a set change
  anywhere. A Mac that mirrors her phone leaves it to the phone (one device asks), and a Mac that follows someone else
  never asks (review, 2026-12-14: a parent would be asked about "your bolus, your set"; its switch isn't shown then).
- **Dropped:** a dose suggestion or "inject with a pen" (dose advice; her care plan says it); asking on day 0–1 (a new
  set is the least likely cause, and the docs chose day 2+); a model of expected fall per unit (needs her ISF, which
  Sukrara doesn't hold); a repeat while the high lasts (alarm fatigue).
- **The set-and-sensor hint (Android, silent):** a line under the set on the Pump page, "Set and sensor both due
  Thursday: change them together?", while the set's due day is the pump day her own sensor ends (`PumpDays.sameDay`,
  contracts/pump `cases/days.json` `sameDay`) and it is today or later; ✕ closes it for that day (the `set_care`
  state). No notification: it is planning, not an action now (docs/50 "Notifications": "a silent planning hint"). Not
  on the Mac or a follower: the phone that reminds about the set plans it.
- **The new-time-zone prompt (Android, polish round):** CareLink's answers give the pump clock's offset
  (`CareLinkAnchor.offsetS` = −the pump's UTC offset). When the newest one (heard within the hour) is **30 min or more**
  off this phone's zone, one **silent** *Pump care* notification per mismatch (the pair of offsets): *Your pump's clock
  is 6h behind* · "Set its time to this phone's: its basal follows its own clock." with *Turn off* (schema
  `pump.clockPrompt`, back on in Settings › Insulin pump › *Pump's clock*, shown with CareLink), and the Pump page's
  line says the same while they differ (the state without the notification). It goes when the clocks match (and a
  later trip asks again), when CareLink's clock is 12 h old or the pump no longer comes through CareLink. Android
  `:monitor` `PumpClockPrompt` in the set-care notifier (`PumpClockPromptTest`, `SetCareNotifierTest`). Decided:
  - **30 min, not any difference:** drift and upload delay are minutes; time zones are whole or half hours (India,
    Newfoundland), and CareLink's own zone step is a quarter hour. A daylight-saving change counts: the 780G doesn't
    change by itself either.
  - **Silent** (docs/50 "Silent hints"): it isn't urgent and the pump keeps working; the shade and the Pump page say it.
  - **Relative words, not clock times** ("6h behind", not "it's 09:05, here it's 15:05"): a notification that sits in
    the shade never goes stale.
  - **Dropped:** the Mac (it has no *Pump care* notifications, as the set's reminders; the phone that travels with her
    asks); other pumps (Sukrara doesn't know their clock: Nightscout uploaders, Medtrum, Tandem read times in the
    phone's zone); the times themselves on the notification (above).
**I1, a Nightscout site's pump (landed; the first pump people reach):** while Nightscout is the source, the site's
`devicestatus`, treatments and profile become the pump card ([contracts/sources/nightscout](../contracts/sources/nightscout/README.md):
`devicestatus.json`, `treatments.json` `pump`, built from AAPS's, Loop's, Trio's, oref0's, tconnectsync's and
nightscout-connect's own samples and models). Decided for her:

- **The uploader is told apart by its own marks** (the newest status per device from the last 3 days: Loop's `loop`
  block, Trio's device or raw `dosingMode`, AAPS's `pump.extended` / `uploaderBattery`, an OpenAPS rig's `openaps`;
  tconnectsync's and Glooko's treatments), and each gives only what it says (docs/53 §3.10). AAPS's `pump.status.status`
  is translated into the phone's language, so it is never read; its running mode comes from `OpenAPS Offline`.
- **Unknown stays unknown.** Loop's `enacted` shows in open loop too (Loop 3.8.2 builds it from the recommendation), so
  Loop's automation comes only from its profile (`loopSettings.dosingEnabled`), else unknown; Control-IQ's state through
  tconnectsync is never uploaded (its `LidAaPcmChange` has no processor), so unknown; a temporary target whose
  direction neither its reason nor the profile's target tells is left out rather than guessed. Trio says "suspended"
  when it doesn't know the basal state: only its PumpSuspend / PumpResume notes say a suspend.
- **Omnipod's reservoir:** a pod measures up to 50 U, so above it reads "at least 50" (AAPS 4.0.1's "50+ U", the 75
  stand-in older AAPS sent, an Insulet pump in Loop sending no reservoir: Nightscout's own rule). Trio sends neither a
  maker nor a reservoir above 50: insulin unknown there. A pod's site is 3 days; a set's life waits for *My infusion sets*
  (S3): until then no set badge, never a guessed one.
- **The live rate** is the running temp basal's (AAPS's own `pump.extended`, its zero temp too), else the profile's
  basal; a rate source that doesn't know its rate now has no live rate rather than its SMBs alone (a contracts/pump
  `rate.json` case: the hub's rule). Glooko's and tconnectsync's basal is history (hours late): no live rate, their
  segments kept by what set them.
- **Traffic:** one more read per call (`devicestatus` since the last one, a day of at most 600 at first, then 60),
  the profile and each part's and long mode's newest every 30 min; the 24-hour treatment window serves the sync and the
  pump with one read. A site with no pump is asked only every 30 min.
- **What the site deletes goes:** a read whose 24-hour treatment window came in full (not failed, not capped) covers
  its doses and intervals from the window's first temp basal to now, so an SMB or temp basal deleted or edited on the
  site leaves the stores (the hub's `covers`, as CareLink's). Not before that first temp: a stretch at the profile's
  basal after an older temp can't be told apart there. Modes and parts are said as seen, as for every source.
- **One source per site** (`nightscout:` + a hash of the site's root): another site's (another person's) pump never
  mixes into this one's rows, and its replay ends with it. Ranked as an online service, so a fresher pump on the phone
  (MiniMed Mobile, AAPS's broadcast in I3) wins; Nightscout fed by a CareLink bridge competes with Sukrara's own
  CareLink only by freshness.
- **The pump defaults** (every treatment's mute line off) apply once when a Nightscout pump first speaks on an install
  that never answered *Do you use an insulin pump?*, as I2 does for a 780G; her answer always stands.
- **Not yet:** the pump from a Nightscout site while glucose comes from another source (the source reads both today);
  pump alarms (Loop's and Glooko's alarms are notes without a structured code, tconnectsync's `Alarm` names only);
  the pump's maximum (no uploader sends it: Tandem's `maxBasalRate` is parsed by tconnectsync and never uploaded, so
  the fixed-rate dialog says the source doesn't send it); a live bolus (only a `bolusing` flag, no amounts).

**I3, AAPS on the phone (landed, Android: the Mac has no broadcasts):** AAPS's *External Companion Apps* plugin (its
*Samsung Tizen* before AAPS 4) broadcasts `info.nightscout.androidaps.status` to every app with a receiver for it,
after each loop and each step of a bolus ([TizenPlugin.kt at AAPS 4.0.1](https://github.com/nightscout/AndroidAPS/blob/9c8787bc00cd6c82cdd8bce87135f9073fd05c6f/plugins/sync/src/androidMain/kotlin/app/aaps/plugins/sync/tizen/TizenPlugin.kt)).
Sukrara's exported receiver turns it into a pump source of rank *app on the phone*, offline. Decided for her:

- **Goes in:** the pump's last contact (`pumpTimeStamp`, the freshness), active insulin net of the basal with its
  minus (`iob`, else `bolusIob + basalIob`), the profile's basal and the temp basal running (`tempBasalStart`,
  `…DurationInMinutes`, `tempBasalAbsolute` or `tempBasalPercent` of `baseBasal`) as the live rate and one interval per
  run, the reservoir, the pump's and the phone's batteries, and `progressPercent`: the ring fills to AAPS's own share
  with "40%" in the middle (no amount: the broadcast has none, so none is made up; AAPS never sends it for an SMB, which
  stays out of the ring as everywhere). *Closed loop* (automatic) while the loop set a temp basal in the last 35 min
  (`enactedTimeStamp`, Nightscout's AAPS evidence rule); else unsaid.
- **Left out, with the reason:** `pumpStatus`, `tempBasalString`, `progressStatus` and the profile's name are AAPS's
  translated texts (a percent profile only as a name), never parsed; the `suggested` / `enacted` JSON is the loop's
  request (an SMB it asked for, not one it gave), so automatic doses don't come from it; glucose, carbs and the targets
  aren't the pump's. The running mode, temporary targets, profile switches, SMBs and parts aren't sent at all.
- **One pump, two sources:** with a Nightscout site of the same AAPS (`PumpSourceInfo.system` `aaps`, contracts/pump
  README "One pump, two sources"), the hub reads the broadcast while it is fresh and fills from the site only what it
  doesn't say: the days before it started, the SMBs, modes, running mode, parts and alarms, the status's empty parts;
  the site is read once the broadcast is old (6 min), the broadcast then fills nothing it already has. Nothing counts
  twice: every series comes from one of them at a time.
- **Safety:** the receiver has no permission to ask (AAPS holds none for it, and doesn't share its identity), so it
  takes the broadcast only while AAPS's own build (or its pump-control build; never AAPSClient, a remote copy with a
  virtual pump) is installed, reads only typed extras with ranges, and only draws: no alert is quieted by it, nothing
  of it leaves the phone but what the pump card already shares. It leaves the hub after 6 h of quiet (the plugin off,
  AAPS removed).
- **Not yet:** a follower sees AAPS's bolus without its share (sharing format 4 carries amounts only); a pod's
  reservoir from the broadcast is the number AAPS sends (its site badge waits for the Nightscout site's pod events).

**Whose pump (2026-12-16, both apps):** a pump shows only beside its own person's glucose ([docs/44](44-external-sources.md#whose-pump)).
I4's Omnipod 5 and I5's EasyView landed "whatever the glucose source": a parent following their child saw their own pump
on the child's card. Omnipod 5 now shows beside your own glucose only, and EasyView's pump isn't shown until Sukrara
asks whose it is.

**I5, a Medtrum patch pump through EasyView (landed, both apps):** Settings › Source › *Choose pump* › *Medtrum Nano* signs
in with an EasyView follower account and, while signed in, the pump of the person it follows is a pump source whatever
the glucose source ([contracts/sources/medtrum](../contracts/sources/medtrum/README.md): the calls, whose pump, the
mapping, the polling; built from GlucoDataHandler's real follower trace and client, the Home Assistant integration's
status codes and fields, xDrip4iOS's client, each pinned and cited there). Decided for her:

- **The follower API, not the patient one.** EasyFollow's login (`/mobile/ajax/login`, `apptype=Follow`) and its
  monitor list are the only EasyView answers published with a whole real `pump_status` for a followed person; the
  patient API (`/v3/api/v2.0/login`, `/api/v2.1/monitor/{uid}/status`, used by Home Assistant and xDrip4iOS) has no
  published answer. Sukrara sends EasyFollow's `AppTag` as both clients do, its own User-Agent, no device model.
- **Added:** the status code as delivery (running; holding for a low or a predicted low; her suspend or a new patch
  being filled, primed, inserted as a pause; the pump stopping itself with its alarm: occlusion, patch expired, empty,
  battery, else *Delivery stopped* with Medtrum's code kept); active insulin; insulin left; the patch as a 3-day pod
  whose start is its `remainingTime` before its end (kept while within an hour of the last one said, so the answer's
  time doesn't make new patches; a new patch after the filling codes starts a new one). Every 120 s, failures backing
  off to 15 min, 429 at least 10 min; an expired cookie signs in once with the saved password; a refused one is
  forgotten and never retried by itself.
- **Discarded until a real account shows what it means:** `basalRate` (the one real answer says 0 U/h while the code
  says delivering basal and `autobasalstatus` is 2: under automation its meaning is unknown, so no live rate and no
  rate line); automation (`autobasalstatus`, `AutoModeEnabledNew`, `AutoModeSGTarget`, `bGTarget`: no source explains
  them, so unknown and a high shows no *Take insulin*, #339); boluses (`bolusDeliveried`, `lastBolusType`: no source says which are
  automatic, so none becomes a treatment or a dose, and *Automatic corrections* is hidden: `separatesAutoBoluses`
  false, docs/54 Risks); `runningMins`, `suspendRemainingTime`, exercise fields (unexplained); `sensor_status` (glucose
  stays the glucose source's: EasyView as a glucose source is a separate step).
- **The pump defaults** apply once when it first speaks on an install that never answered the pump question, as for
  MiniMed and Nightscout. A person change keeps nothing of the old person's pump memory or rows, also across a
  restart, a sign-out and another account (the source keeps whose pump its memory is), and before the new person's
  pump sends data.
- **Not verified on a real account:** the login without GlucoDataHandler's `DevInfo`, the cookie's life, the codes as
  the follower API sends them (the trace shows only 32), `remainingTime` against a real patch end, what `iob` counts.

**I4, Omnipod 5 on the phone (landed, Android; not yet seen with a real Omnipod 5, [#292](https://github.com/mauriciabad/sukrara/issues/292)):**
Settings › Insulin pump › *Omnipod 5* › *Read Omnipod 5's notifications* reads the Omnipod 5 app's posts on the same
phone through the notification access MiniMed Mobile already uses, whatever the glucose source: a pump source of rank
*app on the phone*, offline. Built from Omnipod 5 4.1.0's own string table (`aapt2 dump` of a bundle the owner
downloaded; nothing installed, run or decompiled), the US user guides' alarm pages (EN-US pp. 185–197, 390–394; ES-US
pp. 189–201) and the live title xDrip+ logged ([PR #4185](https://github.com/NightscoutFoundation/xDrip/pull/4185));
the reader's rule and cases are [contracts/sources/omnipod5](../contracts/sources/omnipod5/reader.json). Decided for her:

- **Added:** the status line, `status_bar_notification` (`%1$s (IOB: %2$s U)`, "IOB" in Spanish too), its mode word
  (`status_bar_automated_mode` / `_limited_mode` / `_manual_mode`) as the automation (Limited and Manual also as modes,
  the app's word as their name; Automated and Limited as automated delivery) and its value as the pump's active insulin
  (counting delivered basal and boluses: `IobCounts.delivered`, never below 0; any script's digits, '.' or ','), the
  mode word alone, *No active Pod* (active insulin, no mode), the post's text *Activity is ON* (`hypo_protect_is_active`)
  as less insulin with its 150 mg/dL target. The alarm titles by resource name: `occlusion_alarm` (flow blocked),
  `pod_alarm`, `pod_shut_off`, `nav_menu_resume_insulin` (*Start Insulin*: the pause is over, insulin still stopped),
  `pod_expired`, `low_reservoir` and its reminder, `exit_cl_title_1` (automation exit), `missed_egvs_title` (sensor
  signal). An alarm is raised at its post's time and ends when the post goes; the same post again (the app repeats
  alarms every 15 min) keeps its start. One that stops insulin (flow blocked, insulin stopped, an expired pod) makes
  the pump stopped by the pump (a *stopped* stretch, the red octagon) while its post shows: after a hazard the Pod is
  changed, and the next status line says what runs. Every word is loaded from the installed app in every language it carries
  (Omnipod 5 4.1.0 has 12: English, Spanish, German, French, Italian, Dutch, Danish, Swedish, Norwegian, Finnish,
  Arabic, Hebrew; the ~90 in the bundle are its libraries'):
  nothing of Omnipod's text is in Sukrara's code, and a text two meanings share is dropped.
- **One title, two alarms:** *Pod Expired* and *Pod Shut-Off* are each a hazard (insulin stopped) and an advisory
  (insulin still going in) under one title (guide pp. 189 / 194, 191 / 195). The advisory's body is a resource
  (`pod_expired_text`, `auto_off_text_lockscreen`), the hazard's isn't: the advisory's body, or no body, is a generic
  alarm; any other body the hazard's kind. Never a follower woken by *Insulin stopped* for an advisory.
- **Generic, never a guess:** the app's own errors (`pdm_alarm`, `data_corruption_alarm`, `system_alarm`: the guide
  says remove the Pod, not that insulin stopped), *Pod Out of Insulin* (its title isn't in the resources) and any
  alerting post it doesn't know (a custom reminder's own words too) are a generic pump alarm: stored, sent to
  followers, no icon, no pill, no ring. An ongoing post it doesn't know is nothing, and a group's summary (Android's own, when an app posts several) is never read. Glucose alerts (`below_threshold_title`,
  `check_bg_header`, `high_glucose`, `low_glucose`: Sukrara rings its own) and the app's action items, reminders and
  service posts (29 names: *Turn Bluetooth ON*, *Pod Expiration*, *Checking for System Messages*…) are no pump alarm.
- **Capabilities:** no live rate, no automatic doses (the notification shows none; Omnipod 5's 5-minute doses are only
  in its history), no live bolus, no maximum: the card's neutral shape, no rate line, *Automatic corrections* hidden.
  Glucose isn't in the status line, so none is read. Old after 6 min without a post (it reposts when active insulin
  moves; unverified), lost after an hour.
- **Diagnostics:** every post not read whole (a title it doesn't know, a status line read in part, words that didn't
  load) writes one line, once per distinct line in the process: why, the version, the channel id, ongoing, title, text
  and big text, digits masked as `#`. Local; it leaves the phone only in a report she sends.
- **Left out, with the reason:** the signing certificate isn't pinned (only the string table was read; its posts only
  draw); the channel ids, the ongoing flag and when an alarm's post goes aren't known (in the app's code, not its
  resources): the reader keys on titles and logs the channel; Insulet's Controller runs the same package but can't
  hold Sukrara (Europe), so the reader serves the US phone app. CamAPS FX (resource names stripped, English only) and
  Guardian Connect (a CGM app) stay out (docs/53 §3.4.1).
- **Not verified:** no real Omnipod 5 post seen; the first one's diagnostic line or the card confirms or corrects
  reader.json. A debug build's `OMNIPOD` command posts stand-in notifications with its own words under Omnipod 5's
  resource names (docs/DEVELOPMENT.md).

**H1, the card guide (landed, for everyone; since #315 each symbol in a row of its own with its settings row's
picture and words):** [`contracts/guide/guide.json`](../contracts/guide/guide.json)
is THE guide: its sections, items (the card part each picture draws, its width, *pump*) and their sentences in English
and Spanish. Android (Settings › *Graph and metrics*, `:core:graph` `Guide`, `:feature:settings` `guide/GuidePage.kt`), the
Mac (*Graph and Metrics* window, `SukraraGraph` `Guide`) and the website (`/guide/`, `website/src/components/CardGuide.astro`,
reading guide.json through `@repo`) say the same; tests bind each app's code and words to it. Every picture is the
renderer's own (a registered `guide` surface: value, slots or chart part) drawing a made-up example in the person's unit,
ranges, arrow style and pump shape; the website shows copies of Android's goldens (`guide-<item>-<theme>[-es]`).
Decided for her:

- **The guide covers the whole card, not just the pump:** the rules (a filled label asks for an action; colour never
  alone; for pump users the ring / square, the blue fill, the octagon) are written once at the top, then the value
  (fresh, its arrow, its time, old, no readings), the slots (time in range, rewards, the last treatment), the
  active-insulin shape, the pump's states, the graph (dots and bands, the % column, treatments and mute lines, the
  sensor's days) and the pump's graph marks (area, floor line, bands, the treatment row's pump marks, the parts).
  The pump's sections show only to a pump user (a pump chosen or linked), the same condition as
  Settings › Insulin pump's row.
- **Made-up examples, said once:** the page starts with *Made-up examples, with your units and ranges.*, so no
  picture can be taken for her own data; the examples use the defaults for what a mark depends on (the % column on,
  rewards on), so a mark she turned off is still explained.
- **The tip:** *Graph and metrics* (*See examples*, close) a day after Sukrara was installed, once setup's own
  tips are through (Finish setup ranks above it), never while an alert is under way, above the backup, widget and
  clinic tips (reading the card matters more than those). *See examples* closes it for good; a close is an ordinary
  closed tip (Undo, *Show closed tips*). People who update see it too: the guide is new to them as well.
- **Not done:** "What's this?" on a mark (the chart's gestures already scroll and zoom it; left for a later round),
  the surfaces' own guides (widgets, notification, Live Update, menu bar, Garmin: the card is
  the same drawing everywhere), the store screenshots and the landing's pictures (#190).

**P3, the Garmin watch payload (watch payload 7; landed, the Connect IQ apps released first):** the face's and the
watch app's payloads gain `pump` (contracts/watchface/payload): the pump card's active insulin (exact) with its own
time, the times it turns old and lost, and its most important state as the card's slot says it. Decided for her:

- **Absolute times, not ages:** `old` = the data's time + its source's step (the card's strike), `lost` = + the lost
  step (the card's "no data"), so the watch strikes and drops it on time with the phone away, as glucose.
- **The state's word comes from the phone** in the phone's language with her own mode names (the card's slot: "Paused",
  "+35%", a target in her unit, "Temp Target"), so the watch needs no word list and never says something the card
  doesn't; its kind gives the colour. A bolus going in is left out (active insulin covers it); only fresh data has a
  state, and it goes at its set end.
- **The watch's places follow the pump card:** active insulin first, then the state, then the last treatment (never
  rapid insulin: the pump card's rule, applied on the phone to both profiles' `last`; the meal's carbs keep their
  place), then the main metric. On the glance a place is as wide as its words (a ring's room is too narrow for "12.6u"
  or "Stopped"), so the glance shows what fits, most important first.
- **Old on the watch app:** the amount struck through and grey with its age ("15m") under it, no drop (it didn't fit
  the round screen's edge beside the value); lost: no pump place. **Aura**: the treatment field starts with the drop
  and "2.4u" (the face's existing drop icon: no new icon in its nearly full 128 KB), grey once old; the state has no
  room on the face (the app shows it).
- **Amounts exactly as dosed** everywhere on the watch (#298): the payload's amounts to 0.001 u
  (`WatchPayload.exact`), the watch writes them with `SukraraFace.amount` (amounts.json) and active insulin with
  `SukraraFace.units` (the card's 2 decimals under 1, 1 from 1); the watch's minus is "-" (its fonts have no "−").
- **No setup on the watch, no phone path:** the places come with a pump on the phone and go with it.
- **Versions:** the watch payload 6 → 7 (and the writes' `v`): a watch app or face on 6 keeps the current glucose
  and says to update itself, Sukrara on the phone on 6 is named by a watch on 7; SukraraFace's major is 7.
- **Not yet:** the data field shows no pump (its slot holds the value and its sparkline); the face's mode.

**Goes in** (all of the above): the shape (drop / cookie) with the log fill and the rate; the slot model with ring /
square and two overrides; the active-insulin area, the floor line, the bands with blend modes and the dot screen;
alert icons on the treatment row; the badge stack and the dent; the parts model with set types; the mode table; the
ball-pile and meal-size icons; pills only for actions; Live Update A; the settings; the `pump` event and delivery
rows; the help guide.

**Discarded, with the reason:**

| Discarded | Why |
|---|---|
| A ring for active insulin (÷ 6u), a time-since-dose ring, a "runs out at" time | active insulin has no natural 100 %; a 780G's corrections keep a time ring full; Sukrara would be computing |
| The quiet disc with a mode-tinted face; violet or grey fills for modes | the fill now means active insulin everywhere (round 13) |
| Rails (top, bottom, ring, bar), drips, a gauge, a rounded square | the drop's point says "going in" in one layer; rails are clockwise shares like every ring; drips plus the rate were too much data |
| √ fill and a flat fill | the log curve keeps 4, 8 and 12.6u apart |
| The two-row lane, Medtronic's tails, dots under the line, an active-insulin panel, pump insulin as treatments | the owner picked the area from the pump's numbers; tails pile up, dots vanish, treatments flood the chart and the slot |
| A modelled active-insulin curve | a model disagreed with the pump's own number on the real day; a gap stays a gap |
| Blue dashes for the pump holding basal | they read as insulin going in |
| A pill carrying every pump state (holding, sport, suspended, old data, bolus progress, limited, manual) | pills are only for actions; the slots and the shape say the rest |
| A phone-slash link-lost mark | a pump-run system backfills; a phone loop's real effect is *automation limited* |
| Teal, the double chevron and the lightning bolt for more insulin | the owner picked the rocket in amber; the chevron reads as a rising trend, the bolt is the charging battery |
| The mode's word replacing its value in the slot | the owner wants the value ("150", "+35%") when set |
| A dashed target line across the plot | the band and the slot already say it; the plot holds the readings |
| Hatching, edge lines or tinting only the curve for bands | busy, read as hour lines, muddy in dark mode |
| Live Update B (named) and C (state in the title); the title from 1 h | A is the header in text; Android's own chronometer counts long states |
| The chip with a stop icon or always "124 2.4u" | the icon hides the trend; the pair breaks in mmol/L and beside a second chip (it stays a setting) |
| The plaster, outline circles and twisted tubes as the set icon | read as the sensor's ring, "∞" or "oa" |
| A dashed ▼ outline for an unconfirmed bolus; a plate with a portion dot, dots at three sizes, a bowl for meal sizes | the pile reads as "not one dose yet"; "usual" equalled a normal carbs dot, the bowl was unreadable at chart size (the owner picked the level) |
| Alert ticks or icons along the plot's top edge, every alert by severity | only what the curve can't show, on the treatment row where the eye already looks for events |

**S3, the set:** *Set changed* is a treatment kind (`site`, with `st` the type and `sd` its length in days:
[SPEC §1](../contracts/treatments/SPEC.md), treatment format 2 on both apps); the set's rules are
[`sets.json`](../contracts/pump/sets.json) and [`cases/sets.json`](../contracts/pump/cases/sets.json) on both apps;
the Pump page opens from the card's shape and badges. Decided for her:

- **A kind of its own, not a note:** it carries a type and a length, syncs and uploads as what it is (Nightscout's
  `Site Change`, which its CAGE pill, AAPS and LoopFollow read: [Nightscout care portal](https://nightscout.github.io/nightscout/setup_variables/)),
  and its edit and undo are the list's. It is never a chart mark nor the last treatment (the badge says it), never in
  the LibreView upload or the CSV export (no record for it there) and not yet on Tidepool (its `deviceEvent` `prime`
  with `primeTarget: cannula` fits: later).
- **The entry's length is the set's due day** (`sd`): an older change never moves. The one she wears does, because the
  wearer's phone writes into it what she changes (*Days it lasts*, a first set added), so every device says the same day (#315).
- **The pump's own change and her tap are one change within 6 h** (the pump's time, her type): a 780G reports a fill
  of the cannula minutes after she inserts the set; a tap a day later is a new set.
- **My infusion sets (#315) replaced *Sets I use* and *A new set is***. Added: a catalogue of real sets with our own drawings
  (contracts/pump/sets.json), custom ones, each set's own days, a page in Settings, the search, a setup step. Discarded: the generic types
  (*3-day set*, *Tubeless*: nobody finds theirs in them), the maker's first type when nothing is chosen (it counted days for a set
  nobody named; with none known the phone now says it can't remind), one length for all her own sets, and the pinned default (the last one used is it).
- **The Pump page** shows the set and opens Settings › Infusion set. It is reachable without a notification: the shape and the badge stack are buttons,
  and the card's TalkBack actions add *Pump*.
- **A follower allowed to add treatments** gets *Set* in the dialog while the wearer's pump is shared (P1) or once
  the wearer's log has a set change; the entry syncs back like any writer's, and every follower's badge (P1's pump
  card) counts from it.
- **The set's reminders (S3 part two, Android):** the sensor's reminder list reused on the Pump page (a day at a time:
  the due day or N days before, at a time; *Every day until it's changed*; a switch), default the due day at 20:00 and every
  evening after it, one a day (#315: once more the next evening, as it was first, left a set forgotten for longer to its
  badge alone). The notification's *Log change*, *Snooze 1 h* and *Turn off*; its tap
  and the page are the ways back. Added: a late or snoozed reminder that would land in THE night waits for its end (the
  sensor's reminders keep the night too); a missed one still shows within 16 h; the same change told again (her tap
  then the pump's time, within 6 h) keeps the plan. Left out: hour-based set reminders (a set has a due day, not an
  end time) and reminders on the Mac (it never reminds the wearer, as with the sensor: it logs a change from its menu).
- **The reservoir prompt (Android):** a refill (the pump's own event, or the insulin left rising 10 u between two
  statuses, which CareLink needs) with no set from the hour before it asks once *New reservoir at 20:14* · *Did you
  change the set too?*, *Yes, now* / *No, only insulin* (the brief's words), the likelier first (`first`). *Yes, now*
  logs the set at the **refill's** time, not the tap's: she changed both then, and a late answer (the next morning)
  must not move the due day. A source restating the same refill within the hour is not a new one. The Pump page asks
  the same while it waits (the way without the notification). Left out: the Mac (the wearer's phone asks; two devices
  asking the same question would be noise).
- **Settings › Insulin pump › *Sets and reminders*** opens the Pump page (the page linked back already).

**S4, treatments for pump users (landed on both apps; reaches people with MiniMed since I2):** the rules are
`PumpList` ([`cases/list.json`](../contracts/pump/cases/list.json), Android `:core:model`, Mac `SukraraCore`); the
list rows on Android's home and Treatments page and the Mac's Treatments window. Decided for her:

- **Read-only is "the hub names it", not "CareLink brought it":** any treatment a pump bolus detail points at is the
  pump's (CareLink live or imported, Tidepool's import, a Nightscout pump once I1 sends details), so one rule covers
  every pump source; the treatment log refuses its edit and delete too, not only the UI. A tap opens a sheet that
  says why (*From your pump: Sukrara can't change or delete it*) instead of doing nothing, so trying to edit it
  refuses clearly; the Mac's context menu says the same line. The lock replaces the pump icon and *· read-only* (the
  row's second line had wrapped); TalkBack reads the lock as *read-only*.
- **Automatic runs count automatic boluses only** (corrections, SMBs, automatic boluses): auto basal pulses are the
  basal (a 780G sends one every 5 min: 288 a day) and stay on the chart's floor line, as a loop's temp basals do.
- **A run ends** after an hour without a dose, at any of her rows between two doses and at midnight, so no row ever
  sits inside a run's span and the Treatments page's days hold their own doses.
- **An extended bolus** reads *3u now + 3u over 2h* (no "rapid insulin": the badge says it); stopped short it adds
  *4.5 of 6u ·* before it; still running it doesn't (that is not a stop). A normal bolus still going in reads *1.2 of
  4u* until the pump says it ended (it updates).
- ***Pen (pump off)*** (owner decision E4) replaced *Rapid* with a note while a pump source was attached; it went with
  the quick actions dialog (below). Within 30 min of a pump bolus (or an unconfirmed one) Save asks first, as the pen
  question does: the same insulin is never logged twice without her saying so.
- **Each unit once:** the reservoir's daily use counts the pump's boluses when the pump sends details, never a dose she
  injected; an unconfirmed one counts as programmed (time left errs short). The app has no other insulin totals.
- **Tidepool `prime` → set changes:** I7 already turns a cannula / tubing prime into the site part (the badge counts
  from it); a *Set changed* row for it in the list is left out (the badge and the Pump page say it; a pump-made row
  would sit beside her own tap within the 6 h window).
- **Not done:** a 16-day-old pump bolus loses
  its details and lock where the hub's 15 days end (CareLink's own entries keep the lock: `via`); the Mac's run badge is
  an SF Symbol triangle, not the renderer's marker.

**The review of 0.24.0 on a pump user's phone (#315, 2026-12-16; landed on both apps).** The owner picked from the real
cards, today's beside three options each:

- **The shape's words** fill it: added the fit (`PumpWords`), "/h" for "u/h" on the shape, one ink for the line under the
  number. Picked over a bigger number with a smaller rate and over "u/h" in full (the rate a fifth smaller); then, in a
  second round, more margin to the edge and a larger number against the rate. Discarded: the number's fixed size per
  length, the shrink ladder and the quieter unit (small and pale was why it couldn't be read); a condensed font for the
  rate (a second face on the card for a few per cent).
- **Number of arrows** (MiniMed's look) draws Sukrara's own arrow, tips touching
  ([contracts/trend](../contracts/trend/README.md) "Arrow style"). Discarded: spread apart where there's room, smaller
  ones that never touch (the tips get small again), a gap cut where they overlap (looked broken).

**The quick actions dialog (#315, owner 2026-12-16: "that dialog is not for treatments, it is for quick actions"):** (its
look, one for every input, approved the same day: filled boxes, rounded buttons, the chosen one solid; dropped: outlining
the picker instead, 13 outlines on one screen, and the light tint for *chosen*, nearly invisible on the dialog) the
set change took 180 dp of the treatment form (504 dp against a pen user's 324) and sat among the doses. The owner chose a
switch in the title's place, *Treatment* | *Set*, over the set on a foot under the form (a slip logs a change that never
happened) and a first screen to choose (one tap more for every treatment).

| What came in | Why |
|---|---|
| The pen user's form for everyone, *Treatment* \| *Set* where the title was, each side at the pen user's height | she opens it far more often for carbs than for a set: the set costs nothing the other times |
| The card's own badge on *Set* (due, late) | people forget ([AAPS #4548](https://github.com/nightscout/AndroidAPS/issues/4548)): the days show every time the dialog opens, without opening on *Set*, where *Save* is ready |
| Carbs first while a pump is linked (THE kinds' order, the watch's list too) | her boluses come in by themselves; a low and a pen read still come first |
| It opens on *Set* only for a new reservoir nobody answered about, at its time | evidence, the reservoir prompt's own rule; never in a low, with an alert or for a treatment she asked for |
| A change logged under 6 h ago is corrected or deleted there | the same 6 h as the pump's change and her tap: no second change by mistake |
| The time unfolds inside the dialog (*Now · Today · Yesterday ·* a calendar, *min ago*, the wheels; the Mac: *Other day*, its native fields), any past day, one thing open at a time | a second dialog hid the form and knew two days only: a set change logged on Monday for Saturday couldn't be; 20 minutes ago is 2 taps, not 3 and a scroll |
| The fields scroll, the title and the buttons don't | *Save* was behind the number pad on a small phone |
| A set change that can't be stored says so and stays in the dialog, on both apps | a set the card counts from must be one that is in the log |
| Mac: *Log Set Change* with the set's days opens the window on the change it logged; the set's icon is the card's everywhere | correct it where it was logged; the bandage was an SF Symbol |

| What went | Why |
|---|---|
| *Pen (pump off)* and its note (owner decision E4) | the rarest entry was the biggest and focused first; *Already given by your pump?* still keeps a dose from counting twice |
| The *Set changed* chip and the type chips in *Add treatment*, and the edit's type chips | the set has its own side; its sets are cards with their drawings |
| *Set Changed Now* on the Mac opening the Pump page | it opens on the change itself |
| The *When?* dialog with its dial and its *Minutes ago* wheel (Android), the *When?* popover and its minutes field (Mac) | a second wheel beside the clock's; the *min ago* row and the time button, which counts, do its work |
| *Now · Today · Yesterday* always in sight (tried on paper) | 64 dp more on every opening |
| *Delete* over the lock screen | a touch in a pocket must not take a change away: *Unlock* stays there |

**The sets in it** (with the sets' own pages, #315): cards with their drawings, as in the set change's sheet, behind the box that shows
the one used last (always open they were 88 dp more on every opening, for a choice she rarely changes). The + goes to Settings'
own list over the dialog, not to a second one. Someone who says they use a pump, with no pump data shown (EasyView's, for now),
keeps *Set*; without the pump's model it says *Set*, not *Patch*, until a set of theirs says it.

## Decisions for the owner

None open. Round 17 settled the last ones (the boluses in slot 2, the extended bolus's floor stretch, the meal-size
level icon, the smaller balls). In dark the more-insulin ring (#FFD045) sits near a logged-carbs ring (#FFB74D, ΔE00 ≈ 10);
the rocket against the carbs dot tells them apart.

## Research

What the rounds found, kept here so nothing lives only in the artifact. Neutral about other apps: each is described
as it is, with its source. **Screenshots of other apps are never committed**: each row names its file in the backup's
`artifact/img/<name>.webp` (public app-store listings, vendor guides and open-source docs, cropped).

### What other apps show for active insulin

Every vendor shows **a number beside the glucose at ¼–⅓ of its size**; only the loops draw a curve, because their
number goes negative. No study finds a curve works better.

| What counts | System | Below 0 | Label |
|---|---|---|---|
| boluses only (auto corrections by inference; active insulin time 2–3 h, set by the person) | 780G ([Medtronic](https://www.minimed.com/en-us/support/product-support/780g/adjusting-active-insulin-time)) | — | Active insulin · Insulina activa |
| delivered basal + boluses; Activity raises it | Omnipod 5 | shown as 0 | IOB (also in Spanish) |
| basal above / below the profile + every bolus | Control-IQ ([Tandem](https://www.tandemdiabetes.com/hc/en-us/articles/1500011432222-Insulin-on-Board-IOB-with-Control-IQ-)) | clamped to 0, even at −6 u | Insulin on board · Insulina activa |
| calculator boluses only, not on the home screen | CamAPS FX | — | Active insulin |
| net of the scheduled basal | Loop, Trio, AAPS, twiist ([LoopKit](https://github.com/LoopKit/LoopKit/blob/dev/LoopKit/InsulinKit/DoseEntry.swift), [AAPS](https://github.com/nightscout/AndroidAPS/blob/master/plugins/main/src/commonMain/kotlin/app/aaps/plugins/main/iob/iobCobCalculator/IobCobCalculatorPlugin.kt)) | yes | Active insulin · IOB |

People run into it: "phantom IOB" on Omnipod 5 ([FUDiabetes](https://forum.fudiabetes.org/t/omnipod-5-keep-tweaking-or-reset/15567));
automatic corrections missing from Omnipod 5's IOB (a 2026 review); an IOB that stayed after a set came off (t:slim);
a pump at 1.6 u while Nightscout said 0.34 ([#273](https://github.com/pazaan/600SeriesAndroidUploader/issues/273));
Tandem users asking for "IOB" at a glance; Omnipod 5 caregivers with no live IOB. Educators use it to size carbs for
a low, avoid stacking, and prepare for exercise ([PANTHER](https://www.adces.org/docs/default-source/panthertools/panther-tool_omnipod5_v01-23a126c3b7-afb4-452d-ab0f-c81d47fcf112.pdf?sfvrsn=6cd96d59_3),
[PMC12368368](https://pmc.ncbi.nlm.nih.gov/articles/PMC12368368), [diaTribe](https://diatribe.org/issues/55/thinking-like-a-pancreas),
[Scheiner](https://integrateddiabetes.com/Articles/insu/iob%20article%20for%20diatribe.pdf),
[EASD/ISPAD](https://pmc.ncbi.nlm.nih.gov/articles/PMC11732933/)); counted isn't absorbed when a set fails
([UCSF](https://diabetesteachingcenter.ucsf.edu/content/ketones-and-insulin-pumps)). A third-party IOB is wrong for a
combo bolus ([carelink-bridge #219](https://github.com/NovaLux12/carelink-bridge/issues/219)); a gap stays a gap
([xDrip4iOS PR #747](https://github.com/JohanDegraeve/xdripswift/pull/747)). Gauges need a real range
([Apple HIG](https://developer.apple.com/design/human-interface-guidelines/gauges),
[Wear OS](https://developer.android.com/reference/androidx/wear/watchface/complications/data/RangedValueComplicationData)).

| App | What it shows | Source | Picture |
|---|---|---|---|
| MiniMed app (iOS 1.4) | "Active insulin 0.3 U" under the value and its age, a third of its size | [App Store](https://apps.apple.com/gb/app/id6759810766) | `minimed-app-home` |
| CareLink Connect (follower) | "0.5 U Active Insulin" beside the SmartGuard shield; "Now" for freshness | [App Store](https://apps.apple.com/gb/app/id1467892577) | `carelink-connect-home` |
| Omnipod 5 (Android) | a small "IOB 0.15 U" above the glucose; dashes when the pod can't be reached | [guide p.43](https://www.omnipod.com/sites/default/files/Omnipod-5_User-guide-1-0.pdf) | `omnipod5-android-dashboard-cgm` |
| Omnipod 5, no CGM | IOB becomes the big ring, "INSULIN ON BOARD 0.15 Units" | [guide p.40](https://www.omnipod.com/sites/default/files/Omnipod-5_User-guide-1-0.pdf) | `omnipod5-android-dashboard-iob-ring` |
| Omnipod 5 in Spain | keeps "IOB 6,7 U" with a decimal comma | [caregiver guide p.7](https://www.omnipod.com/sites/default/files/caregiver_guide_omnipod_5_sensor_agnostic_mgdl_es_es.pdf) | `omnipod5-android-dashboard-spanish` |
| Omnipod 5 (iPhone) | "IOB 3.1 Units" and the last bolus above the glucose | [iPhone guide p.34](https://www.omnipod.com/sites/default/files/Omnipod-5_iPhone-User-Guide_US_English.pdf) | `omnipod5-iphone-home` |
| Tandem Mobi app | insulin-blue "Insulin On Board 0.2 u" right of the value; "Refreshed just now" | [App Store](https://apps.apple.com/us/app/id6449297027) | `tandem-mobi-app-dashboard` |
| t:slim X2 (Spanish) | "INSULINA ACTIVA 3.4 u" during an automatic bolus; negatives as 0 | [guide 7.4](https://www.novalab.es/sites/novalab/files/2022-08/guia-de-usuario-tandem-tslim-x2-control-iq-version-7.4.pdf) | `tslim-x2-pump-home-spanish-autobolus` |
| t:slim X2, no Control-IQ | units and the time it still acts, "0 u 0:00 min" | [guide 7.6 p.177](https://nzmsdiabetes.co.nz/wp-content/uploads/2022/02/AW-1008704_B-User-Guide-tslim-X2-Control-IQ-7.6-mmolL-eng-International-Artwork-Web.pdf) | `tslim-x2-pump-cgm-lock-iob-time` |
| Medtrum EasyFollow | a follower of several people: glucose, basal, active insulin in columns | [App Store](https://apps.apple.com/gb/app/id1265790410) | `medtrum-easyfollow-remote-view-list` |
| AnyDANA-i | "Active Insulin –" when there is none | [App Store](https://apps.apple.com/gb/app/anydana-i/id1420993710) | `anydana-i-home` |
| twiist | an Active Insulin chart under the glucose; its guide explains negatives | [guide p.61](https://cdn.prod.website-files.com/67164332519656a0334c6701/6ae0a5228e0ea3a41aa31c94_DKPI-09233-001-EN-E%20Twiist%20User%20Guide%20Rev%201.19.pdf) | `twiist-app-home-active-insulin-chart` |
| AndroidAPS | a "-0.48 U" chip; a tap splits bolus, basal and total IOB | [AAPS docs](https://github.com/openaps/AndroidAPSdocs/blob/master/docs/EN/DailyLifeWithAaps/AapsScreens.md) | `aaps-iob-chip-and-split-dialog` |
| AndroidAPS | the optional IOB panel under the graph | same | `aaps-iob-graph-panel` |
| Loop | the Active Insulin chart at −0.27 U after a suspend | [LoopDocs](https://loopkit.github.io/loopdocs/setup/displays/) | `loop-active-insulin-chart-negative` |
| Trio | a syringe "0.3 U" under the ring; IOB decay in a lower panel | [Trio docs](https://triodocs.org/usage/interface/) | `trio-home-light` |
| Nightscout | the "IOB 6.76U" pill; "---U" when missing; a device IOB only if under 30 min old | [LoopDocs](https://loopkit.github.io/loopdocs/nightscout/overview/) | `nightscout-web-iob-pill` |
| Gluroo | a split pill: its own estimate plus the pump's correction | [manual](https://gluroo.com/user-manual/) | `gluroo-app-header-iob-pill` |
| Nightguard | "-0.26U" in the top-right column | [App Store](https://apps.apple.com/us/app/nightguard/id1116430352) | `nightguard-ios-main` |
| Trio (bug) | "IOB -0 U", a rounding state, fixed in PR #1731 | [Trio #479](https://github.com/nightscout/Trio/issues/479) | `trio-hud-negative-zero-iob-bug` |
| MiniMed Mobile, Apple Watch | "0.05 U Active Insulin" under the shield | [App Store](https://apps.apple.com/gb/app/id1464664725) | `minimed-mobile-applewatch` |
| AndroidAPS notification | "133 Δ-3 … IOB: 3,23U COB: 29g" in one line | [AAPS docs](https://github.com/openaps/AndroidAPSdocs/blob/master/docs/EN/RemoteFeatures/AndroidAuto.md) | `aaps-android-status-notification` |
| Nightscout Follow (iOS) | lock-screen "IOB 2.10" and a Live Activity "2.10 U IOB" | [App Store](https://apps.apple.com/ch/app/nightscout-follow/id6812037405) | `nightscout-follow-ios-lockscreen-liveactivity` |
| Trio Live Activity | slots for IOB, COB and the last loop | [Trio docs](https://triodocs.org/configuration/settings/notifications/live-activity/) | `trio-live-activity-lockscreen` |
| GlucoDataHandler | "💉 0.00 U" on widgets; Wear OS complications "💉1.40" | [GitHub](https://github.com/pachi81/GlucoDataHandler) | `glucodatahandler-android-widgets`, `glucodatahandler-wearos-complications` |
| LoopFollow, Apple Watch | a syringe "2.2 U"; blank after 15 min without data | [docs](https://loopfollowdocs.org/setup/apple-watch/) | `loopfollow-applewatch-glucose` |
| AndroidAPS Garmin face | a small "iob 6.2" under the delta | [AAPS docs](https://github.com/openaps/AndroidAPSdocs/blob/master/docs/EN/Getting-Started/Watches.md) | `aaps-garmin-watchface` |
| LoopFace (Garmin) | an icon row: syringe 2.5U, carbs 35g, basal 120 % | [loopface.app](https://loopface.app/) | `loopface-garmin-watchface` |
| GlucoseBar (Mac) | the menu bar: glucose, delta, IOB 1.5 U, COB, eventual | [site](https://glucosebar.t1d.tools/) | `glucosebar-mac-menubar-iob` |

Also seen: xDrip+ reads IOB from notifications (Omnipod 5 "IOB: x U" in the title; MiniMed Mobile EU "Active
Insulin" + "1.234 U" as separate views, [UiBasedCollector](https://github.com/NightscoutFoundation/xDrip/blob/master/app/src/main/java/com/eveningoutpost/dexdrip/services/UiBasedCollector.java));
Nightscout Menu Bar shows Loop data on the Mac ([GitHub](https://github.com/adamd9/Nightscout-MacOS-Menu-Bar)).

### Delivery, automation and modes on the chart

Every pump app gives automatic insulin **a lane or a band, never a marker per dose**; automatic doses are drawn
smaller or different from the person's own; the automation state runs along the time axis. Where every SMB is a
labelled mark (Nightscout) the chart fills with labels.

| App | What it shows | Source | Picture |
|---|---|---|---|
| MiniMed 780G pump | auto basal as a magenta band, auto corrections as blue bars along the top, boluses as vials; a temp target as runners | [user guide p.194](https://www.medtronic-diabetes.com.au/sites/default/files/MiniMed-780G-System-User-Guide.pdf) | `minimed780g-pump-graph-autobasal-autocorrection` |
| MiniMed app (Flex, iOS 1.4) | a lane under the curve: pink auto-basal blocks, blue auto-correction bars | [App Store](https://apps.apple.com/gb/app/id6759810766) | `minimedapp-ios-home-shield-graph-autocorrection-bars` |
| CareLink Connect (follower) | the temp target as a runner with a green band | [App Store](https://apps.apple.com/gb/app/id1467892577) | `carelinkconnect-ios-follower-graph-bolus-temptarget` |
| Tandem Mobi (iOS 3.6) | a bottom basal lane with 5-minute stripes and rate labels; bolus drops with units | [App Store](https://apps.apple.com/gb/app/id6758737652) | `tandemmobi-ios-dashboard-basal-lane-bolus-drops` |
| Tandem Mobi | "Control-IQ: Active" with the exercise icon in the status line | same | `tandemmobi-ios-dashboard-exercise-autobolus-basal` |
| t:slim mobile app | a basal lane and a bolus drop | [App Store](https://apps.apple.com/gb/app/id1455916023) | `tslim-mobileapp-ios-dashboard-basal-lane` |
| t:slim X2 pump | a red band where Control-IQ delivered 0 u/h | [guide 7.10 p.344](https://assets.ctfassets.net/k5s5iz8jouwn/U5gMWtJ8OGjKmNpuegCe0/8990943748f4f0429188065acdc62095/technical-user-guide-tandem-mobi-control-iq-7-10-mmolL-en-AW1020183.pdf) | `tslimx2-pump-graph-red-band-zero-delivery` |
| CamAPS FX | delivered insulin as a stepped line on its own u/h axis, usual basal dotted, an auto-mode bar on top; Boost and Ease-off shaded | [manual p.43](https://s3-eu-west-1.amazonaws.com/camdiab.user.manual/user_manual_fx_mmoll_commercial.pdf) | `camapsfx-app-landscape-graph-delivered-insulin-boost-easeoff` |
| CamAPS FX (iOS) | green home while auto mode is on; Boost and Ease-off buttons | [App Store](https://apps.apple.com/gb/app/id6504254394) | `camapsfx-ios-home-automode-boost-easeoff` |
| Omnipod 5 | a purple Automated row; red where the algorithm paused, orange at max basal | [tech guide p.144](https://www.omnipod.com/sites/default/files/Omnipod-5_Tech-Guide-SoC_United-Kindgom_English.pdf) | `omnipod5-app-graph-automation-row-paused-maxbasal` |
| Omnipod 5 | the 5-minute doses only in History › Auto Events | [tech guide p.154](https://www.omnipod.com/sites/default/files/Omnipod-5_Tech-Guide-SoC_United-Kindgom_English.pdf) | `omnipod5-app-history-auto-events-5min-microdoses` |
| Omnipod 5 (iOS) | "Activity is ON", its time left and Cancel Activity | [App Store](https://apps.apple.com/us/app/id1528575090) | `omnipod5-ios-activity-mode-on-cancel` |
| Trio | a basal strip hanging from the top, SMBs as tiny labelled triangles, IOB below | [Trio docs](https://triodocs.org/usage/interface/) | `trio-ios-graph-basal-strip-smb-triangles` |
| LoopFollow | basal fill from the bottom, scheduled dashed, SMBs as small triangles | [repo](https://github.com/loopandlearn/LoopFollow) | `loopfollow-ios-main-smb-triangles-basal-fill` |
| AndroidAPS | basal under the low line, scheduled dashed, SMBs as fixed-size triangles | [AAPS docs](https://androidaps.readthedocs.io/en/latest/DailyLifeWithAaps/AapsScreens.html) | `aaps-android-home-status-row-iob-basal-graph` |
| Nightscout | a basal band on top, every SMB a labelled circle on the curve | [docs](https://nightscout.github.io/clinicians/setup/) | `nightscout-web-pills-basal-band-smb-clutter` |
| iLet | a separate Insulin Delivery bar chart; meal announcements | [App Store](https://apps.apple.com/us/app/id1553486890) | `ilet-ios-insulin-delivery-chart-meal-announce` |
| twiist | Active Insulin and Insulin Delivery charts stacked | [App Store](https://apps.apple.com/us/app/id6739071031) | `twiist-ios-dashboard-active-insulin-insulin-delivery` |
| Loop | an override in the status line with "until 10:30 AM", tap to edit | [LoopDocs](https://loopkit.github.io/loopdocs/setup/displays/) | `loop-status-row-states` |

Code that draws it, for reference: AAPS basal under the low line (`GraphData.kt`, `PrepareBasalDataWorker.kt`), SMB
triangles (`BolusDataPoint.kt`); Trio's basal strip (`BasalChart.swift`), bolus triangle 5 + 1.8 × U
(`InsulinView.swift`); LoopFollow's 35 % basal fill (`BGChartView.swift`); Nightscout's top-quarter basal band
(`renderer.js`) and bolus circles r ∝ √U; Tidepool's automated basal `#00B2C3` and interrupted boluses as delivered +
undelivered. Mode usage: 780G users leave SmartGuard under once a week ([n = 7,499](https://pubmed.ncbi.nlm.nih.gov/38377317/));
CamAPS Ease-off starts 60–90 min early; Tandem advises Sleep nightly; the 780G's Temp Target is used before sport and
after paracetamol ([Medtronic FAQ](https://www.minimed.com/en-us/support/product-support/780g/faq),
[Bradford NHS](https://www.bradfordhospitals.nhs.uk/wp-content/uploads/2022/09/MINIMED-780G-SYSTEM-MANAGING-EXERCISE_MMOL.pdf)).
AAPS's old yellow temp target clashed with high-glucose yellow ([AAPS 3.2](https://androidaps.readthedocs.io/en/3.2/DailyLifeWithAaps/AapsScreens.html)):
modes take colours glucose doesn't, and never colour alone ([WCAG 1.4.1](https://www.w3.org/WAI/WCAG22/Understanding/use-of-color.html)).

**Choosing the lane on a real 780G day** (CareLink's last 24 h, anonymised, every option drawn by the renderer): two
rows read best of the lanes (on one scale the tiny auto-basal doses sink to a comb; in their own row the pump giving
no basal for an hour before a low showed plainly); Medtronic's tails pile into one mass; dots vanish and show nothing
for basal-only pumps; pump insulin as treatments made a solid run of ▼ and put a 0.2u auto correction in the
last-treatment slot; over 24 h the 5-min lane becomes a comb. The owner picked active insulin under the curve, from the
pump's numbers, with the floor line for what the area can't show.

### A bolus in progress

About 1.5 u/min on the 780G (standard speed), Omnipod 5 and Medtrum; the t:slim gives 2.5 u in 1 min 45 s. Only an
app holding the pump's connection sees units go in: no cloud carries it (CareLink, Tandem Source, Glooko), Nightscout
has only a `bolusing` flag, AAPS's local broadcast has `progressPercent` ([53](53-more-pumps.md) §3.2). From the cloud:
"Bolus 6u started 18:58", then the delivered amount; a stopped bolus keeps delivered and not delivered (as Tidepool
draws it).

| App | What it shows | Source | Picture |
|---|---|---|---|
| Omnipod 5 | "Approx. 1.8 U of 3 U delivered", a bar, CANCEL; IOB in a ring below | [tech guide p.230](https://www.omnipod.com/sites/default/files/Omnipod-5_Tech-Guide-SoC_United-Kindgom_English.pdf) | `omnipod5-app-bolus-in-progress` |
| Omnipod 5 | an extended bolus: delivered of total and the time remaining | [tech guide p.231](https://www.omnipod.com/sites/default/files/Omnipod-5_Tech-Guide-SoC_United-Kindgom_English.pdf) | `omnipod5-app-extended-bolus-in-progress` |
| Trio | "Bolusing 0.05 of 0.2 U", a bar and an X | [Trio docs](https://triodocs.org/usage/interface/) | `trio-ios-bolus-in-progress-banner` |
| Tandem Mobi | "Bolus in Progress 0.8 u, Control-IQ"; a 10 s cancel window | [App Store](https://apps.apple.com/gb/app/id6758737652) | `tandemmobi-ios-status-bolus-in-progress-controliq` |
| t:slim X2 pump | an automatic correction delivering, "Control-IQ: 2.533 u" | [guide 7.10 p.344](https://assets.ctfassets.net/k5s5iz8jouwn/U5gMWtJ8OGjKmNpuegCe0/8990943748f4f0429188065acdc62095/technical-user-guide-tandem-mobi-control-iq-7-10-mmolL-en-AW1020183.pdf) | `tslimx2-pump-autocorrection-bolus-in-progress` |

### Care: parts, reminders, rotation

Every app shows the same four things (the set's or pod's age, insulin left, battery, the sensor's days); vendor apps
on a status page, AAPS, Trio and Nightscout on the home screen with a warning colour; rotation apps add a body map.

| App | What it shows | Source | Picture |
|---|---|---|---|
| CareLink Connect (follower) | the pump battery, units left, the sensor's battery and days | [App Store](https://apps.apple.com/gb/app/id1467892577) | `carelinkconnect-ios-follower-device-status` |
| MiniMed app (Flex) | set 7d, 300U, battery 7d, sensor 14d: the set's age | [App Store](https://apps.apple.com/gb/app/id6759810766) | `minimedapp-ios-devices-set-reservoir-sensor-days` |
| MiniMed Mobile | pump and sensor connection, battery, units, sensor days | [App Store](https://apps.apple.com/gb/app/id1464664725) | `minimedmobile-ios-pump-status-reservoir-battery-sensor` |
| MiniMed 780G pump | reservoir in 7 steps, sensor-life calendar icons | [user guide p.70](https://www.medtronic-diabetes.com.au/sites/default/files/MiniMed-780G-System-User-Guide.pdf) | `minimed780g-pump-status-icons-reservoir-sensorlife` |
| Omnipod 5 | yellow CHANGE POD SOON at 12 h, red at 6 h, red LOW POD INSULIN under 5 U | [tech guide p.55](https://www.omnipod.com/sites/default/files/Omnipod-5_Tech-Guide-SoC_United-Kindgom_English.pdf) | `omnipod5-app-podinfo-change-pod-low-insulin-banners` |
| Omnipod 5 (iOS) | the Pod sheet: 27 U left, expires tomorrow | [App Store](https://apps.apple.com/us/app/id1528575090) | `omnipod5-ios-pod-status-insulin-left-expiry` |
| AndroidAPS | cannula 5d18h in red, insulin, sensor, battery, each with Prime/Fill or Add | [AAPS docs](https://androidaps.readthedocs.io/en/latest/Getting-Started/Screenshots.html) | `aaps-care-status` |
| AndroidAPS | Prime/Fill records a site and a cartridge change with the time | same | `aaps-site-change-entry` |
| Trio | "50+ U" and 2d 0h of pod life | [Trio docs](https://triodocs.org/usage/interface/) | `trio-ios-pump-reservoir-pod-life` |
| Medtrum EasyFollow | "Delivering Basal 2d 22h 23m left", basal rate, IOB, last bolus, units | [App Store](https://apps.apple.com/gb/app/id1265790410) | `medtrum-easyfollow-ios-follower-pump-basal-reservoir-patch-left` |
| SiteBuddy | a ring with the set's time left, the site on a body map | [App Store](https://apps.apple.com/us/app/sitebuddy-site-rotation/id6832300828) | `sitebuddy-current-site` |
| OmniSite Tracker | the recommended next site and a body map | [App Store](https://apps.apple.com/us/app/omnisite-tracker/id6757655359) | `omnisite-body-map` |

Pump defaults: 780G set-change reminder in days, low reservoir 5–50 U, the SmartGuard exit can't be silenced; Omnipod 5
pod expiry 1–24 h (default 4 h), beeps hourly after 72 h and every 5 min after 79 h, low reservoir default 10 U;
t:slim site reminder 3 d, low 20 U. AAPS status lights: cannula 48 / 72 h, reservoir 80 / 10 U, battery 51 / 26 %;
Nightscout's CAGE / IAGE 44 / 48 / 72 h, reservoir 10 / 5 U ([setup variables](https://nightscout.github.io/nightscout/setup_variables/));
LoopFollow alarms for not looping, reservoir, battery, cannula and missed boluses ([docs](https://loopfollowdocs.org/setup/lf-features/)).
Extended set and reservoir: [MiniMed](https://www.minimed.com/en-us/products/infusion-sets/extended-infusion-set),
[every MiniMed set](https://www.minimed.com/en-us/products/infusion-sets), the reminder notice for Extended users
([Medtronic AU](https://www.medtronic-diabetes.com.au/support/guides-and-manuals/infusion-sets/guides)),
[changing it](https://www.minimed.com/content/dam/documents/en-us/MiniMed-780G-system-Changing-the-Medtronic-Extended-infusion-set-with-Extended-reservoir.pdf).
Other pumps' parts: [Tandem Mobi tubeless](https://www.tandemdiabetes.com/products/insulin-pumps/tandem-mobi-tubeless),
[Beyond Type 1](https://beyondtype1.org/fda-clears-tubeless-tandem-mobi/), [MiniMed Fit](https://investors.minimed.com/2026-11-16-FDA-Clears-MiniMed-Fit-TM-Worlds-First-and-Only-Tubeless-Insulin-Pump-with-Up-to-Seven-Day-Wear-and-Zero-Interruptions),
[LoopDocs: Omnipod](https://loopkit.github.io/loopdocs/pumps/omnipod/), [Medtrum FAQ](https://www.medtrum.com/supports/question),
[diaTribe: Accu-Chek Solo](https://diatribe.org/diabetes-technology/fda-approves-accu-chek-solo-tubeless-patch-pump),
[t:slim X2 and Mobi batteries](https://pmc.ncbi.nlm.nih.gov/articles/PMC13089864/). Rotation: lipohypertrophy with
poor rotation ([JDST](https://journals.sagepub.com/doi/10.1177/19322968251319806)); [SiteCycle](https://github.com/ssabo/SiteCycle);
the Insulin Site Guide ([PMC](https://pmc.ncbi.nlm.nih.gov/articles/PMC11307221/)).

### Notifications

The pump's app mirrors every pump alarm, alert and reminder, repeating each minute
([MiniMed Mobile](https://www.minimed.com/en-us/support/product-support/780g/setup-minimed-mobile-app)). Candidates
weighed:

| Candidate | Who does it today | Verdict |
|---|---|---|
| Low and high glucose | the pump, mirrored by its app | the *Alert sources* question |
| Set or pod change due | the pump and its app | quiet status on the badges; followers, Mac, watch |
| Low reservoir, battery, occlusion, automation exit | pump alarms, a siren after 10 min | never rung again on the wearer; news for followers |
| Sensor and set due the same day | nobody | a silent planning hint |
| A high not coming down after insulin, set on day 2+ | the pump alarms only on a full blockage | the checklist prompt; studies catch 73–88 % at ~0.25 false a day ([PMC6154252](https://pmc.ncbi.nlm.nih.gov/articles/PMC6154252), [PMC5298734](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC5298734/)) |
| Ketones | clinic sick-day rules ([ISPAD 2022](https://endodiab.barnlakarforeningen.se/wp-content/uploads/sites/9/2024/10/Ch_13_Pediatric_Diabetes_-_2.pdf)) | inside the high prompt, and a log entry |
| A new time zone | nobody | one prompt to set the pump's clock |
| Pump data stopped arriving | Sukrara's no-data for glucose | its age, struck through; no new alarm |
| A temp target before exercise | nobody | no: Sukrara can't see the plan |

| App | What it shows | Source | Picture |
|---|---|---|---|
| Gluroo | a follower gets the pump's "PDM Low Battery 7 % left" | [App Store](https://apps.apple.com/us/app/id1560748689) | `gluroo-ios-follower-pump-reminder-notification` |
| Gluroo | the Omnipod 5 mode in the header, "Site Expiring" in the log | same | `gluroo-ios-header-op5-automated-site-expiring` |
| CareLink Connect (follower) | categories: Auto Mode, High, Low, Insulin Delivery Stopped, Device Status, Reminders | [App Store](https://apps.apple.com/gb/app/id1467892577) | `carelinkconnect-ios-follower-notification-categories` |
| MiniMed Mobile | the pump's alert on the lock screen and the watch | [App Store](https://apps.apple.com/gb/app/id1464664725) | `minimedmobile-ios-lockscreen-alert-notification` |

### Rings and reports

Medtronic's report puts time in SmartGuard first (goal ≥ 85 %), then the dose split (bolus, auto correction, auto
basal), set-change interval, and exits by reason
([CareLink report](https://resources.cloud.medtronic-diabetes.com/sites/prd/files/documents/2022-04/Medtronic%20CareLink%20system%20report_Assessment%20and%20Progress.pdf)).
An auto-correction share above 30 % hints at missed meal boluses
([onboarding](https://resources.cloud.medtronic-diabetes.com/sites/prd/files/documents/2024-03/onboarding_protocol.pdf)):
weekly, not a ring. Time in tight range suits automated delivery ([DT&T](https://journals.sagepub.com/doi/10.1089/dia.2023.0432));
ADA 2026 asks for a one-page pump report ([Standards 7.9](https://diabetesjournals.org/care/article/49/Supplement_1/S150/163922/7-Diabetes-Technology-Standards-of-Care-in)).
For the clinic report: total daily dose, the basal / bolus split, exits by reason; later, each meal's glucose at the
bolus and 2 h after, and lows and highs by time of day.

| App | What it shows | Source | Picture |
|---|---|---|---|
| CareLink report (780G) | time in SmartGuard, the dose split, set change every 3.0 days | [sample report](https://resources.cloud.medtronic-diabetes.com/sites/prd/files/documents/2022-04/Medtronic%20CareLink%20system%20report_Assessment%20and%20Progress.pdf) | `carelink-report-statistics` |
| CareLink report (780G) | time in range bars, SmartGuard exits by reason | same | `carelink-report-tir-exits` |
| CamAPS FX | auto-mode interruptions by reason | [App Store](https://apps.apple.com/gb/app/id6504254394) | `camapsfx-ios-statistics-automode-interruptions` |
| AndroidAPS | total daily dose split into basal and bolus | [AAPS docs](https://androidaps.readthedocs.io/en/latest/Getting-Started/Screenshots.html) | `aaps-statistics-tdd` |
| Medtrum EasyPatch | daily insulin as stacked bolus and basal bars | [App Store](https://apps.apple.com/gb/app/id1450356817) | `medtrum-easypatch-ios-daily-insulin-bolus-basal-bars` |

### Loop for iOS

Studied at 3.14.15 and its dev branch (code, LoopDocs, about 25 PRs and issues). Trio forked it; twiist is Tidepool's
cleared version.

**Take:** one status line, one state at a time, each naming its way out ("Insulin Suspended · Tap to Resume",
`StatusTableViewController.swift#L757-L807`), at a fixed height; bolus progress as a filling ring ("Bolused 0.10 of
5.65 U"; Loop's is a timer, `PodDoseProgressEstimator.swift`, so say when it's estimated); a result after the bolus
("Delivered X of Y" for 10 s) and "Last Bolus" fading with age; manual boluses large and automatic ones small in a
lane (dev `DoseChart.swift#L74-L132`); pump status quiet until a threshold (reservoir colours at 25 % and 10 %, units
only when low, the pod-life bar only near the end, "50+ U"); freshness as a ring (6 and 16 min); no-data
notifications scheduled ahead (20, 40, 60, 120 min); a scrub across all charts.

**Avoid:** a delivery chart relative to the scheduled basal (dev drops it); automatic and manual boluses drawn the same;
one-tap cancel; blocking dialogs for states; active insulin that counts a whole bolus before it's delivered; pump
state missing from widgets, the Live Activity and Loop Caregiver; no haptics, no reduced motion, charts VoiceOver
can't read; raw developer fields as event details.

| Screen | What it shows | Source | Picture |
|---|---|---|---|
| Status screen | a HUD row, one status line, four stacked charts on one time axis | [LoopDocs](https://loopkit.github.io/loopdocs/setup/displays/) | `loop-status-normal` |
| HUD | glucose, the loop ring (green to 6 min, yellow to 16, red), net basal, reservoir | same | `loop-hud-nominal` |
| Pump HUD states | reservoir colours, Suspended, Manual Basal with the pod-life bar, No Data, No Insulin | same | `loop-pump-hud-states` |
| Status line | one line, fixed priority, each naming its exit | same | `loop-status-row-states` |
| Bolusing | "Bolused 0.10 of 5.65 U · Tap to Stop" with a ring | [LoopDocs](https://loopkit.github.io/loopdocs/faqs/omnipod-faqs/#can-i-cancel-a-bolus) | `loop-status-bolusing` |
| Suspended | a greyed HUD, a resume reminder every 15 min, IOB below 0 | [LoopDocs](https://loopkit.github.io/loopdocs/) | `loop-suspended-resume-reminder` |
| Pump screen | "Pod expires in 2 days 1 hour", "50+ U" | same | `loop-pod-settings-drilldown` |
| Insulin Delivery chart | relative to the scheduled basal | [LoopDocs](https://loopkit.github.io/loopdocs/setup/displays/) | `loop-chart-insulin-delivery` |
| Dev status | boluses as a lane inside Active Insulin; "Last Bolus" | [Loop dev](https://github.com/LoopKit/Loop/tree/dev/Documentation) | `loop-dev-status-iob-with-bolus-lane` |
| Next-dev landscape | manual boluses large above, automatic small below, a now line | [#2695](https://github.com/LoopKit/Loop/issues/2695) | `loop-nextdev-iob-bolus-lane-landscape` |
| Dev statistics | daily basal, automatic and manual bolus | [PR #2601](https://github.com/LoopKit/Loop/pull/2601) | `loop-dev-daily-insulin-stats-pr2601` |
| Insulin Delivery screen | IOB and today's total, then the event history | [LoopDocs](https://loopkit.github.io/loopdocs/setup/displays/) | `loop-insulin-delivery-history` |
| Predicted Glucose | each part of the forecast | same | `loop-predicted-glucose-screen` |
| Uncertain delivery | a blocking dialog; the HUD says Comms Issue | [LoopDocs](https://loopkit.github.io/loopdocs/) | `loop-alert-unable-to-reach-pump` |
| Loop Failure | scheduled ahead at 20, 40, 60 min | same | `loop-notif-loop-failure` |
| Reservoir low | "Pump Reservoir Low · 9,85 U left" | same | `loop-notif-reservoir-low` |
| Widgets | ring, glucose, net basal, eventual; no IOB, no bolus | [PR #2013](https://github.com/LoopKit/Loop/pull/2013) | `loop-widgets-home-medium-small` |
| Live Activity | chart and an ordered row: IOB, COB, updated; no pump state | [PR #2191](https://github.com/LoopKit/Loop/pull/2191) | `loop-liveactivity-lockscreen-pr2191`, `loop-liveactivity-stale-pr2191`, `loop-dynamic-island-expanded-pr2191` |
| Watch | the chart page with Active Insulin first; crown-to-bolus | [PR #2670](https://github.com/LoopKit/Loop/pull/2670), [LoopDocs](https://loopkit.github.io/loopdocs/operation/features/watch/) | `loop-watch-status-graph-page`, `loop-watch-spin-to-bolus` |
| Loop Caregiver | charts and a timeline, no pump state at all | [LoopDocs](https://loopkit.github.io/loopdocs/nightscout/loop-caregiver/) | `loop-caregiver-main` |
| Community proposal | a "Now" card with IOB, COB, basal "vs plan" | [PR #2621](https://github.com/LoopKit/Loop/pull/2621) | `loop-proposal-now-bolusing-pr2621` |

### Live Update research

Real emulator screenshots (Android 17.0 and 16 QPR2, a throwaway app, synthetic values) are in the backup's
`liveupdate/out/` (`lu-A-*`, `lu-B-*`, `lu-C-*`, `lu-16-*`, `lu-chip-all-*`, `lu-es-labels-measured-light`). Found: a
third of the MetricStyle card is about 94 dp (labels ≤ ~13 characters; Spanish *Sport ends in* → *Deporte, fin en*
fits, *Deporte acaba en* doesn't; 12-hour `10:10 PM` is cut, `22:10` fits); `FixedFloat` units come out as
"0.85u/h (u)", so values stay `FixedText`; `FORMAT_ADAPTIVE` cuts `1h 12m`; the chip shows its text whole only under
7 characters (`124 2.4u` showed on the emulator; mmol/L breaks it); the coloured title is API 37 only. Other apps: the
chip is always the glucose; AAPS 4.0 uses MetricStyle without pump state ([PR #5122](https://github.com/nightscout/AndroidAPS/pull/5122),
lock-screen-only request [#5480](https://github.com/nightscout/AndroidAPS/issues/5480)); GlucoDataHandler's branch
leaves IOB out ([PR #390](https://github.com/pachi81/GlucoDataHandler/pull/390)). Not proven: the always-on display,
Android 17.1 (wider values), Samsung's Now Bar. Platform pages:
[Live Update](https://developer.android.com/develop/ui/views/notifications/live-update),
[MetricStyle](https://developer.android.com/develop/ui/views/notifications/metric-style),
[TimeDifference](https://developer.android.com/reference/android/app/Notification.Metric.TimeDifference).

### Everything the 780G sends, and where it goes

From MiniMed Mobile's notification (≈ 1 min) and CareLink (≈ 1.5 min, 24 h) ([49](49-minimed.md)):

| Data | From | The question | In Sukrara |
|---|---|---|---|
| Glucose | both; CareLink fills gaps and fixes the notification's estimated times | where am I? | as today; a CareLink 0 is no data |
| Trend | the notification's arrow; `lastSGTrend` | where is it going? | the pump's arrow (1 / 2 / 3 arrows start at 1 / 2 / 3 mg/dL/min, Sukrara's ↗ ↑ ⇈) |
| Active insulin | both, CareLink with its time | do I eat or wait? | the shape, the area; its age |
| Boluses | `INSULIN` (programmed, delivered) | did I bolus? | read-only ▼ and rows; quiet highs like a logged dose |
| Meals | `MEAL` | what did I eat with it? | ride on the bolus's ▼ ("6.5u · 55g" in the list) |
| Automatic doses | `AUTO_BASAL_DELIVERY` every 5 min, `INSULIN` `AUTOCORRECTION` | is the pump doing something? | the rate, the area, the floor line; never a treatment |
| SmartGuard, suspends | the shield; `therapyAlgorithmState`, `pumpBannerState` | is the pump in charge? | the floor line, slot 2 |
| Reservoir | `reservoirRemainingUnits` | will it last? | the drop badge, at the pump's own threshold |
| Set changes | the pump's history (rewind, tubing and cannula fills; live API unverified) | how old is my set? | the set badge, a mark, a row |
| Fingersticks | the pump's BG entries | what did the meter say? | a hollow circle, never in time in range |
| Clock changes | a time-change event | did my basal move? | a clock mark, the time-zone prompt |
| Pump settings | CareLink reports | why did it warn there? | the Pump page only |
| Pump battery | `pumpBatteryLevelPercent` | do I need an AA? | the battery badge (warns 8–10 h ahead, stops 30 min after) |
| Phone battery, link | `conduitBatteryLevel`, `conduitInRange` | why did the data stop? | followers and the Mac: a status line |
| Sensor | `sensorDurationHours`, `sensorState` | when do I change it? | the existing sensor badge; *Replace sensor* says "start it on your pump" |
| Alarms | the alarm notifications; `lastAlarm`, `notificationHistory` | what beeped? | wearer: a row, no sound; followers by category |

A real 14-day CareLink report confirms the lane (Medtronic's daily review draws auto basal as an area and corrections
as bars), the dose split, that almost every bolus goes through the pump's calculator, that the pump rings its own low
and high, that set changes and suspends are in the history and manual suspends happen daily, that clock changes are
events, and that doses come in 0.025 u steps. Its CSV keeps automatic insulin only as a daily total
([52](52-carelink-history.md)).

### Where the data comes from, per pump

| Pump | Path | Late by | Carries |
|---|---|---|---|
| MiniMed 780G | MiniMed Mobile's notification (Android) | ≈ 1 min | glucose, arrow, active insulin, the SmartGuard shield, suspend, status lines; no history |
| MiniMed 780G | CareLink (both apps) | ≈ 1.5 min | 24 h of readings, active insulin, each bolus and auto correction, auto basal every 5 min, meals, states, alarms, reservoir, batteries, sensor; no set age, no live bolus |
| Omnipod 5 | its app's notification | as posted | mode and "IOB: x U" |
| Omnipod 5 | Glooko | ≈ 1 h | history |
| Tandem | Tandem Source (tconnectsync) | ≈ 1 h | boluses, basal changes, fills, mode changes |
| Tandem | a local link (pumpX2) | live | everything, but it takes the official app's only slot |
| Medtrum | EasyFollow | ≈ 2 min | status with active insulin |
| AAPS, Loop, Trio | Nightscout | 1–5 min | treatments, temp basals, SMBs, devicestatus |

[53](53-more-pumps.md) §3 has every source in depth.

### Entering data, and what Sukrara can't do

- **Log in Sukrara:** carbs for a low (not in the pump); a pen dose while the pump is off or failing, as its own kind
  (not in the pump's active insulin); long-acting insulin during a pump break; a site change the pump doesn't report
  (optionally on a body map); ketones, exercise, illness, period, notes.
- **Read-only, from the pump:** meal carbs and boluses; automatic insulin of every kind; *Rapid insulin* typed by hand
  is gone while a pump is linked. Duplicates: the pump's record id with the source, and upload only what Sukrara created
  ([cgm-remote-monitor #8780](https://github.com/nightscout/cgm-remote-monitor/pull/8780)).
- **Later, with safeguards:** a live bolus fill from a local pump link (pumpX2, [28](28-insulin-pump.md) step B); site
  rotation on a body map.
- **Never:** see [The person's life](#the-persons-life). Bolus calculators are FDA class II
  ([QRX](https://www.accessdata.fda.gov/scripts/cdrh/cfdocs/cfpcd/classification.cfm?id=724)); Loop's remote bolus
  needs an OTP and assumes delivery ([LoopDocs](https://loopkit.github.io/loopdocs/nightscout/remote-commands/)).

### Real situations from a 780G export

Four 12-hour windows from a real CareLink export, anonymised (no values here), drawn as today's card and the design:

- **An evening of close boluses, a night high, the sensor lost:** close boluses share one label; no *Take insulin*
  after insulin; the lost signal is a gap and an icon on the treatment row; a follower gets it as news.
- **A new set, then insulin flow blocked twice, then highs:** each block is a red floor segment and a red pill until
  insulin flows; exactly the unexplained-high prompt's case; followers alerted.
- **A night low with sirens, then the automation asks for a fingerstick:** the carbs for the low belong in Sukrara;
  Sukrara's low alerts would ring on top of the pump's (the *Alert sources* question); the exit shows as *automation
  limited* with *Enter BG*.
- **The battery runs out, then a new set:** a battery badge in warning from the pump's first warning, hours before
  delivery stops; the red pill; the set badge resets.

A sport afternoon with the pump off for an hour showed glucose rising for a reason today's card can't show: the
reason for the bands.

### Sources (round 1)

[docs/49](49-minimed.md) ·
[780G user guide (AU)](https://www.medtronic-diabetes.com.au/sites/default/files/MiniMed-780G-System-User-Guide.pdf) ·
[780G user guide (US)](https://www.minimed.com/content/dam/documents/en-us/MiniMed-780G-system-user-guide-with-Guardian-4-sensor%20(2).pdf.coredownload.inline.pdf) ·
[SmartGuard](https://www.minimed.com/en-us/support/product-support/780g/smartguard-technology) ·
[MiniMed app home](https://www.minimed.com/en-us/support/product-support/minimed-app/minimed-app-home-screen) ·
[Omnipod 5 tech guide (UK)](https://www.omnipod.com/sites/default/files/Omnipod-5_Tech-Guide-SoC_United-Kindgom_English.pdf) ·
[Omnipod 5 SmartAdjust FAQ](https://www.omnipod.com/current-podders/resources/omnipod-5/faqs/smartadjust-technology) ·
[Tandem Mobi guide 7.10](https://assets.ctfassets.net/k5s5iz8jouwn/U5gMWtJ8OGjKmNpuegCe0/8990943748f4f0429188065acdc62095/technical-user-guide-tandem-mobi-control-iq-7-10-mmolL-en-AW1020183.pdf) ·
[Tandem Source data sharing](https://www.tandemdiabetes.com/support-center/software-and-apps/tandem-source/article/data-sharing-capability-tandem-source) ·
[Control-IQ auto bolus](https://www.makingdiabeteseasier.com/ie/products-and-support/products/all-about-the-bolus-automatic-correction-bolus) ·
[CamAPS FX manual](https://s3-eu-west-1.amazonaws.com/camdiab.user.manual/user_manual_fx_mmoll_commercial.pdf) ·
[AAPS screens](https://androidaps.readthedocs.io/en/latest/DailyLifeWithAaps/AapsScreens.html) ·
[AAPS SMB](https://androidaps.readthedocs.io/) ·
[Loop dosing strategy](https://loopkit.github.io/loopdocs/loop-3/settings/) ·
[Loop displays v3](https://loopkit.github.io/loopdocs/loop-3/displays-v3/) ·
[AAPS `enacted`](https://github.com/nightscout/AndroidAPS/issues/5249) ·
[CareLink API research #303](https://github.com/NovaLux12/carelink-api-research/issues/303) ·
[nocturne #5205](https://github.com/nightscout/nocturne/issues/5205), [#4835](https://github.com/nightscout/nocturne/issues/4835) ·
[780G active insulin time 2 h vs 3 h](https://www.elsevier.es/es-revista-endocrinologia-diabetes-nutricion-english-ed--413-articulo-active-insulin-time-setting-in-S2530018025001076) ·
[Time in tight range](https://journals.sagepub.com/doi/10.1089/dia.2023.0432) ·
[diabetesforo 780G thread](https://diabetesforo.com/en/thread/4131/?page=2) (slow microdoses on long highs, alarms day
and night, exits asking for a fingerstick) ·
[Diabetes UK forum: SmartGuard at night](https://forum.diabetes.org.uk/boards/threads/smartguard-780g-troubles.122280/) ·
[alarm fatigue and stopping AID](https://frontiersin.org/articles/10.3389/fendo.2023.1214975/full) ·
[MiniMed Mobile reviews](https://apps.apple.com/us/app/minimed-mobile-us/id1533456796?see-all=reviews&platform=iphone) ·
[Libre dual glucose–ketone sensor](https://abbott.mediaroom.com/2026-05-27-Abbott-secures-CE-Mark-for-worlds-first-dual-glucose-ketone-sensing-technology-for-people-with-diabetes) ·
design: [visual variables](https://www.axismaps.com/guide/visual-variables), [glyph-based visualization](https://diglib.eg.org/items/3b3ce9b9-20ce-4f52-89f4-9254fa350458),
[subitizing](https://journals.plos.org/plosone/article?id=10.1371%2Fjournal.pone.0074152),
[Material 3 shapes](https://developer.android.com/reference/kotlin/androidx/compose/material3/MaterialShapes),
[watch gauges](https://developer.apple.com/videos/play/wwdc2022/10051/) · rate sources and every link of the rate
window: the backup's `rate/HANDOFF.md`, condensed in [53](53-more-pumps.md) §3.

### What round 1 proposed to build (kept for the record)

Active insulin as the pump says it, with its age; the area under the curve from stored numbers with a floor line;
pump insulin read-only, automatic doses never muting; care as quiet status stacked on the sensor badge; one new
prompt (the unexplained high); logging what the pump doesn't know; a bolus live only where the source is live. Two
round-1 ideas were replaced: the quiet disc (now the shape) and the pill carrying the pump's state (now slots, pills
only for actions).
