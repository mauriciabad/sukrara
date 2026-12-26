# Alexa, Google's speakers, spoken alerts

One of the research files behind [docs/69](../../69-assistants.md), December 2026. Its proposals are the researcher's; what was chosen is in the report.

Scope since the split: Alexa, Google Home / Nest, other speakers in one line each. Home Assistant, Homey, SmartThings,
openHAB and OVOS: [home-assistant](home-assistant.md).
Marks: **C** read in the maker's docs or in source · **R** reported by someone · **?** unknown · *(mine)* my conclusion, not tested.
Nothing here was run: no speaker, no account, no console.

## Conclusion
1. **The best thing a speaker can do for us needs no assistant, server or account: the phone itself talks to the
   bedroom speaker over the home Wi-Fi.** Google / Nest speakers, everything with Google Cast, and Sonos accept a
   sound straight from an app in the same network. A Kotlin app that does this with recorded messages exists (1,560 lines without its screens). The words are
   made by the phone, so **Catalan works**, and it doesn't depend on Google Play services. Echo has no such door.
2. **Asking Alexa works through a classic custom skill**, in Spanish from Spain. It needs one public web address of ours (or a
   free-tier Lambda) that can keep **no database**: the linked account's token can carry the follower key. That
   address and Amazon would both be able to read the glucose, which ends "end-to-end encrypted" for whoever links it.
3. **Logging by voice with Alexa is possible and has a precedent** (My Jade logs insulin units, with undo), but Amazon's health
   rule 3a leaves Europe to its discretion, and on Alexa+ people must say the word "skill". Read first, writing second.
4. **Alexa+'s own kit is an MCP server**, the same thing [ai-chats-no-server](ai-chats-no-server.md) is about. Today: private preview by request, only US examples, an
   answer in under 500 ms. Don't build for it; make the chats' server so that it could be used later.
5. **On Google's speakers an outside developer can't answer a question.** That ended in June 2023 and Gemini for Home hasn't brought it back.
   Asking there means going through a home system (F).
6. **No platform lets an app promise a night alarm.** Google forbids it by name, Amazon forbids "life-saving" claims, and Do
   Not Disturb silences Alexa's announcements. Whatever we build is *an extra voice*, never the alarm.

