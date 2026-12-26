# Assistants: what they can do, and how a sentence is read

Why and where: [docs/69](../../docs/69-assistants.md). Nothing here is medical advice, and nothing here ever says how much insulin to take.

| File | What |
|---|---|
| [`actions.json`](actions.json) | THE list of actions. Whatever an assistant can ask or do has its name, limits and description here, never by hand somewhere else |
| `sentences/common.json` | the grammar, in words: which words make an amount (`pairs`), which sentences are clear (`told`), which correct (`fixes`). `python3 tools/assistants/gen.py` after a change writes it into both apps as code |
| `sentences/es.json`, `ca.json`, `en.json` | a language's words, numbers and phrases |
| `sentences/texts.json` | what an app says when a sentence isn't clear |
| `sentences/cases/` | `traps.json`: what must be right, in full. `sets.json`: the sentences the rules were made with. `review.json`: an independent reviewer's 2,090, and what the form holds after each. `exam.json`: sentences nobody tunes on. `answers.txt`: the whole answer to every one of them, the same from both engines |

## What comes back

`TreatmentSentence.read(text, language, now, usual, before)`, in Kotlin (Android, Windows) and Swift (Mac, iPhone):

- **`treatments`**: what was understood, at most one of each kind, with its amount as the treatment form rounds and limits it and its time as the form
  holds one. A form **sets these and leaves the rest**.
- **`removes`**: what the form **empties first**. *"No, 18 de lenta"* over 18 of rapid sets the long-acting and takes the rapid away.
- **`corrects`**: it is about what the form already held (`before`).
- **`unclear`**: why the sentence isn't clear as a whole, with the person's own words. With it, the amounts that name their kind still fill in the
  form, except for a question, a *no*, *instead of*, and a correction nobody can place: those change nothing. **Clear or not, a sentence only ever fills in
  a form that the person sees and saves**; tests hold both engines to reaching nothing outside themselves. (*"Perdón, 9 de rápida"* over an empty form has nothing to correct, so it is filled in, and says so.)

`usual` is what this person logged in the last 30 days. It marks an amount that isn't theirs, and asks when *"9 unidades"* is their usual long dose.

## How it reads

**A sentence is clear only when the whole of it has a shape that is listed.** Not when *no word is left over*: that was tried first, and two reviewers found 192 sentences that came out clear and
wrong. Closed grammars for commands ([hassil](https://github.com/OHF-Voice/hassil), [Rhino](https://picovoice.ai/docs/tips/syntax-cheat-sheet/)) match a whole
sentence too; where [Duckling](https://github.com/facebook/duckling) ranks several readings, this one asks.

1. **Plain text**: lower case, no accents, *"4,5"* → `4.5`; numbers in words, *"cuatro y media"* and what a recogniser makes of it, *"4:30"*, → `4.50`.
2. **Phrases and words** become one letter each (`letters`): *"Me he puesto 9 y 16 de lenta"* → `xTN&NoL`. Only `filler` and `skip` say nothing and are left
   out. **Whatever holds a number (`aside`: a glucose, an age), adds (`more`) or names something else (`other`) keeps its letter.**
3. **Pairs**: each amount goes with its kind the cheapest way (`pairs`; an amount or a kind that stays alone costs 10). *"18 lenta 4 rápida"* has one
   cheapest way. *"6 unidades lantus 18 unidades"* has two, so nobody knows, and it asks. No pair looks at its neighbours to rule a reading out.
4. **Told**: what is left, `Tn&j`, has to be `told` from end to end: parts with a verb or without, each with its amounts and its times.
5. **Fixes**: over a form it may be one of `fixes` instead: *no, 9 · no, 18 de lenta · eran 20, no 18 · cambia la lenta a 20 · no, de lenta · quita la rápida (y pon …)*. Each says
   what goes away, by its name, its amount, or because nothing else is there.
6. **Anything else is unclear**: `vetoes` say why, and only the amounts that name their kind are filled in.

So a new wording is a word, a phrase or a shape in the data, and a case. Never code, and never an exception for one sentence.

## Decided

- **A number without a kind** is rapid insulin only in a clear sentence: with *units*, or right behind *me he puesto*. It asks when it isn't a rapid dose of theirs, when it is about their usual
  long one (unless they take that much rapid more often), when the form's long-acting has that amount, and before going to bed. In a correction it is of the insulin the form has.
- **A number without its kind and an insulin without its number** in one sentence: no insulin is filled in. So never one for the other.
- **A word nobody knows** makes a sentence unclear, wherever it stands. A food that isn't in the list does too: the lists are long, and may grow.
- **Grams of a food are its weight**, not carbs, so *"100 gramos de pasta"* asks. Grams of sugar or glucose are carbs, of protein or fat never. A *ración* is 10 g.
- **A comma** before a kind begins a new item (*"6, lenta 18"*), and so does an article (*"6 la lenta 18"*); behind one it proves nothing (*"6 lantus, 18"* asks).
- **Times**: one for a verb and its amounts, or one for each. *"6 a las 2 y 18 de lenta"* asks. A clock time is the last one that has been. If it doesn't say which half of the day, it asks
  when that is more than 6 hours ago; else, and with *hace…*, more than 12.
- **The same amount of the other insulin** in the form, said again without a *no*: may be a correction or a second injection, so it says so.
- **A correction is taken whole or not at all.** *"No era lenta"* without a comma may mean either, so it asks; *"no, era lenta"* doesn't. *"Perdón, 4 de rápida"*
  may be one that was forgotten, so it only replaces the same amount. *"Otras 5"*, *"y 5"* and *"2 de corrección"* over a rapid dose ask too.
- **Two people**: *"el niño ha comido 45 gramos y le he puesto 4"* is about one, and clear; *"… y me he puesto 4"* asks.
- **What one recogniser always gets wrong** (Apple writes *m'he posat* as *mai he posat*) is put right where that recogniser is called, not here: here *mai* is never.

## Cases

One a line. `l` language, `t` what the recogniser wrote, `e` the treatments: kind, amount, and the time if one was said (`-20` minutes ago,
`"21:00"` today, with the date when it is another day); `"ask"` = not clear as a whole. `now`, `usual`, `before`: what `read` is given. In
`traps.json` `e` is what the form is filled in with, clear or not, and `why`, `words`, `odd`, `removes` say the rest. In `review.json` `after` is what the form holds
afterwards: that is what counts.

**The exam**: a treatment in it may be asked about, never logged as another, and an *ask* never logged. `reads` is how many were right when last
measured; fewer fails. Don't fix one of its sentences: add another of its kind to `traps.json`. The sentences are made up, most by language models;
real voices will be worse.

**After a change of the rules**, run either engine's test with `ASSISTANTS_WRITE=1` and read what changed in `answers.txt`: it is the review.

**Another language** needs its own words, phrases and cases, and somebody who speaks it.
