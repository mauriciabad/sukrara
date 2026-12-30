# Siri, Shortcuts, Spotlight, Watch, HomePod, CarPlay, Mac

One of the research files behind [docs/69](../../69-assistants.md), December 2026. Its proposals are the researcher's; what was chosen is in the report.

Checked 26 December 2026. Apple only (Pebble, Garmin, Windows and glasses went to [other-devices](other-devices.md)).
**C** read in Apple's docs, SDK (Xcode 27.3) or an app's source · **R** reported by someone · **?** unknown · **I** my inference.
Nothing was tried on a device. What `ios:docs/61` and `62` say is not repeated, except two corrections (at the end).

## The answer

1. **In Spain there are two Siris, and the iPhone has the old one.** Siri AI "is available in the EU on macOS and visionOS. It is not
   currently available in the EU in iOS, iPadOS, watchOS, or tvOS, or on HomePod mini 2" **C** ([Apple, 14 Dec 2026][n273]). No date. On the Mac it
   works in Spanish since 27.2 (26 Oct) **C** ([Apple][n10]).
2. **Free wording for an app like ours isn't open to the public anywhere.** Apple has no health or logging category. Our own actions
   reach Siri AI only through a developer preview that the system ignores in App Store and external TestFlight builds **C** ([preview][prev]).
   The press says App Store submissions open in spring **R** ([PPC Land][ppc]).
3. **What works in Spain today is App Shortcuts**: fixed phrases with the app's name, in Spanish, also locked. They can't take
   "18 de lenta y 4 de rápida" in the same breath: no free numbers in a phrase, one parameter per phrase **C**.
4. **So logging takes two turns**: "Oye Siri, apunta en Sukrara" → "¿Qué apunto?" → "18 de lenta y 4 de rápida" → read-back. The answer
   arrives as text and **our own parser reads it**. One parser, kept in `contracts/`, serves every platform.
5. **One breath, no app name, and Catalan need our own microphone**: Action button or a control, record, Apple's dictation (it has Catalan),
   the same parser. It is also the only way that depends neither on Apple's calendar nor on Brussels.
6. **Asking is easy and complete now**: glucose, night, time in range, last treatments, one phrase each, with a drawn card.
7. **Biggest risk: do Spanish phrases start reliably on iOS 27?** Two developers report failing ones on the old Siri, in Italian (27.2 beta)
   and in Dutch (26.6) **R** ([forum][fsv]). A throwaway app decides it. **Do this before anything else.**

## 1. What works today

| | App Shortcuts (fixed phrases) | App schemas (Siri AI) | Tool intents, app skills (Siri AI, any action) |
|---|---|---|---|
| State | Released since iOS 16 | Released, iOS 27 | Developer preview, 27.3 **C** |
| Who gets it | Everybody | Everybody with Siri AI | Xcode builds with a development profile and **internal** TestFlight only **C** ([preview][prev]) |
| Spain, iPhone | **Yes, in Spanish** | No | No, not even for developers **C** ([Apple, June][dma]) |
| Spain, Mac | Apple's guidelines: "App Shortcuts aren't supported in macOS" **C** ([HIG][hig-as]); the API exists there. See 4 | Yes, in Spanish | On a developer's own Mac, to try it **I** |
| Wording | Similar wording matches too, except on the Watch, which wants the exact phrase **C** ([WWDC23][w23]) | Free | Free |
| App name | In every phrase **C** | Usually | Needed, unless the app is in front or **has a Live Activity running** **C** ([preview][prev]) |
| For us | All of it | Nothing fits; *Notes* nearly | The owner's note, later |

- **Siri AI's categories** **C** ([domains][dom]): audio, calendar, camera, clock, files, mail, maps, messages, notes, phone, photos, reminders, system search,
  video. *Journal* exists for the Shortcuts app only, not for Siri. **No health, no logging.** Apple's own Health app gets "Log my 6AM medications as taken"
  **C** ([guide][act]); no such schema is offered to others.