## 1. Alexa: what works in Spain
| Door | State, December 2026 | Spanish (Spain) | For us |
|---|---|---|---|
| Alexa+ (the assistant) | Early Access in Spain since [23 April 2026](https://www.aboutamazon.es/noticias/dispositivos/alexa-disponible-espana-nueva-generacion) (C); still so in [November](https://wwwhatsnew.com/2026/11/15/alexa-plus-gemini-google-home-espana-precio-privacidad/) (R). Later 22.99 € a month, free with Prime | Yes. **No Catalan**: "Español (España)" only ([Amazon.es](https://www.amazon.es/nuevaalexa/dp/B0DMYJ4BTL), R from a search extract) | Many Echos still run classic Alexa, so both have to work |
| **Classic custom skill** | Open to everybody, not announced as ending (C: [Deprecated features](https://developer.amazon.com/en-US/docs/alexa/ask-overviews/deprecated-features.html), 22 Dec 2026) | es-ES (C) | **The way to ask** |
| Alexa-hosted skills (free hosting by Amazon) | **Closed**: "Starting December 8, 2026, you can't create Alexa-hosted skills"; existing ones out by March 2027 (C, same page) | | Gone 18 days ago; most tutorials online still use it |
| Skill Blueprints, Routines Kit | Blueprints closed 20 Nov 2026 ([R](https://www.datamanager.it/2026/12/come-creare-skill-alexa-guida-alexa-plus/)), Routines Kit 13 May 2026 (C) | | Gone |
| Name-free questions ("Alexa, what's my glucose?") | English only, and now only for skills not in the store ([C](https://developer.amazon.com/en-US/docs/alexa/custom-skills/understand-name-free-interaction-for-custom-skills.html)) | No | The person must name the skill |
| A skill's action inside a routine ([custom task](https://developer.amazon.com/en-US/docs/alexa/custom-skills/integrate-custom-task-with-alexa-routines.html)) | Beta (C) | Texts per language (C) | "Alexa, azúcar" → the skill answers. The way around the long name; asked for in [Nightscout #8060](https://github.com/nightscout/cgm-remote-monitor/issues/8060) |
| Smart home skill | Open; code must run in AWS Lambda ([C](https://developer.amazon.com/en-US/docs/alexa/smarthome/understand-the-smart-home-skill-api.html)) | es-ES for sensors, ranges and announcements ([C](https://developer.amazon.com/en-US/docs/alexa/device-apis/list-of-interfaces.html)) | Triggers routines (§5) |
| Screen widget (Echo Show) | Sugar Sense ships one (docs/46) | ? for es-ES | Later |

**Alexa+ add-ons** ([docs](https://developer.amazon.com/docs/alexaplus/add-ons/home.html), 3 Dec 2026, all C):
- Three kits: categories (restaurants, taxis…), **MCP Toolkit**, Smart Home AI Toolkit. We would only fit the MCP one.
- Access: "you request access to the **Private Preview**. After approval, you receive credentials"
  ([stages](https://developer.amazon.com/docs/alexaplus/add-ons/alexa-plus-add-on-development-stages.html)); "We're working with
  select partners" ([home page](https://developer.amazon.com/en-US/alexa/alexa-ai)). The examples list only `US`. Spain: not stated anywhere I found (?).
- Needs ([quickstart](https://developer.amazon.com/docs/alexaplus/add-ons/mcp-toolkit-quickstart.html)): a public URL, streamable HTTP, OAuth 2.1 with PKCE; no dynamic client
  registration; "round-trip query response latency of **less than 500 ms**". Tools are read only at deployment.
- It handles corrections well by rule: "when the customer corrects one detail, only that parameter changes"
  ([requirements](https://developer.amazon.com/docs/alexaplus/add-ons/functional-requirements)).

**Do classic skills work on Alexa+?** Yes, awkwardly, which is why Gluroo writes "[classic Alexa, not
Alexa+](https://gluroo.com/blog/releases/gluroo-2-3-26-apple-watch-app-dexcom-g7-on-your-phone-ai-assistants-alexa-more/)". I found no Amazon page with a compatibility list. What there is:
- Amazon to developers, 12 Feb 2026: "Adding the word 'skill' is the current mechanism by which we are able to ensure, in a non-deterministic, GenAI-powered
  environment, that skills get the correct traffic" ([quoted in the developers' tracker #10](https://github.com/SkillDevs-io/issue-tracker/issues/10), R, still open).
- To be opened by its plain name, each skill is put forward by hand with a form, **per skill and per region**, with no way to see if it was done ([#11](https://github.com/SkillDevs-io/issue-tracker/issues/11), R).
- Alexa+ adds a preamble ("To get back to Alexa+, say Exit"; [#9](https://github.com/SkillDevs-io/issue-tracker/issues/9), R), and follow-up prompts seem not to play ([#2](https://github.com/SkillDevs-io/issue-tracker/issues/2), R), which hurts any "9 units of rapid, right?".
- Voice does reach skills on Alexa+ in German, on an Echo Dot ([R, 2026](https://github.com/alams154/music-assistant-alexa-skill-prototype/issues/94)). Sugar Sense: "the short 'open' form is the reliable one" ([R](https://sugarsense.io/dexcom-alexa-blood-sugar)).

## 2. The least that would have to exist for Alexa
Limits (all C):
| What | Limit |
|---|---|
| Whole answer | "approximately eight seconds", progress messages included ([doc](https://developer.amazon.com/en-US/docs/alexa/custom-skills/send-the-user-a-progressive-response.html)) |
| Endpoint | HTTPS on 443 with a trusted certificate, and it must verify Amazon's signature ([doc](https://developer.amazon.com/en-US/docs/alexa/custom-skills/host-a-custom-skill-as-a-web-service.html)); or an AWS Lambda |
| Account linking | OAuth 2.0 authorization code, token answer in 4.5 s; suggested lifetimes: access ≥ 1 h, refresh ≥ 180 days or never ([doc](https://developer.amazon.com/en-US/docs/alexa/account-linking/requirements-account-linking.html)) |
| Token size | **No limit published** for our own tokens. Amazon caps the ones it issues itself at 2048 bytes ([doc](https://developer.amazon.com/en-US/docs/alexa/smapi/access-token-api.html), R from an extract). Stay under that |
| Spoken text / whole response | 8000 characters / 120 KB ([doc](https://developer.amazon.com/en-US/docs/alexa/custom-skills/request-and-response-json-reference.html)) |

**One skill for everybody without a database is possible** *(mine, from those limits and PROTOCOL-v2)*:
1. "Link" in the Alexa app opens our web page, which opens Sukrara on the phone. The person taps Allow; the phone makes a follower like any other (listed and revocable under Share with people).
2. The access token *is* the bundle: follower key, wearer's public keys, `sid`, current read key, relays, unit. About 260 bytes before sealing, sealed to our function's key. Nothing is stored by us.
3. A question arrives → the function opens a WebSocket to two relays, reads the newest hour chunk and status, decrypts, says THE sentence, forgets.
4. A revocation rotates the read key; the refresh call (each hour) looks up the new one, or fails and the link ends. That is today's protocol, unchanged.
5. Writing: the function publishes a writer's treatment and waits for the phone's echo (measured < 5 s). It fits in the 8 s but not by much; without the echo it must say "not saved yet", never "saved".

Cost: about nothing. Lambda's always-free million requests a month still holds in 2026, but a new AWS account on the free plan closes after 6 months unless it is moved to the paid plan ([R](https://fastero.com/blog/aws-free-tier)). **The real cost is
trust**: the function sees the key and the value while it answers, Amazon keeps the token and hears both question and answer, and we would run a service with health data (GDPR) for the first time. The app would have to say so at the switch.

**With nothing hosted by us, today:** a person with their own Nightscout site can already make a *private* skill with
[Nightscout's plugin](https://github.com/nightscout/cgm-remote-monitor/blob/master/docs/plugins/alexa-plugin.md) (templates en, de, **es-ES**), and Sukrara uploads to Nightscout. About 15 steps in Amazon's developer
console, read-only, and a hosted site costs $6 to $12 a month ([prices](https://glucoscout.com/), 25 Dec 2026). A help page is all it needs from us.

## 3. The owner's sentences
| | Classic skill (es-ES) | Alexa+ add-on (MCP) | Google's speakers |
|---|---|---|---|
| "How am I?" with trend | Yes: "Alexa, pregunta a … cómo voy" | Yes, without a name (C, by design) | No |
| Two amounts in one sentence | Yes: "me he puesto {n} de rápida y {m} de lenta" as two `AMAZON.NUMBER` slots; decimals in the English examples ("two point five" → 2.5, [C](https://developer.amazon.com/en-US/docs/alexa/custom-skills/slot-type-reference.html)); "cuatro y medio": **?** | Yes ("design tools for one-shot extraction", C) | No |
| Free wording | Only near the example sentences we write. The free-text slot "cannot be combined with another intent slot" and needs a fixed phrase before it (C) | Yes | No |
| "Perdón, quería decir 9" | While the session is open; later only by naming the skill again | Yes (a rule of theirs) | No |
| Asks for what's missing, saves as it comes | Yes, dialog model (C); each amount can be saved at once. Reprompts on Alexa+ doubtful (R) | Yes ("elicitation", C) | No |
| Catalan | **No** (not a skill language, C) | **No** | **No** (not on [Google's list](https://support.google.com/googlehome/answer/16618650?hl=en), C) |
| Confirmation | Per value or for the whole intent, spoken, yes / no ([C](https://developer.amazon.com/en-US/docs/alexa/custom-skills/define-the-dialog-to-collect-and-confirm-required-information.html)) | We tell it to; the model does it (?) | |
| Who is speaking | Voice ID gives a `personId` if the person set it up (C) | ? | |

A speaker has a problem the phone hasn't: **anyone in the room, the television included, can log insulin, and a logged treatment
quiets alerts.** So on a speaker: always read back, treat the amount limits as on the phone, and *(mine)* don't let a spoken entry quiet a low alert until the phone or watch has shown it. That last part is a change to the alert rules and the owner's to decide.

## 4. The store's rules (Amazon)
Classic skills, [policy](https://developer.amazon.com/en-US/docs/alexa/custom-skills/policy-requirements-for-an-alexa-skill.html) §3 (C, dated May 2024). A skill is refused if it:
- 3a "Collects information relating to any person's physical or mental health or condition… **We might allow skills that collect this information in some countries and regions.**" The US exception (HIPAA) "must only be made available and distributed in the United States" ([C](https://developer.amazon.com/en-US/docs/alexa/custom-skills/requirements-for-hipaa-eligible-skills.html)). For Europe nothing is written: it is decided at review.
- 3b "Claims to provide life-saving assistance"
- 3e "Provides information on drug dosage, usage, or administration; unless you can show that you are affiliated with… the manufacturer of the drug"
- 3f gives health information without the disclaimer "not a substitute for professional medical advice" in its description

Reading glucose passes in practice: Sugar Sense is in the Spanish store. **Repeating logged insulin is the grey part** (3e); never say a dose, only "you logged 9 units".

Alexa+ add-ons, [policy](https://developer.amazon.com/docs/alexaplus/add-ons/policy-requirements) (C, 21 July 2026), stricter: refused if it "**collects or recites private personal information via voice**", or "claims to provide life-saving assistance or emergency intervention
capability"; "Drug dosage content requires documented developer affiliation with the manufacturer"; must not be aimed at children. Read literally, the first one could refuse any glucose add-on. No glucose add-on found.

## 5. A spoken alert at night
**What people do.** The clearest account: a partner sleeps through the Dexcom alarm when low, so their Home Assistant makes an Echo Dot in the bedroom repeat the value every minute below 70 ([forum](https://community.home-assistant.io/t/make-automation-read-tts-every-minute-for-dexcom-blood-sugar-notification/749307), R).
Others: a warning on Google speakers from Nightscout ([forum](https://community.home-assistant.io/t/automation-diabetes-triggers-for-medtronic/631696), R); a Hubitat driver that reads the value on Chromecast speakers ([StuCGM](https://github.com/sgardoll/StuCGM), R); lights that turn on.
All need a home server. I found **no app that does it by itself**, and few public accounts by parents: demand is plausible but not proven by what I read.

| Way | Unasked? | What it needs | Own words / Catalan | What breaks it |
|---|---|---|---|---|
| **Phone or Mac → Cast speaker over Wi-Fi** | **Yes** | Same Wi-Fi. No account, cloud or Play services | **Both** (the phone's own voice) | Phone away, network with isolated clients; Do Not Disturb: **?** |
| **Phone or Mac → Sonos over Wi-Fi** | **Yes** | Same, Sonos S2 | **Both** | A speaker that needs a restart ([R, Dec 2026](https://github.com/home-assistant/core/issues/196822)) |
| App → Google's [Home APIs](https://developers.home.google.com/apis/android/automation/build): an automation with `manualStarter()` and `AssistantBroadcast.broadcast("…")`, started by the app with `execute()` | Yes; from outside the home too (?) | Play services, permission for the home. 128 runs a day per developer and home ([C](https://developers.home.google.com/apis/android/automation)) | Text set beforehand; the speaker's language, no Catalan | **Can't be published**: 100 users, "Developer Console is not yet available for registration" ([C](https://developers.home.google.com/apis/android/oauth)); forbidden for "emergency response, life-safety, or other critical use services that require notifications… without interruption" ([C](https://developers.home.google.com/policies)); the internet; in July 2026 Gemini *answered* broadcasts instead of playing them ([R](https://www.androidauthority.com/google-home-gemini-broadcast-bug-fix-3686067/)) |
| Alexa smart home sensor → the person's routine ("when *Low glucose* opens, say…, volume 8, lights on") | Yes | Skill, Lambda, a token kept per person; then the phone could send the event straight to Amazon's gateway *(mine)* | Own text in the routine; no Catalan | Do Not Disturb, the internet, a routine the person builds |
| Alexa's own device announcements | Yes, on every Echo, without a routine, es-ES ([C](https://developer.amazon.com/docs/alexaplus/device-apis/alexa-proactivenotificationsource)) | Same | **No**: only "done", "stuck" or "full" | It would say the glucose is "full" |
| Skill notifications (Proactive Events) | A chime and a light; the person must ask | Skill | No: fixed templates (orders, messages…), a daily cap ([C](https://developer.amazon.com/en-US/docs/alexa/smapi/proactive-events-api.html)) | Useless at night |
| [Voice Monkey](https://voicemonkey.io/) (a service people already use) | Yes, ~2 s | The person's account and one routine per Echo; free 200 calls a month, then from €6.99 | Own text, Spanish; no Catalan | "The Echo needs to be online and **not in Do Not Disturb**" (C) |
| Amazon's private API ([as Home Assistant uses it](https://www.home-assistant.io/integrations/alexa_devices/)) | Yes | The person's Amazon password and 2FA secret in our app | Own text | Not offered to us; not for a health app |

**How the Cast way works** (C, source of [gbroadcast](https://github.com/sigsegv0x0b/gbroadcast), Kotlin, 19 Dec 2026, **no licence: read, don't copy**): find speakers by mDNS, open Cast's protocol on port 8009, read the volume, set ours, play a short sound that the phone itself serves
over HTTP, restore the volume. It plays recorded speech; ours would come from Android's text to speech. For us:
- **Who gains most:** a parent whose own phone or Mac at home follows the child. Then the alert is spoken in the parents' bedroom even with the child at a friend's.
- The volume is ours for that one message, so a speaker turned down for the night can still be heard. With the owner's rule *not annoying first*: off by default, per speaker, only the alert kinds chosen, only at the hours chosen.
- "Is the person at home?" answers itself: no home Wi-Fi, no speaker.
- `ACCESS_LOCAL_NETWORK`, needed from Android 17 with our target ([R](https://salari.dev/writing/android-17-local-network-permission-tested/)), is already in the app's manifest. Serving the sound opens a port on the home network, and the cleartext check needs an entry with its reason.
- Not settled: whether it plays under Do Not Disturb. Google says it mutes "notifications and boot up sounds" and that timers and alarms ring ([C](https://support.google.com/googlehome/answer/7426381?hl=en)); media isn't mentioned.
- Cast's protocol is unpublished but long used by others; Google could close it. Google's Cast SDK is the official way, with Play services.

Sonos: `loadAudioClip` lowers the music, plays and returns to it; high priority passes over low ([C](https://docs.sonos.com/reference/audioclip-loadaudioclip-playerid)). The local address on port 1443 is known from others' code ([R](https://github.com/bit-saver/sonos-ws)), not from Sonos's documents.

## 6. Google's speakers and Nest Hubs
- **Gemini for Home**: Early Access in Spain and Spanish since April 2026 ([C, still listed](https://support.google.com/googlehome/answer/16618650?hl=en)). Google Assistant leaves speakers and displays from **2 August 2027**, and changing to Gemini can't be undone ([R](https://automatedhome.com/google-to-shut-down-nest-app-and-replace-assistant-on-smart-speakers-and-displays-in-2027/)).
- **Answering a question**: Conversational Actions ended 13 June 2023; Nightscout's Google plugin died with them ([R](https://github.com/nightscout/cgm-remote-monitor/pull/6875)). I found no kit for third-party answers in Gemini for Home. Absence of a page, not a statement by Google.
- **Smart home devices** (needs our cloud): the [sensor kinds](https://developers.home.google.com/cloud-to-cloud/traits/sensorstate) are fixed and glucose isn't one. Pretending to be a thermometer works and is a lie on the wall.
- **[Home MCP](https://developers.home.google.com/mcp/home)** (Early Access) runs the other way: Claude or another agent reads and controls the home. Needs Google Home Premium Advanced and one's own Google Cloud project. Not for us.
- **Nest Hub as a bedside display** *(mine)*: a Cast "receiver" is a web page. One on our site could follow over Nostr by itself and draw the card, with no server. Known obstacle: the Hub returns to its clock after about 10 minutes unless media keeps playing ([R](https://github.com/eerovil/ruokalista/pull/374)). Second step, if the speaker works out.

## 7. Who did it, and what people say
| Who | What | State |
|---|---|---|
| Sugar Sense | Asks only, es-ES too; own server | Live, 0 reviews (docs/46). "It is not an alarm" |
| Gluroo 2.3.26 | "Alexa, ask my kangaroo what's my blood sugar?"; read-only | Experimental, October 2026 |
| Nightscout | Private skill per person | Alive: fixes this autumn. Voice **logging** was written in 2021, never merged, closed 6 Sept 2026 as outdated, "not intended to rule out voice-based treatment entry" ([PR 6875](https://github.com/nightscout/cgm-remote-monitor/pull/6875)) |
| Nocturne (Nightscout's rewrite) | Same address, active this week ([#7203](https://github.com/nightscout/nocturne/issues/7203)) | A second person with the same need |
| My Jade | **Logs**: "add 4.8 units humalog", "undo last log" ([site](https://jadediabetes.com/alexa/index.html)) | In the US store (R). Two insulins at once: not shown |
| Sugarmate | Asked only | **Ended 1 Jan 2025**; its help page has a question of its own on what blind people can use now, and points to Siri ([C](https://help.sugarmate.io/en/articles/10249780-mac-app-and-alexa-skill-sunset)) |
| Dexcom, Abbott | None found in the store (R, by Sugar Sense, a competitor) | |

Two lines worth keeping. A person on injections, in that PR (2022): "**What I really wanted to use the Google integration for was to track those manual treatments via voice**", exactly the owner's wish, and nobody offers it. And one in Spanish: answers came [half in English](https://github.com/nightscout/cgm-remote-monitor/issues/6796), which our fixtures would catch.

## 8. Generated or by hand
| Piece | From the shared list | By hand |
|---|---|---|
| Interaction model (one JSON per language: ~8 intents, example sentences, prompts) | **All of it**: actions, parameters, sentences per language | Tuning after hearing it fail |
| Answers | THE sentence and its cases (`contracts/graph/spoken`), plus new ones (night, time in range, last treatments, "logged") | |
| The function: signature check, OAuth, relays, decryption | Actions and limits | ~600 to 900 lines *(my estimate)*; shared with the chats' server, of which Alexa would be a second front, ~200 lines |
| Alexa+ add-on | Manifest and tools: the same MCP server | Icons, texts |
| Cast and Sonos sender | What to say per alert: alert words and the sentence | ~1,500 lines Kotlin for Cast (gbroadcast is 1,560 without its screens), ~300 for Sonos *(my estimate)*; again in Swift for Mac and iPhone |

## 9. To prove before building
1. **Speaker, one hour, decides the most:** a throwaway Android app speaks "Glucosa baja, 62" on a Nest and a Sonos: with Do Not Disturb, in night mode, with music on, phone asleep for 3 h; time from alert to first word; what the start sound is like at 3 am. Needs the owner's OK, their speaker and *no sound by surprise*.
2. The same from a parent's phone that follows, screen off, and from a Mac.
3. Cast without serving a file: does a speaker accept the sound inside the message (`data:`)? Nobody answers it online. It would avoid the open port.
4. Alexa in the console's simulator (needs a developer account: the owner's step): 40 Spanish sentences with two amounts, "cuatro y medio", "dieciséis / dieciocho", "coma cinco".
5. The function without a database: from question to answer with cold start and two relays, 100 times; aim under 3 s.
6. A question to Amazon before writing: is logging one's own insulin allowed in es-ES under 3a and 3e?

## Other speakers, one line each
- **HomePod**: [apple](apple.md). **Android TV, soundbars and speakers with Google Cast** (JBL, Sony…): included in the Cast way for free.
- **Bose, Samsung and others without Cast**: Bluetooth or AirPlay only; nothing found for glucose.
- **Echo as a Bluetooth speaker of the phone**: plays whatever the phone plays; whether an *alarm* goes there too is **?**.
- **DIY box with a loudspeaker** (Sugar Sense's $25 display): a Bluetooth follower of ours that also speaks would work with no Wi-Fi at all. An idea, not looked into.

## What I couldn't find out
Alexa+'s end of Early Access in Spain · any official list of what classic skills lose on Alexa+ · whether Alexa+ add-ons will reach Spain · Do Not Disturb with cast sound · if "Alexa says" in a routine is heard under Do Not Disturb (sources disagree) · how Amazon decides 3a in Europe · user reviews of the glucose skills (the store pages didn't load) · Reddit: the searches returned none.
