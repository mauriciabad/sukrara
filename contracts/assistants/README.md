# Assistants: what they can do, and how a sentence is read

Why and where: [docs/69](../../docs/69-assistants.md). Nothing here is medical advice, and nothing here ever says how much insulin to take.

| File | What |
|---|---|
| [`actions.json`](actions.json) | THE list of actions. Whatever an assistant can ask or do has its name, limits and description here, never by hand somewhere else |
| `sentences/common.json` | the commands, the same in every language, and the limits. `python3 tools/assistants/gen.py` after a change writes them into both apps as code |
| `sentences/es.json`, `ca.json`, `en.json` | the words of each place of a command |
| `sentences/texts.json` | what an app says when a sentence isn't a command, or an amount deserves a second look |
| `sentences/cases/` | `commands.json`: one of each kind, with the whole answer. `known.json`: every sentence the reviewers tried, with the form it should leave. `clock.json`: every way a time of the clock is said. `exam.json`: sentences nobody makes commands for. `answers.txt`: what every sentence fills in, the same from both engines |

## How it reads

**A sentence is one of the commands from its first word to its last, or nothing is filled in** and the app says what can be said. No word is
ever skipped, dropped or given a second meaning; one that isn't in the command stops it. Free wording isn't for this: a language model will do that, if the person turns it on.