- **Languages.** Siri AI: English, Spanish, French, Portuguese, Japanese, Korean, Norwegian, Turkish, Vietnamese, Traditional Chinese **C** ([27.3][n273]).
  **Catalan: neither Siri nor Apple Intelligence**; Apple lists it for dictation, keyboard and translation **C** ([availability][avail]).
- **Devices.** Siri AI and the on-device model: iPhone 15 Pro and later, Macs with M1 and later **C** ([availability][avail]). App Shortcuts: every iPhone on iOS 27.
- **"What's my blood glucose?" without naming an app** works through Apple Health, but only in US English and Mandarin **C** ([availability][avail], *Siri: Health App Data
  Requests*). Writing glucose to Apple Health gives English speakers that for nothing; Spain gets nothing.
- **The trap in the preview**: "Adding any tool intent to your app makes your App Shortcuts unavailable to Siri" **C** ([guide][tool]). In shipped builds the preview is
  ignored **C**, so no harm today. The day it opens, every phrase needs its tool. **?** what it does to a developer's own iPhone in the EU, where Siri AI is off.

## 2. How it reaches the data

- **On the device.** An intent runs in our app's process, in the background, with 30 seconds (longer with `LongRunningIntent`) **C** ([doc][long]). It reads our database.
  No server, account or cost. The database is readable while locked after the first unlock (docs/62).
- **The wearer's iPhone, or a follower's**: the same. A follower's answer uses the last reading the phone holds; if old, ask the relays (0.2 to 0.5 s) and say its age.
  With an **Android wearer**, a follower with an iPhone or Mac can log if the wearer made them a writer, through the path that exists.
- **What Apple sees.** The spoken request, as for any app. "Apple may extract anonymized App Shortcuts data such as localized phrases" **C** ([doc][as]).
  Siri AI also reads what an intent returns **C** (guide in Xcode), partly on Apple's servers.
- **Apple's on-device model** needs no network. The server one (Private Cloud Compute) is free for small developers under 2 million downloads, needs an entitlement and has a daily limit
  per person **C** ([Apple][pcc]). On the Watch only the server one exists **C** (Apple's docs in Xcode).

## 3. The owner's sentences

| Sentence | iPhone, Spain, today | Mac, Spain, today | When the preview opens | Our own microphone |
|---|---|---|---|---|
| "¿Cómo tengo la glucosa?" | "Glucosa en Sukrara" → spoken + card | Spotlight, or a shortcut the person named | Free wording | Yes |
| "Registra 18 de lenta y 4 de rápida" | **Two turns** (below) | Typed in Spotlight | One breath: a list of typed entries **C** ([generable][gen]) | **One breath** |
| "9 de rápida" | Two turns; one breath perhaps (route C) | Same | One breath | One breath |
| "¿Cómo fue mi noche?", time in range, last treatments | One phrase each | Same | Free wording | Yes |
| "Silencia las alertas 1 hora" | "Silencia una hora en Sukrara": times are a fixed list, so a phrase can hold them | Same | Free wording | Yes |
| "Ay perdón, quería decir 9" | Inside the same exchange, if we ask for it; later, "Corrige en Sukrara" | Same | In conversation | Same screen |
| Any of them in Catalan | **No** | **No** | **No** | **Yes** |

### Why one breath fails, exactly
Xcode 27.3's own build tool still says **C** (texts inside `AppIntentsExtraction`, and Apple's guide inside Xcode): "A single phrase can only use a single parameter" ·
"Every App Shortcut utterance should contain '${applicationName}'" · at most 10 App Shortcuts per app · about 1,000 phrases per language, counting every value of a parameter ·
"Primitive types with no closed set of options CANNOT be referenced in a phrase". Apple in 2022: "Parameters are not meant for open-ended values" ([WWDC22][w22]).

### The routes

