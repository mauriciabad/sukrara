# Investigation 69: assistants

**What came into Sukrara is a list of whole commands instead: [contracts/assistants](../../contracts/assistants/README.md)**, and why: [docs/69](../../docs/69-assistants.md#in-sukrara). What follows is as it was in the research.

Throwaway prototypes for [docs/69](../../docs/69-assistants.md) (issue #200). Nothing here is part of Sukrara. Every sentence is made up and every
voice is synthetic: **no health data, no real person**.

```
rules/engine.py      what a person said → treatments to log, or "ask". One engine; the words are data (es, ca, en, common)
rules/score.py       python3 score.py -q ../sentences/exam.json: right / asks / wrong / logged what it must not
rules/fuzz.py        every amount from 1 to 99.5 in words and digits; every training sentence with one word lost
rules/insert.py      a random known word added everywhere in every training sentence
sentences/           the sets, each with who wrote it and whether the rules were tuned on it
dictation/           Apple's offline Spanish over every dose from 1 to 30 (macOS 27; writes sound files, plays nothing)
bridge/              a box that passes TLS to a pretend phone without a key; needs phone.key / phone.crt for k7f3.bridge.test
```

## Results, 26 December 2026

240 sentences the rules had never seen (`exam.json`): 204 with something to log, 36 that mustn't be logged without asking.

| Reader | Right (204) | Asks (204) | Wrong (204) | Logged anyway (36) |
|---|---|---|---|---|
| First quick rules, strict | 58 | 144 | 2 | 1 |
| `rules/engine.py` | 157 | 47 | 0 | 0 |
| A small language model (Claude Haiku), the 240 in one go | 202 | 2 | 0 | 1 |

The engine by language: Spanish 76 of 102, Catalan 44 of 51, English 37 of 51. As an answer to *What should I log?* 87 of 102, out of nowhere 70 of 102.

- **These are typed sentences, written by language models.** Real voices will be worse. Read them as *what is possible*, not as rates.
- Losing one word turned 13 of the training sentences from *ask* into a treatment (*I [never] took the 6 units*). No reader of text can notice that: the
  app has to say back what it logged.
- The rules give a treatment with a clock time (*a las nueve he cenado 45 gramos*) no time. A real one must use it or ask.
- Dictation, the best synthetic voice, no noise: 96 of 110 right, *N y media* came back as a clock time 10 times of 10, 4 not heard. Noise and two
  worse voices gave other plausible numbers (28 → 20, 20 → 2, 10 → 70). `results.json` holds what failed, read with the first quick rules.
- Bridge: 0.34 s on a new connection and 0.17 s on an open one with 50 ms and 30 ms each way; neither the glucose nor the token passed readable.
