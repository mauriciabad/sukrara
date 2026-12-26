# A way in from the internet that can't read the glucose

One of the research files behind [docs/69](../../69-assistants.md). Its question is the owner's Q4: a proxy that takes encrypted requests, passes them on over Nostr and brings the answer back;
or services that already do that; something to host oneself, or nobody's. It starts from half 2 of [ai-chats-no-server](ai-chats-no-server.md) and corrects it where it says so.

*26 December 2026. Pages opened today unless a date is given. **C** = read in the maker's docs, source or law · **M** = measured here · **R** = reported by someone, or read only as a search extract ·
**?** = unknown · **E** = my estimate. No account, no public relay, no deployment: nothing was tried with a real chat, speaker or phone.*

## 1. Conclusion

1. **A proxy that receives *encrypted* requests isn't possible: Alexa, ChatGPT and Claude encrypt nothing beyond TLS** (§2). Services that offer Nostr over plain web requests exist (§3), and all of
   them expect an event that is already encrypted and signed. So the question is only **where TLS ends**, or whether the answer can take another way.
2. **For Alexa the answer can take another way, and this is new: the phone answers Amazon itself.** A skill has one address for everybody, but Amazon lets speech for a question be sent to *Amazon's*
   address while the skill is still thinking. Our small service passes the question on, sealed, over Nostr; the phone says the glucose straight to Amazon; the service only hears *done*.
   It never has the glucose or a key to it, so there is no promise to believe. Tried on localhost with a pretend Amazon: 0.25 to 0.55 s (**M**). On a real Echo: **not tried**, and it decides everything (§4).
