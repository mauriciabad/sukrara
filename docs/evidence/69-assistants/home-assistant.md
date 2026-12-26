# Home Assistant and other home systems

One of the research files behind [docs/69](../../69-assistants.md), December 2026. Its proposals are the researcher's; what was chosen is in the report.

**C** = read in the maker's docs or source · **R** = reported by someone · **?** = not known. HA = Home Assistant. "2027.1-dev" = HA's `dev` branch read today (commit `256ccf5`); every other version was checked at its tag.

## 1. The answer
1. **Build one thing: an integration of our own ("Sukrara" in HA's Marketplace) that follows over Nostr like any follower.** Nothing hosted, no home-network setup, works while the wearer is away. Following is also what lets it write treatments (as a writer the wearer allowed) and get **the phone's own alerts**, ready decided: no Nightscout way does either.
2. **One integration opens everything HA has**: Assist by voice and text, local speech in Spanish and Catalan, any AI agent the person set up, HA's own MCP server (so Claude and ChatGPT, with OAuth, without a server of ours), Siri through HA's iPhone app, speakers and lamps.
3. **What only HA gives**: the house speaks *by itself*. "Very low, and nobody has answered on the phone" can light the parents' bedroom and say so. A chat or a voice skill waits to be asked; a house doesn't.
4. **Few people**: about 0.34 % of HA homes read glucose in it, about 9,000 homes in the world, about 250 in Spain (§9). It is for parents at night and for the owner's wish, not for reach.
5. **Not a way to Alexa or Google's own voices**: both refuse a glucose sensor (§6). HA can *speak on* their speakers; asking them stays a workaround.
6. **The cost to know before starting**: until 1.0.0 every app reads only the current sharing format, which changed on 2, 14 and 16 December. An HA integration updates when the person presses update and restarts HA. Each change would silence the bedroom of everybody who hasn't (§5, first question for the owner).

Size: about 3,200 lines of Python; about 1,650 of them exist (the repo's reference follower, already run in CI against `contracts/protocol/sync`).

## 2. What Home Assistant has today, for a Spanish home
| Piece | State | For glucose |
|---|---|---|
| **Sentence triggers** ([docs](https://www.home-assistant.io/triggers/conversation/)) C | Templates with `[optional]`, `(a\|b)` and number ranges: `{0..100:rapid}`, said as digits or as words. Run **before** any agent, an AI one too. Not in an answer to a follow-up question, nor with an AI agent that takes the sound itself. Number words are read in HA's own language only | *"registra {0..60:long} de lenta y {0..60:rapid} de rápida"* in one sentence, no AI, no internet |
| Sentences shipped by an integration | **No official way** (custom sentences are files in the person's config folder: [`default_agent.py`](https://github.com/home-assistant/core/blob/dev/homeassistant/components/conversation/default_agent.py), [forum](https://community.home-assistant.io/t/custom-integration-support-for-sentences/941557), Oct 2025, no answer from the makers). But the function behind the triggers (`AgentManager.register_trigger(sentences, callback)`) can be called from Python C | We register our sentences ourselves, per language, and answer with our own text. An internal function: may change |
| **Tools for AI agents** ([docs](https://contributors.home-assistant.io/core/internals/llm-api/)) C | Since **2026.8** an integration adds a file `llm.py` with `async_get_tools`; the tools go to every agent (OpenAI, Claude, Gemini, Ollama, HA Link…) **and to HA's MCP server**. Marks: `read_only`, `destructive`, `idempotent`, `open_world`. Name prefix `sukrara__` | Free wording, any language, corrections, asking back. The heart of the integration: about 150 lines |
| **MCP server** ([docs](https://www.home-assistant.io/integrations/mcp_server/)) C | OAuth; steps for Claude and ChatGPT in the docs; *Read-only* since **2026.11**, on the main URL only. An integration may register its own tool set, which gets its own URL (`/api/mcp/<id>`, as KNX does), administrators only, never read-only ([KNX's docs](https://www.home-assistant.io/integrations/knx/)) | Claude could be given *only the glucose*: `/api/mcp/sukrara`. On 72,748 of the 614,250 homes that share this data (11.8 %), 54,206 a month ago |
| MCP client C | HA's agent uses someone else's MCP server | Not needed |
| **Satellites**: [announce, start a conversation, ask a question](https://www.home-assistant.io/actions/assist_satellite.ask_question/) C | `ask_question` gives answer templates with numbers and returns what was said | *"Tu glucosa está baja. ¿Has comido algo?" "15 gramos"* → logged. Asking back without AI |
| Voice hardware | [Voice Preview Edition](https://www.home-assistant.io/voice-pe/) €59, *es-ES* and *ca-ES* listed C; no successor announced; Satellite1, PineVoice, Third Reality and Android tablets R | Small speaker: fine for a bedroom, weak for a kitchen |
| Phone and watch | Android: HA can be the phone's assistant, own wake word, lock screen; [Wear OS](https://www.home-assistant.io/voice_control/android/) C. iPhone: [Siri phrases](https://github.com/home-assistant/iOS/pull/5652) since the app's 2026.9 C, 27.3 tools [merged 15 Dec](https://github.com/home-assistant/iOS/pull/6439), not out yet | §6 |
| Wake word + command in one breath, second check of the wake word | [2026.12](https://www.home-assistant.io/blog/2026/12/02/release-202612/), an experiment (Labs) C | Fewer false wake-ups at night |
| Who is speaking | A satellite's request carries no user and no speaker ([`entity.py`](https://github.com/home-assistant/core/blob/dev/homeassistant/components/assist_satellite/entity.py)) C. And of false wake-ups, HA itself: *"the television says something that sounds a bit like 'Okay Nabu', and suddenly your living room lights up"* (2026.12) C | **A guest, a child or the TV can log insulin**: §4 |

### Speech at home, without a company, in Spanish and Catalan
| | Spanish | Catalan |
|---|---|---|
| **Speech-to-Phrase** (knows only the sentences it was given; under 1 s on a Raspberry Pi 4 or HA Green) | Yes. HA's own list still installs the old 1.4.5; the [rewritten 2.2](https://github.com/OHF-Voice/apps/tree/main/speech-to-phrase) needs its makers' list added: 55 of 55 commands right, synthetic voices only ([MODEL_COVERAGE](https://github.com/OHF-Voice/apps/blob/main/speech-to-phrase/docs/MODEL_COVERAGE.md)) C | **Yes**, in both; the new one has its own model, 56 of 56, synthetic voices only C |
| *It learns HA's registered sentences by itself*, old and new version ([`hass_sentences.py`](https://github.com/OHF-Voice/apps/blob/main/speech-to-phrase/src/hass_sentences.py) asks `conversation/sentences/list`, which returns everything given to `register_trigger`) C | So ours would be understood offline with nothing to set up | Same |
| **Free speech** (the *Whisper* app, which no longer means Whisper) | Since [3.11.1, 7 Dec 2026](https://github.com/OHF-Voice/wyoming-faster-whisper/releases/tag/v3.11.1): another model, 0.35 s per command on a Pi 5, 1 GB of memory; word errors over 13 languages 4.7 % clean, 6.7 % with kitchen noise, 12.2 % very noisy. Before: 8.4 % (base) to 19.7 % (tiny) in Spanish ([PR 161](https://github.com/OHF-Voice/wyoming-faster-whisper/pull/161)) C | **Poor**: not among the new model's languages, falls to the smallest Whisper models ([README](https://github.com/OHF-Voice/wyoming-faster-whisper#which-backend-auto-picks)) C. Better Catalan models exist for stronger machines ? |
| Rating HA shows (0 to 3): paid / sentences / free | 3 / 2 / 3 C | **3 / 0 / 0** C, older than the Catalan model: HA steers a Catalan speaker to the paid voice |
| Voices (Piper) | 4 from Spain (carlfm, davefx, sharvard ×2) C | upc_ona (medium), upc_pau C |
| HA Link (paid): Microsoft's voices | es-ES C | ca-ES C |

- With 4.7 % of words wrong, a sentence with two numbers comes out wrong now and then, and **a wrong number sounds right**. Speech-to-Phrase never invents words, but it picks the nearest number it knows. The amounts are always said back (§4). Our own measurement ([measured](../../../investigations/200-assistants/README.md)) says the same.
- **"Nobody has done it"**: I found no glucose integration with sentences or AI tools. Sugar Sense's has neither (read at 1.0.3). People expose the sensor to an AI agent: *"Assist can do crazy things with all the sensor data you pass to it. Mine not just tells me my current values, but even tells me if they are a reason for concern or not"* ([librelink #41](https://github.com/gillesvs/librelink/issues/41)) R.

## 3. The ways for Sukrara to live in it
| Way | Away from home | Writes | Alerts from the phone | To install | Verdict |
|---|---|---|---|---|---|
| Stock *Nightscout* integration + the phone's API on the Wi-Fi | No: stops when the wearer leaves, needs the phone's fixed address, unencrypted | No (our API only reads) | No | Nothing | Works today. **Trap below** |
| Stock *Nightscout* + the person's Nightscout site | Yes | No | No | A site to host | Works today, same trap |
| **Own integration, over Nostr** | **Yes** | **Yes** | **Yes** | Marketplace, one click, no restart | **Build** |
| In HA core (not the Marketplace) | same | same | same | Nothing | Later, if ever: only published products with users, a library on PyPI *with sources*, Apache licence for the part in core, Bronze quality ([checklist](https://github.com/home-assistant/developers.home-assistant/blob/master/docs/development_checklist.md)), reviews, and a release a month that our format can't wait for |
| App (once *add-on*) with our Kotlin logic in a container | Yes | Yes | Yes | App + something that makes the entities | No copied rules, but only HA OS (79 % of homes; not Container, 18 %), a JVM's memory (not measured), two parts to keep |
| MQTT | Only with the broker reachable from outside | Buttons and number boxes | We'd publish them | A broker (48 % have one) | Leave: new code in the phone, a password, home only |
| Webhook, or HA as a Nightscout to upload to ([exists](https://github.com/TheBullRing/home-assistant-glucose-ng), 0 stars) | Needs HA public on the internet | No | No | HA Link or a tunnel | Leave |

**The trap, today**: HA's Nightscout integration takes the newest entry and shows it **whatever its age** ([`coordinator.py`](https://github.com/home-assistant/core/blob/dev/homeassistant/components/nightscout/coordinator.py): `values[0]`; `available` only asks if there is one) C. A sensor that stopped at 23:00 with 140 still reads 140 at 4:00, on the lamp, on the speaker and to the AI. HA's own tool for AI (`GetLiveContext`) gives the state with no time beside it ([`homeassistant/llm.py`](https://github.com/home-assistant/core/blob/dev/homeassistant/components/homeassistant/llm.py)) C. A sensor for the reading's time comes in 2027.1 ([PR 188552](https://github.com/home-assistant/core/pull/188552)). Our website should say so wherever it recommends this way, and a ready template that hides an old value costs nothing.

### Python and Nostr
| Library | State | For us |
|---|---|---|
| [`nostr-sdk`](https://pypi.org/project/nostr-sdk/) 0.45.2 (14 Nov 2026; the same Rust code as our Mac and Android apps) C | NIP-44, 59, 42. Ready files for `musllinux` aarch64 and x86_64, any Python from 3.9: right for HA (Alpine, Python 3.14, only aarch64 and amd64 since 2025.12). 4.3 MB. "**ALPHA state** … the API will change in breaking ways"; 0.45 renamed most of it. No source package on PyPI, so **not allowed in core** | Works from day one; pin the version |
| `coincurve` 21 C | No file for Python 3.14 | Out |
| `pynostr`, `aionostr`, `monstr`, `nostr` | Last releases 2023 to Aug 2025 C | Out |
| **The repo's own** `poc/spec/reference/ogs` (standard library only) + `tools/protocol/sync_crosscheck.py` | Follower, keys, NIP-44 / 59, 1,356 + 433 lines; CI runs every `contracts/protocol/sync` case through it. Timed here: check a signature 5.6 ms, open a reading with a kept key 0.1 ms, sign a treatment 24 ms, open a gift wrap 20 ms. A small ARM board is perhaps ten times slower (? not measured): still nothing at one reading a minute; the first fill of 7 days would take tens of seconds | **Use this**: no dependency, no binary, core stays possible, and it isn't a third copy but the second reader the repo already keeps. Not constant-time: fine for a follower's key at home; the crypto HA ships (`cryptography` 51) can take part of it |

**The Python code would come out of `poc/` into the integration, and the CI cross-check would import it from there.** Today's reference is frozen at draft 1 with the later rules patched on in the tool: moving it cleans that too.

### Pairing: how a person does it
1. HA › Settings › Marketplace › *Sukrara* › Install (since [2026.11](https://www.home-assistant.io/blog/2026/11/04/release-202611/), no GitHub account, no restart) C.
2. On the wearer's phone: Share with people › invite › copy the link. HA asks for it and shows the match code. (HA's setup pages can show a QR, not read one: [`selector.py`](https://github.com/home-assistant/core/blob/dev/homeassistant/helpers/selector.py); the link page on our website can have a *Home Assistant* button: [`my.home-assistant.io`](https://my.home-assistant.io) opens HA at our setup.)
3. The wearer allows it, with or without *Can add treatments*. Removing the integration sends `leave`.

No account, address, port or password. Sugar Sense's needs an account and a code; LibreLinkUp's and Dexcom's take the person's password and break when the company changes something (librelink: "Integration stopped working since yesterday", [34 comments](https://github.com/gillesvs/librelink/issues/56); Dexcom this week: [#199574](https://github.com/home-assistant/core/issues/199574)) R. **Not breaking with Abbott's or Dexcom's servers is our argument here.**

**The Marketplace wants one integration per repository**, in `custom_components/` at the root, and takes the repository's latest release as the version ([rules](https://hacs.xyz/docs/publish/integration/)) C. Ours is one repository with Android's release marked latest: so a small second repository that CI fills from `apps/homeassistant/`. Being listed "still take[s] months"; until then people add it by link.

## 4. What it does, and the owner's sentences
Entities: glucose, trend, range, last reading, in range, sensor's end, time in range today, last treatment; an **event for the phone's alerts** (`fire`, `show`, `clear`, `answered`, *no answer*); and **a text sensor that holds the spoken sentence** (*112, bajando, en rango, hace 2 min*), so that everything that can read a state says it right, age included: a blueprint, a dashboard, Siri, an AI. After 20 min without a reading, the numbers go *unavailable* and the sentence says since when.

| Sentence | Sentences only (offline) | With an AI agent |
|---|---|---|
| ¿Cómo tengo la glucosa? | Yes, also when the phone is off (it says since when) | Yes |
| ¿Cómo he pasado la noche? ¿Cuándo fue mi última insulina? | Yes, once the phone can say it (`ask`, §5) | Same |
| Registra 18 de lenta y 4 de rápida · 6 de rápida y 18 lenta | Yes, both amounts in one | Yes |
| Me he puesto 9 unidades (= rapid) | Yes | Yes |
| Halves (*cuatro y media*) | Needs its own template; some recognisers write 4:30 ([measured](../../../investigations/200-assistants/README.md)) | Yes, same care |
| Ay perdón, eran 9 | "eran 9", "corrige: 9" for the last entry | Yes, it knows what was said before |
| Asks back (*¿rápida o lenta?*) | Yes on a satellite (`ask_question`); not in the phone app | Yes |
| Saves as it comes | Each entry at once | Each tool call at once |
| Silence the alerts | Only HA's own announcements: mutes are per device in the protocol | Same |
| Phone locked, hands free | Satellite: always. Android: wake word | Same |

**Confirming.** HA has nothing before a write: the tool runs. So the integration does it: (1) it logs, waits for the wearer's phone to echo it (under 5 s, measured) and says back kind and amount: *"Anotado: 18 de lenta y 4 de rápida"*; (2) no echo: *"Enviado. El móvil de Anna aún no lo ha recibido"*, never "anotado"; (3) *"bórralo"* and *"eran 9"* act only on entries this HA made, which is already the protocol's rule for writers; (4) an amount far from what this person logs is asked first; (5) logging is **off** until switched on in the integration *and* allowed by the wearer, with a list of the satellites it accepts. A logged rapid quiets highs for 60 min **whatever its amount**, carbs quiet lows for 15: the danger is a made-up entry or the wrong kind, more than a wrong number.

**Privacy.** An `llm.py` tool reaches whatever AI the home uses, OpenAI or Google too, without HA's *expose* switch. So *Let your assistant's AI answer about glucose* is a switch of ours, off at first, that says where the glucose goes.

**Rules on health.** HA and the Marketplace have none that I found: listing asks for a licence, a brand picture, a valid manifest ([list](https://hacs.xyz/docs/publish/include/)) C. No dose advice in the tool descriptions: an AI with glucose and doses in hand *will* be asked. Every existing integration carries "not a medical device, keep your phone's alarms on".

## 5. Drift: what would be copied, and from where
| Rule | In the integration |
|---|---|
| Alerts, their mutes, repeats, night hours | **Nothing.** The phone decides and sends them (kind 21079). Other integrations rebuild this ([one from November](https://github.com/EarMaster/home-assistant-blood-glucose-monitor): seven alarms, delays, snoozes). Only "I hear nothing from the phone" is HA's own |
| Range words, limits, unit | The wearer's settings event + `contracts` |
| Freshness (5 min struck, 20 min gone) | A constants file generated from `contracts/graph/freshness`; its cases as tests |
| **The trend** | Not on the wire: each app works it out from the readings (Kotlin 476 lines, Swift 407). Either about 150 lines of Python held to `contracts/trend`, or **the wearer's phone adds its trend word to the live event** (one field; followers already mirror the wearer's trend setting). I'd add the field: Windows, Pebble and any other small reader need it too |
| **The spoken sentence** | About 80 lines + words, tested with `contracts/graph/spoken/card.json`. The words live today in `A11y.swift` and `strings.xml`: move them into `contracts` as data and each platform generates from there |
| "How was my night", time in range, "my last insulin" | **Let the phone say it**: a request over Nostr (`ask`, language) → a sentence. The road exists (`history request`). One implementation, in Kotlin, for every assistant. HA keeps only the glucose sentence for itself, because it must also answer when the phone is off |
| Sentences to recognise, tool names, descriptions, limits | The round's shared list of actions → HA templates (es, ca, en) and `llm.py`. Limits from `treatment-form.json` |

**The format question.** Sharing went 2 → 3 (2 Dec), 4 (14 Dec), 5 (16 Dec). "Until 1.0.0 every app reads only the current version" is right for apps that update themselves. In HA the update waits for the person, and needs a restart. Ways out: wait for 1.0.0; or declare the few parts HA needs (live, alert, roster, keys, treatment) frozen earlier; or accept it, with a repair notice in HA and the house saying once *"Sukrara needs an update in Home Assistant"*. **Recommended: the second**, decided before writing any of it.

Lines: reference moved and cleaned about 1,650 · relays (reconnect, back-off, AUTH) 250 · setup, entities, events 650 · sentences, tools, logging 450 · spoken words, constants 200, partly generated. **About 3,200 + tests + 4 blueprints + en / es / ca texts.** For scale: Sugar Sense's is 1,187 lines (it only reads one address each minute); the Mac's follower, protocol and relay code 4,457.

## 6. Home Assistant as the bridge to everything else
Starting from a home that already has HA and our integration. *HA Link* = Nabu Casa's service ("Home Assistant Cloud" until 2 Dec 2026), [€7.50 a month or €75 a year, plus tax](https://www.nabucasa.com/pricing/). Without paying: a tunnel such as Cloudflare's (about 34,000 of 459,000 homes run one) or an own domain, for people who know how.

| To | Steps | Asking | Logging | Speaks by itself |
|---|---|---|---|---|
| **Claude** | HA public (Link) · Settings › System › AI › Enable · in Claude: add a connector, paste the address, sign in to HA. 3, about 10 taps | Yes, real tools, the sentence with its age | Yes; Claude asks permission for a tool | No |
| **ChatGPT** (web) | The same, as a plugin with OAuth | Yes | Yes (which plans: [ai-chats-no-server](ai-chats-no-server.md)) | No |
| Codex, OpenCode and others on a computer at home | Address of the home network, nothing public | Yes | Yes | No |
| **Siri** (iPhone, Watch) | HA's app, and expose the sentence sensor. No server at home on Wi-Fi; away, Link | *"¿Cuál es el estado de Glucosa en Home Assistant?"* is in the app out today, es and ca C (not tried with our sentence; Siri itself in Catalan: [apple](apple.md)). iOS 27.3 and the next app: *"use Home Assistant to ask Assist…"* C | With 27.3, through Assist; ? in Spanish | No |
| **HomePod** | A shortcut on the iPhone run by its name | ? not proven | ? | HA lists it as a speaker (Apple TV integration) |
| **Alexa** | Link (or an Amazon developer account and code) · HA skill · expose. **Only temperature sensors** are accepted ([docs](https://www.home-assistant.io/integrations/alexa.smart_home/)) C: people dress the glucose as a temperature, *"Alexa, what's the glucose temperature?"* ([2024](https://community.home-assistant.io/t/glucose-monitor-as-temperature-to-alexa/762562)); mirrored in a number, it **froze on an old value forever** ([Dec 2025](https://community.home-assistant.io/t/alexa-doesn-t-update-helper-of-type-numbers-anymore/960106)) R | Bad, and dangerous when it freezes | No | **Yes**: [Alexa Devices](https://www.home-assistant.io/integrations/alexa_devices/) (Speak, Announce), on 5.6 % of homes. Takes the Amazon password; through a private library, not an official interface as far as I could see |
| **Google speakers** | Same; temperature, humidity and air only ([docs](https://www.home-assistant.io/integrations/google_assistant/)) C. A script named *Glucosa* that speaks on a chosen speaker | Clumsy | No | **Yes, and well**: Cast, on the home network, no account, no cloud (51 % of homes have it) |
| Sonos and most other speakers | One line in a blueprint | | | Yes |

So "HA gives you everything" is true for **Claude, ChatGPT, the house's own voice and speaking on any speaker**; half true for Siri; not true for Alexa and Google. For someone *without* HA it is no shortcut: a computer that is always on, €75 a year and an evening. It can be one line in our docs for the other assistants, never the answer to "how do I ask Claude".

## 7. What people do with it, and what they ask for
- **The night is the reason.** *"if a Hypo is coming during the night the house lights up like a Christmas tree"*, the Echos say the reading and the trend, "genuine life saver" ([Aug 2026](https://community.home-assistant.io/t/starting-again-from-scratch/1022016)). A man who sleeps through his sensor's beep: under 63 between 23:00 and 7:00 and at home → bedroom lights full, loud music, then quiet for 60 min; "successful" over months; **useless in a hotel**, so he added SMS ([May 2025](https://paulgrevink.wordpress.com/2025/05/15/diabetes-and-smart-homes/)). High and low said aloud, repeats held for 20 min and 2 h ([2021](https://community.home-assistant.io/t/dexcom-alexa-node-red/349033)) R.
- **They all rebuild repeats, night hours and mutes by hand**, each with its own mistakes. Ours come from the phone.
- **Old data taken for new** is the complaint that returns: [Dexcom #120553](https://github.com/home-assistant/core/issues/120553) (no way to tell how old a value is, 19 comments), [LibreView #53](https://github.com/PTST/LibreView-HomeAssistant/issues/53) ("false confidence in the availability of values"), [#36](https://github.com/PTST/LibreView-HomeAssistant/issues/36). Then the unit (Nightscout only in mg/dL, asked for since 2021) and sign-ins that break.
- **How reliable**: "a long chain of information and a lot to break/go wrong" ([2020](https://community.home-assistant.io/t/using-continuous-glucose-monitor-cgm-data/144624)). Sensor → phone → relay → HA → Wi-Fi → speaker: always an extra, and it says so. HA hears the phone's sign of life every 5 min, so it can say *that* it lost it.
- I couldn't read Reddit, and the forum refused scripted reading: the threads above are the ones I could open, not a survey.

**The four blueprints**: *nobody answered a very low* (light + voice in another room) · *say it when it's low* (once per alert, night volume, stops at `answered` or `clear`) · *lamp by range* (dim, off when the reading is old, never green for an old one) · *say it in the kitchen* on a button.

## 8. Before building: short proofs (none done: the round's rules forbid running downloaded code)
1. In a test HA in Docker (no real person's data): our sentences through `register_trigger` in es and ca, 30 written sentences, two amounts, halves, "eran 9". Do they reach Speech-to-Phrase by themselves?
2. The same sentences spoken by several real people at Speech-to-Phrase and at the new free model, numbers 1 to 30, with a kitchen fan. How often is the number wrong? Nobody has published this for human voices.
3. The reference follower inside HA on a Raspberry Pi 4 or HA Green: first fill of 7 days, processor use over a night, relay losses over 24 h.
4. `/api/mcp/sukrara` with Claude: does it see only our tools, does the read mark avoid the question each time?
5. Siri in Spanish: *"cuál es el estado de Glucosa en Home Assistant"*, does it read the sentence whole? Phone locked? On a HomePod?
6. An alert from the phone to a speaker: how many seconds, over 50 alerts?

## 9. How many people
[HA's own counts](https://analytics.home-assistant.io) (26 Dec 2026; people choose to send them, "less than a fourth" do; 614,250 homes send their integrations) C:

| | Homes | | Homes |
|---|---|---|---|
| Dexcom (core) | 942 | CareLink | 105 |
| Nightscout (core) | 394 | LibreLinkUp | 46 |
| LibreView | 366 | **Sugar Sense** (listed since 16 Nov) | **11** |
| LibreLink | 206 | the rest | 16 |

Together at most 2,086: **0.34 %**. Over the 2.7 million homes HA claims, about 9,000; Spain is 2.7 % of HA (21,222), so about 250. My sums, very rough. Dexcom and Nightscout: flat (2 % more in a month in which the homes that report grew 4 %). With voice at home: Piper 45,666, Whisper 38,144, Speech-to-Phrase 15,928 of 459,392.

## 10. Verdict
| | What | Size |
|---|---|---|
| **Now, no app code** | Website: how to read Sukrara in HA today, with the old-value trap and a template that hides it | Half a page |
| **First** | The integration, **reading only**: pairing, entities, the sentence sensor, the phone's alerts as events, asking in es / ca / en, read-only AI tools, four blueprints. After the format question (§5) and proofs 1 and 3 | About 2,700 lines |
| **Second** | Logging, correcting, deleting, asking back. After proof 2 | About 500 |
| **Later** | Core; `ask` for nights and statistics as soon as another assistant needs it too | |
| **Leave** | App / container, MQTT, webhooks, HA as a Nightscout, anything for Alexa or Google's own voice through HA | |

If only one assistant is built this winter it shouldn't be this one: the phone's own assistants reach everybody. This one is the best for parents at night, and the cheapest that gives Claude and ChatGPT to those who already have HA.

**Other home systems, one line each**
- **Homey** (Athom, Netherlands): a [Nightscout app](https://homey.app/en-us/app/nl.bfvddikkenberg.nightscout/Nightscout-Monitor/) (updated this summer; conditions, no triggers listed) and a [LibreLinkUp one](https://community.homey.app/t/app-pro-libre-cgm/155006) C. A person's Nightscout site covers it. JavaScript apps could follow Nostr; leave until someone asks.
- **openHAB**: no glucose add-on found; a [2018 recipe](https://community.openhab.org/t/nightscout-openhab-integration/55539) reads Nightscout R. Leave.
- **SmartThings**: no glucose found ?; [third-party access costs money since December](https://www.openhab.org/blog/2026-12-22-openhab-5-3-release.html) R. Leave.
- **OpenVoiceOS** (free voice assistant): alive, commits this week C; no glucose skill looked for beyond that ?. Its users mostly have HA. Leave.
- **Apple Home, Matter**: HA's HomeKit bridge passes on temperature, humidity, air and light only ([docs](https://www.home-assistant.io/integrations/homekit/)) C; a Matter kind for glucose I didn't look for ?. Leave.
