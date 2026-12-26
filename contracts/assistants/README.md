# Assistants: what they can do, and how a sentence is read

Why and where: [docs/69](../../docs/69-assistants.md). Nothing here is medical advice, and nothing here ever says how much insulin to take.

| File | What |
|---|---|
| [`actions.json`](actions.json) | THE list of actions. Whatever an assistant can ask or do has its name, limits and description here, never by hand somewhere else |
| `sentences/common.json`, `es.json`, `ca.json`, `en.json` | the rules: words, phrases, tiles. `python3 tools/assistants/gen.py` after a change writes them into both apps as code |
| `sentences/texts.json` | what an app says when a sentence isn't clear |
| `sentences/cases/` | `traps.json`: what must be right, in full. `sets.json`: the sentences the rules were made with. `exam.json`: sentences nobody tunes on |

## What comes back

`TreatmentSentence.read(text, language, now, usual, before)`, in Kotlin (Android, Windows) and Swift (Mac, iPhone):

- **`treatments`**: what was understood, at most one of each kind, with its amount as the treatment form rounds and limits it and its time as the form
  holds one. A form **sets these and leaves the rest**.
- **`removes`**: what the form **empties first**. *"No, 18 de lenta"* over 18 of rapid sets the long-acting and takes the rapid away.
- **`corrects`**: it is about what the form already held (`before`).
- **`unclear`**: why the sentence isn't clear as a whole, with the person's own words. **Only without it may a sentence ever be logged that nobody
  has seen in a form.** With it, what was understood still fills in the form, except for a question, a *no* and a correction nobody can place:
  those change nothing.

`usual` is what this person logged in the last 30 days. It marks an amount that isn't theirs, and asks when *"9 unidades"* is their usual long dose.

## How it reads

1. **Plain text**: lower case, no accents, *"4,5"* → `4.5`.
2. **Numbers**: *"cuarenta y cinco"* → `#45`, *"cuatro y media"* and what a recogniser makes of it, *"4:30"*, → `#4.5`.
3. **Phrases and words** become one letter each (`letters`): `T` took, `N` a number, `R` rapid, `L` long, `C` carbs, `&` and, `?` nobody knows. What
   says nothing (*"pues mira"*, *"tengo 230 de azúcar"*) is left out. *"Me he puesto 9 y 16 de lenta"* → `xTN&NoL`.
4. **Corrections within the sentence** (`edits`): *"10, no, perdón, 12"* → 12.
5. **Tiles** cover the letters from end to end: `NoL` is an amount of long-acting insulin, `(?<=[TP])N` a number right after *took*, so rapid. The way
   that leaves the fewest letters uncovered wins. A letter no tile covers, or two best ways that differ: **unclear, never a guess**.
6. **Vetoes** look at the whole: a question, a *no*, a plan, the weight of food.

So a new wording is a word, a phrase or a tile in the data, and a case. Never code, and never an exception for one sentence.

## Decided

- **A number without a kind** is rapid insulin with *units* or after *me he puesto*; after eating, or alone, it is asked about.
- **Grams of a food are its weight**, not carbs, so *"100 gramos de pasta"* asks. Grams of sugar or glucose are carbs. A *ración* is 10 g.
- **A clock time without *de la noche*** is the last one that has been, and asks if that is more than 6 hours ago. *Hace…* goes back 12 hours at most.
- **The same amount of the other insulin** in the form, said again without a *no*: may be a correction or a second injection, so it says so.
- **A correction is taken whole or not at all.**

## Cases

One a line. `l` language, `t` what the recogniser wrote, `e` the treatments: kind, amount, and the time if one was said (`-20` minutes ago,
`"21:00"` today, with the date when it is another day); `"ask"` = not clear as a whole. `now`, `usual`, `before`: what `read` is given. In
`traps.json` `e` is what the form is filled in with, clear or not, and `why`, `words`, `odd`, `removes` say the rest.

**The exam**: a treatment in it may be asked about, never logged as another, and an *ask* never logged. `reads` is how many were right when last
measured; fewer fails. Don't fix one of its sentences: add another of its kind to `traps.json`. The sentences are made up, most by language models;
real voices will be worse.

**Another language** needs its own words, phrases and cases, and somebody who speaks it.
