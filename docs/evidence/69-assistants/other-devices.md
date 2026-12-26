# Pebble, Garmin, Windows, glasses, launchers, messages

One of the research files behind [docs/69](../../69-assistants.md), December 2026. Its proposals are the researcher's; what was chosen is in the report.

Marks: **C** read in the maker's docs, SDK or source · **R** reported by someone · **?** unknown · *Inferred* = my conclusion from C facts, not tried. Nothing was tried on a device. Pebble's phone app is read at `e806799` (22 Dec), Bobby at `b020449` (22 Dec), Garmin in the SDK 9.3.0 on this Mac (20 Oct).
Sizes: **S** = thin code and its tests on something we have · **M** = a screen or a link of its own · **L** = a new app or language.

## 1. The answer

1. **On a wrist the best assistant is our own app plus the device's dictation**, not the device's assistant. The device only turns speech into words; Sukrara on the phone understands them, answers, and one press saves. It needs no Gemini, no MCP and no server, and it does all of the owner's sentences.
2. **Pebble is worth it now** (right after its first release). Dictation gives our watch app the text, in Pebble's app and in Gravel, over the link already being built. **Garmin can do the same since October** (Connect IQ 9.3 opened the microphone), but it gives sound, not words: later.
3. **The rule "insulin never by voice alone" stays, and doesn't stand in the owner's way** if it is written as what it means: *voice fills in, a press saves*. For insulin and carbs alike, with kind and amount shown large. What nobody confirmed is kept as *to confirm* and quiets no alert (section 2).
4. **Two small things nobody uses reach many devices at once**: an answer typed or spoken **into Sukrara's own notification** (Pebble today; Android's own mechanism), and a **link with the sentence in it** (`sukrara://say?text=…`), which serves Raycast, PowerToys, Stream Deck and the rest without a plugin for each.
5. **The Index 01 ring has a side door made for us**: its second gesture can send the words, and only them, to Sukrara on the same phone. Without that door, the ring's assistant needs Core's cloud model and sometimes files a dose as a note.
6. **Not now:** Windows' MCP and App Actions (a preview, or no assistant that uses them), glasses (Meta's speech can't be published yet; Google's aren't sold in Spain), bots in Telegram or WhatsApp (they break the end-to-end promise).

| Device | Owner's sentences | Spanish / Catalan | How it reaches the glucose | Size | Verdict |
|---|---|---|---|---|---|
| **Pebble watch, our app** | all | yes / yes with the cloud or Gravel, no with Pebble's offline model | our Bluetooth link to the phone | S to M | **now**, after the first release |
| **Answer in the notification** | logging, short | the watch's dictation | Android's inline reply | S | **now** |
| **The link `say?text=`** | all, typed or dictated | the tool's | opens Sukrara on that computer | S | **now** |
| **Index 01 ring** | all; no screen, so confirmed on the phone or watch | as Pebble's | words to 127.0.0.1 on the phone | S | later: when someone here has the ring |
| **Pebble plugin, read by the ring** | asking | cloud only | 127.0.0.1 | S (the plugin is being built) | comes with the plugin |
| **Garmin, our app** | all | Android's recogniser: yes / ? | sound to 127.0.0.1 | M | later |
| **Windows** | typed or Win+H into the link's box | yes / no | the app there | S (the link) | the link now; the rest: no |
| **Meta glasses** | all, after "Hey Meta, start …" | ? | our Android or iPhone app | M | later: when speech may be published |
| **Google's glasses** | through Gemini or our own listening | – | our Android app | S on top of A | later: when sold in Spain |
| **Even G2** | asking | ? | needs an https address | M | no |
| **Telegram, WhatsApp, Signal** | possible | – | a company reads it, or no official way | M | no |

## 2. "Insulin never by voice alone", judged

