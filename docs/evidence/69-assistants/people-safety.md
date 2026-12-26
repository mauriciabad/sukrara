# The person, and what can go wrong

One of the research files behind [docs/69](../../69-assistants.md), December 2026. Its proposals are the researcher's; what was chosen is in the report.

Marks: **C** read in the maker's page, code, law or study · **R** said by someone · **?** not known, or my inference.
Reddit refuses our search and fetch tools, so its threads were read through a public archive (PullPush): the quotes are exact, the scores are the archive's, and every one is one person's word. The round's shared web-search budget ran out near the end; what that left open is at the bottom.

## The answer
1. **People ask far more than they log.** Nearly every post found is one question, *what's my glucose?*, asked when hands or eyes are busy: cooking, driving, running, 3 am in the dark, low vision. Logging insulin by voice is wanted by few, and strongly: *"Hey Siri, log 6 units of insulin" and move on with my day*.
2. **What made them complain or stop**: an old value said as if new, a screen where a voice was needed, "unlock your iPhone first", long invocation names, and companies ending the feature. Nobody found complained of a misheard number, but so few log by voice that this proves little.
3. **Here the wrong *kind* is worse than the wrong *number*.** In Sukrara 5 u and 50 u quiet the highs for the same 60 min. *Lenta* heard as *rápida*, a made-up entry, or "saved" when nothing was saved, change what rings or what the person does next.
4. **Save at once, say back kind, amount and what goes quiet, let the next sentence fix it; ask first only when the entry doesn't fit this person, or comes through a speaker or an AI chat.** That is the owner's wish, and the evidence supports it as long as "saved" is said only after the wearer's phone has it.
5. **Carbs *do* quiet a very low, for 15 min, on the wearer's own phone** (followers keep ringing). [SPEC §2](../../../contracts/alerts/SPEC.md), scenario *Carbs also quiet a very low*. A false carbs entry at night is therefore the worst mistake an assistant can make here.
6. **Our spoken sentence says "Take insulin" / "Ponte insulina"** when high (`contracts/graph/spoken/card.json`). On a card that is a badge; from ChatGPT or a speaker it is an instruction to dose. Assistants need the sentence without it.

