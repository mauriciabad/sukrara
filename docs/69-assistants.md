# 69 · Assistants: asking and logging by voice, and from AI chats

Issues #200, #201. Checked 2026-12-26: makers' docs, SDKs and source, forums, and small tests on a Mac with made-up sentences and
synthetic voices. **Nothing was tried on a phone, a speaker or with a real account.** What is being built since: #200; what is in the app: [In Sukrara](#in-sukrara). The meal log and dose advice
are out of scope. Reviewed by an agent that had no part in it.

**Marks:** **C** read in the docs or the source · **M** measured here · **R** reported by someone · **?** unknown.
Sources, with their links: [evidence/69-assistants](evidence/69-assistants). Tests: [investigations/200-assistants](../investigations/200-assistants).

## In half a page

- ***"18 de lenta y 4 de rápida"* in one breath works today in Spain through no phone's assistant.** Gemini takes only the apps Google
  picks. The iPhone in the EU still has the old Siri, which can't take two numbers in a phrase.
- **It can work inside Sukrara**: a microphone where treatments are added. The phone turns speech into words, Sukrara understands them. It needs no
  company's approval and no server.
- **Plain rules on the device understand most of it, in Spanish, Catalan and English.** Of 204 new sentences they read 157 right, asked about the
  rest and **logged nothing wrong**. The original note's sentences work, typos included, but for *"me pongo 10 unidades, guárdalo"*: it asks. A small language model read 202: an option for free conversation, not a need. What came into Sukrara is stricter and reads less: [whole commands](#in-sukrara).
- **No server is needed for most of it.** Assistants on the phone or computer ask the app itself. Only Alexa, and ChatGPT and Claude
  on a phone, need an address on the internet.
- **One list of actions and one place that answers** serve all of them, so what they can do and say can't drift apart.
- **People ask far more than they log.** Among the reasons they gave up: an old value said as if it were new (**R**). Asking comes first, always with its age.
- **Something nobody asked for**: a phone can speak an alert on a Google, Cast or Sonos speaker over the home Wi-Fi by itself (**C**, untried).

Sugar Sense ([docs/46](46-sugar-sense.md)) has Siri, Alexa, AI chats and Home Assistant. All of them only read, and all but Siri go through its server.

## What works in Spain today