3. **For ChatGPT and Claude, TLS has to end on the phone**, with a box in front that passes on what it can't read. The earlier round had this as an idea of ours. It is more than that by now:
   an Android phone already answers Claude and ChatGPT this way through Tailscale ([DroidPod](https://github.com/HyunSeob/droidpod), December, 986 stars), and
   [SNIF](https://github.com/vesvault/snif) is an open protocol, with a public box anybody may try and one to host oneself (§5).
4. **The bytes can travel in Nostr events**, so the box needs no accounts, no list of phones and no second connection to them: the phone's key *is* the name in the address. Tried: 0.54 s for a new
   connection, 0.21 s for an open one, against 0.43 and 0.16 s with a connection of its own (**M**, §6).
5. **So one idea serves both: the phone answers, and what stands on the internet only carries.** I'd build Alexa's half first: smaller, one tap for the person, and it can't read by construction.
   Both only answer while the phone is on, and neither serves a wearer with an iPhone yet.
6. *"No server for now"* was right about the bridge that reads. It is weaker than it was about the rest, because **the project has decided to run a small service anyway**: the push relay for iPhones
   ([docs/59](../../59-ios-plan.md)). A messenger that carries sealed questions is the same kind of thing, in the same place.

## 2. What the companies accept today

| | Alexa (custom skill) | ChatGPT | Claude |
|---|---|---|---|
| Address | **One per skill and region** ([C](https://developer.amazon.com/en-US/docs/alexa/custom-skills/host-a-custom-skill-as-a-web-service.html)) | Any https address the person adds, on the web | The same; a [link that fills the dialog in](https://claude.com/docs/connectors/building/directory-vs-custom.md) (**C**) |
| Encryption of the message itself | None found | None found | None found |
| Proves who is calling | **Signs every request**, body and time included; over 150 s old is refused (**C**, same page) | **A client certificate of OpenAI's own**, `mtls.prod.connectors.openai.com` ([C](https://developers.openai.com/apps-sdk/build/auth.md)), and [published addresses](https://openai.com/chatgpt-connectors.json). It can't present one of ours | [Published addresses](https://platform.claude.com/docs/en/api/ip-addresses) only |
| A private one per person | Yes: a skill in development answers the Echos of the account that made it, with no time limit found. A tool may create it in the person's developer account after they agree ([C](https://developer.amazon.com/en-US/docs/alexa/smapi/get-access-token-smapi.html)); the account itself is the person's work | Yes, it is the only way for us | Yes |
| The company's own tunnel | – | Exists; personal accounts still refused, no fix announced ([R, #60](https://github.com/openai/tunnel-client/issues/60), closed 11 Nov) | General since 16 December, **Enterprise only** ([C](https://claude.com/changelog/mcp-tunnels-is-generally-available)) |
| Waits for | 8 s in all | ? | 10 s to sign in, 240 s for an answer (**C**) |
| Part of the answer by another road | **Yes** (§4) | Only in a card on screen (§7) | Only in a card on screen (§7) |

Alexa+'s own kit is a public MCP address in private preview ([speakers](speakers.md)): one for all again, and without the other road.

## 3. Nostr over plain web requests: what exists

| | What it does | State | Can it read? |
|---|---|---|---|
| [http-nostr](https://github.com/getAlby/http-nostr) (Alby, for wallets) | POST an event, get the answer, or have it sent to a web address | MIT, 8 stars, October; hosted at `api.getalby.com` | No: the caller encrypts and signs. **A chat can't** |
| [divine-rest-gateway](https://github.com/divinevideo/divine-rest-gateway) | Reads and publishes, on Cloudflare | 1 star, December | Same |
| [Mercury](https://mercury-relay.imwald.eu/) | A relay with web addresses for reading and publishing | One person's | Same |
| [NWS](https://github.com/asmogo/nws) | **TCP over Nostr.** With https behind it "the operator will not be able to see the request data" (**C**) | MIT, 96 stars, quiet since October 2025 | No. But its public end is a SOCKS proxy, which no chat speaks |
| [FIPS](https://github.com/jmcorgan/fips), Nostr VPN | Networks whose addresses are Nostr keys | v0.6.0 on 22 December (R) | No. Members only; no public https end found |
| [ContextVM](https://github.com/ContextVM/sdk) | MCP in Nostr events | 17 stars, active | No. No public https end found |

**So nothing ready-made fits.** Wallets met the same gap: Nostr Wallet Connect works because *both* ends speak Nostr. What is missing everywhere is an end for a caller that speaks only TLS.
NWS shows the idea of §6 works, with other parts.

## 4. Alexa: the phone answers Amazon itself

While a skill prepares its answer, it may have Alexa speak something first (*progressive response*). It is a POST to `https://api.eu.amazonalexa.com/v1/directives` with a token that came with the question, up to
five times per question ([C](https://developer.amazon.com/en-US/docs/alexa/custom-skills/progressive-response-api-reference.html)). The page sets no rule about which machine sends it. The closing answer may be silent: its speech is optional
([C](https://developer.amazon.com/en-US/docs/alexa/custom-skills/request-and-response-json-reference.html)).

```
 "Alexa, abre Sukrara"
   Echo ──► Amazon ──1 question, signed──► our messenger ──2 sealed, Nostr──► relays ──► the phone
              ▲                                 ▲                                          │ checks Amazon's signature,
              │                                 └───────────4 "done", sealed───────────────┤ its age and whose Echo it is
              └──────────3 "Glucosa 123, estable, hace un minuto", straight to Amazon──────┘
   Amazon: question and answer (always) · messenger: that this link asked, and what was asked · relays: that something passed · glucose: phone and Amazon
```

- **Tried** (**M**, localhost, `tools/relay`, a pretend Amazon, made-up data, 30 questions each): from question to speech **0.25 s**, and 0.55 s with 80 ms to the phone. Two events, 2.4 KB. What passed through the messenger never held the
  glucose; the relay saw neither question nor answer; a question with a false signature got no answer.
- **What the phone must check**, or the messenger's owner could still get at it: (1) Amazon's signature and time; (2) **the same Amazon account as the first time**. Without (2), whoever runs the messenger could hand
  a person's link to an Echo of their own. The account's id is inside what Amazon signs. After linking, the first question asks on the phone: *"An Echo just asked. Was it you?"*; (3) it sends only to Amazon's three addresses.
- **What a changed messenger could still do**: not deliver, keep who asked when, and **say something false itself**, as any skill can. So Alexa stays *an extra voice, never the alarm*.
- **Linking without storing**: Amazon opens our page, which opens Sukrara; *Allow*. The link is a new key made for it. What Amazon keeps is that key's public half and the relays, sealed. It opens nothing.
- **When the phone doesn't answer** in 6 s: *"Tu móvil no contesta. Míralo en Sukrara"*. Never an old value.
- **Logging is different**: *"9 de rápida"* reaches the messenger in clear. It would read what is said, never what Sukrara knows. Asking first.
- **People have given real answers this way**, sentence by sentence, in a ChatGPT skill ([R, 2024](https://medium.com/@peter.gtz/mygpt-or-how-the-first-chatgpt-powered-alexa-skill-was-born-72e28187c860)); others build on it this month
  ([R](https://github.com/cortegab/iot-saas/pull/394)). I found **nobody sending it from another machine than the skill's**, and nobody telling whether Alexa+ plays it (**?**). A question typed in the Alexa app loses speech today
  ([R](https://github.com/SkillDevs-io/issue-tracker/issues/4)).
- **If it fails**: the answer can be a sound the Echo fetches from an address (`<audio src>`), and that address can be the phone's own, behind the box of §5. Weaker: the messenger knows the address and could fetch it first.

**Cost and upkeep**: on the push relay's Cloudflare plan ($5 a month in docs/62), nothing more. The free plan gives 10 ms of computing per request ([C](https://developers.cloudflare.com/workers/platform/limits/)), too tight for the signatures.
Amazon's review, twice (English, Spanish), and its rule 3a on health in Europe, decided at review ([speakers](speakers.md)). **Size** (E): messenger 250–350 lines, page for linking 100, phone 250, phrases generated from the list of actions.

## 5. The chats: TLS ends on the phone

```
  phone or web chat ──► OpenAI / Anthropic ══ TLS ═══════════════════════════════════╗
                                             │                                        ║
                                     the blind box ──── the same bytes ────► the phone: ends TLS, checks who calls, answers
                                     reads only the name in the first packet
  OpenAI / Anthropic: question and answer (always) · box: which address, when, how much · relays, if used: that something passed
```

**Who can end TLS, and how a person could check it**

| TLS ends | Examples | Can read | How it could be checked |
|---|---|---|---|
| **On the phone** | [SNIF](https://github.com/vesvault/snif), [Tailscale Funnel](https://tailscale.com/kb/1223/funnel), Home Assistant's paid access ([SniTun](https://github.com/NabuCasa/snitun)), §6 | nobody between | The owner of the domain could get a second certificate. All certificates are in public logs: the phone looks its own name up and warns. SNIF ships such a watcher |
| In a sealed computer | dstack / [Phala](https://phala.com/pricing), AWS Nitro | the chip's maker is trusted | The phone checks the proof before it hands over a key. The chat can't check anything |
| At a tunnel's company | Cloudflare Tunnel; ngrok unless asked otherwise | that company | no way |
| In a service of ours | the bridge of [ai-chats-no-server](ai-chats-no-server.md) §8 | us and our host, at that moment | no way; it is a promise |

**A listener in the middle gets less than the earlier round feared, with ChatGPT.** The phone can demand OpenAI's certificate. A box with a second valid certificate then gets no answer from the phone (**M**: 1 answer for the caller with the right
certificate, none for the other two). A way round is left: replay the stolen sign-in from the listener's own ChatGPT account. OpenAI sends an anonymous id of the user with each call (`openai/subject`, **C**), so the phone can remember it. Claude shows no
certificate, so there the public logs are the only guard.

**Boxes that exist**

| | Who runs it | State | For a person | For us |
|---|---|---|---|---|
| **[Tailscale Funnel](https://tailscale.com/kb/1223/funnel)** inside the app | Tailscale. "Cannot access or read any content" (**C**) | *Beta*, on every plan, also the free one | An account, two switches in its web console, then the address. About 8 steps (E) | No server. About 40 MB more app (DroidPod's is 45 MB), Go code, and a certificate gap on Android everybody patches by hand ([C](https://github.com/tailscale/tailscale/issues/21719), open since October) |
| **[SNIF](https://snif.host/public-relay)** | VESvault, a US company; [draft](https://datatracker.ietf.org/doc/draft-zubov-snif/) of a standard, running out on 31 December; Apache-2.0 | Public box "for experimental purposes within fair limits"; production: ask first. Logs names and addresses for up to 90 days (**C**) | No account: a puzzle the browser solves | No server to begin with, or our own from Docker (PHP, Perl). C library, a connection of its own, always open |
| **Nabu Casa's** | for Home Assistant only | €7.50 a month | – | GPL-3 parts |
| **[iroh](https://pinggy.io/blog/iroh_1_0_dial_keys_not_ips/)** 1.0 | its makers and others; relays are blind | both ends must speak it; no public https end that passes TLS through found (R) | – | the same gap as Nostr |
| **ngrok, Pinggy** | companies | TLS that ends at home: ngrok's paid plans; Pinggy's free one stops after 60 minutes (R) | an account | – |
| **Tor** | volunteers | Its web gateways end TLS and read everything. Passing it through was [proposed](https://lists.torproject.org/mailman3/hyperkitty/list/tor-dev@lists.torproject.org/thread/VHGK4PZGCYSMXH4SYF77STBJHUZC36EJ/), nothing running found (R) | – | – |

*Correction*: ai-chats-no-server §8 says Tailscale's Android app has no Funnel. Its **app** hasn't; the library inside another app does, with the patch.

## 6. The box with Nostr inside

The variant I'd build, if we build one. Address: `https://<the link's key, 52 letters>.<the box's domain>/…`.

1. The box reads the name, which is a Nostr key, and sends the bytes on as sealed, passing events to that key. It stores nothing and knows nobody: **any box serves any phone**.
2. The phone listens for events from that box's key on the relays it is already connected to, puts the bytes together, ends TLS and answers. No second open connection.
3. The certificate: the phone asks Let's Encrypt for it and proves itself *through the box* ([TLS-ALPN-01](https://letsencrypt.org/docs/challenge-types/), **C**), so the box has no part in it.
4. The box lets in only OpenAI's and Anthropic's published addresses, and Let's Encrypt's check. Nobody can host a false shop behind it, and a found address is of no use to a stranger.

**Tried** (**M**, Node, localhost, `tools/relay`, made-up data, pretend distances: 50 ms chat–box, 30 or 80 ms to the phone; a connection costs a round trip; middle of 30, own connection: 20):

| | New connection | Open connection | A new call | The next ones |
|---|---|---|---|---|
| Through Nostr events, 30 ms / 80 ms | **0.54 s** / 0.72 s | **0.21 s** / 0.30 s | 7 events, 12.9 KB (4.7 KB of TLS) | 2 events, 2.2 KB |
| Its own connection, 30 ms / 80 ms | 0.43 s / 0.63 s | 0.16 s / 0.26 s | 5.2 KB | – |

The box saw the name, not the glucose nor the sign-in; the relay saw none of the three. So **events cost about 0.1 s and 2.5 times the bytes**: speed doesn't decide. What does:

- **For events**: nothing to register, no battery for a second connection, code the phone has already, and a box so plain that others may host it.
- **Against**: 1,000 people with 40 questions a day are 80,000 to 280,000 events a day *from one address* on relays that serve us for free, and some refuse new keys or bursts
  ([PROTOCOL-v2](../../../contracts/protocol/PROTOCOL-v2.md#relay-rules-learned-while-testing-2026-10-16)). Beyond a trial the box must bring **its own relay**, and the phone keeps one more connection after all, or opens it when a first small event rings.
  Then SNIF's way is as good, and exists. A trial should compare the two on a phone before we write a third thing.

**Many boxes to choose from, like relays?** Half. A box can be anybody's, but the **name** belongs to the box's domain: when it closes, the address in the chat dies and the person pastes a new one. A free name elsewhere (deSEC, DuckDNS) or an own domain that points to
any box repairs that, at the price of one more account. And certificates: 50 new ones a week per domain, unless Let's Encrypt grants more; renewals don't count ([C](https://letsencrypt.org/docs/rate-limits/)). Per box, that is enough.

**Hosting one oneself**: the box needs port 443 with nothing in front that opens TLS. Cloudflare's Workers take such connections only in a private beta (R, August), and the usual one-button hosts end TLS themselves. So a small rented machine, about €5 a month, one container. **What a button can host for
free** (Cloudflare, Deno, Vercel) is the *bridge*, and there the host can read.

**Cost and upkeep**: one small machine (€5 to 6 a month, E), watched for years. **Size** (E): box 250–400 lines; phone 250 for bytes and TLS, 300 for certificates and the watcher, plus the MCP answers over the shared list. My trial was 39 dense lines.

**Steps for a person** (Claude): turn it on in Sukrara · *Add to Claude*, which opens Claude's page with the address filled in · confirm · *Allow* on the phone. ChatGPT: the same with copy and paste, a paid plan (its own pages disagree), and the web page first.

## 7. The other roads, and why not

| | What it is | Why not |
|---|---|---|
| **A bridge that keeps nothing** | [ai-chats-no-server](ai-chats-no-server.md) §8, way 4 | Reads the glucose and the key while it answers. **Its strong side stays**: it answers with the last value when the phone is off, and serves iPhone wearers. It is the one to come back to if those two matter more than being unable to read |
| **The same in a sealed computer** (Nitro, Phala, Tinfoil) | The phone checks a proof that exactly our published code runs, then gives it the key | From about $42 a month (Phala, 1 processor, R) or $50 (AWS, R), a build others can repeat, and the proof renewed at each update. Forged proofs were shown in 2025 for Intel's by people with the machine in their hands ([R](https://www.bleepingcomputer.com/news/security/teefail-attack-breaks-confidential-computing-on-intel-amd-nvidia-cpus/)); none found for Nitro. Our own code would still handle glucose under the law. Sensible for a company, heavy for this |
| **A card in the chat that follows by itself** | ChatGPT and Claude show small web pages inside the chat, on phones too. Such a page may open a connection to a relay (`wss://`, [C](https://github.com/modelcontextprotocol/ext-apps/blob/main/specification/2026-01-26/apps.mdx)), so it could be a follower and decrypt there. The server would be one fixed page for everybody, **works with the phone off** | Not by voice. The chat learns the value only with the *next* message; for Claude that works again since 24 December, in the browser ([C](https://github.com/anthropics/claude-ai-mcp/issues/660)). The key must live in the page's storage, which OpenAI says not to rely on (**C**). A fourth reader of our protocol and a third drawing of the card. **Worth a second look** when both chats have settled |
| **A private Alexa skill per person** | Sukrara makes it through Amazon's interface; its address is the phone's own, behind the box. No skill of ours in the store, no review | An Amazon developer account for each person, and the box. The way out if Amazon refuses us |
| **OpenAI's tunnel** | The phone speaks it directly | Refused for personal accounts (§2) |
| **Two computers that end TLS together**, neither reading | Research on splitting TLS between parties | I know of nothing that could be run as a service (?) |

## 8. The three designs side by side

| | **Messenger, Alexa** (§4) | **Blind box, chats** (§5, §6) | Bridge that keeps nothing |
|---|---|---|---|
| Reads the glucose, besides the assistant | nobody | nobody, unless it cheats with a second certificate, which shows | us and our host |
| A leak of everything it has | who asked, when, what | which address, when, from where | **tokens and secret together: everybody's glucose** |
| Taken over by someone | can lie or fall silent | can fall silent; can listen until noticed | **reads everything asked** |
| Phone off or without internet | says so | *can't reach* | **last value, with its age** |
| Phone asleep | must wake in under 6 s: **untested** | Claude waits longer, ChatGPT ? | no matter |
| Wearer with an iPhone | not yet; a push could wake it for 30 s (?) | same | **yes** |
| Steps | enable the skill, *Allow*, *Was it you?* | 4 to 6, first time on the web | 4 to 5 |
| Taking it back | a switch, at once | a switch, at once | a new key |
| Misuse | only what Amazon signed gets through | only the chats' addresses get in | a stolen token reads |
| When it dies | Alexa stops | the addresses die with the domain | all of it stops |
| Cost a month (E) | 0 more | €5–6 | $5 |
| Follows the protocol's changes | no: it carries sentences | no: it carries bytes | **yes, a fourth reader** |

**A second device can answer.** The link's key could also be on the person's Mac or a follower's phone: the first one awake answers, and *phone off* hurts less, iPhone wearers included. An idea, not thought through (two answers to one question; which one is the wearer's).

## 9. The law (facts, not advice)

- **A box or messenger handles personal data**: addresses, times, an id. That someone asks a glucose app is probably *data concerning health* itself: for the EU's court it was enough that ordering a medicine lets one conclude something about health "with a certain degree of
  probability" ([C-21/23](https://collab.dpa.gr/wp-content/uploads/2024/10/CJEU_C-21.23-Lindenapotheke_en.pdf), 2024, §90, R). My reading: treat it so.
- **The content**: whoever only transmits a message "will not be considered as the controller in respect of the personal data contained in the message itself", and is one for the data the service itself needs
  ([EDPB 07/2020](https://www.edpb.europa.eu/system/files/2023-10/EDPB_guidelines_202007_controllerprocessor_final_en.pdf), *Telecom operators*, R). The same guidelines call a host of *encrypted* data a processor (ai-chats-no-server §9). Which one a box is, nobody has said that I found.
- **The difference in practice**: no glucose, no dose, no name, nothing kept. A line in the privacy policy and a contract with the host are needed; the assessment is short. With the bridge, consent for health data, records and probably a full impact assessment.
- **The push relay already brings the project here**: it handles the sender's address, a token, times, and whether it is a ring ([docs/62](../../62-apple-background.md)). *"No server of its own"* changes with it, not with this.
- **The assistant's company** gets the glucose in every design. Turning it on is the person's own act, and the switch must say it.

## 10. What to prove, in this order

| | Question | How | Stops what |
|---|---|---|---|
| **P1** | Does an Echo speak what *another machine* sent, does the silent ending sound right, in Spanish, **and on Alexa+**? | A developer account, a skill in development, a Mac as the phone, made-up values, 20 questions | §4 |
| **P2** | Does a phone asleep for hours, on battery, answer a relay's event in under 5 s? | A debug app on a phone that isn't the owner's, 20 events in a night | everything here |
| **P3** | Does Amazon let a glucose skill through in Spain that only asks? | A question to them before writing it | the public skill, not P1 |
| **P4** | ChatGPT and Claude reaching a phone, typed and by voice | DroidPod or SNIF as they are, no code of ours, made-up data | §5 |
| **P5** | Events or SNIF: battery and time on a phone | a throwaway app, after P2 and P4 | §6 |

P1 is an evening and P4 an hour or two for a person (E). Both need accounts: the owner's word first.

## 11. What I couldn't find out

Whether Amazon would object to an answer given this way · whether the token of a question is tied to the skill's machine · Alexa+ and progressive responses · ChatGPT's time limit for a tool · a limit for how often a phone may be asked · Pinggy's and Datum's
TLS from their own pages · Anthropic's plans for tunnels beyond Enterprise.

*The trials were throwaway: 58 lines of Node plus the repo's relay, run on this Mac and deleted. They prove the paths and who sees what. They prove nothing about real networks, real certificates or a sleeping phone.*