| | What happens | Judgement |
|---|---|---|
| **A. Ask once, free text, our parser** | The log action has one text parameter; Siri asks, the person says the whole sentence | **Take it.** Works on every device below. A Dutch developer's text parameters fill by voice this way, once Siri finds the app **R** ([forum][fsv]). Turns: 2, plus the confirmation |
| B. Ask twice with typed numbers | "¿Cuántas de lenta?" "¿Y de rápida?" | What Trio does **C** ([source][trio]). Slower. A forum post is said to report that a spoken "3,5" never becomes a number **R** ([forum][f5], not read in full). Text avoids it: we read the comma ourselves |
| **C. Doses as a closed list** | An entity with one value per dose: "4 de rápida", "18 de lenta", even "18 de lenta y 4 de rápida" around the person's usual long dose. About 200 values × 4 phrases fits the 1,000 | One breath, within the rules; **nobody found doing it**. Values that sound alike (*seis*, *dieciséis*) with fuzzy matching are dangerous: only with read-back, only after a test **?** |
| D. As a note | "Crea una nota en Sukrara que diga 18 de lenta y 4 de rápida": the pattern of SiriKit's own Spanish example; no unlock needed **C** ([INCreateNote][note]) | One breath, on paper, iPhone and Watch. But deprecated in iOS 27, "legacy support" **C** ([lists and notes][ln]), and a dose isn't a note (rule 2.5.11). **Not a base.** On the Mac the *Notes* schema would do it with Siri AI, same objection |
| E. Apple's on-device model reads the sentence | `@Generable` list of entries | Spanish yes, **Catalan no**; iPhone 15 Pro on. Runs inside intents but can be refused when the phone is busy or hot **R** ([lab notes][lab]). About 0.3 to 0.4 s to start, 16 to 22 tokens a second, 1.2 s more when cold **R** ([tutorial][afmt], iOS 26). **No measurement of how often it gets a number wrong was found.** Only as a second reader for what our parser can't read, always confirmed |
| **F. Our own microphone** | Action button, control, widget or watch → record → `DictationTranscriber` → parser | **Second step.** An `AudioRecordingIntent` must start a Live Activity when it records **C** ([doc][rec]); whether it starts with the phone locked and the app closed is to be tried **?**. Catalan: dictation yes, `SpeechTranscriber` no (tested on this Mac for this round). It can be biased towards our words ("rápida", "lenta", insulin names) **C** ([doc][dict]) |
| G. The person names a shortcut | "Oye Siri, apunto insulina", no app name | Free with A. In the Italian report this worked where the declared phrase failed **R**. A tip in the app, and the fallback |

**"Save as it comes"** fits route A well **I**: save what was understood, read it back, then ask "¿Algo más?" as a text question, not a yes / no one. "No, 9" corrects the entry,
silence leaves it saved. **?** whether Siri keeps the exchange open that long. It meets the safety rule head-on: see 5.

**A limit to accept**: the old Siri has no memory between requests. "Ay perdón…" as a new request reaches Siri, not us.

## 4. Where it can be asked, and where it can log

| | Ask | Log | Notes |
|---|---|---|---|
| **iPhone, locked** | Yes | Yes | Intents run locked unless we say otherwise **C** ([policy][auth]). Whether a locked phone says the glucose aloud should follow the existing lock-screen setting |
| **Apple Watch** | Yes | Yes | Only with our watch app installed; exact phrases **C** (WWDC23, 2023). An unlocked watch counts as authentication for a locked iPhone **C** ([doc][req]). No tool intents on watchOS **C** (SDK) |
| **HomePod** | Yes | Yes, technically | Runs on the iPhone; can't open the app, voice only **C** (WWDC23). *Personal Requests* on, same Siri language **C** ([Apple][hpv]). Anybody in the room can talk: logging off by default |
| **AirPods** | Yes | Yes | It is the iPhone's Siri. With no work of ours, *Announce Notifications* reads Time Sensitive alerts aloud while the phone is locked **C** ([Apple][ann]) |
| **CarPlay** | Yes | Yes | Voice only, so the spoken text must say everything **C** ([Siri dialog][vo]). The new CarPlay category *voice-based conversation* is for apps with a generative model or similar **C** ([doc][cpv]): not us |
| **Mac, Spotlight** | Yes | **Yes, by typing** | An action shows up when its summary holds every required field **C** ([WWDC25][w25]). ⌘Space, "apunta", "18 lenta 4 rapida", Return: the quickest way to log on a Mac **I** |
| **Mac, Siri** | Personal shortcut by its name | Same | Declared phrases: guidelines say no **C**, vendors say yes **R**: test |