[docs/68](https://github.com/mauriciabad/sukrara/blob/pebble/docs/68-pebble.md) puts voice later, for carbs "shown large and confirmed with a button", and "insulin never by voice alone". The owner's first sentence is *"Registra 18 de insulina lenta y 4 de rápida"*: read as "no insulin by voice", that removes the main wish. The danger it names is real. So keep the rule and drop that reading: insulin gets the same treatment as carbs there.

**Why voice may not save by itself**
- Recognisers fail on numbers, plausibly. In a study of 8 dictation systems (surgery reports, one speaker, English) the best still had a clinically significant error in 30% of the texts, medicine or dose were the largest group of severe ones (21 of 53), it names "fifteen versus fifty", and **a language model afterwards didn't repair the numbers** ([PMC13652911](https://pmc.ncbi.nlm.nih.gov/articles/PMC13652911/), **C**). Our own test ([measured](../../../investigations/200-assistants/README.md)): "cuatro y media" came back as 4:30; with noise 28 became 20 and 24 became 4.
- **The worst error is not the number but the kind.** "6 de rápida y 18 lenta" stored the other way round is 18 of rapid: it changes the next dose and quiets the high alert.
- A wrong entry here quiets a real alert, unlike a wrong reminder.

**Why a press is enough, and cheap**
- Every device here has a button or a touch screen. Saying it takes 3 s, the press less than one, and Back is as near as Select.
- Who does it for diabetes confirms too: **xDrip+** turns the words into buttons and saves with a tick ([Home.java](https://github.com/NightscoutFoundation/xDrip/blob/master/app/src/main/java/com/eveningoutpost/dexdrip/Home.java), **C**: its word list is English, and "long" is in the list but nothing in that code handles it: one more reason for cases). **Federico**, a Spanish Telegram bot, shows save / correct / discard and takes "eran 3 de rápida" as a correction ([source](https://github.com/joseantoniopastorrivera-dev/diabetes-tracker-app), December, **C**). **AndroidAPS** asks for a code before a bolus by text message ([docs](https://androidaps.readthedocs.io/en/latest/RemoteFeatures/SMSCommands.html), **C**).
- Speech can work for insulin when the plan is fixed: in a small randomised trial (32 people, type 2, 8 weeks) an assistant on a smart speaker that adjusted the basal dose had better adherence than usual care, 82.9% against 50.2% ([JAMA Netw Open 2023](https://doi.org/10.1001/jamanetworkopen.2023.40232), abstract, **C**). It gave doses, which we don't; it shows people keep using voice for insulin.

**The rule I would write**
1. *Voice fills in, the person sees or hears kind and amount, one deliberate act saves*: a press; a spoken "sí" only where there is no button. The same for insulin and carbs, on every device.
2. The kind goes first and large (**Rapid 4 · Long 18**), and an amount or a kind unusual for this person (18 of rapid when theirs is under 12) asks again instead of offering Save first.
3. **"It should save data as it comes"**: what was said and not confirmed is kept on the phone as *to confirm*, visible, and asked once. It quiets no alert, goes to no follower and no upload until then. Leaving the conversation loses nothing and pretends nothing. (A new state in `contracts/treatments`: every app has to know it. Cheaper first step: keep it only on the phone that heard it.)
4. "Ay, perdón, quería decir 9": changes what is waiting, or the last entry made by voice, reads the whole line back, one press.
5. A word the rules don't know means ask, never guess ([measured](../../../investigations/200-assistants/README.md): 2 wrong entries of 112 instead of 31).

## 3. Pebble

### The three voices there

| | **Dictation, for our own app** | **Index 01 ring and its assistant** | **Bobby** |
|---|---|---|---|
| What it is | An API: our app opens the system's *Listening* screen and gets text ([guide](https://developer.repebble.com/guides/events-and-services/dictation.md), 4 Nov, **C**) | A $99 ring with a button and a microphone; its assistant lives in Pebble's phone app ([docs](https://developer.repebble.com/index-01.md), 23 Nov, **C**) | Rebble's assistant, a watch app |
| Can others add to it | It is ours | Plugins, web addresses (webhooks), MCP servers | **No**: a fixed list of functions in its server; no plugins, no MCP in its source (**C**) |
| Who hears it | Pebble's app: Wispr Flow's cloud unless changed (`RemoteOnly`), with an account; or a 400 MB model on the phone (**C**). Gravel: whisper.cpp on the phone, or a server of one's own (**C**) | The same choice for speech; the assistant is Core's cloud, or a small model on the phone | Rebble's server and "all of your requests will be sent verbatim to Google" ([its own text](https://github.com/pebble-dev/bobby-assistant/blob/main/service/assistant/consent/consent.go), **C**); the conversation kept 10 minutes on Rebble's server |
| Watches | All but the first Pebble and Steel | Any, or none | Time, Pebble 2, Time 2 in its list |
| iPhone | The text arrives on the watch, but there is no way from the watch to our app (docs/68) | yes | yes |
| **For us** | **the way** | asking; logging by the side door | no |

Also new: a raw microphone API (SDK 4.44, the three new watches). To the phone it streams only to an app's JavaScript in Pebble's phone app, and docs/68 decided against JavaScript in ours. Dictation is better: more watches, works in Gravel, and the recogniser is there already.

### Languages
- **Cloud (Wispr Flow)**: Spanish recognised by itself; Catalan "cannot be identified from speech alone, so select [it] explicitly" ([help](https://docs.wisprflow.ai/articles/3191899797-use-flow-with-multiple-languages), read today, **C**), so nobody mixes the two. Pebble's *Spoken language* offers every language the phone knows (**C**).
- **Pebble's offline model** (Parakeet v3): 25 languages, Spanish yes, **Catalan no** ([model card](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3), **C**). It ignores *Spoken language* and guesses: short Spanish clips (1.7 s) came back in Russian ([#552](https://github.com/coredevices/mobileapp/issues/552), 6 Dec, open, **R**). "Nueve de rápida" is that short: our screen should invite a whole sentence.
- **Gravel**: multilingual Whisper tiny, base or small, language set by the person (**C**). Whisper knows Catalan; how well its small sizes hear a dose in it: **?**.
- **GrapheneOS**: without network permission Pebble's cloud dictation fails, the offline model works. Gravel is made for it.

### What it would be like
Hold a button on any face (*Quick Launch*) → our app opens listening → "18 de lenta y 4 de rápida" → the card **Long 18 · Rapid 4** → Select saves, Back discards, Down to correct. A question ("¿cómo voy?") gets the value, arrow and age, with the phone's sentence under it. `dictation_session_enable_confirmation(false)` skips the system's own *is this right?* (**C**), so there is one confirmation, on the numbers, not two.
**Work:** in C, one screen and two messages; on the phone, the shared door of section 10. The list, undo and outbox are already in the app being built. **S to M.**

### The ring, two ways in
- **The front door: our plugin.** Its readings are resources and its actions are tools for the assistant ([guide, 14 Dec](https://developer.repebble.com/guides/plugins/targeting-index.md), **C**). `requiresConfirmation: true` puts a notification with the arguments and *Allow* / *Deny*, and an unconfirmed call doesn't run (source, **C**). But:
  - **It only works with the cloud model.** The on-device one has a frozen list of 6 tools, plugins left out of it (`local-model-schemas/v2.1.0.json`, **C**), so neither our readings nor our actions exist for it. The plugin guide doesn't say so; the app's settings do, for actions. The cloud needs a Pebble account, and the sentence and the glucose go to Core.
  - **A dose can end as a note.** Since 2.0 a classifier first decides "note or request", and when unsure it says note. MCP servers got no calls at all for some people ([#532](https://github.com/coredevices/mobileapp/issues/532), 29 Nov, open, **R**; the same code runs before plugins, **C**). "9 de rápida" looks like a note: the person believes it is logged.
  - Limits: 20 s an action, 10 s a reading, 8 steps, the same call never twice.
- **The side door: *Webhook only*.** *Double click & hold* can send "Transcription only" to an address, "and does nothing else" ([docs](https://developer.repebble.com/index-01/webhooks.md), **C**). The Android app allows plain http and no check of the address was found in its source (**C**), so it can be `http://127.0.0.1:17582/sukrara/…`, the server the Garmin apps already use. Signed with a shared secret, a delivery number against doubles, 10 tries a minute apart. **No assistant of Core's hears it, no plugin, the sentence is ours to understand**, and with offline speech nothing leaves the phone. The answer comes as Sukrara's notification, on the watch too: *Rapid 9 · Save*. *Inferred*, to try.
  - Late deliveries: the ring keeps 5 minutes of speech without the phone, so an entry takes its time from `recordedAt`.
  - Needs Pebble's app with network on. Gravel has the ring's notes only ("bringing back Index AI is not planned"). iPhone: Sukrara there can't keep a server open in the background: **?**.
- The ring ships to over 100 countries, 2 to 3 years of battery, not rechargeable ([page](https://repebble.com/index), **C**). Spain not named: **?**.
- The watch as if it were the ring (speech straight to that assistant) is promised, not here ("We are going to do this", [#264](https://github.com/coredevices/mobileapp/issues/264), 26 Nov).

## 4. An answer inside Sukrara's notification (Android)

Android lets a notification take text. Pebble's app offers it on the watch and hands the words back to us (`RemoteInput`, `NotificationActionHandler`, **C**), by voice too: the dictation guide says replies use the same screen (**C**; Gravel is built from the same code, *inferred*). Sukrara's *Mute* already reads such an answer. So:
- *Low · eat something* → **Ate** → "15" or "dos dátiles, 15 gramos". It is asked at the moment it happens, and our watch app needn't be open or even installed.
- The ring can answer what is on the watch's screen too ("reply 15 grams": a tool of its assistant, cloud only, **C**).
- The same button works on Wear OS and in the shade of the phone ([google-android](google-android.md)). On Garmin: only typed and ready-made answers, no dictation found (forum, 2024, **R**).
- Limits: Pebble shows only notifications that aren't ongoing, so *Separate alert notifications* has to be on; there is no card before saving, so a second notification asks: *Rapid 9 · Save*.
- **S.**

## 5. Garmin

- **Garmin's own voice** (*OK Garmin* or a button; 2026 updates for fēnix 8, Forerunner 570 / 970, Venu 4, Venu X1, vívoactive 6, **R**): timers, weather, "start a run". The manual promises only "all of the **default** apps and activities" ([Forerunner 970](https://www8.garmin.com/manuals/webhelp/GUID-025D75CF-3445-49E1-8D81-1AA74AB4E00F/EN-US/GUID-4BF33D87-605B-4013-8CBE-DF6E78F786DD.html), **C**). No way found for an app to add a command. Its Spanish manuals have Spanish phrases (**C**); no Catalan found. Whether "open Sukrara" works: **?**, a minute's test for someone with one.
- **The phone's assistant from the wrist** (*Phone assistant*): the watch is then a headset. Whatever A and B build for Gemini and Siri arrives here for free. How well: people complain, in 2024 (**R**).
- **Our app listening: possible since SDK 9.3** ([Audio](https://developer.garmin.com/connect-iq/api-docs/Toybox/Audio/Capture.html), API 6.0.3, **C**): 16 kHz, Opus or plain, noise filter, permission `AudioInput`; "available while the app is in the foreground. These APIs are not available to watch faces, data fields, or widgets". **It has no speech recognition.** The way: record → POST the bytes to 127.0.0.1:17582 (`:body` takes a ByteArray since 6.0.3, **C**) → Android's recogniser takes a sound file (`EXTRA_AUDIO_SOURCE`, API 33, "or the recognizer does not support this feature", **C**) → the shared door → our existing entry screen with its hold → the outbox.
  - Unknown and decisive: how long 4 s of speech takes through Garmin Connect (perhaps 8 to 16 KB), what size it lets through, and whether the phone's recogniser takes it with the screen off.
  - ML Kit's recogniser has es-ES, not Catalan ([docs](https://developers.google.com/ml-kit/genai/speech-recognition/android), beta, **C**), and A found terms that rule it out for us.
- **Store rule** ([App Review Guidelines](https://developer.garmin.com/connect-iq/app-review-guidelines/), read in the SDK, **C**): "If your app is intended for use in the diagnosis, cure, mitigation, treatment or prevention of disease … you must be prepared to submit documentation"; otherwise "intended for informational purposes only". Nothing on insulin or microphones. Our three apps are in already.
- Nobody found doing voice for diabetes on Garmin.
- **M. Later**, after Pebble has proven the flow: then it is one new way in for the same card. People with a Garmin already log with buttons in our app.

## 6. Windows

| | State | For us |
|---|---|---|
| **MCP on Windows** (a list of servers on the PC for any assistant) | "prereleased product" ([overview, 4 Jun](https://learn.microsoft.com/en-us/windows/ai/mcp/overview), **C**), still preview in late October (**R**). Who reads the list, by that page: Visual Studio, VS Code. Copilot isn't named | no; C's local server for Claude Desktop and the like is the same work, without this |
| **App Actions** | Documented without a preview note ([4 Dec](https://learn.microsoft.com/en-us/windows/ai/app-actions/), **C**). Shown by *Click to Do* on Copilot+ PCs, for text or a picture on the screen (**R** for others' actions). No proof that Copilot or its voice calls them. Microsoft's own advice for what belongs to one app is another way | no: nobody has a dose selected on the screen |
| **Copilot** | "Hey Copilot" is English; no way found for an app to lend it tools in the consumer app. In the EEA its hand-offs from Click to Do are cut (**R**) | no |
| **Dictation, Win+H** | Works in any text box; Spanish (Spain) yes, Catalan not in the list; needs the internet ([list](https://support.microsoft.com/en-us/windows/use-voice-typing-to-talk-instead-of-type-on-your-pc-fec94565-c4bd-329d-e59a-af033fa5689f), **C**) | **yes, for free**: one box in Sukrara that takes a sentence |
| **Voice access** | Spanish (Spain), on the PC ([list](https://support.microsoft.com/en-us/topic/set-up-voice-access-9fc44e29-12bf-4d86-bc4e-e9bb69df9a0e), **C**) | works if every button has its name; a check, not a feature |

**What a package decides:** App Actions and Command Palette extensions need an app with *package identity*; the MCP list takes one without it only after the person turns on "Reduce protections for agent connectors" (**C**). Our website version hasn't that identity, the Store version has (docs/66). So each of them would exist for a part of the people.
**Asking** exists already: Ctrl+Alt+Shift+G says the value. **Logging** goes through the link and its box. The PC runs Android's Kotlin logic, so the shared door is there without a second copy.

## 7. Launchers, Stream Deck, Linux: one link for all

| Tool | Its own extension | With the link |
|---|---|---|
| **Raycast** (Mac; Windows since 25 Aug 2026, **R**) | Tools for its AI with a confirmation before each ([Tool.Confirmation](https://developers.raycast.com/api-reference/tool), **C**) | *Quicklink* `sukrara://say?text={argument name="…"}`: deeplinks and typed values ([manual](https://manual.raycast.com/quicklinks), **C**) |
| **PowerToys Command Palette** | A .NET program, catches text nothing else matched ([docs](https://learn.microsoft.com/en-us/windows/powertoys/command-palette/extensibility-overview), **C**) | *Bookmark* with `{query}` ([docs](https://learn.microsoft.com/en-us/windows/powertoys/command-palette/overview), **C**) |
| **Stream Deck** | GlucoGlow shows glucose from Nightscout, Libre or Dexcom ([listing](https://marketplace.elgato.com/product/glucoglow-1d35bd12-4ae4-4378-9125-5de07e5f319a), **C**); Elgato's MCP server presses keys for an AI (7.4, May 2026, **R**) | *Open website* on a key: *Log…* (?) |
| **KRunner, GNOME** (Linux) | A small service of one's own; we have no Linux app to talk to | nothing to open. Scripts can read the phone's Nightscout-style API on the home network (exists, with its secret) |

- **The link**: `sukrara://say?text=9 de rápida` opens Sukrara's small window with the sentence understood and the amounts filled in; Return saves. The Mac app already answers `sukrara://treatment/new`. Windows and Android would take the same words.
- **It must never save by itself**: any web page can open a link. Text over some length, or from nowhere the person knows, is only text in a box.
- Voice in these tools is their own dictation, so languages are theirs. **S. Now**, because it is the box that Windows and the Mac need anyway. A Raycast extension with the value in its search list: only if people ask.

## 8. Glasses

- **Meta (Ray-Ban, Oakley)**: Meta AI speaks Spanish in Spain since 18 Nov 2024 ([Meta](https://about.fb.com/news/2025/04/meta-ai-begins-roll-out-on-ray-ban-meta-glasses-to-even-more-countries-in-the-eu/), **C**). Its toolkit 1.0 (24 Sep; 1.2.0 of 17 Dec) gives phone apps on-device transcription and "Hey Meta, start *app*" (the app's name only, no sentence behind it, **R**). **Both are marked experimental, and "apps using them cannot be published yet"** ([changelog](https://github.com/meta/meta-wearables-dat-android/blob/main/CHANGELOG.md), **C**). Languages of that speech: **?**. Submissions for the rest opened on 10 Dec ([CTOL](https://www.ctol.digital/news/meta-ai-smart-glasses-third-party-app-developer-ecosystem/), **R**). Terms: the technology isn't "a medical device unless otherwise specified in writing by Meta" (**C**).
- **Google's (Samsung, Gentle Monster, Warby Parker)**: on sale since 10 Dec, "only available for use with Google accounts from the United States and South Korea" ([Google](https://blog.google/innovation-and-ai/technology/xr-ar/google-intelligent-eyewear-collections-pre-order/), **C**). Apps run on the phone and speak through the glasses ([Android blog, December](https://developer.android.com/blog/posts/start-building-audio-experiences-for-intelligent-eyewear-today), **C**): what is built for the phone would carry over. Europe: 2027 by hearsay (**R**).
- **Even G2** (€699 in the EU, **R**; a text display, 4 microphones, no speaker): apps are web pages in its phone app. They reach only https addresses named in advance ([docs](https://hub.evenrealities.com/docs/build/networking), **C**); the phone itself is undocumented. Review: "No medical diagnosis" (**C**). Two glucose apps exist, one through its author's relay, one that each person builds for their own Nightscout ([1](https://github.com/Bhanu047/glucose-hud-g2), [2](https://github.com/kaloyansarafov/EvenDex)): someone with Sukrara's Nightscout upload can use those.
- **All of them are also a headset**: Sukrara's own listening, started with the headset's button, works through any of them without a line for glasses. That is the reason to wait calmly.

## 9. Messages: ask and log in a chat

| | Without a server of ours? | Who reads it | Verdict |
|---|---|---|---|
| **Telegram** | **Yes**: the phone itself can be the bot, asking Telegram for new messages ([FAQ](https://core.telegram.org/bots/faq), **C**); each person makes a bot and pastes its key | **Telegram**: cloud chats are kept on its servers; only secret chats, between two people, are end-to-end ([privacy](https://telegram.org/privacy), **C**; that bots have none: *inferred*) | no |
| **WhatsApp** | No: a public https address and a business account. Policy: "Don't use WhatsApp for telemedicine or to send or request any health related information", if the law asks more than it gives ([policy, 1 Jan 2026](https://whatsappbusiness.com/policy/), **C**) | Meta | no |
| **Signal** | No official way; an unofficial program that has to be updated every few months (**R**) | nobody | no |
| **A Nostr chat app** | **Yes, and it is what we have**: the phone already answers sealed requests over Nostr; a private message is the same envelope | nobody | an experiment, later |
| **SMS** | Yes; AndroidAPS has done it for years: `BG` answers with the glucose, a bolus needs a code (**C**) | the operator | no: followers have Sukrara |

- What a bot is really for: the family's group ("¿cómo está?") and people who live in one app. Both have a follower's Sukrara, end to end. Federico (section 2) shows the wish is real, in Spanish: text, a voice note or a photo, then *save / correct / discard*.
- The Nostr chat is the only one that costs no privacy. But who has diabetes and a Nostr chat app? Almost nobody. Its worth is as a **test bench for the shared door**: a person writes to their own phone, from any device, with nothing else built.

**Also looked at:** other voice wearables. Omi, Plaud, Bee and Sandbar's ring let an AI read their notes; only Omi and Pebble's ring run actions (**R**). None is a reason to build. **Gluroo** logs with Siri and lets Alexa only read (see [people-safety](people-safety.md)).

## 10. What one list can give

**The list** (data in `contracts/`): `ask` (now, night, time in range, last entries), `log` (one or more of rapid / long / carbs / note, and when), `correct` (what waits, or the last by voice), `mute`; for each: name, parameters, a description for a model, words and number rules in es / ca / en, answers, and **cases**: sentence in → what is understood → card and spoken answer.

**The door**, once, in Android's Kotlin (the iPhone and Windows run it; the Mac needs its Swift twin on the same cases): sentence, language, device → card, spoken answer, and an id to save, correct or drop.

| Comes in as words (the door understands) | Comes in as filled fields (a model understood) |
|---|---|
| Pebble dictation · the notification's answer · the link · the ring's side door · Garmin after recognition · Meta's transcription · a chat message | the Pebble plugin's actions · AppFunctions (A) · App Intents (B) · MCP (C) · App Actions |
| Needs the word rules | Needs only the same checks: limits, unusual for this person, confirm |

- **Generated**: the plugin's `package.json` part (its JSON Schema is MCP's), an MCP tool list, App Actions' JSON, Raycast's tools, the watches' texts and cards, the tests on every platform.
- **By hand**: the listening screen per watch, the ring's request, Garmin's recording, the window behind the link.
- The watch keeps no rules: it sends words and draws the card it gets.

## 11. To prove before building
1. **Pebble, both phone apps**: 30 sentences of the owner's in Spanish and 30 in Catalan, by dictation (cloud, offline, Gravel small and base): how many arrive with kind and number right? Half doses and short ones on purpose. *Decides the languages we promise.*
2. **The time** from the press to our card, phone locked in a pocket, 20 times. Over about 5 s people will press buttons instead.
3. **The reply in a notification** on a Pebble: how many presses to the microphone, and what arrives?
4. **The ring's side door**: *Webhook only* to 127.0.0.1 with the phone locked; Wi-Fi off. Needs a ring.
5. **Garmin**: a throwaway app that records 4 s and posts it: time, size limit, and does Android's recogniser accept it with the screen off?
6. **Garmin, no code**: "OK Garmin, abre Sukrara", and *Phone assistant* with a question for Gemini.
7. **Win+H** in Spanish into a plain box: the same 30 sentences.

## 12. Not found out
- Whether the ring is sent to Spain, and what the customs add; what Core and Wispr Flow keep of a recording (their privacy texts weren't read).
- Meta's speech languages: its docs answered with an error. Its own date for the 10 December submissions wasn't seen, only CTOL's.
- Which Garmin watches allow recording: the SDK's list is for sound in *or* out.
- A rule of Pebble's store on health or medicine: none found in its terms and licence by searching their words.
- If Copilot on Windows reads the MCP list today: no page says so, none denies it.
- Reddit and Discord, where Pebble and Garmin people talk, weren't readable here.