Three builds of flexible rules understood more, and each was broken within an hour: whatever understands many wordings has to throw words away, and somewhere the thrown-away word mattered ([docs/69](../../docs/69-assistants.md#in-sukrara)).

1. **Words**: small letters, no accents, a comma is a word, *"4,5"* → `4.5`, *"4:30"* → `4 h 30` (`spelling`).
2. **Commands**: every way the words can be read, all of them. Only one that cuts a number in two is dropped (*"la lenta treinta y dos unidades"* isn't 30 and two units of something). **If two are left that don't
   say the same, nobody knows, and nothing is filled in**, also when only one of them would do: *"I took my rapid twenty five minutes ago"* is a rapid without its amount, so it isn't 20, five minutes ago.
3. **The form**: what a command means over what is in it already, and whether an amount is this person's.

## How it is written

Read `common.json` and one language side by side. This is a place of `common.json`, and three of `es.json`:

```
dose-last:  [<the> | <of>] (<insulin> [, | <been>] | <insulin-of>) (<amount> [<unit>] | <counted>) {dose}
the:        la | el | los | las | mi | [la | una] dosis de
been:       han sido | fueron
unit:       unidades | uds | ud | u
```

- A **word** is itself. `[ ]` may be left out. `( | )` is one of these. `<name>` is another place, of either file; `<digits>` is a number in digits.
- `{ }` reads nothing: it notes what was said. Numbers are added (`treinta {30}` and `dos {2}` are 32), `{x60}` multiplies, `{19to27}` is a part of the day (27 = 3 at
  night), a name is what the engine looks for. `{dose}`, `{ago}` and `{clock}` close an amount or a time.

- Six names are about more than one place: `{verb}`, `{meal}` (the part of the day before it is of the treatment that was just said), `{now}` (*acabo de*), `{fix}` (*no, …*: what was misheard), `{change}` (*cambia la lenta a …*: the kind that is named) and `{remove}`. A mark (`{half}`, `{few}`, `{kind}`)
  says that the amount is to be looked at.

**A new wording is a word in a place, in the three languages, and a case.** Never code. If it makes two readings possible, leave it out. If words may mean something else, write that down as well, and it asks: that is what
`bare-hour` is for (*"I took my lantus [at] 10"*). The generator refuses a place without words and one nobody uses.

## What can be said

- **One to three treatments**, each kind once, in any order: *"18 de lenta y 4 de rápida"*, *"lenta 18, rápida 4"*, *"he comido 45 gramos y me he puesto 5 de Humalog"*. Carbs in grams or raciones (10 g).
- ***"9 unidades"*, alone or beside carbs, is rapid insulin.** The kind may be a word that wasn't heard (recognisers lose nearly every brand name), so it asks when the amount is near a long-acting dose
  of theirs or of the form, when it isn't a rapid dose of theirs, and over 15 while nothing is known of them. It is marked until both their rapid and their long-acting are known (of somebody on a pump, their rapid).
  Beside another insulin it asks. *"Una corrección de 2"* is read the same way.
- **A number alone is never an amount**: *"20"*, *"me he puesto 20"* ask. Only *"no, 9"*, over a form with one thing in it, is of that thing.
- **A kind alone has no amount**, whatever number comes next: *"me he puesto la lenta, treinta y cinco gramos"* asks how much. Only in a correction (*"no, de lenta"*) is it the amount that was there, marked.
- **When**: minutes or hours ago, or a clock time, for all of it (*"hace 20 minutos me he puesto 5 de rápida y 18 de lenta"*) or one for each (*"5 de rápida ahora y 18 de lenta hace una hora"*). One time and two
  verbs asks: nobody knows whether it is for both. A clock time is the last one that has been; without its part of the day it asks when that is more than 6 hours ago, else more than 12. A meal says its own part of the day:
  *"he cenado a las 9"*, said at 8:30 am, is 9 pm the day before (the answer has the day), and *"he cenado 60 gramos"* without a time asks at noon. Two hours of the clock over 6 hours apart ask while one of them may be of the other half of the day.
- **Now**: *ahora* and *acabo de* are an answer of their own. *"Acabo de comer 45 gramos y 6 de rápida hace media hora"* asks: now, or half an hour ago? No time said is another: the form's own time stays.
- **Corrections** begin with a *no*, *perdón*, *mejor* or *quería decir*, or name what they change (*"cambia la lenta a 20"*, *"la lenta eran 20"*), which has to be there. The same amount with the other kind takes the place of what was
  misheard, with its time: *"no, 18 de lenta"* over 18 of rapid. Another kind and another amount asks. Before a *no* may only stand *vale*, *bueno* and the like: *"y no 18 de lenta"* asks, *"y cambia la lenta a 20"* doesn't. What the form has already, said behind a *no*, is a denial, and asks.
- **Taking away**: *"quita la rápida"*, *"bórralo"* when there is one, *"bórralo todo"*, *"quita la rápida y pon 18 de lenta"*. *"No quita la rápida"* without a comma may be *don't*, so it asks.
- **More of what the form has** asks: a second dose is added by hand, or its total said with a *no*.

Left out on purpose, so they ask: *me pongo* (a habit or a plan), *la lenta son 20* (what they always take), another person's, food by its weight or its name, *15 de acción rápida* and *he corregido con 15* (sugar, more likely than insulin; with *unidades* they are insulin),
*antes de comer* (a time, but which?), a glucose value, a reason (*porque estaba alto*), a range, *".5"* (a point is easily lost), a half as *4.30*, a basal of a rapid insulin or a bolus of a long-acting one (*una basal de 10 de humalog*).

## What comes back

`TreatmentSentence.read(text, language, now, usual, before)`, in Kotlin (Android, Windows) and Swift (Mac, iPhone):

- **`treatments`**: at most one of each kind, with its amount as the treatment form rounds and limits it and its time as the form holds one: `now` when that was said, nothing when no time was. A form **sets these and leaves the rest**.
- **`odd`**, at a treatment: filled in, and to be looked at. `far`: not what they usually take (or a lot while that isn't known, which takes 3 doses, 1 of the long-acting: over 15 rapid, 20 long, 150 g; also rapid over their long dose, long over 5 times their biggest rapid) · `other_insulin`: what they take of the other one · `kind`: only the amount was
  said · `amount`: only the kind was · `half`: *4:30*, for *cuatro y media* · `few`: under 10 of carbs without *gramos*: raciones?
- **`removes`**: what the form **empties first**. **`corrects`**: it is about what the form held (`before`).
- **`unclear`**: null, it is a command. `odd`, it is one, with a mark. Anything else: nothing is filled in, and this is why. A word nobody knows is given back as the person wrote it, with all behind it.

**A sentence only ever fills in a form that the person sees and saves**; tests hold both engines to reaching nothing outside themselves. `usual` is what this person logged in the last 30 days and whether they take long-acting at all (not on a pump), and `before` what the form holds, each with its own time: give both every time.

## Cases

One a line. In `known.json` `after` is the form afterwards, or `"ask"`. A sentence may always be refused; what is filled in is never anything else, and an *ask* is at least
marked. `reads`, there and in the exam, is how many are read; fewer fails. The last set is of sentences whose file says *ask* though they say what is read: for somebody else to judge.

**The exam**: look at its counts, never at its sentences. The sentences of all sets are made up, most by language models; real voices will be worse.

**After a change**, run either engine's test with `ASSISTANTS_WRITE=1` and read what changed in `answers.txt`: it is the review.

**Another language** needs its own words and cases, and somebody who speaks it.
