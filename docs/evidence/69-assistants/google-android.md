# Google's assistants and Android phones

One of the research files behind [docs/69](../../69-assistants.md), December 2026. Its proposals are the researcher's; what was chosen is in the report.

Marks: **C** read in the maker's docs, source or terms · **R** reported by someone · **?** unknown. *Inferred* = my conclusion from C facts, not tested. Nothing was tried on a phone. Dates are the page's own "last updated" or the article's.

## 1. The answer

1. **There is now a right door, made for an app like ours, but Google decides who goes through it.** *AppFunctions* ("Android MCP"): Gemini calls Kotlin functions inside the app, on the phone, no server. Google recommends it "when your user journey uses end-to-end encryption or sensitive local device data … or when there's no server endpoint available" ([Android Developers blog, November](https://developer.android.com/blog/posts/android-intelligence-system-in-app-agents-ads), **C**). The library is stable since 18 November 2026. Gemini calls an app only after it is admitted to the *Connected Apps Platform* preview: "currently limited to selected production-ready apps in supported categories" (same post, **C**), developers in the US only ([TechCrunch, 28 Oct](https://techcrunch.com/2026/10/28/as-ai-agents-reshape-the-web-google-opens-gemini-and-search-to-more-apps/), **R**). Health is not among the published categories. **So today, from Spain: no.**
2. **In the EU the lock has a date.** The Commission's decision of 16 July 2026 obliges Google to open AppFunctions to *any* AI assistant in Android 18, "by 1 August 2027 at the latest" ([Q&A](https://digital-markets-act.ec.europa.eu/businesses-portal/interoperability/alphabet-specification-proceedings-interoperability-ai-services_en), **C**). The same functions would then serve ChatGPT, Claude, Perplexity and others on the phone, where the person allows it.
3. **What works for everyone now is our own listening**: a microphone in the treatment dialog that already exists, speech recognition by the phone, plain rules in Spanish, Catalan and English. It does all of the owner's sentences, also with the phone locked, without Gemini, Google's permission or a server. It can start from a tile, the lock-screen notification, a headset's button, a double tap on a Pixel's back. xDrip+ has had the simple version for years.
4. **Don't use Gemini Nano / ML Kit GenAI for it.** Its terms forbid use "in any manner that is overseen by or requires clearance or approval from a medical device regulatory agency", apps "likely to be accessed by individuals under the age of 18", and production use of anything experimental, which function calling still is ([terms](https://developers.google.com/ml-kit/genai-terms), **C**). Children wear sensors.
5. **App Actions are dead** ("deprecated, and no new integrations are accepted", [docs, 21 Dec](https://developer.android.com/develop/devices/assistant/overview), **C**) and **Google Assistant on phones is gone** since September 2026.

**Order I would build:** one shared list of actions → our own listening → the same actions as AppFunctions, off until the person turns them on → "play my glucose" in the car → wait for Google or the EU date. The first two are useful whatever Google does.

## 2. AppFunctions, in detail

| Question | Fact |
|---|---|
| Library | `androidx.appfunctions` 1.0.0 stable 18 Nov 2026; 1.1.0-alpha02 (16 Dec) adds hints (read only / destructive / confirms by itself) and **asking back** ([releases](https://developer.android.com/jetpack/androidx/releases/appfunctions), **C**). The overview still says "experimental preview … subject to change" ([23 Dec](https://developer.android.com/ai/appfunctions), **C**) |
| Phones | Android 16 and up: all of ours. Needs compileSdk 37 and Android Gradle Plugin 9.1 ([docs](https://developer.android.com/ai/appfunctions/add-appfunctions), **C**) |
| Who may call | Another app needs `EXECUTE_APP_FUNCTIONS`. Either only privileged system apps get it, or (a switch in 16 QPR2 and 17) any app may hold it but must be "on a device allowlist" and "subject to user approval" ([Android 17 manifest](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/core/res/AndroidManifest.xml), **C**). The allowlist is per caller and names the target apps or `*` ([source](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/services/appfunctions/java/com/android/server/appfunctions/allowlist/SystemAppFunctionAllowlistReader.java), **C**) |
| Our own calls | An app may always call its own functions (**C**): testable today, and usable by our own listening |
| What we learn | Each call brings the caller's package and signature ([reference](https://developer.android.com/reference/android/app/appfunctions/AppFunctionService), **C**): we can allow Gemini and not another, and write "by Gemini" in the treatment |
| Consent, **a trap** | Until an app sets `PROPERTY_SUPPORTS_APP_FUNCTION_USER_CONTROL` (Android 17.2), the system gives an allowed caller "'always allow' access by default" ([reference](https://developer.android.com/reference/android/app/appfunctions/AppFunctionManager), **C**). We must set it, and keep the functions disabled (`setAppFunctionEnabled`) until the person turns them on |
| Without Google | If the allowlist provider doesn't answer, the source **allows** the call (error `PROVIDER` → true, **C**). *Inferred:* on a phone without Google's provider and with those switches on, any app with the permission could read the glucose. One more reason for "off by default, per caller" |
| Asking back | The function throws `AppFunctionInputRequiredException` with a form, or a screen of ours to open; what was said so far comes back sealed ([reference](https://developer.android.com/reference/androidx/appfunctions/AppFunctionInputRequiredException), **C**). Whether Gemini handles it: **?** (10 days old) |
| Locked phone | No lock check in Android's own service (**C**); Gemini decides (section 4) |

**What it takes to be in Gemini** ([guide, 16 Nov](https://developer.android.com/ai/appfunctions/create-manage-connected-apps), **C**): be admitted; create an "Android MCP" connected app tied to the Play app; one category, for good; name, icon, 3 capabilities, 3 or 4 example prompts, terms and privacy URLs, per language (the guide's example is `es-ES`); upload an app bundle; name testers (@gmail.com), who can use it **without a review**, on exactly that version. The review runs with the Play production release. Then it is available "to users in the countries and languages targeted by your Play app". So once admitted, Spain and Spanish need nothing more, and the owner could use it as a tester first.

**What Gemini has today** ([availability table](https://support.google.com/gemini/table/17434654?hl=en), read 26 Dec, **C**): more than 70 apps. Those marked "Android devices only" are Google's own (Phone, Messages, Find Hub), WhatsApp and the phone makers' (Samsung, Xiaomi, OPPO, OnePlus… notes, calendar, gallery). **I found no independent app on the phone-only route.** The *Health* group: Calm, Cost Plus Drugs, Peloton, Strava, Zocdoc: through web servers, 18+, English, US only (Strava also Brazil). No glucose, no Health Connect, no Google Health.

**The published categories** ([28 Oct](https://developers.google.com/connected-apps/mcp/vertical-journeys), **C**): music, content creation, groceries, property, local services, events, productivity, CRM, small business finance; "additional categories will be coming soon". The console's own list is behind the sign-in: **?**.

**Rules that decide** ([Connected Apps policy, 14 Dec](https://developers.google.com/connected-apps/connected-apps-policy), **C**). Nothing on health, medicine or insulin. But:
- Tools "that alter persistent state, modify resources, delete data" must be marked destructive or have "required confirmation (HITL)". So Gemini may confirm each log: good for us.
- "The creation of wrapper applications, alternative clients, or feature extensions that rely primarily on a pass-through of another platform's APIs is strictly prohibited." Reading the sensor by Bluetooth is not that; Dexcom Share or CareLink as a source could be taken for it. A real risk in review.
- Quality guide ([28 Oct](https://developer.android.com/ai/appfunctions/quality-guidelines), **C**): "Perform only safe, non-destructive tasks that the user would normally do in your app"; share only what "isn't highly personal or confidential, or data that the user explicitly consents to share for the action".
- Google Play, 29 Oct 2026: AppFunctions "must comply with all existing Google Play policies" and may not deceive agents, bypass security or interfere with other apps ([announcement](https://support.google.com/googleplay/android-developer/answer/18100766?hl=en), **C**).

**What Google sees** ([Gemini privacy hub](https://support.google.com/gemini/answer/13594961?hl=en), **C**): the function runs on the phone, its answer goes to Gemini. Data from connected apps can be in the Gemini history (18 months by default), used to improve Google's services, and seen by human reviewers; reviewed chats stay up to 3 years. With history off a chat is still kept about 2 months, and connected apps other than Device assistance, Phone, Messages and WhatsApp don't work. Sukrara's switch must say this in one line: the reading would leave our end-to-end encryption.

**The other route, Gemini tapping through apps** ("Computer Control"): only for assistants the phone maker preloads, and a limited list of target apps ([docs](https://developer.android.com/ai/computer-control), **C**); 134 found in a hidden list ([Android Authority, Nov](https://www.androidauthority.com/google-gemini-task-automation-target-apps-list-3734443/), **R**); Spain in no country list I found (**R**). A model tapping numbers into an insulin form is the last thing to want.

## 3. What is left of Google Assistant

| Where | State |
|---|---|
| Phones, tablets, Wear OS, headphones, Android Auto | Removed from 3 / 4 September 2026 over some weeks, no way back ([Google's thread](https://support.google.com/assistant/thread/457649886), **C** for the date and that it covers watches, headphones and car systems paired to the phone; [overview, 11 Dec](https://felloai.com/google-assistant-shutdown/), **R** for the rest) |
| Speakers and displays | Until 2 August 2027 (**R**; [speakers](speakers.md)) |
| Cars with Google built in | Gemini replaces it, no end date for Assistant (**R**) |
| For developers | App Actions, built-in intents, `shortcuts.xml` capabilities: closed (**C**). Our *Read glucose aloud* shortcut stays a tap, not a phrase |

## 4. Gemini by situation, with an app like ours

| Situation | What Gemini can do | With Sukrara |
|---|---|---|
| Unlocked phone | Spanish complete. **Catalan is supported, but without "Hey Google" and "some Gemini action features"** ([languages](https://support.google.com/gemini/answer/14579026?hl=en&co=GENIE.Platform%3DAndroid), **C**) | Only through AppFunctions |
| Locked phone | With *Use Gemini without unlocking*: general questions, alarms, notes, reminders, **reading and answering messages in notifications**. For personal content it "will ask you to unlock your phone first" ([lock screen](https://support.google.com/gemini/answer/14576209?hl=en), **C**) | A glucose question will probably ask to unlock: **?** |
| Earphones | "Hey Google" or the earphone's gesture. *Only require one unlock*: after one unlock it answers as if unlocked until you take them off, only on Gemini / Assistant earphones that notice being worn ([headphones](https://support.google.com/gemini/answer/15456140?hl=en), **C**) | The best hands-free case, once admitted |
| Gemini Live (the open conversation) | Can't start on a locked phone; uses a fixed list of apps: Google's, the phone makers', music ([Live](https://support.google.com/gemini/answer/15274899?hl=en), **C**) | The owner's conversation ("Ai, perdón…") would be the normal chat, not Live |
| Android Auto | Gemini worldwide ([20 Oct](https://blog.google/products-and-platforms/platforms/android/android-auto-cars-with-google-built-in-gemini-personal-intelligence/), **C**). For AppFunctions the supported platform is "Android mobile devices" (**C**); in the car: **?** | **Media works:** Gemini hands "play X on App" to a media app ([docs, 22 Dec](https://developer.android.com/media/implement/assistant): "applies to Gemini too", **C**). Section 5 |
| Cars with Google built in | The same, for an app installed in the car | Not us today |
| Wear OS | Gemini on Wear OS 4 and up; app permissions follow the phone ([help](https://support.google.com/wearos/answer/16401122?hl=en), **C**). For developers: "Voice Actions and Assistant App Actions aren't supported at this time except for Wear OS apps in China" ([docs](https://developer.android.com/training/wearables/user-input/voice), **C**). AppFunctions on watches: announced in May (**R**), no documentation found | A spoken **reply to a notification** works (section 5) |

## 5. Ways without anybody's approval

| Way | How | Verdict |
|---|---|---|
| **"Pon mi glucosa en Sukrara", in the car** | Sukrara as a media app: Gemini gives us the words (`onPlayFromSearch`), we speak the sentence as the "track". About 70 % of 56 tries worked with the app's name said, 12 % without (a modified music app, [Dec](https://github.com/MorpheApp/morphe-patches/pull/6601), **R**). On phones Gemini starts only Spotify and YouTube Music ([a developer, Nov](https://github.com/0xharkirat/live_darbar/pull/35), **R**) | **Solid mechanism, odd phrase, asking only.** Risk: Google Play. GlucoDataHandler moved its car part to a separate app because it "does not fullfill Google PlayStore policies" ([README](https://github.com/pachi81/GlucoDataAuto), **R**). Our car card today copies the music app's, it isn't a media library: this is new |
| **Answering a notification by voice on the watch** | A notification with a *Say treatment* reply field: the watch offers dictation, also for a phone-only app ([docs](https://developer.android.com/training/wearables/notifications), **C**). The text goes to our own rules; the notification answers with what was saved and *Undo* | **Solid and hardly used.** Wear OS only |
| **Gemini reads and answers that same notification** | "Lee mis mensajes de Sukrara." "Responde: 9 de rápida y 16 de lenta." Works locked with two settings on, "being released gradually" ([help](https://support.google.com/gemini/answer/15235441?hl=en), **C**) | **A trick.** The glucose dressed as a chat message; needs a live notification; Gemini may shorten what it reads and rephrase what it sends. After attacks through notifications Google tightened it (June, **R**, [report](https://thehackernews.com/2026/06/whatsapp-slack-notifications-could.html), seen only as a search summary). One experiment, not a promise |
| **"Open Glucosa": a second icon** | Gemini opens any app by name (same page, **C**). The icon speaks the sentence and closes | **A trick that should work**, unlocked, asking only. Clutters the app list: only if turned on |
| **Calendar, Keep, reminders** | "Pon en el calendario: Sukrara 9 rápida"; we read the calendar | **No.** Insulin in Google's calendar, minutes late, no confirmation, and a wrong entry quiets alerts |

**Health Connect and Google Health.** Sukrara already writes glucose to Health Connect (off by default). The Gemini assistant doesn't read it: nothing like it in its table (**C**). The *Google Health Coach*, a chat inside the Google Health app, can: glucose comes in through Health Connect ([help](https://support.google.com/googlehealth/answer/17068213?hl=en), **C**) and it answers questions on connected data. It needs Google Health Premium, a Fitbit or Pixel Watch and 18 years; **Spain is on the list** ([help](https://support.google.com/googlehealth/answer/16961408?hl=en), **C**). So a person with a Pixel Watch may already ask "how was my glucose last night?" about our readings (*inferred*). Google: "Do not use your coach for a serious disease or condition." Insulin can't go this way: Health Connect has no type for it ([types](https://developer.android.com/health-and-fitness/health-connect/data-types), **C**).

## 6. Other assistants on Android

- **ChatGPT, Perplexity, Claude…:** some can be the phone's assistant app, but can't call other apps in general. Perplexity on the Galaxy S26 reaches Samsung's own Notes, Calendar, Clock (**R**). ChatGPT's app of 20 December has unreleased code for the same, and asks for `EXECUTE_APP_FUNCTIONS` ([Android Authority](https://www.androidauthority.com/open-ai-hey-chatgpt-wake-word-samsung-phones-3748523/), **R**). Here the EU decision pays: App Functions "can be accessed by AI services without being reserved anymore for Google services" (**C**). Draft terms by 1 February 2027, assistants apply for certification from 1 May 2027 (**C**).
- **Bixby:** outside "capsules" look dormant: last tool September 2024, sold in the US and South Korea ([inhomes.ai, Nov](https://inhomes.ai/vendors/samsung), **R**). Skip. Nothing found on Bixby calling apps like ours.
- **GrapheneOS and phones without Google:** no speech recogniser; the built-in voice speaks US English only ([usage guide](https://grapheneos.org/usage), **C**), so *Read glucose aloud* in Spanish needs another voice app there too. Another assistant app can be chosen, but was forgotten at each restart on a phone without a recogniser ([issue 9145](https://github.com/GrapheneOS/os-issue-tracker/issues/9145), Nov, now closed, **R**). **Our own listening with its own speech model is the only thing that works here**, and gives these phones everything, fully private.

## 7. Our own voice on Android

**Hearing:**

| Engine | Spanish | Catalan | The sound goes to | Notes |
|---|---|---|---|---|
| The phone's recogniser (`SpeechRecognizer`) | Yes | Online yes (*from memory*), offline **?** (ask it: `checkRecognitionSupport`) | Google or Samsung unless offline; "prefer offline" "may have no effect" ([docs](https://developer.android.com/reference/android/speech/RecognizerIntent), **C**) | Nothing to ship. Takes our words as a hint (*rápida, lenta, unidades*, `EXTRA_BIASING_STRINGS`, **C**) |
| ML Kit GenAI speech | Yes: *Advanced* on Pixel 10 / 11, Galaxy S26 and others; *Basic* in beta elsewhere | Not listed ([docs](https://developers.google.com/ml-kit/genai/speech-recognition/android), **C**) | The phone | **The terms of section 1.4.** Beta. Not on phones with an unlocked bootloader |
| Vosk (Apache 2.0) | 39 MB: 16 % of words wrong in one test; 1.4 GB: 7.5 % ([models](https://alphacephei.com/vosk/models), **C**) | 42 MB, error "TBD" (**C**) | The phone | Can be limited to numbers and our words, which should do far better: **?**, to measure |
| Whisper-type models by sherpa-onnx (Apache 2.0, active) | Yes | Yes (*from memory*) | The phone | Bigger, slower: **?**, to measure |

**Understanding: plain rules, not a model.** The sentences are short: numbers and some 40 words per language (*rápida, bolo, lenta, basal, hidratos, gramos, unidades, media, hace una hora, perdona, quería decir, borra*). Rules can be tested word for word from `contracts/`, answer the same on every platform, and *say when they don't understand*. ML Kit's models are also "blocked" while the app isn't on screen, "including from a foreground service" ([docs](https://developers.google.com/ml-kit/genai), **C**), and need a recent high-end phone. Google's cloud Gemini API has the same medical ban ([terms](https://ai.google.dev/gemini-api/terms), **C**).

**Starting it:**

| From | Works? |
|---|---|
| Microphone in the treatment dialog; widget, tile, notification button | Yes. The dialog already opens over the lock screen, saves and has *Undo*. A tap on a widget or notification lets the app use the microphone ([docs](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start), **C**) |
| **A Bluetooth headset's button, held** | Android sends an ordinary `VOICE_COMMAND` request that any app may answer ([source](https://android.googlesource.com/platform/packages/modules/Bluetooth/+/refs/heads/main/android/app/src/com/android/bluetooth/hfp/HeadsetSystemInterface.java), **C**); a wired one, locked: `VOICE_SEARCH_HANDS_FREE` ([source](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/services/core/java/com/android/server/media/MediaSessionService.java), **C**). The person gives that button to Sukrara instead of Gemini. **Almost hands free, nobody's permission.** I know no diabetes app that does it |
| Pixel *Quick Tap*, two taps on the back | Opens a chosen app ([help](https://support.google.com/pixelphone/answer/7443425?hl=en), **C**): needs an icon that listens |
| Power button held, as the phone's assistant app | Any app can (`VoiceInteractionService`), also over the lock screen (**C**). It takes Gemini's place: never suggested |
| "Hey Sukrara" | No: the hotword permissions are for preinstalled apps (**C**). A microphone always open would cost battery and show the green dot all day |

## 8. The owner's sentences

| | Own listening | AppFunctions + Gemini, once admitted | Car, as media | Reply on Wear OS |
|---|---|---|---|---|
| "¿Cómo estoy de glucosa?", with trend | Yes | Yes | Yes ("pon mi glucosa…") | No |
| "¿Qué tal la noche?", time in range | Yes, set questions | Yes, any wording, follow-ups | Set questions | No |
| "18 de lenta y 4 de rápida" | Yes | Yes: one function, optional amounts | No | Yes |
| "me he puesto 9 unidades" (= rapid) | Yes, our rule | Yes, said in the description | No | Yes |
| "Ai, perdón, quería decir 9" | Yes, the last entry | Yes: a *correct the last one* function | No | Yes |
| Asks back | One question at most | Yes | No | No |
| Languages | ES, EN; CA if the tests are good | ES, EN; CA with limits | As Gemini | The watch keyboard's |
| Locked / hands free | Yes / headset button | Probably asks to unlock / the right earphones | – / yes | Yes / one tap |
| In Spain today | **Yes** | **No** | **Yes**, Play review a risk | **Yes** |

## 9. Confirming, and what a wrong entry does

- Gemini: a tool marked destructive or "confirm" gets a prompt before it runs (policy above, **C**; how that goes by voice: **?**).
- Ours: fill the dialog, **say and show what was understood** ("Rápida 9, lenta 16"), save by itself after a few seconds unless stopped, *Undo* stays. That is "guarda según voy diciendo". xDrip+ shows each amount as a button to accept ([source](https://github.com/NightscoutFoundation/xDrip/blob/master/app/src/main/java/com/eveningoutpost/dexdrip/Home.java), **C**). In Stanford's trial of insulin by voice nothing entered the log before it was repeated and agreed ([protocol](https://cdn.clinicaltrials.gov/large-docs/11/NCT05081011/Prot_001.pdf), **R**).
- Numbers are the danger: *dos / doce, seis / dieciséis, sesenta / setenta*. An amount far from the person's usual one asks first.
- **To decide:** an entry by an assistant quiets no alert until the person has seen it on a Sukrara screen or said yes. One rule that removes the worst case on every platform.
- A follower's phone answers for the person it follows: every answer must say whose glucose it is.

## 10. Google Play on health and AI

- Already ours: health declaration, privacy policy, and proof as a medical device or the text "not a medical device and does not diagnose, treat, cure, or prevent any medical condition" ([policy](https://support.google.com/googleplay/android-developer/answer/16679511?hl=en), **C**). I found no rule against voice logging or an assistant reading glucose.
- New if built: the microphone permission with its reason, the assistant and Google named in the privacy policy, the data safety form.
- **?** Whether Gemini calls a Sukrara installed from GitHub or IzzyOnDroid: Google ties a connected app to a Play app and the bundle version submitted.

## 11. Who did it for diabetes

- **xDrip+**: a microphone in the treatment menu; a word list sorts what it hears into *rapid, carbs, blood, time*; the phone's language (**C**, source above). Its watch version hung on "OK Google, take a note" and broke: the treatment vanished before the approval screen ([forum, about 2019](https://forum.fudiabetes.org/t/xdrip-watch-spoken-treatment/8224), **R**). Lesson: never depend on a borrowed phrase.
- A user asked xDrip+ for Google Assistant in 2024, for running with earphones: hearing the value every five minutes is "quite annoying", people want to ask "whenever they want" ([discussion](https://github.com/NightscoutFoundation/xDrip/discussions/3406), **R**). That is the use case.
- **No diabetes app with AppFunctions**: four code searches on GitHub (glucose, insulin, Nightscout, health), no hit. Not proof, but we would be among the first.
- No Reddit or forum thread found on asking Gemini for glucose.

## 12. One list, and what stays by hand

One file in `contracts/`, say `assistant/actions.json`: about 8 actions (*glucose now, a period's summary, last treatments, log, correct the last, undo, mute, unmute*) with parameters, limits, read or write, texts in ES / EN / CA, answers from `contracts/graph/spoken`; and the sentences with what each must become (150 or more, misheard ones too).

| Part | Shared or generated | By hand | Size, my estimate |
|---|---|---|---|
| What each action does | One Kotlin handler that everything calls; the iPhone and Windows run Android's Kotlin | – | 300 to 500 lines |
| AppFunctions | Names and descriptions (they are what the model reads), checked against the list by a test | The annotated service: the library wants static Kotlin | 200 to 300 lines, a settings page |
| Rules for sentences | Words and cases as data, one Kotlin engine | The Mac: that engine or its own | 400 to 600 lines and data |
| Listening | – | Screen, states, microphone, choice of engine | 500 to 800 lines |
| Car as media; watch reply | The same handler | The media service; the notification | about 200 lines each |

## 13. Prove first, in this order

1. **Rules on real speech.** 50 sentences each in Spanish, Catalan and English by three people, through the Pixel's recogniser online and offline, and Vosk with a small vocabulary. Count wrong *numbers*, not wrong words. Decides whether Catalan ships and what GrapheneOS gets.
2. **The headset button**, with a throwaway app: does holding it open us with the phone locked, on the owner's earphones, on a Pixel and a Samsung? With Gemini's own earphones the maker's gesture may win.
3. **AppFunctions without Google:** three functions in a debug build, called by `adb shell cmd app_function` and Google's open test agent ([docs](https://developer.android.com/ai/appfunctions/add-appfunctions), **C**). Does a model pick the right function for the owner's sentences?
4. **Apply for the preview** ([form](https://connected.google.com/console/help/?apply)): the owner's decision, in their name, asking which category a health app has. Nothing depends on the answer.
5. **Car:** "pon mi glucosa en Sukrara" with a tiny media service, 20 tries.
6. **Gemini and a notification:** read and answer a debug notification with a reply field, locked, in Spanish.
7. **Google Health Coach**, if someone near has a Pixel Watch and Premium.

## Couldn't find out
Whether the console has a health category; whether anyone outside the US was admitted; whether Gemini asks to unlock for an AppFunction, calls them in the car or from a watch, or refuses insulin on its own judgement (its help says that with fitness apps it "does not log any sensitive health data"); offline Catalan on Pixels; whether copies from outside Play count.

## The microphone on Android, measured

26 December 2026, for the treatment form's microphone ([FEATURES.md](../../FEATURES.md#say-a-treatment-android)). **On an emulator** (Android 16 QPR1 with Google Play), **with synthetic
voices** fed to the recognisers as files (`EXTRA_AUDIO_SOURCE`), no room and no microphone. **Not with real people, and not on a real phone**: read it as what each recogniser can and can't
do, never as how often it is right. **M** = measured here.

An Android phone can have two recognisers, and they are different things (**M**):

| | On the device | The one the phone uses for every app |
|---|---|---|
| Who it is | *Android System Intelligence* (`com.google.android.as`), without the `INTERNET` permission | *Speech Recognition and Synthesis from Google* (`com.google.android.tts`) |
| Made with | `createOnDeviceSpeechRecognizer` | `createSpeechRecognizer` |
| Says which languages it has | yes: installed, pending, supported (`checkRecognitionSupport`) | no: error 14 |
| Spanish (Spain) | supported, 49 MB to download: Android's own dialog asks, and it waits for Wi-Fi (*pending*) | yes, streamed to Google |
| **Catalan** | **not among its 31 languages**: error 12 | **yes, streamed to Google**: "apunta sis de ràpida i 30 grams d'hidrats" |
| `EXTRA_PREFER_OFFLINE` | – | obeyed: error 13 or 12 instead of streaming |
| Switching language by itself | among the installed ones | no effect |
| Our words as hints (`EXTRA_BIASING_STRINGS`) | no visible effect | no effect: "cinco" stays "Zico" |

- **Spanish on the device**: of 6 sentences all 6 were right among the first 3 readings, 4 or 5 in the first one. *Cuatro y media* came back as "4:30" too, in the second.
- Numbers come as words, as digits, or both in one sentence.
- **The final result came empty every time.** The words are in the last partial result that carries scores: the app reads that one.
- A recogniser made right after another was destroyed says error 11, and goes on: the app keeps one of each, and tries once more.
- Silence: the one on the device says error 7 after about 11 s; the other can hang. So the app has limits of its own (8 s without a word).
- **A pause** (the app's form, Android 16, Google's, 26 December): in Spanish *6 de rápida* and 1.2 s or 3 s of silence is a whole sentence for it, 4 of 4: it ended it about 0.8 s after the voice. In Catalan 1.2 s went by and both
  halves came; at 3 s it ended it. Asked for 3 s of patience (`EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS` and its *possibly* twin, as an int and as a long) it ended it just as soon.
- **How loud it is** (`onRmsChanged`): Google's says it, in Catalan too, about 40 times a second in a silence. A voice comes to 10 dB, the most it says; a quiet room is -2 to 0.4, a loud steady noise (-33 dBFS) 0.3 to 1.1.
- **Told to stop, it asks its server before it answers**: 0.1 s as ever, 2.6 s with everything the phone sends 2.5 s slower. The last words came with scores each time (*0.0* in Catalan, where it never has a better one).
- **Over the lock screen both listen**, with the permission given before.
- Catalan spoken to the Spanish recogniser is lost: "Emma epusat debut de lenta y cuatro de rápida". So the language is chosen, never guessed.

What the sources say (**C**):

- "The implementation of this API is likely to stream audio to remote servers"
  ([SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer)). The same page has `createOnDeviceSpeechRecognizer` deprecated from the next Android on, for the
  ordinary one with `EXTRA_PREFER_OFFLINE`, which "may have no effect" in some recognisers
  ([RecognizerIntent](https://developer.android.com/reference/android/speech/RecognizerIntent)). *On this phone* has to be looked at again then.
- Sound given to the recogniser on the device may not leave the phone, except when the person asks for it each time, or by privacy-preserving means such as differential privacy
  or a protected machine that its owner can't look into ([Android 16 CDD, 9.8.6](https://source.android.com/docs/compatibility/16/android-16-cdd#986_os-level_and_ambient_data), C-1-3). That it has no `INTERNET` permission is only
  recommended (C-SR-1); on the emulator it has none.
- A recogniser that listens can keep the sound of an alert away, so ours gives way to one: [docs/15](../../15-alerts.md#notification-behaviour-learned-on-the-way), *While a speech
  recogniser listens*.
- TalkBack stops talking when a microphone starts, unless headphones are on (`onMicrophoneActivated` in
  [VoiceActionMonitor.java](https://github.com/google/talkback/blob/229212fdf5842191d0a93fc95d9ca1423b346866/talkback/src/main/java/com/google/android/accessibility/talkback/VoiceActionMonitor.java)). So the start is a haptic.
- Material has the microphone as an icon *inside* a text field, for speech into that field ([text fields](https://m3.material.io/components/text-fields/guidelines)). Ours fills in the whole form, so it stands outside
  every field.

Still to measure, on a real phone: [QA.md](../../QA.md) Q42.