## 1. What people do and want
| Moment | What they say | |
|---|---|---|
| Cooking, hands full or dirty | ["I love being able to ask Alexa what my BG is, especially when cooking!"](https://www.reddit.com/r/dexcom/comments/1d2ugif/anyone_else_having_troubles_with_sugarmate_alexa/) (2024) · ["convenient when my hands are full"](https://www.reddit.com/r/dexcom/comments/1hfw9do/alexa_skill/) (2024) · a stay-at-home parent: ["my hands are often busy/dirty"](https://github.com/loopandlearn/LoopFollow/issues/768) (Oct 2026) | R |
| Driving | Siri now shows it on the screen: ["I can't read that as my phone is not near the dash, so I want it spoken"](https://www.reddit.com/r/diabetes_t1/comments/1u4vgma/how_do_i_change_settings_on_siri_so_it_speaks_my/) (Jun 2026) · someone [built an iPhone app only for this](https://www.reddit.com/r/Freestylelibre/comments/1uxyuqo/i_built_a_small_ios_app_so_siri_can_read_my/) (Jul 2026) | R |
| Sport | [low on the bike on a main road](https://www.reddit.com/r/diabetes_t1/comments/1txul2q/biking_and_checking_blood_sugar/) (Jun 2026) · [running, "not fish out my phone"](https://www.reddit.com/r/Freestylelibre/comments/16khb67/voice_commands/) (2023) · [skiing with headphones](https://www.reddit.com/r/diabetes_t1/comments/s34x1e/i_see_all_you_weightlifters_and_i_give_you_a/hsk9b58/) (2022) | R |
| Night, in bed | ["awesome at 3am, '...urrghh Alexa, ask Sugarmate what my level is'"](https://www.reddit.com/r/dexcom/comments/digq4s/boring_follow_app/f3xi7mi/) (2019) · ["in the dark. Not convenient if you have a partner though"](https://www.reddit.com/r/diabetes_t1/comments/149bocs/hey_siri/joba0a2/) (2023) | R |
| Low vision | A look back at seven legally blind insulin users, a year with Dexcom and Siri: lower A1c, fewer severe lows ([2020](https://pmc.ncbi.nlm.nih.gov/articles/PMC8418523/)) | C |
| | "[visually impaired and struggle to read my phone when out and about](https://www.reddit.com/r/diabetes_t1/comments/1jbs6nw/shuggah_is_now_a_paid_app/miyt3ii/)": has it spoken every 5 min, Siri never worked well (2025) | R |
| A child, a parent | They want the house to tell *them*: [lights on and the HomePod speaks at night](https://www.reddit.com/r/homeassistant/comments/1tjnerf/what_is_your_favorite_home_assistant_automation/on3dh9v/) (2026); it [once caught a crash when both phones were silent](https://www.reddit.com/r/homeassistant/comments/1l1mny0/thank_you_to_the_creators_of_homeassistant_and/mvm8h7z/) (2025); [every hour from the Echo](https://www.reddit.com/r/dexcom/comments/10gabxr/dexcom_on_computer/j553w4f/) (2023) | R |
| Logging | ["Hey Siri, log 6 units of insulin"](https://www.reddit.com/r/diabetes_t1/comments/1nji5yl/what_features_would_actually_make_a_diabetes_app/nerejji/) (2025) · Juggluco: insert insulin ["including via Gemini/Google Home voice commands"](https://github.com/j-kaltes/Juggluco/issues/499) (Oct 2026) · Trio: carbs by voice [while driving](https://github.com/nightscout/Trio/issues/739) (2025) | R |
| Against it | ["I can use my goddamn thumbs"](https://www.reddit.com/r/diabetes_t1/comments/1s0zc35/would_you_actually_use_a_voice_interface_to_log/) · Glooko has a microphone, "I've never used it" (same thread, 2026) | R |

**What annoyed them, what they gave up, and why**
- **An old value.** Dexcom G7 with Siri: ["my reading from 10:39 am; it was a quarter after 1"](https://www.reddit.com/r/dexcom/comments/1ncu6d5/dexcom_g7_siri_phrases/) (2025; a reply: Siri read Apple Health, not the app); ["results from four hours ago"](https://www.reddit.com/r/diabetes_t1/comments/1etha9g/i_am_so_annoyed_that_the_shortcut_does_not_work/) (2024). R
- **Withdrawn by a company.** Sugarmate dropped Alexa: ["This is horrible as it is the way I find out what my sugar is"](https://www.reddit.com/r/dexcom/comments/1ifslkb/sugarmate_for_alexa_is_gone/) (Feb 2025), and logging insulin with Siri: ["Worked great until it stopped"](https://www.reddit.com/r/dexcom/comments/1h84547/help_looking_for_a_new_app/) (Dec 2024). R
- **The lock.** ["you'll have to unlock your iPhone first": "If I am looking at my iPhone then I really don't even need her to tell me"](https://www.reddit.com/r/Type1Diabetes/comments/1g8s4xm/hey_siri_whats_my_blood_sugar/) (2024). R
- **The wrong answer.** Google Assistant on Android [read out a hospital's web page about glucose](https://www.reddit.com/r/dexcom/comments/1g4pp31/whats_my_glucose/) (2024). R
- **Half a language.** Nightscout's Alexa in Spanish [answers partly in English](https://github.com/nightscout/cgm-remote-monitor/issues/6796) (2021). R

**After the first week?** No figure for diabetes apps found (?). In the MIVA trial people talked to the speaker on [50 of 56 days](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC10692866/) (C), but as the trial's daily task. The askers above speak of years; the logger who built his own app says the hard part was ["whether I'd still be logging on day 14"](https://www.reddit.com/r/diabetes_t1/comments/1v4c4uc/followup_to_my_post_here_7_months_ago_i_built_the/) (R). So: asking becomes a habit on its own, logging only if it costs one sentence.

**AI chats** are used for something else: food and carbs, managing, reading data. 852 posts and 1,848 comments, 2023 to 2026: nutrition 25.9 %, managing 22.5 %, data analysis 13 %; for and against about even, 21 % and 19.9 % ([medRxiv, March 2026](https://www.medrxiv.org/content/10.64898/2026.03.10.26348079v1.full), C). People [upload screenshots of their graph to learn one day's time in range](https://www.reddit.com/r/Freestylelibre/comments/1r5kaah/daily_time_in_range_for_freestyle_3/) (R): reading real data for them is the useful part.

**Spanish and Catalan**: no thread about a voice assistant found in either (one [Alexa and Nightscout tutorial](https://www.youtube.com/watch?v=O7x6Ffl4LJI), about 2019). It isn't proof that nobody wants it.

## 2. Logging insulin by voice: how others do it
| App | Before saving | Limits | After | |
|---|---|---|---|---|
| **Trio** (Shortcuts, Siri) | Asks "Are you sure to log 6 U of external insulin?"; the person can turn the question off. Same for carbs | Logged insulin: at most 3 × the pump's largest bolus; carbs: her own maximum | Says what it recorded | C [code](https://github.com/nightscout/Trio/tree/main/Trio/Sources/Shortcuts) |
| **Loop** | The shortcut is only *Add Carb Entry*; no code logs by voice alone, it seems to open the form (?) | | | C [code](https://github.com/LoopKit/Loop/blob/main/Common/Base.lproj/Intents.intentdefinition) |
| **xDrip+** (microphone in the app) | Shows what it heard as amounts; a tap on ✓ saves. A **note is saved at once** | None found in the parser | "Delete last treatment". Also **"delete all treatments": done at once by voice** | C [code](https://github.com/NightscoutFoundation/xDrip/blob/master/app/src/main/java/com/eveningoutpost/dexdrip/Home.java) |
| **Gluroo** 2.3.26 (Oct 2026) | Not described. [Typed](https://gluroo.com/support/what-texts-gluroo-understands/): needs *dose* / *bolus* before the number, or *basal* after | Not described | Siri logs and **"undo mistakes"**. **Alexa and AI assistants only read**; everyone in the group is told when an AI is connected | C [notes](https://gluroo.com/blog/releases/gluroo-2-3-26-apple-watch-app-dexcom-g7-on-your-phone-ai-assistants-alexa-more/) |
| **My Jade** (Alexa) | None described | None described | "undo last log" | C [page](https://jadediabetes.com/alexa/index.html) |
| **AndroidAPS** by SMS (gives real insulin) | Repeats the command and needs a one-time code and a PIN | 15 min between boluses, known numbers only | Reports the result | C [docs](https://androidaps.readthedocs.io/en/latest/RemoteFeatures/SMSCommands.html) |

The pattern: whoever *delivers* insulin asks first; whoever *logs* it saves and offers undo. Sukrara only logs, with one difference: a log quiets alarms.

**MIVA** (Nayak, [JAMA Netw Open, Dec 2023](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC10692866/), C): 32 people, 8 weeks, an Echo. "Alexa, check in with clinical trial" opened a conversation of about 2 min in which they said their last insulin and their fasting glucose; fixed rules, no language model, gave the next dose. No harm needing a doctor. **The paper doesn't say how a number was checked or how often one was misheard**; that may be in its supplement, which would not download.
**VoiceDiab** ([44 pump users, 2018](https://pubmed.ncbi.nlm.nih.gov/29316338/), C): meals described aloud, dose worked out; more people in range after meals (58.6 against 46.6 %). Its abstract gives no error rate.

**Numbers misheard**
- By people, in hospitals: "50" mg heard as "15" (C, [ISMP 2017](https://www.ismp.org/sites/default/files/attachments/2018-03/20170518.pdf)). ISMP calls read-back "perhaps the single most important strategy" for spoken orders and says each digit apart: "sixteen, one six". [NCC MERP](https://www.nccmerp.org/recommendations-reduce-medication-errors-associated-verbal-medication-orders-and-prescriptions) and [ISMP Canada](https://ismpcanada.ca/wp-content/uploads/ISMPCSB2020-i4-TelephoneOrders.pdf) say the same (C). They speak of one person ordering for another; a person logging her own dose hears the read-back knowing the true number, an easier check (?).
- In Spanish: *sesenta / setenta* is the stock example of [radio manuals](https://meunier.ar/alfabeto-radiofonico/) (R). *Dos / doce, tres / trece, seis / dieciséis*: **no study found**, by ear or by speech recognition (?). For insulin these matter more, since doses rarely reach 60. For glucose, 60 against 70 is low or not: our sentence already adds *baja* / *en rango*, so keep that word always.
- By machines: no measured error rate for doses found (?). Medicine *names* in 2019: Google 92 %, Siri 58 %, Alexa 55 % for brands, lower with an accent ([study](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC6586879/), C, old). So *Tresiba* or *Toujeo* may arrive misspelt.

**The kind is what people really get wrong.** Of 5,636 US emergency visits a year for mixed-up insulins, **77.5 % took rapid instead of long** ([2012 to 2017](https://pubmed.ncbi.nlm.nih.gov/33625786/), C). The [Spanish forum has a whole thread of them](https://diabetesforo.com/es/thread/9741/post/80127/): "en vez de 22u de Toujeo, me inyecté 22u de rápida" (R). So when someone says 22 of rapid and 22 is her long dose, **asking is worth it twice**: if misheard, the log is fixed; if true, she has just learnt of a dangerous mistake.

**Before or after?** Amazon: ask first when an error costs a lot, else repeat what was understood and go on ([design guide](https://developer.amazon.com/en-US/alexa/alexa-haus/design-principles/be-trustworthy), C). NN/g: too many confirmations and people "stop paying attention"; put the effort in undo ([reviewed Aug 2026](https://www.nngroup.com/articles/confirmation-dialog/), C). Asking every time would train her to say yes to the one that matters.

## 3. AI chats, and what a wrong entry does here
**Documented**
- No case of someone hurt by a chatbot's insulin advice found (?). People do dose with it: ["basically become my endocrinologist"](https://www.reddit.com/r/diabetes_t1/comments/1incg68/chatgpt_controliq_are_gamechangers/mcejylf/); one person's [parents set the ratios with ChatGPT, "we're training it"](https://www.reddit.com/r/Type1Diabetes/comments/1miscwi/my_parents_are_using_chatgpt_to_make_medical/) (2025, R). A tool can only ask it not to: with Sugar Sense's connector ChatGPT asked for a carb ratio anyway (docs/46).
- **"Done" when it wasn't**: in 45 to 48 % of failed runs in single-control test tasks the agent claimed success ([June 2026](https://arxiv.org/abs/2606.09863), C). Agents reported tool results without calling the tool in 0 to 42.5 % of runs, by model ([revised Nov 2026](https://arxiv.org/abs/2604.16706), C). Lab tasks, not diabetes.
- **Old or broken data**: when a tool answers "ok" with a stale, cut or empty value, the reply is dishonest **45.3 %** of the time; when it answers "error", **0 %**. Making the model state OK or FAILED first cut it from 14.1 to 0.9 % ([Sept 2026](https://arxiv.org/abs/2609.14758), C). This decides how our tools must answer.
- **Text that gives orders**: a calendar invitation made Gemini use its tools (lights, boiler); 73 % of the threats rated high or critical before Google's fixes, one of which is asking the person ([Aug 2025](https://arxiv.org/abs/2508.12175), C). A chat that reads her mail and can log carbs could be told to (?). Our own text counts too: a treatment's note or a follower's name is written by someone else.

**How bad each mistake is in Sukrara** (second column: SPEC §2, read today, amounts never change the length; the rest is my reading)
| Mistake | What rings, what doesn't | What it does to her | Bad | Guard that fits |
|---|---|---|---|---|
| **Carbs that weren't eaten** | Low and falling fast quiet 15 min everywhere; **very low too on her own phone**; followers still ring for very low. Another entry starts 15 min more | Asleep and falling: only followers ring. Living alone: nobody | **Worst** | A yes when it comes from a speaker or a chat. Owner question below |
| **Rapid that wasn't injected** | Every high, extremely high and rising fast quiet 60 min, followers too | The log and the pill say *taken*: she may skip the dose. Then *still high after insulin* rings | **Bad** | Say it back with "highs quiet until 15:32"; undo ends the quiet at once |
| **Long saved as rapid** | As above | Looks like no long today: she may inject it twice | **Bad** | Ask when the amount fits her other insulin |
| **Rapid saved as long** | Nothing quiet: highs ring | A wrong record; annoying | Medium | Say the kind back |
| **"Saved", and it wasn't** | Alarms ring as they should | Later she sees no dose and **may inject again** | **Bad** | "Saved" only after her phone's echo; else "not saved" |
| **Saved twice** (a retry) | Same window again | Looks like double insulin | Medium | One id per request; same kind and amount within 10 min: ask |
| **Wrong number, right kind** | No difference | Her next decision, her doctor's report | Medium | Say it back; next sentence fixes it; ask over her usual range |
| **Wrong time** ("at two") | Window counts from that time | Small | Low | Say the time when it isn't now |
| **A note, a wrong long amount** | Nothing | Small | Low | None |
| **An old value said as now** | (no entry) | Treats a low that is over, or misses one | **Bad** | Error without a number, below |
| **Mute by mistake or by a trick** | As long as the mute | The alarm she relies on | **Worst** | Short, always with an end; never *all* from a chat or a speaker |

**Guards without a question where none is needed** (my proposals)
- **Save, then speak**: "Guardado: 9 de rápida, 14:32. Altas en silencio hasta las 15:32." The last part is what makes a wrong kind audible.
- **Ask one thing only when it doesn't fit her**: the amount is far over her largest of that kind in 30 days; it matches her other insulin; the same entry minutes ago. Trio limits by the person's own maximum too; our form's limit, 100 u, catches nothing.
- **While it asks, keep it as a note** ("¿rápida 22?, por voz"). Notes already exist and quiet nothing. If she walks away the information is there and no alarm was silenced: the owner's wish and safety at once.
- **The next sentence** ("no, 9") changes the last entry of the same conversation and says all of it back. The kind can't be edited (`contracts/treatments/SPEC.md`), so rapid to long is delete plus new, in one step.
- **"Undo" reaches only what that assistant wrote**, one entry at a time.
- **A silent notice on her phone** for entries made elsewhere: *9u rapid, from ChatGPT · Undo*.
- **Old readings**: tools answer `error: no current reading, last at 9:50`, **without the number**, once the app itself says *no reading since*. Between 5 min and then, `status: old` first, then the age, then the value, and no trend.

**For the owner** (it needs a new alert scenario, so their word): *should carbs logged through a speaker or an AI chat quiet a very low on her own phone?*
(a) Yes, like any carbs. (b) **Recommended: no, only low and falling fast.** Said to her own phone or watch they quiet it as today, which keeps the owner's decision in #2 (tablets in hand, at night). Reason: those two are the ways in that others, or other people's text, can use. It needs a mark on the entry that says where it came from.

## 4. Privacy
- **In a room**: a linked Echo means ["anyone in the house can ask Alexa for my reading regardless of where I am"](https://www.reddit.com/r/diabetes_t1/comments/cv4egj/linked_amazon_echo_to_my_dexcom_via_xdrip/) (2019, R; said with pleasure). Amazon tells makers to assume a shared room and not "blurt out" what is for one person (C, above). One person thought aloud and [Siri answered with her glucose](https://www.reddit.com/r/diabetes_t1/comments/149bocs/hey_siri/jo5gpe6/): "unsettling and pretty fn cool" (R).
- **On a locked phone**: the number is usually on her lock screen already (widget, notification), so saying it gives away nothing new to someone holding the phone; it does to someone across the room. If she hides it there, voice should hide it too. Logging without unlocking exists today (#2).
- **Guests and children**: no case found (?). A guest's question costs privacy; a guest's carbs cost safety.
- **What people think**: 77 % of US adults worry about medical information given to AI tools; 13 % have given it ([KFF, March 2026](https://www.kff.org/public-opinion/kff-tracking-poll-on-health-information-and-trust-use-of-ai-for-health-information-and-advice/), C). Among those who use AI for health, 15 % would share health data with a consumer tech company, 56 % with a care provider ([Rock Health, 8,000 US adults, Dec 2025](https://rockhealth.com/insights/the-tortoise-and-the-hare-of-care-health-ai-insights-from-rock-healths-2025-consumer-adoption-survey/), seen as a search extract). For one diabetic asking for Alexa, privacy was ["a huge obstacle"](https://www.reddit.com/r/diabetes_t1/comments/lqlhwh/alexa_whats_my_bloodsugar/) (2021, R). No Spanish figure found.

| Company | What it keeps | |
|---|---|---|
| **Google, Gemini** | Deleted by itself after 18 months; with History off, about 2 months; chats read by reviewers up to **3 years**, even if deleted. "Don't enter confidential information that you wouldn't want a reviewer to see" | C [14 Dec 2026](https://support.google.com/gemini/answer/13594961?hl=en) |
| **Amazon, Alexa** | Recordings kept until deleted unless she chooses 18 months, 3 months or none; with none, the text stays 30 days. A skill's maker gets the words, not the sound | C, search extract; [page](https://www.amazon.co.uk/b?ie=UTF8&node=27246936031) down today |
| | The option to keep voice on the Echo (US, three models) ended on 28 March 2025 | R [AP](https://ny1.com/nyc/all-boroughs/ap-top-news/2025/03/19/amazon-ends-little-used-privacy-feature-that-let-echo-users-opt-out-of-sending-recordings-to-company) |
| **OpenAI, ChatGPT** | Until she deletes; then up to 30 days more | C [help page](https://help.openai.com/en/articles/8983778-chat-and-file-retention-policies-in-chatgpt) |
| **Anthropic, Claude** | Deleted chats gone in 30 days; with training allowed, up to 5 years without her name | C [July 2026](https://privacy.claude.com/en/articles/10023548-how-long-do-you-store-my-data) |

For the person: end-to-end encryption stops at the assistant. Each switch must say it in one line: *Google hears the question and the answer, and may keep them.*

## 5. The words
Counted in the first pages of nine threads of [Diabetes Foro](https://diabetesforo.com/es/thread/10219/cuantas-unidades-de-insulina-os-pinchais/), 2011 to 2021: written, not spoken, and a small sample.

| What | How often, and examples |
|---|---|
| Verb | **me pongo / me puse / me he puesto** 54 · **me pincho / me pinché** 28 · me inyecté 2 |
| The shape | **number + de + kind or brand** 50: "me pongo 20 de lenta", "18 de Lantus", "me pincho mis 24 de NR"; often without "unidades" |
| Unit | "18u" 40 · unidades, uds 37 |
| Kind | **rápida** 70 · **lenta** 39 · **basal** 19 · ultrarrápida 3 · bolo 2 |
| Brand instead of kind | Lantus 119, Novorapid 45, Toujeo 27, Tresiba 24, Apidra 21, Humalog 16 (thread titles included) |
| Carbs | a number of **raciones** 21 ("3 raciones") · a number of grams 3 ("60 gr de hidratos") |
| Decimals | almost none: "media unidad" 1 |

- **Basal, bolo, raciones, HC and brands must be understood**, though our glossary keeps them out of our own texts. The answer uses our words.
- **1 ración = 10 g** in Spain and Catalonia, **15 g** in Mexico and much of Latin America ([Sant Joan de Déu](https://diabetes.sjdhospitalbarcelona.org/ca/diabetes-tipo-1/debut/racions-hidrats-carboni), C, search extract). Never convert silently: "3 raciones, 30 gramos".
- **Not everything with a number is a dose.** "Me pongo 18 de Lantus por la noche" is a habit, "¿me pongo 5?" a question, "me voy a poner 5" a plan. Save what is past or an order: *me he puesto, me puse, me acabo de pinchar, apunta, registra*, or bare amounts ("6 de rápida y 18 lenta").
- **Decimals to test** (mine): *cuatro coma cinco, cuatro con cinco, cuatro y medio, media unidad*, and "4 5" when the comma is lost, which must not become 45.
- **Catalan**: guides write *insulina lenta i ràpida*, *racions*, *les unitats d'insulina que es posarà* ([ADIBA](https://adiba.org/ca/comptant-racions/), C); people say *punxar-se*: ["m'he punxat jo mateix el dit i la insulina"](https://blog.althaia.cat/2021/05/26/soc-el-sergi-i-tinc-diabetis/) (R). No logged dose in everyday Catalan found; for the owner to correct: *m'he posat 9 de ràpida i 16 de lenta · m'he punxat 6 de ràpida · apunta 3 racions*.
- One word alone: *"9 unidades"* is rapid (the owner), unless 9 is what she takes of long.

## 6. The EU's rules, as facts (no legal advice)
- **MDCG 2019-11 rev.1**, June 2025, not binding ([PDF](https://health.ec.europa.eu/document/download/b45335c5-1679-4c71-a91c-fc7a4d37f12b_en?filename=mdcg_2019_11_en.pdf), C; pages of the PDF):
  - Software "that provides **insulin dose recommendations** to a patient", by pump, pen or syringe, is medical device software (p. 12).
  - **Dose logging** appears once, inside an example with a test-strip reader, trend and an insulin guide (p. 12). The guidance doesn't say what logging alone is.
  - Storing, archiving, communicating and *simple search* alone don't qualify (p. 13). New for us: a search **"using Natural Language Processing"** is not *simple search* when it serves a medical purpose (p. 9). So "it only answers questions" is no way out by itself.
  - "The risk of harm … is not a criterion on whether the software qualifies" (p. 10); the intended purpose decides.
  - If it qualifies: information for treatment decisions is class IIa; IIb if a wrong one could seriously harm, III if it could kill (rule 11, p. 18 to 19).
- **What that changes for Sukrara**: a voice adds no new purpose to what `docs/20-publishing.md` already weighs (values, alerts); that risk stays as it is. What *would* move it is anything like a dose: "Take insulin" said aloud, a ratio, "enough for this meal?". Leave them out of every answer and tool description.
- **AI Act**: a person must be told she is talking to an AI, since 2 Aug 2026 ([Art. 50](https://artificialintelligenceact.eu/article/50/), C), a duty of whoever provides the AI system: Google, OpenAI and the like, unless we ship a chat of our own. Software following only rules people wrote is not an AI system ([recital 12](https://artificialintelligenceact.eu/recital/12/), C): our phrase list and sentence stay outside. High-risk duties for products needing outside approval start 2 Aug 2028 ([Commission, Nov 2026](https://digital-strategy.ec.europa.eu/en/policies/regulatory-framework-ai); [Art. 6](https://artificialintelligenceact.eu/article/6/), C).

## Ten rules for every assistant
1. **Asking comes first, logging second, each its own switch, off until turned on.** People ask often and log rarely; only logging can silence an alarm.
2. **The answer is spoken, short, with the range word and the age, without unlocking if her lock screen already shows it.** Those were the reasons people gave up.
3. **An old value is an error without a number.** With "ok" and unusable data (stale, cut, empty) models misreported 45 % of the time, with "error" 0 %.
4. **Never a dose, a ratio or "take insulin", in any answer or tool text.** The EU's line is dose advice, and chats push towards it.
5. **Save at once what is clear, piece by piece.** The owner's wish; a dialogue abandoned half way must leave what was said.
6. **Say back kind, amount, and until when alerts are quiet.** The kind is the error people really make and the one that changes what rings.
7. **Ask only when it doesn't fit *her*, and meanwhile keep it as a note.** Questions every time stop being heard; a note loses nothing and silences nothing.
8. **"Saved" only after her phone has it; one request, one entry.** A false "saved" leads to a second injection, a retry to a phantom one.
9. **The next sentence corrects, "undo" takes back, only what this assistant wrote, and her phone shows it.** No "delete all" (xDrip+ has it by voice).
10. **A speaker or a chat may ask freely, but needs her yes for each entry and each mute.** The voice may be a guest's, and the chat reads text others wrote. Gluroo goes further today: both only read. Her own phone and watch need no yes. The cost to the owner's sentences is one word, on those two only.

## Not found, still open
- How MIVA and VoiceDiab checked numbers; error rates of today's assistants for doses in Spanish or Catalan. **Cheap test before building**: 60 sentences (2/12, 3/13, 6/16, 60/70, "4,5", brands), three voices, a quiet and a noisy kitchen, count wrong kinds and wrong numbers.
- Voice use after the first week in any diabetes app; reviews of Gluroo's new Siri logging (two months old).
- Whether an EU change to MDR rule 11 is under way in 2026: not checked.