**The same actions elsewhere** **C** ([App Shortcuts][hig-as], [WWDC26][w310]). No extra work: Shortcuts app, Spotlight, Action button, automations. Small extra: Siri suggestions, controls, widgets, Focus.
Two that matter for people:
- **Siri suggestions** (`PredictableIntent`): "Apunta 18 de lenta" offered at the hour it is usually logged. One tap, no voice. **I** Worth more than any phrase for the long insulin.
- **Automations by notification**, new in iOS 27 **C** ([WWDC26][w310]): a shortcut starts when an app's notification contains a word. *Sukrara: low* → the HomePod says it, the lights turn red. Nothing to build but a
  documented, stable wording of the alerts.
- **Visual intelligence**: finds an app's content from a picture. Nothing for us until the meal log.

**Do ChatGPT, Claude or MCP clients reach an app's intents?** No system bridge that does it was found **R** ([overview][felo], December): ChatGPT is the only chat inside Siri outside China, and it gets questions, not our actions; a Claude
extension was shown with a private entitlement. On the Mac a detour exists: `/usr/bin/shortcuts` runs a shortcut by name **C**, so an agent with a terminal can run ours ([example][imcp]). [ai-chats-no-server](ai-chats-no-server.md)'s MCP route is the real one.

## 4b. Our own microphone on the Mac, measured and built (26 December 2026)

`say` files, one natural voice a language in four speeds, half of them with noise 10 dB under the voice; no person was tried. *Right* = read by the prototype rules of
that morning, so the numbers compare recognisers and are no rate.

| Recogniser, on the device | Spanish, clean / noise (88 each) | Catalan (76) | English (68) |
|---|---|---|---|
| `SpeechTranscriber` (macOS 26) | **59 / 22**, wrong 0 / 0 | doesn't know it | 39 / 28 |
| `DictationTranscriber` | 43 / 10, wrong 0 / 4 | **23 / 10**, wrong 0 / 0 | 47 / 31 |
| the same, given our words (`contextualStrings`) | 48 / 14, wrong 0 / 6 | 23 / 10 | 39 / 27 |
| the same, with a language model of our sentences | 44 / 10, wrong 0 / 4 | can't be built | not tried |

**The whole way**, from the sound file to the form, with the whole commands that came into Sukrara (one speed; two voices in English; `SpeechTranscriber`, Catalan by dictation):

| Filled in right / nothing filled in, and why / wrong | Clean | Noise |
|---|---|---|
| Spanish (24) | 14 / 10 / **0** | 4 / 20 / **0** |
| English (32) | 16 / 16 / **0** | 11 / 21 / **0** |
| Catalan (18) | 6 / 12 / **0** | 2 / 16 / **0** |