| | Asking | Logging | What it needs | |
|---|---|---|---|---|
| **ChatGPT, Claude on a computer** | yes | yes | a small server inside the Mac app, for that Mac only | **now** |
| **Spotlight on the Mac** | yes | typed: *18 lenta 4 rapida* | the app's actions, declared to Apple (*App Intents*). Siri there only through a shortcut the person names | **now** |
| **Sukrara's own microphone** | yes | **yes, one breath**, also over the lock screen (**M**, on an emulator) | the microphone permission, and the phone's speech recogniser ([below](#who-hears-it)) | **built** on Android and the Mac ([In Sukrara](#in-sukrara)) |
| **Siri on the iPhone** | fixed phrases with *Sukrara* in them, also locked; the Watch with our watch app | two turns: *"¿Qué apunto?"*. It forgets between requests, so a correction needs a phrase of its own | the same App Intents | with the iPhone app |
| **Gemini on Android** | not yet. Two untried ways round: *"Pon mi glucosa en Sukrara"* in the car, *"Abre Glucosa"*, an icon that speaks | not yet; one action would take both amounts | Google's admission. Our side is ready to be built (*AppFunctions*) | **prepare** |
| **Pebble** | by dictation in our watch app | a press saves | our watch app's first release | after it |
| **ChatGPT, Claude on the phone, by voice** | Spanish; Claude lists Catalan too, and people report it asks for a tap even to read | a tap on the screen each time | an https address | Q4 |
| **Home Assistant** | Spanish and Catalan, offline too | if the wearer allows it | an integration of ours: a follower like any other | later |
| **Alexa** | Spanish, not Catalan | possible; Amazon decides on health in Europe | a small service of ours. One that can't read the glucose [may be possible](#a-way-in-from-the-internet). Without any: a private skill on the person's own Nightscout site, about 15 steps, asking only | Q4 |
| **Google's speakers** | no way in found since 2023 | no | | no |
| **Garmin** | apps get the microphone since October: sound, not words | same | the phone's recogniser | later |
| **Windows** | a key combination says it | a box that takes a sentence, with Windows' own dictation | | with the Windows app |

Small and useful with the microphone: a **link** that opens Sukrara with the sentence filled in and never saves by itself (`say?text=…`, for Raycast, PowerToys and the like),
and an **answer inside Sukrara's own notification**, typed or dictated, on Wear OS and Pebble too.

### What would change it

- **Android 18, by 1 August 2027**: in the EU Google must open AppFunctions to other companies' assistants, which may need certification (**C**,
  [European Commission](https://digital-markets-act.ec.europa.eu/businesses-portal/interoperability/alphabet-specification-proceedings-interoperability-ai-services_en)).
  ChatGPT or Claude could then ask Sukrara on the phone, if they build it. It doesn't make Gemini admit us.
- **Gemini**: "currently limited to selected production-ready apps in supported categories"
  (**C**, [Android, November](https://developer.android.com/blog/posts/android-intelligence-system-in-app-agents-ads)). Health isn't among the published ones, but the application form has *Healthcare*, and the page recommends this way for
  "end-to-end encryption or sensitive local device data".
- **Siri AI**: in the EU on the Mac and Vision Pro only, no date for the iPhone (**C**,
  [Apple, December](https://www.apple.com/newsroom/2026/12/apple-expands-siri-ai-to-be-even-more-helpful-with-27-3-software-updates/)).
  Free wording for an app like ours is a developer preview: Apple offers no health or logging category.

## How it understands a sentence

240 new made-up sentences: 204 with something to log, and 36 that mustn't be logged without asking (questions, plans, *"no me he puesto…"*) (**M**).

| Reader | Right (204) | Asks (204) | Wrong (204) | Logged anyway (36) |
|---|---|---|---|---|
| Rules, 400 lines and the words as data | 157 | 47 | **0** | **0** |
| A small language model | 202 | 2 | 0 | 1 |

They were typed, and written by a language model: real voices will be worse. As an answer to *"¿Qué apunto?"* the rules read 87 of 102, out of nowhere 70 of 102. Catalan: 44 of 51.

- **Food isn't carbs**: *"100 gramos de pasta"* was the model's one mistake: it logged 100 g of carbs. The rules ask.
- **Speech recognition has traps of its own** (**M**, Apple's offline Spanish, synthetic voices): *"cuatro y media"* came back as **4:30**, 10 times of 10.
  With noise 28 became 20 and 10 became 70. A number said alone was heard worst: 63 of 90. Android's: [measured on an emulator](evidence/69-assistants/google-android.md#the-microphone-on-android-measured).
- **A lost word can't be noticed**: without *never*, *"I never took the 6 units"* is a dose. That is why everything logged is said back.
- **The kind matters more than the number**: any amount of rapid insulin quiets the highs for the same 60 minutes. Rapid taken instead of long is also the usual mix-up with the pens
  themselves: 77.5 % of an estimated 5,636 US emergency visits a year (**C**, [study](https://pubmed.ncbi.nlm.nih.gov/33625786/)).

**So, whichever way the words arrive:**

1. **Commands on the device**: free, offline, the same on every platform. The research's rules became a list of whole sentences ([why](#in-sukrara)). *"9 unidades"* is rapid, unless 9 is about this person's usual long dose.
2. **A language model, if the person turned it on**, for what isn't a command (*"5 y luego 3 más"*) and for a real conversation (*"¿y ayer?"*). The commands do take *"ay perdón, eran 9 unidades"*.
3. **The form**, always: a sentence only fills it in, and the person saves. When neither is sure it stays as it was and says what can be said. Never a guess.

**Which model.** An open-source app that runs on the person's own device may use their own ChatGPT plan, with our actions, no key and no server
(**C**, preview, [OpenAI](https://developers.openai.com/siwc/token-sharing-open-source)). It counts against that plan's limits, takes no audio, and its examples are laptops: phones are neither allowed nor excluded.
OpenAI also wants a person's review in sensitive areas, medicine included ([policy](https://openai.com/policies/usage-policies/)): our notice and *Undo* have to be that. Else, the person's own API key.
Google's model on the phone: as we read its [terms](https://developers.google.com/ml-kit/genai-terms), no, for its medical clause and because children wear sensors. Apple's has no Catalan.

### Who hears it

Android's recogniser is "likely to stream audio to remote servers" (**C**, [docs](https://developer.android.com/reference/android/speech/SpeechRecognizer)). An on-device one exists, but the
next Android replaces it with *prefer offline*. A phone without Google, such as GrapheneOS, has none: there Sukrara would have to bring its own. So the microphone's page says who hears the voice, and prefers offline.
**Catalan**: Apple has dictation for it; on Android only Google's online recogniser understood it, the one on the device doesn't have it (**M**, [on an emulator](evidence/69-assistants/google-android.md#the-microphone-on-android-measured)). Sukrara's own texts are in English and Spanish, so a Catalan sentence would be answered in Spanish until they exist in Catalan.

## Without a server

| Way | Who can read the glucose besides the assistant's company | What we'd run | |
|---|---|---|---|
| **The app answers on the device** (AppFunctions, App Intents, our microphone, the Mac's small server) | nobody | nothing | **the base** |
| **Sukrara calls the model**, not the other way round | nobody | nothing | **prototype** |
| **Home Assistant** as a follower; for people who have it, it also opens Claude and ChatGPT | nobody | nothing | later |
| **A blind box** that passes encrypted bytes to the phone, which answers | nobody. It sees who asks and when | a small machine, for years | Q4 |
| **A bridge that keeps nothing**: the follower's key travels in the chat's token | our code, while it answers | a small service | Q4. For Alexa there may be a [better one](#a-way-in-from-the-internet) |
| The person's **Nightscout site** with other people's connectors | their host | nothing | works today |

- The blind box was tried on this Mac (**M**): a very small program, 0.34 s with pretended distances. It saw neither the glucose nor the key. A real phone, asleep, wasn't tried.
- The privacy page says *"No account, no server"*. The bridge, and probably the box too, would make the project responsible for health data under the GDPR
  ([evidence](evidence/69-assistants/ai-chats-no-server.md)).
- The phone already answers followers' requests over Nostr. One more kind, *ask* → a finished sentence, would serve what doesn't run our code: Home Assistant, or a bridge.

## A way in from the internet

**Nothing of this is built, running or decided.** Sukrara has no such service, and no glucose goes to Alexa, ChatGPT or Claude this way. It is research for Q4.

If the recommended option were built, for people who turn it on, and only when they ask:

| Who | Would get |
|---|---|
| **Amazon, OpenAI or Anthropic**, whichever the person asks | the question **and the glucose** in the answer. No design avoids that |
| **Our service, and the company that hosts it** | who asks (a random key, no name) and when; from Alexa also the question; with a ready-made box also the phone's network address. **Not the glucose**, unless somebody cheats: how that could be, and be noticed, is below |
| **The Nostr relays**, and whoever listens on them | that an encrypted message passed between two random keys, when and how large |
| Whoever is in the room | the answer of an Echo: anybody can ask it |

Tried on this Mac on 2026-12-26 with made-up data, then attacked by an agent with no part in it. **No real Echo, chat or sleeping phone was tried.** Details, sources and drawings: [evidence](evidence/69-assistants/proxy.md).

**A proxy that takes *encrypted* requests can't exist here**: Alexa, ChatGPT and Claude encrypt nothing beyond the https connection itself. Services that offer Nostr over plain web requests do exist, and all want an
event the caller has already encrypted (**C**). So what counts is **where the https message is decrypted**, because whoever stands there reads it. **The elegant way is one idea for both: the phone answers, and what stands on the internet only carries.**

**Alexa: the phone answers Amazon itself.** While a skill thinks, Amazon lets it send speech to *Amazon's* address (**C**). A small service of ours, the **messenger**, passes the question on, encrypted; the phone says the answer straight to Amazon.

```
Echo ► Amazon ──question──► messenger ──encrypted, over Nostr──► phone
          ▲                     ▲──────────── "done" ───────────────┤
          └────────── "123, steady, 1 minute ago" ──────────────────┘
```

- The messenger never gets the glucose or a key. It knows which link asked, when and what. 0.25 to 0.55 s here, with a pretend Amazon (**M**).
- The phone answers only questions Amazon signed, from this person's Amazon account. For that it must learn the account from Amazon, not from the messenger: possible in Amazon's documents, untried from a phone.
- **Unproven, and it decides**: that an Echo speaks what another machine sent, also on Alexa+. Nobody was found doing it.
- Logging would show the messenger the amounts, since they are in the question. Asking first. Anybody in the room can ask.

**ChatGPT and Claude: the message is decrypted on the phone**, behind a **blind box** that passes on bytes it can't read.

- Others do it by now: [Android Remote Control MCP](https://github.com/danielealbano/android-remote-control-mcp) answers both chats from a phone through a box of its own that anybody can host, [SNIF](https://github.com/vesvault/snif) is an open protocol for the same (**C**).
- The bytes can travel in Nostr events too (**M**, 0.54 s, then 0.21 s). It works, but not better enough to write our own before trying those.
- Its owner could cheat with a second certificate for the same name: listen to the chat, even answer it falsely. All certificates are in public lists, so the phone can notice it, not prevent it.
- Boxes can be chosen like relays, but the address belongs to the box: if it closes, the person pastes a new one.

| | Messenger (Alexa) | Blind box (chats) | A bridge that keeps nothing |
|---|---|---|---|
| Reads the glucose, besides the assistant's company | nobody, once the phone knows the account from Amazon | nobody, unless it cheats, which shows | we and our host, while it answers |
| If everything it has leaks | who asked, when and what | which address, when | everybody's glucose |
| Phone off · a wearer's iPhone | says so · not yet | *can't reach* · not yet | last value with its age · **yes** |
| Steps for a person | about 3 (estimate), from Sukrara | 7 to 8, in the chat's web page | the same as the box |
| For us | about 400 lines, $5 a month | about 400 lines, or a ready one to look after; €5 to 6 a month | 900 to 1,300 lines, a fourth reader of our protocol, $5 a month |

**The law**: that someone asks a glucose app probably counts as health data already. So all three bring the same kinds of duties, with far less at risk where no value passes (our reading, no advice). *No server* ends anyway with the push relay decided for iPhones ([docs/59](59-ios-plan.md)).

**Q4, for the owner: may something of ours stand on the internet, if it can't read the glucose?**

| | Option | |
|---|---|---|
| **A** | **Yes, only what can't read, only for asking, each half after its proof: Alexa's messenger first, then a blind box that exists** | **Recommended**: it keeps the promise by how it is built, not by our word. If the phone doesn't wake in time, both fall and C or D remain; if only the Echo refuses, the box remains |
| B | Only other people's boxes: Tailscale inside Sukrara, or SNIF's public one. Chats only, no Alexa | Nothing for us to run. Tailscale: an account, two switches on its site and 40 MB more app. SNIF's box is for experiments |
| C | The bridge that keeps nothing | Works with the phone off and for iPhone wearers, but it can read, and people must believe that it doesn't |
| D | Nothing until 2027, when Google must open Android to other assistants | No work; no Alexa, and no date from the chats |

**To prove first**, in this order: a phone asleep all night answers within 5 s (no account needed) · an Echo speaks what a Mac sent, also on Alexa+ · the phone links the skill by itself · Amazon would publish it in Spain · the chats reach a phone. All but the first need accounts, so the owner's word.
**To think through**: a follower's phone or a Mac could answer too, whichever is awake. That would help with *phone off* and iPhone wearers, with no reader of ours.

## One list, one door

Most of it exists: the [spoken sentence](../contracts/graph/spoken), and the way a treatment comes from a Garmin watch, with its checks, *Already logged by your pen?*, undo and mute
([payload](../contracts/watchface/payload/README.md)).

| Piece | Shared | By hand |
|---|---|---|
| **The list** (`contracts/assistants/`): *glucose now, a period, last treatments, log, correct the last, undo, mute, unmute*, with limits, descriptions, answers in mg/dL and mmol/L, and cases | generates or checks everything below | – |
| **The door**: an action in, an answer and what is stored out | once in Kotlin (Android, Windows, iPhone), once in Swift (Mac), the same cases | about 400 lines each |
| **The rules**: words and patterns as data, in Spanish, Catalan and English | one small engine in each of the two | 400 lines, twice; about 90 lines of words per language |
| Gemini, Siri, the chats, Pebble's plugin, Home Assistant | names, descriptions, phrases, limits | a thin layer each, 100 to 500 lines |

Assistants that send **words** (our microphone, Siri's answer, Pebble, a link) go through the rules; those that send **fields** (Gemini, ChatGPT, Claude) skip them. Both meet the same checks. Sizes are estimates.

## Rules for every assistant

From what people report and what went wrong elsewhere ([evidence](evidence/69-assistants/people-safety.md)):

1. **Asking and logging are two switches**, off until turned on. Each says who hears it.
2. **The answer says the range and the age**, and whose glucose it is when it isn't your own. Once Sukrara itself shows no value, an assistant gets an error *without a number*: models misreported unusable data 45 % of the time when the tool said *ok*, 0 % when it said *error* (**C**, [study](https://arxiv.org/abs/2609.14758)).
3. **No dose, no ratio, no "take insulin", as Sukrara is today.** The owner may want dose advice one day; it would come with its own decision, for what follows here. The spoken sentence says *Ponte insulina* when high: assistants get it without that part. EU guidance counts software that recommends insulin doses as a medical device (**C**, MDCG 2019-11).
4. **Save each thing as it is said**, then say back whose it is, the kind, the amount and what goes quiet: *"Guardado: 9 de rápida. Altas en silencio hasta las 15:32"*.
5. **When it quiets alerts is the person's choice** (Q2).
6. **Ask only when it doesn't fit this person**: far over their usual, or the amount of their other insulin. Unanswered, it stays in the list as *to check*, quiets nothing and goes nowhere else until someone keeps, changes or deletes it. That is a new state, to be designed.
7. **"Saved" only when the wearer's phone has it.** If it is off: *"Enviado. El móvil de Anna aún no lo tiene. No lo repitas"*. One request, one treatment, also when it is sent twice.
8. **The next sentence corrects, *undo* takes back**, only what that assistant wrote. The phone shows a silent notice: *9u rapid, by voice · Undo*.
9. **Mutes always end**, and never *all* from a speaker or a chat.

## In what order

S: days · M: one to two weeks · L: more. Estimates, for one agent.

| | What | Why there | |
|---|---|---|---|
| **1** | The list and the door, asking first | everything stands on it | M |
| **2** | **The Mac: ChatGPT, Claude and Spotlight, asking only** | the assistants named in #200, soonest, and nothing there can silence an alert | S |
| | meanwhile: real voices, on a phone (proof 1) | decides logging without the form | S |
| **3** | **The microphone**: first it fills in the treatment form and *Save* stays a press, then logging and correcting without the form | the wish itself, in one breath. A form that is filled in can't log anything wrong by itself | M |
| **4** | Prototype: the conversation on the person's own ChatGPT plan | any wording, several turns | S, then M |
| **5** | AppFunctions, off by default | ready for Gemini and for 2027; testable from a computer now | S |
| **6** | Siri, with the iPhone app · Pebble's dictation, after its first release | small on top of the list | S each |
| **7** | Home Assistant | below | L |
| – | Alerts for people's own automations (Q6) | | S |

**Home Assistant waits** for the sharing format: it changed three times in December, and there an update needs the person and a restart, so each change would silence those homes. Freezing the few parts it needs would free it. About 0.3 % of its homes
read a glucose sensor today, very roughly 250 in Spain. Its own strength is a house that speaks up by itself.

## Decided

By the owner, 2026-12-26. The work and its state: #200.

| | Question | Decided |
|---|---|---|
| **Q1** | What comes first? | The list, asking on the Mac (Claude, ChatGPT, Spotlight), **and the microphone, in the treatment form too, on Android, the Mac and the iPhone**. Not the whole thing now |
| **Q2** | When does a spoken treatment quiet alerts? | **An option. By default as any other treatment: at once.** (Recommended was: only what began with a press on one's own phone or watch.) It is needed from the first assistant that logs without a press on *Save*, and needs an alert scenario. The other choice: only once the person has tapped the notice |
| **Q3** | An outside language model for free wording? | Yes: an option, off, on the person's own account, after a prototype |
| **Q4** | Anything of ours on the internet? | **Open, to be researched further**: a proxy that takes encrypted requests, passes them on over Nostr and brings the answer back; or services that already offer Nostr over plain web requests; with a way to host it oneself, or decentralised. **Researched, waiting for the owner**: [A way in from the internet](#a-way-in-from-the-internet) |
| **Q5** | Apply for Google's preview? | Yes. **Applied 2026-12-26**, as *Healthcare*, for the Gemini app through Android MCP. It is a waiting list: Google writes only to those it selects, and to everybody when the door opens |
| **Q6** | Alerts on a home speaker? | Not ready-made, it would annoy. **What people need to automate it themselves**, as an option |

## To prove before building

| | Question | How |
|---|---|---|
| 1 | How often are the kind and the number wrong with real voices? | 60 sentences each in Spanish and Catalan, three people, quiet and in a kitchen, on the phone, offline and not |
| 2 | Does the microphone work over the lock screen? *Yes on an emulator.* Does a held headset button open it? | a phone, earphones ([QA.md](QA.md) Q42) |
| 3 | Do declared Spanish phrases start Siri on iOS 27? Developers report failures in Italian and Dutch (**R**) | a throwaway app, 20 tries |
| 4 | Does signing in with ChatGPT work from an Android app? | half a day, a ChatGPT account |
| 5 | Does a model pick the right AppFunction? | an emulator, `adb shell cmd app_function` |
| 6 | *"Pon mi glucosa en Sukrara"* and *"Abre Glucosa"* with Gemini | 20 tries each. The first worked in about 70 % of 56 tries with a music app (**R**), and Google Play may refuse it |
| 7 | Does a speaker play an alert in Do Not Disturb? | an hour, a real speaker |

## In Sukrara

What each part of the first step brought in, and what it left out.

### The list, and how a sentence is read (`contracts/assistants`)

**In:** the [list of actions](../contracts/assistants/actions.json); **a list of whole commands** in Spanish, Catalan and English, as data that can be read
([`common.json`](../contracts/assistants/sentences/common.json) and a file of words per language); one small engine in Kotlin and one in Swift, which give the same answer to 9,000 known sentences and to 60,000 made or broken by chance. How it works and what can be said: [README](../contracts/assistants/README.md).

**A sentence is one of the commands word for word, or nothing is filled in** and the form says what can be said. Two readings that differ: nobody knows, so nothing either, also when only one of them would do.

**What was tried before, and is out: rules for flexible wording, built three times.** Three independent reviews broke each build within an hour (29, 22 and 22 findings).

| Construction | What broke it |
|---|---|
| Clear when no word is left over | rapid and long-acting swapped: *"6 unidades lantus 18 unidades"*; 192 of the second reviewer's 2,090 sentences wrong |
| Clear when the whole has a listed shape, after words that "say nothing" are taken out | the words that were taken out: *"I took 15 for a low"* was 15 of rapid insulin, *"la insulina de las 9"* 9 units; 398 of the third reviewer's 2,306 |

Whatever understands many wordings has to throw words away or give them a second meaning, and somewhere that word mattered. So this wasn't repaired a fourth time.

**How well** (made-up sentences, **M**; most of the reviewers' are aimed at weak spots):

| | Flexible rules, last build | Commands |
|---|---|---|
| Lines of an engine, Swift / Kotlin | 735 / 749 | 403 / 505, of code 315 / 376; the answer's types not counted |
| Clear, and not what was said | 398 of the third reviewer's 2,306 | **0** of all 6,660 known sentences, and of the fourth reviewer's 1,668 since his findings are closed |
| … filled in without a mark though the file says *ask* | | 11, which say what is read; listed in `known.json` for somebody else to judge |
| 794 sentences written blind that can be read: understood | 354, and 221 more filled in while it asked | 304 |
| The exam's 378: understood / wrong | 261, and 56 more filled in / 0 | 192 / 0 |

The price is the wording: a food by its name, a glucose value, a reason, *"y me he puesto 5"* without its kind. The form then says how to say it. **0 wrong on known sentences proves little**, so a fourth reviewer looked: 1 of 1,350 everyday sentences was clear and wrong, and four holes had to be closed. A fifth tried 827 new ones on that: 0, and one hole more by hand (the last row). A last one aimed 420 at the newest cures: *"una basal de 10 de humalog"* was 10 of rapid, and asks now.

| The fourth review's holes | What came back | Now |
|---|---|---|
| *"A la 1 y media"*, one o'clock in digits | 30 minutes ago | 1:30 |
| A meal at an hour of the other half of the day: *"he cenado a las 9"*, said the morning after | 9 this morning | 9 pm yesterday, with the day; over 12 hours ago it asks |
| A kind without its amount, before another number in words: *"I took my rapid twenty five minutes ago"* | 20 of rapid, 5 minutes ago | asks how much |
| *"Me he puesto 9 unidades"*, when no long-acting was ever logged | rapid, without a mark | rapid, marked |
| *"Acabo de comer 45 gramos y 6 de rápida hace media hora"* | both half an hour ago | asks when |

**Decided while building:**
- **A number alone is never an amount.** Apple's recogniser loses nearly every brand name: *"20 de Toujeo"* came out as *"20"* in Catalan (**M**). *"9 unidades"* and nothing else stays rapid, as the owner wants; near a usual long-acting dose, unlike their
  rapid doses, or over 15 while nothing is known, it asks; else it is marked while their rapid or their long-acting isn't known. Beside carbs, *"45 gramos y 6 unidades"*, it is the same, mark and all.
- **A correction says what goes away**: *"no, 18 de lenta"* over 18 of rapid leaves only the long-acting. With another amount too, nobody knows, so it asks.
- **One time for each amount**: *"5 de rápida ahora y 18 de lenta hace una hora"*. One time with two verbs asks. *Ahora* and *acabo de* are said back as now, or a form that still has another sentence's time would keep it.

**Left out, and why:**
- *"15 de acción rápida"*, *"15 fast acting"*, *"he corregido con 15"*: said of the sugar for a low as much as of insulin. *"6 de rápida antes de comer"*: when was that?
- *"Le he puesto 3 de rápida"*, a parent speaking: not decided.
- *Me pongo* (a habit, a plan), *la lenta son 20* (what somebody always takes), another person's doses, ranges, *".5"*: two readings.
- Foods, glucose values and reasons: they would have to be words that are passed over.
- *"10, no, perdón, 12"*, *"otras 5"*, *"5 y luego 3 más"*, *"al revés"*, and free conversation: for the form, or for a language model if it is turned on (Q3).
- Brand names a recogniser turns into other words (*Tokio, Malón*): a guess at the kind of insulin.
- The prototype's Python: a third engine to keep in step.

### The microphone in Android's treatment form

**In** ([FEATURES.md](FEATURES.md#say-a-treatment-android)): what is said fills in the form, in Spanish, Catalan or English, and *Save* stays a press. The person sees who
hears them before Android asks for the microphone: the phone itself, or the phone's speech service by its name.

**Left out, and why:**

| | Why |
|---|---|
| Listening on after a sentence, for a correction | a second tap is clearer, and nobody wants a microphone that stays open |
| A headset's button | it would change what that button does on every phone that has Sukrara: it needs a switch of its own |
| A second Quick Settings tile | it saves one tap over today's tile |
| A microphone on the widget and the notification | no room, and the form is one tap away |
| Other apps' own speech screens (FUTO) | they don't work over the lock screen |

### The microphone in the Mac's treatment form

**In:** a microphone in *Add Treatment*, Apple's recognisers on the device, and the form that a sentence fills in ([what it does](FEATURES.md#say-a-treatment-mac), [measured, and what was left out](evidence/69-assistants/apple.md#4b-our-own-microphone-on-the-mac-measured-and-built-26-december-2026)). The iPhone's
is made of the same parts (`SukraraVoice`, `SaidForm`).

**Decided while building:** nothing is half filled in: a sentence is understood as a whole, or the form is as it was before it. While somebody speaks the form keeps what it had. *Guárdalo* at the end saves nothing, and the form says so.

## Discarded

| | Why |
|---|---|
| App Actions, Google Assistant | closed to new apps; the Assistant left phones, watches and Android Auto in September |
| Siri through notes, a calendar, Gemini reading a chat-style notification | a dose dressed as something else, unconfirmed, in a company's cloud |
| Doses as a fixed list in Siri's phrases | one breath, but *seis* and *dieciséis* sound alike and Siri picks the nearest |
| Pebble's Bobby, Windows' list of AI servers and App Actions, Even G2 glasses | closed, a preview no assistant for everybody uses, or no way to the phone |
| Meta's and Google's glasses | speech for apps can't be published yet; not usable with a Spanish account |
| Bixby, Telegram, WhatsApp, Signal | dormant; the company reads it, or no official way |
| MCP over Nostr (ContextVM) | no chat speaks it, so it would still need an https address |
| MQTT, webhooks, a container for Home Assistant | more to set up, and less than a follower gets |
| An always-listening *"Hey Sukrara"* | only preinstalled apps may |

## Found on the way

- **Home Assistant's own Nightscout integration shows the last reading whatever its age** (**C**, [source](https://github.com/home-assistant/core/blob/dev/homeassistant/components/nightscout/coordinator.py)): a sensor that stopped at 140 still says 140 hours later.
  People who point it at Sukrara's Nightscout API should be told.
- GlucoScout, which hosts Nightscout sites, closes on 31 January 2027 (**R**).
- Someone with Google Health Premium and a Pixel Watch or Fitbit can probably already ask Google's coach about the glucose Sukrara writes to Health Connect (**?**).
