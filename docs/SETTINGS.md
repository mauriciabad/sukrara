# Settings rules

How every settings page must be: Android, Mac, setup steps, a widget's own settings, and the dialogs they open. The
owner has corrected each of these more than once. Read this before drawing or changing one; where a page belongs is in
[35](35-settings-organisation.md), a place's own value in [38](38-place-overrides.md).

## 1. Settings teach the app

Many people learn what Sukrara does by looking through its settings, at their own pace. So every item has a short
description that says what the thing is, not only its value, and a picture where it changes something visible. A link to
another page (*See also*) says what is there. What needs more than a row is a guide, in *Settings › Guides*.

- **Good:** *Like an alarm*: "Rings at alarm volume and opens over the lock screen".
- **Bad:** *Time counted*: "30 min". Counted for what?

## 2. Nothing is hidden

What can't be used now stays in its place, greyed, and says what it needs and where to get it: no pump, no pen, no NFC,
no root, following someone, another setting off. Its page still opens. Only passing things come and go: a fix while its
problem lasts, a suggestion until it's answered.

- **Good:** *No recent treatment*, greyed: "Needs the last treatment on".
- **Bad:** without NFC, *Insulin pens* isn't in Settings at all, so nobody learns it exists.

**Nothing is greyed without its reason** (the owner, 2026-12-16), also a *Save* that can't be pressed yet. The reason is
written once, and a tap on any greyed thing says it:

| Greyed | The reason is written |
|---|---|
| One row, for a reason of its own | On the row, under the description, not dimmed |
| A whole group | Once, under the group's title |
| All below a main switch, a parent or *Choose pump* | Nowhere: the row above is the reason |
| A main switch | Under it |
| A button | Under the field that is wrong, if one is; else only on the tap |

- Two reasons: the outer one, never both. The description and the stored value stay.
- **A tap** on a row that leads to a page opens it, but for the two whose page would have nothing to show: *Infusion set* without
  a pump, and *My infusion sets* for a follower (the list is on the wearer's phone). On anything else it says the reason: Android, a snackbar (a toast over a
  dialog or sheet, which would hide it); Mac, a small popover, and the help tag on hover. When it is fixed on another page,
  one button goes there (*Choose pump*); it never changes a setting itself. Only root opens its page at once: many people
  don't know the word, and the page says what it is (`GreyedFix(atOnce = true)`, `rootNeeds`).
- **Words:** what it needs, one line, no full stop, no "unavailable": *Needs an insulin pump*, *Only on an Android phone*,
  *Type a name*, *Nothing to reset*.
- **TalkBack and VoiceOver** read it on every greyed thing, also where it isn't written.
- **Code:** Android rows have no `enabled`: `greyed = greyedUnless(on, "Needs …")`, `SettingsGroup(greyed = …)` (written once)
  or `greyedAbove = …` (the switch above), `GreyedBelow(…) { }` for a whole part, `Greyable(…) { usable -> Button(enabled = usable) }`
  for the rest (`rows/Greyed.kt`). Mac: `.greyed(.unless(on, "Needs …"))`, never `.disabled` (`Greyed.swift`). *(check `greyed`)*