Most that ask are a brand name (*Lantus* → *adelantos*, *Atlantis*), *hocico* (this voice's "5") or, in Catalan, *lenta* → *30*. *20 de Toujeo*, heard as *20* in Catalan, was rapid insulin with the flexible rules and is nothing now. In 18 of the 148 something was
filled in while the voice spoke and gone at its last word (*8 units*, then *of human log*): the form says why. Cut at every place where a pause could be, 6,125 known sentences change in 19 of 35,597 ways, all of them corrections after the pause.

**In Sukrara (Mac).** Added: `SpeechTranscriber` for Spanish and English, `DictationTranscriber` for Catalan, both only on the device (**C**, "SpeechAnalyzer transcriber modules don't send audio data
of the user's voice to Apple's servers", [Apple](https://developer.apple.com/documentation/speech/asking-permission-to-use-speech-recognition)), so the microphone is the only permission (**M**: also in a sandboxed
app). A language's model is one download, 45 s for Spanish and 104 s for Catalan here.
Discarded, with the reason: our words as hints (no gain where they work, worse in English) · a custom language model (no gain, 10 s to prepare, no Catalan) · Apple's servers
(`SFSpeechRecognizer`: more languages before macOS 26, but the voice leaves the Mac) · the Mac's own dictation behind our button (it has to be turned on in System Settings, and
starting it from a button isn't a public API) · two languages heard at once (Catalan alone is a download of about 1 GB) · a sentence field that always shows (whoever types has the three fields; the line opens with the microphone).

## 5. Confirmation, undo, the card

- **Confirm**: `requestConfirmation` with our own drawn card, spoken on voice-only devices **C** ([doc][conf]). Siri AI also asks by itself when it judges an action risky, and Apple tells developers to keep their
  own confirmation for "real-world effects" but not for "additions that are easy to undo" **C** (guide in Xcode, *tool intents*).
- **Don't count on the read-back in Siri AI**: "the system might not display the `IntentDialog` you return" **C** ([doc][dialog]). The safety text belongs in the confirmation or in our notification, never only in the final sentence.
- **Undo by voice**: no ready-made one was found. A phrase of our own does it: "Deshaz lo último en Sukrara".
- **The undo that works from every device**: our own notification after each spoken entry, "Apuntado: 18 u lenta, 4 u rápida · Deshacer". The person sees it when a child or the TV spoke.
- **The card**: the snippet of iOS 26 with working buttons (*Undo*, *Change*) **C** ([snippets][snip]), drawn by the one renderer.
- **Safety**: a logged dose quiets alerts. Proposal **I**: a spoken entry is saved at once but quiets alerts only once confirmed (a yes, a tap, or a screen that showed it). Out-of-range amounts always ask.
  Speech errors to test: *seis / dieciséis / sesenta*, *dos / doce*, "3 y medio", "3,5", "18 y 4" without kinds.

## 6. App Review ([16 October 2026][rev])

- **1.4.2** "Drug dosage calculators must come from the drug manufacturer, a hospital, university…": a spoken log is fine, an answer to "¿cuánta me pongo?" is not. Siri must say it doesn't answer that.
- **1.4.1** "Medical apps that could provide inaccurate data or information … may be reviewed with greater scrutiny."
- **2.5.11** "should only sign up for intents … that users would expect from the stated functionality": the reason against route D.
- **5.1.2(i)** "clearly disclose where personal data will be shared with third parties, including with third-party AI, and obtain explicit permission": on-device parsing shares nothing.
- **5.1.3(ii)** "must not write false or inaccurate data into HealthKit": an unconfirmed spoken dose must not be written to Apple Health.
- **Using Apple's model** ([rules][aup]) is forbidden where it "provides inaccurate or dangerous outputs, or makes decisions without human supervision that have a material impact on individual rights, in high-risk domains,
  including in … medical". A second reader with a human yes is defensible; a silent one isn't.
- Precedent: Gluroo offers logging by Siri in the App Store.

## 7. Who did it for diabetes

| App | What | Lesson |
|---|---|---|
| **Gluroo** 2.3.26 (Oct 2026) | Status, logging (for others too), undo, Siri on the Watch; "extra capabilities" with Siri AI **C** ([its notes][glu]) | **How they do the free wording isn't public**: neither the extras nor the logging phrases are described. By Apple's rules the extras can only be a schema, or the preview that customers can't use yet **I**. Of its controls: **"Insulin is never logged without opening the app. A control can't ask how much"** **C** ([controls][gluc]); whether Siri logs insulin **?** |
| **Trio** (open source) **C** ([source][trio]) | "Trio bolus", "Add carbs in Trio": one number asked at a time, max limits, *Confirm before* on by default, bolus by shortcut off by default | The pattern for typed numbers. Bare phrases, no one-breath attempt |
| **xDrip4iOS** (open source) **C** ([source][xd]) | One action, *What's my glucose level*, runs locked, chart as the card, says the age after 7 minutes, refuses after 30 | Same idea as our spoken sentence |
| xDrip fork, [PR #17][xf] (Nov 2026) **C** | Log carbs and insulin, **unlocked phone only**, 1 to 300 g, 0.1 to 50 U | Somebody else chose "unlocked only" |
| **Sugar Sense** (docs/46) | *Check my glucose*, *How was my night*; read only; says when old | No logging by Siri |
| [Health tracker, PR #65][ht] (Dec 2026, food) **C** | A list of spoken items as text, own parser with its own tests; saves only an exact match, asks otherwise, never guesses | **The nearest to route A.** Its author says a live Siri was never tried |

People ask for exactly this: "add 5u of bolus insulin to …" ([request][enh]). No report was found of Siri logging a wrong dose; Reddit didn't come up in the searches, so this proves little.

## 8. What can be generated, and what not

One list, `contracts/assistants/`: actions (id, parameters, limits, who may, locked or not), phrases and questions per language, answers, and **the sentences with their expected entries** (the parser's cases).

| Generated or shared | By hand |
|---|---|
| **The parser**: one implementation in Android's Kotlin, which the iPhone reuses; the Mac (Swift) is tested against the same cases. Grammar and words (*rápida, rapid, Humalog, lenta, basal, Toujeo, carbohidratos, hidratos…*) as data, English, Spanish, **Catalan** | Swift intents: thin, about 9. Xcode reads titles and phrases from literals in the source **C**, so the generator must write Swift, not feed it at run time |
| `AppShortcuts.xcstrings` (phrases), questions, answers; the spoken glucose sentence that exists in `contracts/graph/spoken` | The card for Siri: the renderer exists, the frame is new |
| Later: titles and descriptions of tool intents, the app skill's text | The recording screen and Live Activity of route F |

**The ten places** (10 is the limit): glucose (with a person as parameter: "Glucosa de Ana en Sukrara", names are a closed list, so it works) · night · time in range · last treatments · log · undo / correct · mute · unmute · speak to Sukrara (F). One free.

**Order**: (1) the proof below; (2) contract, parser and cases; (3) asking and muting; (4) logging by route A, with notification and undo; (5) route F; (6) the preview, tried on the Mac, once Apple gives a date. The Mac app gets the
same intents in the same round: Spotlight pays for them today.

## 9. To prove first, in this order

| # | Question | How | Decides |
|---|---|---|---|
| 1 | Do declared Spanish phrases start on iOS 27.3, Siri in Spanish, Spain? | Throwaway app, 2 phrases, 20 tries: open, closed, locked, after a restart | Everything. If they fail: route G as the documented way |
| 2 | Does route A take a whole sentence, and how is it written? | 30 sentences × 2 people: digits or words, comma, "y medio", noise, locked | Parser and confirmation |
| 3 | Can the intent save, then keep asking? What happens when the person walks away? | Same app, three questions in a row | "Save as it comes" |
| 4 | Same from the Watch, AirPods, HomePod, CarPlay | 5 tries each | The table in 4 |
| 5 | Route C: 200 doses as values. How often is the wrong one picked? | 100 spoken doses. One wrong without notice = discard | One breath with Siri |
| 6 | `AudioRecordingIntent` from the Action button, locked, app closed | Record 5 s, transcribe in Spanish and Catalan | Route F |
| 7 | Apple's on-device model on the parser's cases: wrong numbers, refusals, time | A script on this Mac, no app | Route E, yes or never |
| 8 | A tool intent with a list of entries, Siri AI in Spanish | A development build of the **Mac** app, here in Spain | What to expect in spring |

## Not found out
- When Siri AI comes to EU iPhones. A blog guesses spring 2027 at the earliest **R** ([Apfelpatient][apf]); no date from Apple or the Commission was found.
- "Spring" for App Store submissions: only in the press; Apple's documentation gives no date.
- Whether SiriKit's note request still answers on an EU iPhone with iOS 27. Whether 27.3 loses App Shortcuts after an update, as one tester of the release candidate is said to report **R** ([forum][fai]).

[n273]: https://www.apple.com/newsroom/2026/12/apple-expands-siri-ai-to-be-even-more-helpful-with-27-3-software-updates/
[n10]: https://www.apple.com/newsroom/2026/10/siri-ai-is-available-in-more-languages-starting-today/
[dma]: https://www.apple.com/newsroom/2026/06/due-to-dma-siri-ai-delayed-in-eu-for-ios-27-and-ipados-27/
[prev]: https://developer.apple.com/documentation/appintents/siri-ai-developer-preview
[tool]: https://developer.apple.com/documentation/appintents/bringing-custom-actions-and-content-to-siri
[gen]: https://developer.apple.com/documentation/appintents/generableentity
[ppc]: https://ppc.land/apps-that-add-siri-ai-tools-lose-their-app-shortcuts-in-siri-apple-says/
[dom]: https://developer.apple.com/documentation/appintents/app-schema-domains
[act]: https://support.apple.com/guide/iphone/siri-ai-take-action-in-apps-on-iphone-g8vk8xe4xtmk/ios
[avail]: https://www.apple.com/ios/feature-availability/
[hig-as]: https://developer.apple.com/design/human-interface-guidelines/app-shortcuts
[as]: https://developer.apple.com/documentation/appintents/app-shortcuts
[w22]: https://developer.apple.com/videos/play/wwdc2022/10170/
[w23]: https://developer.apple.com/videos/play/wwdc2023/10102/
[w25]: https://developer.apple.com/videos/play/wwdc2025/260/
[w310]: https://developer.apple.com/videos/play/wwdc2026/310/
[fsv]: https://developer.apple.com/forums/tags/siri-and-voice?page=2
[f5]: https://developer.apple.com/forums/tags/app-intents?page=5
[fai]: https://developer.apple.com/forums/topics/machine-learning-and-ai/machine-learning-and-ai-app-intents
[long]: https://developer.apple.com/documentation/appintents/longrunningintent
[pcc]: https://developer.apple.com/private-cloud-compute/
[note]: https://developer.apple.com/documentation/intents/increatenoteintent
[ln]: https://developer.apple.com/documentation/sirikit/lists-and-notes
[lab]: https://antongubarenko.substack.com/p/wwdc26-machine-learning-and-ai-lab
[afmt]: https://afm-tutorial.netlify.app/
[rec]: https://developer.apple.com/documentation/appintents/audiorecordingintent
[dict]: https://developer.apple.com/documentation/speech/dictationtranscriber
[auth]: https://developer.apple.com/documentation/appintents/appintent/authenticationpolicy
[req]: https://developer.apple.com/documentation/appintents/intentauthenticationpolicy/requiresauthentication
[hpv]: https://support.apple.com/en-us/108397
[ann]: https://support.apple.com/en-us/102536
[vo]: https://developer.apple.com/documentation/sirikit/adding-user-interactivity-with-siri-shortcuts-and-the-shortcuts-app
[cpv]: https://developer.apple.com/documentation/carplay/voice-based-conversation
[felo]: https://felloai.com/how-to-replace-siri/
[imcp]: https://glama.ai/mcp/servers/VladUZH/intents-mcp
[conf]: https://developer.apple.com/documentation/appintents/appintent/requestconfirmation(conditions:actionname:dialog:)
[dialog]: https://developer.apple.com/documentation/appintents/intentdialog
[snip]: https://developer.apple.com/documentation/appintents/displaying-static-and-interactive-snippets
[undo]: https://developer.apple.com/documentation/appintents/undoableintent/undomanager
[rev]: https://developer.apple.com/app-store/review/guidelines/
[aup]: https://developer.apple.com/apple-intelligence/acceptable-use-requirements-for-the-foundation-models-framework/
[glu]: https://gluroo.com/blog/releases/gluroo-2-3-26-apple-watch-app-dexcom-g7-on-your-phone-ai-assistants-alexa-more/
[gluc]: https://gluroo.com/support/iphone-control-center-controls/
[trio]: https://github.com/nightscout/Trio/tree/dev/Trio/Sources/Shortcuts
[xd]: https://github.com/JohanDegraeve/xdripswift/blob/master/xDrip/GlucoseIntent.swift
[xf]: https://github.com/VolodymyrFihurniak/xdripswift/pull/17
[ht]: https://github.com/deviantintegral/healthtracker/pull/65
[enh]: https://support.enhance-d.com/feedback/log-carbs-with-siri-alexa-google-voice
[apf]: https://www.apfelpatient.com/generally/siri-ai-eu-dma-only-a-lock