Android's own Settings write the reason in the summary
(["Unavailable because NFC is turned off"](https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/main/res/values/strings.xml))
and answer a tap only on a row
[an administrator greyed](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SettingsLib/src/com/android/settingslib/RestrictedPreferenceHelper.java);
here every greyed thing does. A snackbar and not a toast, because it can
[carry the way to the fix](https://developer.android.com/guide/topics/ui/notifiers/toasts).

## 3. Previews are real

A preview is drawn by the code that draws the real thing (`GlucoseCard`, `PumpPreview`, the widget, the status bar
text), never by a lookalike. A card shows **example data**, marked as an example and chosen so every option is seen, and
one tap shows **the person's own**. One shared component does this everywhere (Android `SettingsPreview` over `ExampleCard`). Choices of a look each show their look.

- **Good:** *How the arrow looks*: each choice turns its own arrow, drawn by the renderer.
- **Good:** *Status bar*: the phone's top, its words, colours and icons from the code the chip and the status bar use.

## 4. Switches

- **A page's or a group's on / off** is the main switch: `MainSwitchRow`, first; on the Mac, the section's first toggle.
  Off, the rest is greyed, never gone. A switch with one row under it stays a plain `SwitchRow`.
- ***Same as your pump*, *Automatic*** are parents, not one more choice: a main switch above the choices. On, the
  choices are greyed, the one in use stays ticked and *Recommended* still shows. Off, they start from that one.
  A place's single value keeps *Same as the app* as its first choice ([38](38-place-overrides.md)).
- **One of several** on the Mac: radio buttons before their choice and centred on it, as a Mac has them, never at the right
  edge (`RadioChoice`, and `PictureChoice` over it).
- **Good:** *Last treatment*: main switch on top; off, how long each shows is greyed with its value in place.
- **Bad:** *As on the pump*, listed as a fourth arrow style, and only when there is a pump.

## 5. One page per thing, several doors

A setting lives on one page; other pages have a row that opens it, with the page's own title. A dialog or a sheet shows
its inputs directly and never opens another one. A number in a text that nobody can change is a missing setting, unless
it is a fact of someone else's ("CareLink keeps 90 days").

**What a page is about comes first, its state of the moment second** (the owner, 2026-12-17). The top of Infusion set, Sensor
and Insulin pump is one component (`WornHeader`): its drawing, what it is in large, below and smaller its state with its
own icon in its own colour, smallest a date or the data's age, then the page's one button. A state is never the headline,
and never only coloured text. A pump state's background (its tile, line and shading) is only for the graph and for pages
about the graph's parts: *Pump status line*, *Graph and metrics*.

- **Good:** *Nightscout site*: address, token and *Test* in one dialog.
- **Bad:** *New reminder*: its day and its time each open one more dialog. *Last treatment*: "shows for 4 h".

## 6. Icons

A service, an app or a device has its brand icon (`ServiceIcon`, `SourceIcon`); a thing on the card has the card's own
icon; nothing has an unrelated one, better none. One thing has one icon on every page, and no icon repeats on a page.

- **Good:** *Share with apps*: LibreView, Tidepool and Nightscout, each with its own.
- **Bad:** *Share with apps* has a cloud for every service. The sensor has a sensor, some sliders and a calendar, depending on the page.

## 7. Words

[`GLOSSARY.md`](../GLOSSARY.md) has the nouns and the verbs. A button says what the tap will do: verb first, one to three
words, no *now*, no past tense. A title is a name, not a question. No label that needs its neighbour to make sense
(*Full at*, *Both*). A name says what the setting does, not the case it came from. An intro that only repeats the title, or
lists the rows under it, goes.

**An icon that says the verb isn't repeated in words:** *+ Reminder*, not *+ Add reminder*; an open icon and *Garmin
Connect*, not *Open Garmin Connect*. The noun always stays. The verb stays too when:

- there is no icon beside it (a dialog's button, most Mac buttons);
- the verb is all there is to say (*Share*): then the icon can go. *Save* and *Cancel* never have one;
- it removes or ends something (*Forget*, *Delete*, *Sign out*);
- the screen is still empty and this is its first step;
- TalkBack or VoiceOver reads it: the spoken label is always the whole action, *Add reminder*.

**A sheet's buttons** (`SheetActions`): *Cancel* and *Save* are words only, the same size, side by side under what they
save; what only shows something has *Done*. *Delete* is never beside them: it is a bin by the title (`SheetTitle`), spoken
whole (*Delete reminder*), with *Undo* after it.

This is the owner's choice (2026-12-16); the platforms are split. Apple
[prefers a known symbol to text](https://developer.apple.com/design/human-interface-guidelines/toolbars) and wants no
*Back* or *Close* in words; Android's own Settings writes
[*Add network*](https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/main/src/com/android/settings/wifi/AddWifiNetworkPreference.java)
beside a +. Few icons are [understood without a word](https://www.nngroup.com/articles/icon-usability/), hence the noun.

## 8. Before the owner sees it

Someone who didn't draw the page checks its pictures, in English and Spanish, light and dark, and every page, dialog and
list it opens. Each *no* is fixed first.

1. Does each item say what it is? Does anything confuse read alone?
2. Is everything there, greyed, without a pump, pens, NFC, root, a sensor, and as a follower? Does each greyed thing say
   why, once on the page and again when tapped?
3. Is each preview the real renderer, with example and own data?
4. Main switch for the page or group, parents above their choices, *Recommended* still visible?
5. No dialog from a dialog, no fixed number in a text, the same title on the row and its page?
6. Brand icons, the card's icons, one per thing, none unrelated?
7. Glossary words, button rules, no verb the icon already says, in both languages?
8. Only shared components, and today's Material 3 / macOS inputs?
