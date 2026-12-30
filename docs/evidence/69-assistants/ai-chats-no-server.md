# AI chats, and reaching the glucose without a server

One of the research files behind [docs/69](../../69-assistants.md), December 2026. Its proposals are the researcher's; what was chosen is in the report.

*26 December 2026. Every page was opened today unless a date is given. **C** = read in the maker's docs, SDK or source · **R** = reported by someone ·
**?** = unknown · **E** = my estimate. "Chat" = ChatGPT, Claude and the like. Nothing was signed in to, so no chat was tried by hand.*

## 1. Conclusion

1. **ChatGPT and Claude can both do this by voice on the phone, in Spanish, by their own docs.** Both need a public HTTPS address. Claude: every plan
   (Free: one custom connector). ChatGPT: its price list says Plus and Pro, set up on the web. Gemini's app: custom servers only for adults in the US,
   in English. Not for Spain.
2. **Writing by voice needs a tap on the screen**, in both. ChatGPT: "spoken approval is not supported". Claude: the same since November (bug reports,
   still open). A prompt that times out drops the entry. So a chat is good for asking hands free, and no better than our own app for logging hands
   free.
3. **End-to-end encryption can never reach past the chat's company**: it must read the glucose to talk about it. The choice is only whether someone
   *else* reads it too. Three ways have nobody else: **(a) turn it around**: Sukrara calls the AI, not the AI Sukrara. An open-source app may now use
   the person's own ChatGPT plan ("Sign in with ChatGPT", preview), so no key, no bill and no server; **(b) the phone answers through a box that only
   passes on encrypted bytes** (TLS ends on the phone). Tried here on localhost: the box is 19 lines and saw neither the glucose nor the token; **(c)
   OpenAI's own tunnel**, spoken by the phone directly. No box at all, ChatGPT only, and reported broken in the iPhone app for personal accounts.
4. **Recommended order**: one list of actions and one Kotlin handler → the Mac app as a local server for desktop chats → (a) as a prototype → (b) only
   if people want it inside ChatGPT / Claude themselves. **Not** a bridge of ours that holds or sees keys, unless wearers with an iPhone need it
   (§11).

## 2. The chats today

| | Own server, which plans | Where | Writes | By voice | Spain, Spanish |
|---|---|---|---|---|---|
| **ChatGPT** | Price list: *Developer mode (beta)* No for Free and Go, **Yes for Plus and Pro** ([C](https://chatgpt.com/pricing)). The help article names only Business / Enterprise / Edu ([C](https://help.openai.com/en/articles/12584461-connecting-custom-mcp-servers-in-chatgpt)): OpenAI contradicts itself. We connected Sugar Sense on the free plan in November (docs/46), so test | Added on the web only ("No - web only"). Then used in the phone app: a Plus user's own HTTPS + OAuth server "does work" on iOS ([R, 21 Oct](https://github.com/openai/tunnel-client/issues/60)) | Yes. "Write actions by default require confirmation" ([C](https://developers.openai.com/api/docs/guides/custom-mcp-server)) | Yes: *Live* uses plugins, also with the phone locked if *Background conversations* is on. Approval on screen only ([C](https://help.openai.com/en/articles/20001274-chatgpt-voice)) | "Are there geo restrictions? No." Spanish yes, Catalan ? |
| **Claude** | **All plans; Free has one** ([C](https://support.claude.com/en/articles/11175166-get-started-with-custom-connectors-using-remote-mcp)) | Added on web or desktop, used on web, desktop, phone ([C](https://claude.com/docs/connectors/getting-started)) | Yes. *Allow once / Always allow*; per tool *Always allow, Needs approval, Blocked* | Yes on every plan: "Connected tools work the same way in voice mode" ([C](https://support.claude.com/en/articles/11101966)). In practice writes ask every time and *Always allow* is ignored ([R, 10 Nov to 17 Dec](https://github.com/anthropics/claude-ai-mcp/issues/1245)) | Yes. **Spanish and Catalan** are in the voice list (beta) |
| **Gemini app** | Personal accounts, 18+, "in the US", "Only available in English" ([C](https://support.google.com/gemini/answer/17209137?hl=en)) | Web, then phone | "requires manual confirmation for any write actions" | ? | **No** |
| **Mistral Vibe** (was Le Chat) | Free, Pro, Max: the account's owner is the administrator who adds it ([C](https://docs.mistral.ai/vibe/work/web/connectors/mcp-connectors)) | Web; phone ? | Asks each time unless *Always allow* | Has a voice mode; with connectors ? | French company; languages ? |
| **Grok** | Custom servers yes ([C](https://docs.x.ai/grok/connectors)); on Free: sources disagree (R) | Web, phones (R) | ? | ? | ? |
| **Perplexity** | Custom servers yes ([C](https://www.perplexity.ai/help-center/en/articles/13915507-adding-custom-remote-connectors)); Pro and up (R) | Web; phones: sources disagree (R) | ? | No (R, seven months old) | ? |
| **Copilot**, personal | Only the built-in Microsoft and Google connectors (R, October) | – | – | – | No |
| **Meta Muse** | In Spain since December (R); own MCP server only by one developer's report (R) | – | ? | Spanish voice promised (R) | Wait |

**What the companies keep.** OpenAI, for Free, Go, Plus and Pro: "OpenAI may use information accessed from apps to train our models if your 'Improve
the model for everyone' setting is on" ([C](https://help.openai.com/en/articles/11487775-connected-apps-in-chatgpt)). Anthropic: training data "does
not include raw content from connectors", though it may if copied into the chat
([C](https://privacy.claude.com/en/articles/10023580-is-my-data-used-for-model-training)). In both, the answers stay in the chat's history. Our setup
page has to say this and name the switch.

**The phone's health store as the pipe** (Sukrara already writes glucose to Health Connect): *Health in ChatGPT* and Claude's Health Connect link are
both US only ([C](https://help.openai.com/en/articles/20001036-health-in-chatgpt),
[C](https://support.claude.com/en/articles/11869629-use-claude-with-android-apps)) and only read; Claude's list of data has no glucose. If they come
to Europe with glucose, asking works with no code of ours. Worth a look every few months.

## 3. Local servers (no public address)

A server on the person's computer works only in **desktop** programs, never in the phone or web apps by itself.
- **Claude Desktop**: a `.mcpb` file installed with a click (Node recommended), macOS and Windows. The directory no longer takes them, but a plugin
  can carry a local server ([C](https://claude.com/docs/connectors/building/mcpb)). Claude Code: one command.
- **ChatGPT desktop / Codex**: local servers yes. In the directory they are "limited to approved partners" and "Desktop only"
  ([C](https://developers.openai.com/plugins/deploy/desktop-only)).
- **From the phone through the computer**: both companies let the phone reach a computer that is awake with their app open
  ([ChatGPT](https://learn.chatgpt.com/docs/remote-connections), [Claude Cowork](https://claude.com/docs/cowork/surfaces), C); in Cowork that includes
  local connectors. No server at all, but the Mac has to be on: a bonus, not the answer.

## 4. The MCP specification

- **2026-07-28 made it stateless** ([changelog, C](https://modelcontextprotocol.io/specification/2026-07-28/changelog)): no handshake, no session;
  each request carries its version. A server is now one function from a POST to a JSON answer, which suits a phone. Claude still sends the old
  handshake sometimes: "keep serving older versions from the same endpoint".
- **Sign-in**: OAuth 2.1. Dynamic registration is deprecated in favour of a web document that names the client (CIMD); ChatGPT and Claude support
  both. Claude also takes a fixed key in a header on every plan, never in the URL ([C](https://claude.com/docs/connectors/building/authentication)).
- **Asking the person** (elicitation): a tool can answer "I need input" and the chat shows a form or a link. Claude does it in chats on web, desktop
  and phones, about 90 s to answer ([C](https://claude.com/docs/connectors/building/elicitation)). A clean place for "4 rapid + 18 long, right?". By
  voice: ?
- **Cards** (MCP Apps): HTML in a sandbox inside the chat, in both. Nice for a graph; not needed first.
- **SDKs**: Kotlin 0.17.0 (22 Dec), Swift 1.0.0 (16 Dec), TypeScript 2.6.0 (17 Dec), from GitHub (C).
- **About to change**: deprecated parts stay at least twelve months; dynamic registration and the old SSE transport go next.

## 5. The stores' rules

- **OpenAI**, [Plugin guidelines §4.2](https://developers.openai.com/plugins/plugin-guidelines) (C): "Do not collect, solicit, or process the
  following categories of Restricted Data: […] **Protected health information (PHI)**". Right after it: no "special category" data "unless collection
  is strictly necessary to perform the plugin's stated function; the user has provided legally adequate consent; and the collection and use is
  explicitly and prominently disclosed". PHI is a US legal term, so a glucose app may fit the second sentence, but I found **no glucose app in
  ChatGPT's directory**, and Sugar Sense isn't in it. **Plan on being a server people add themselves**, not a listing.
- **OpenAI Sites** (hosting inside the person's own ChatGPT; would have been ideal): "**Sites must not process sensitive data such as Protected Health
  Information**" ([C](https://help.openai.com/en/articles/20001339-creating-and-using-chatgpt-sites)). Out.
- **Anthropic**, [Directory policy](https://support.claude.com/en/articles/13145358-anthropic-software-directory-policy), 27 Oct (C): no ban on health
  data. "Developers must take care to responsibly handle personal and other sensitive data"; high-risk healthcare uses need a person in the loop and
  disclosure. Listing is an automatic scan, then the label *Community*. **Two glucose connectors are listed**: Sugar Sense (read only) and GlucoBeat,
  whose tools include `log_insulin` and `delete_entry` ([R](https://theopenapps.com/claude/connectors/glucobeat), since 12 Nov).

## 6. What people with diabetes already have

| | Reads / writes | Where it runs |
|---|---|---|
| [Sugar Sense](https://sugarsense.io/connect-cgm-to-chatgpt-claude), [Gluroo](https://gluroo.com/blog/releases/gluroo-2-3-26-apple-watch-app-dexcom-g7-on-your-phone-ai-assistants-alexa-more/) (experimental, first posted 16 Oct) | Read only. Gluroo tells everyone in the group when someone connects an assistant: a good idea | Their servers |
| GlucoBeat, [SNAQ](https://www.snaq.ai/mcp) | Also log insulin and meals (R) | Their servers |
| [B77 for Nightscout](https://b77.ai/apps/nightscout) | The hosted one only reads; the [open one](https://github.com/b77ai/nightscout) also writes treatments (R) | B77's server; the person gives it their site's token |
| A dozen or so small Nightscout, Dexcom and LibreLinkUp servers on GitHub | Mostly read only, 0 to 7 stars each | The person's computer or own host |

- **Should work with Sukrara today, no code of ours**: whoever uploads to their Nightscout site can point one of these at it.
- **What goes wrong**: [Diabettech's
  test](https://www.diabettech.com/five-ai-models-three-users-one-finding-the-settings-came-from-the-textbook-not-the-data/) (22 April): five models,
  three people's Nightscout data. None quoted more than two thirds of the glucose values right, mostly a real number at the wrong time. **So our tools
  must do the arithmetic** and return finished sentences and numbers with local times, never long lists of readings.
- ChatGPT asked for a carb ratio although Sugar Sense's server tells it not to dose (docs/46): instructions don't bind.
- I found no forum or Reddit thread about living with such a connector. The use is young or quiet.

## 7. The owner's sentences

A language model should handle all of it: free wording, two amounts in one sentence, "9 unidades" = rapid, asking back, "ai perdón, 9". That is the
chats' strength, and none of it is our code. The limits:
- **Save as it comes**: each save is one tool call, so one tap each in voice. An unanswered prompt "closes and the edit just doesn't run" (R). **The
  person may believe it's logged when it isn't**: "done" may only come from our server's answer.
- **Twice**: a call can be retried. Each entry needs an id the tool repeats, so a retry can't add 9 units again.
- **Correction**: `correct_last` changes an entry that same chat made (our writer rule already allows only that).
- **A hidden instruction** in another connector or a web page could make the model log insulin, and a logged dose quiets alerts. Reading and logging
  must be two switches, and I'd let an entry from a chat quiet nothing until the phone has shown it. A decision for the owner.
- Locked phone: talking works, approving needs the screen. In the car: the same tap (R, CarPlay users complain).

## 8. Every way to reach the glucose

Where encryption ends: **in every row the chat's company reads what it asks for.** "Who else" is anyone besides it.

| | Way | Who hosts | Who else can read, how long | A leak exposes | Cost at 100 / 1,000 / 10,000 people |
|---|---|---|---|---|---|
| 1 | **Turned around**: Sukrara holds the conversation and calls the AI with the person's ChatGPT plan or own key; tools are functions in the app | nobody | nobody | one phone's sign-in | 0 / 0 / 0 (counts toward the person's plan) |
| 2 | **Phone answers, blind box** passes TLS through | the project (or anyone: open source) | nobody. The box sees host name, times, sizes | who asks when; no glucose, no keys | one small server, about €6 a month for all three (R price, E load) |
| 3 | **OpenAI's tunnel**, the phone polls it | OpenAI | nobody | one phone's API key | 0 (no price stated) |
| 4 | **Bridge that keeps nothing**: a follower whose key travels in the chat's token | the project, e.g. Cloudflare Workers | the project's code and Cloudflare, for the moment of each answer | tokens *and* the bridge's secret together: everyone connected | $5 / $5 / about $6 a month (E: 40 requests a person a day; 10 M included, [C](https://github.com/cloudflare/cloudflare-docs/blob/production/src/content/docs/workers/platform/pricing.mdx)) |
| 5 | Bridge with a database of keys | the project | as 4, and whoever gets the database | everyone, at once | as 4 |
| 6 | **The same bridge in the person's own account** | the person | their host | one person | 0 to $5 a month each, paid by them |
| 7 | **Local server** in the Mac app | nobody | nobody | – | 0 |
| 8 | Tunnel from the Mac (Tailscale Funnel: its relays can't decrypt, [C](https://tailscale.com/docs/features/tailscale-funnel); the Android app has none, [R](https://github.com/tailscale/tailscale/issues/17071)) | Tailscale | nobody | – | 0 |
| 9 | Their **Nightscout site** + a Nightscout server | their host + e.g. B77 | both; the site for as long as it keeps data | the site's token | their site |
| 10 | **Home Assistant** (its MCP server and remote access) | the person / Nabu Casa | [speakers](speakers.md) | [speakers](speakers.md) | [speakers](speakers.md) |
| 11 | A **Claude skill** with the follower inside, run in Claude's sandbox | Anthropic | nobody | the key, from the person's Claude account | 0 |
| 12 | **MCP over Nostr** (ContextVM) | public relays | nobody | – | 0, but no chat speaks it |
| 13 | **Share / Copy for AI**, and links back | nobody | nobody | – | 0 |

| | Steps for the person (E) | Phone off | Writing | Taking it back | Our code, lines (E) | What drifts |
|---|---|---|---|---|---|---|
| 1 | 3: tap, sign in, allow | no phone, no question | our own confirm and undo, by voice too | sign out | Kotlin 700–1,000 + the conversation screen | OpenAI's preview API |
| 2 | 5–6: switch on, copy an address, paste it in the chat, *Allow* on the phone | "can't reach the phone" | the phone writes its own log | a switch on the phone, at once | Kotlin 1,000–1,500 (TLS, certificate, sign-in, MCP); box 300–500 | **nothing about glucose**: the box doesn't know it |
| 3 | 9–10: Platform account, tunnel, link to workspace, API key, paste, plugin | same | same | delete the key | Kotlin 250 + the handler | OpenAI's wire format |
| 4 | 4–5: paste one address, scan, *Allow* | **last reading with its age**, 7 days of history | as a writer; accepted once the phone echoes it (< 5 s) | *Remove* the follower: new key | TypeScript 900–1,300; phone about 0 | a **fourth reader of our protocol** |
| 6 | 10+, a hosting account | as 4 | as 4 | delete it | as 4 + docs | as 4, and every copy ages |
| 7 | 1–2 | the Mac has its own data | the Mac is a follower / writer already | a switch | Swift 300–500 | the action list (generated) |
| 9 | 3–4 if they have the site | the site answers | some | revoke the token | 0 | not ours |
| 11 | 5+, incl. allowing relay domains | as 4 | as 4 | *Remove* | Python / JS 500 | as 4, copies age |
| 13 | 1 | – | a link opens our form filled in | – | 100–200 | nothing |

### Notes that decide

**1. Turned around.** [OpenAI's docs](https://developers.openai.com/siwc/token-sharing-open-source) (C, preview): an open-source, locally run app
registers itself at the first sign-in and uses the person's plan for the Responses API. Open to all open-source projects; plans Go, Plus, Pro,
Business ([C](https://learn.chatgpt.com/docs/sign-in-with-chatgpt)). Function tools yes; hosted MCP and audio no, so the phone turns speech into text
itself. The sign-in returns to `127.0.0.1` on the device: written for computers, **I found nobody doing it on a phone**. Anthropic doesn't allow the
same: it "does not permit third-party developers to offer Claude.ai login" ([C](https://code.claude.com/docs/en/legal-and-compliance)), so Claude
needs the person's own API key. Gemini's API: "only Paid Services" for apps offered in the EEA ([R, quoting the
terms](https://aistudio.google.com/docs/terms)). A model on the phone itself ([google-android](google-android.md), [apple](apple.md)) could use the same tools and send nothing.

**2. The blind box.** The chat opens TLS to `k7f3.<our domain>`; the box reads only the name in the first packet and passes the bytes down a
connection the phone opened. The certificate's key never leaves the phone, which also shows *Allow*.
- *Measured* (Node, localhost, made-up data, pretend delays): with 50 ms chat–box and 30 ms box–phone each way, **0.34 s** on a new connection and
  0.17 s on an open one; with 80 ms to the phone, 0.54 s and 0.27 s. 5.2 KB a call. What passed through the box held neither the glucose text nor the
  bearer token, only the host name. It proves the idea, not a phone or a real certificate. Script: [investigations/200-assistants](../../../investigations/200-assistants).
- *Not new*: Home Assistant's paid remote access works this way, GPL-3 ([SniTun](https://github.com/NabuCasa/snitun); R, their own page refused me).
- *Limits*: whoever owns the domain could get a second certificate and listen. That shows in public logs, which the phone can check: detectable, not
  impossible. Host names are public in those logs too, so accept only OpenAI's and Anthropic's published addresses
  ([C](https://openai.com/chatgpt-connectors.json), [C](https://platform.claude.com/docs/en/api/ip-addresses)) outside a ten-minute pairing window.
  Let's Encrypt gives 50 new certificates a week per domain unless they grant an exception ([C](https://letsencrypt.org/docs/rate-limits/)): 1,000
  people take 20 weeks.
- *Battery*: no second standing connection if the box rings the phone through the relay inbox that is already open and the phone then dials out (an
  idea, untested). Claude waits 10 s for sign-in endpoints and 240 s for a tool (C); OpenAI ?.
- *Each person has their own address*, so there is no single link for everybody.
- *A wearer's iPhone can't answer* from the background without a push server.

**3. OpenAI's tunnel.** The [protocol is published](https://github.com/openai/tunnel-client/blob/master/docs/protocol.md) "for authors of tunnel
clients in any language" (C): long-poll, answer, 120 s per request. The phone could speak it. One Plus user had it working on desktop while the iPhone
app refused the same tunnel, another saw it refused on desktop too ([R](https://github.com/openai/tunnel-client/issues/60), 29 Sep to 21 Oct; closed
as *not planned* on 11 Nov). Android ?. Claude's tunnels: Enterprise only ([C](https://support.claude.com/en/articles/14290952-mcp-tunnels)).

**4. The key in the token: is it sound?** Mostly.
- *Size*: follower key, stream id, wearer's key and relays are about 300 bytes, 400–500 characters (E). Neither company documents a limit that I found
  (?). Cloudflare takes 128 KB of headers (C).
- *Lifetime*: the server chooses. Claude refreshes on a 401 or up to five minutes before expiry; ChatGPT may lose access without `offline_access` (C).
  After a key rotation the bridge must fetch the new key within the 30 days relays keep it.
- *Weak spot*: something that keeps nothing can't notice a refresh token used twice, which OAuth 2.1 asks for with public clients. Possible fix:
  accept only clients that sign (`private_key_jwt`), which both offer (C); a stolen refresh token is then no use alone.
- *The real objection*: TLS ends at Cloudflare and our code opens the glucose. "Keeps nothing" is a promise people must believe.
- *Less drift*: the `ios` branch already compiles the sharing logic with Kotlin Multiplatform; a JavaScript target might feed the bridge (?).

**11. Claude skill.** Claude's sandbox can reach the internet on Free to Max with *Allow network egress* on
([C](https://support.claude.com/en/articles/12111783-create-and-edit-files-with-claude)). Whether a WebSocket to a relay gets through, and whether
voice runs it: ?. And the key sits in an uploaded file. A curiosity.

**12. ContextVM** ([SDK](https://github.com/ContextVM/sdk)): MCP in Nostr events with NIP-44 and gift wraps; active (0.14.5 on 10 Dec), small (17
stars), LGPL, its move to MCP 2026-07-28 still a proposal. No chat speaks it, so it needs a public HTTPS end all the same, and our phone already
answers requests over Nostr. It adds nothing.

**13. Links.** `https://<our site>/log#rapid=4&long=18` would open Sukrara with the form filled in; the part after `#` never reaches a server. A chat
can write such a link once told how, on any plan. And Android's share sheet can hand "4 rapid 18 long" to Sukrara.

## 9. European law, if the project runs a box or bridge

Facts, not advice.
- A person's own use is outside the GDPR. But "this Regulation applies to controllers or processors which **provide the means** for processing
  personal data for such personal or household activities" ([recital 18](https://gdpr-info.eu/recitals/no-18/)). I found no exemption for being one
  person, free or non-commercial.
- **A bridge that sees glucose (4, 5)** processes health data, a special category: a legal ground such as explicit consent ([art.
  9](https://gdpr-info.eu/art-9-gdpr/)), a contract with the host (art. 28), records (the exemption under 250 people falls away for special
  categories, [art. 30(5)](https://gdpr-info.eu/art-30-gdpr/)), breach duties, rules for transfers outside the EU. The Spanish agency asks for an
  impact assessment "en la mayoría de los casos" that meet two or more of its criteria
  ([list](https://www.aepd.es/documento/listas-dpia-es-35-4.pdf)); health data is one, following people through apps another. My reading: do one.
- **A blind box (2) may well be inside the law too.** The European board's example: a host that stores *encrypted* data "is processing personal data
  on employer A's behalf and is therefore a processor" ([Guidelines
  07/2020](https://www.edpb.europa.eu/system/files/2023-10/EDPB_guidelines_202007_controllerprocessor_final_en.pdf), after §40). Its [draft
  02/2026](https://service.betterregulation.com/sites/default/files/2026-07/edpb_guidelines_202602_anonymisation_v1_en_0_0.pdf) (§15, July) keeps that
  after the court's SRB ruling, which helps independent recipients. What changes is the risk: a leak shows host names and times, not glucose, and
  people needn't be told when leaked data is unreadable (art. 34(3)(a)). Whether passing on bytes for a second counts like storing them: I found no
  ruling (?).
- The law may loosen (Digital Omnibus); it isn't adopted ([R, 17
  Dec](https://www.insideglobaltech.com/2026/12/17/the-eu-digital-omnibus-key-issues-to-watch-in-2027/)).
- **Ways 1, 3, 7 and 13 leave the project where it is today**: it receives nothing. With 2 or 4 the privacy policy's "no server of its own" stops
  being true, and with 4 "The developer receives none of it" too.

## 10. One list of actions

Data in `contracts/assistants/` (name, purpose, parameters, reads or writes, answer sentence, English / Spanish, cases): `glucose_now` ·
`summary(period)` (time in range, lows, the night) · `treatments(period)` · `log(entries[], id)` with rapid, long, carbs, note · `correct_last` ·
`undo_last` · `mute(minutes)`.
- **Generated**: MCP tool descriptions and schemas, the function tools of way 1, names for AppFunctions / App Intents (A, B), the docs' table. Answers
  use `contracts/graph/spoken`.
- **By hand, once**: one Kotlin handler `(name, arguments) → answer` for the phone, one Swift for the Mac, about 300–500 lines each (E). Ways 1, 2, 3
  and 7 only change what carries the call; 4, 6 and 11 need a third handler.
- **Tests**: the same cases against every handler.

## 11. Recommendation

| Step | What | Why | Size (E) |
|---|---|---|---|
| 1 | The list, the Kotlin handler, tests | Everything else needs it, the other assistants too | S |
| 2 | Mac: local server, reading first, logging as its own switch. A page for people with a Nightscout site. *Copy for AI* | No server, no new party, useful at once | S |
| 3 | **Turned around**, first as a throwaway prototype on Android | On the phone, no server, about three steps, our own confirmation and undo, and the owner's whole conversation | M |
| 4 | **Blind box**, first only for the owner and as something others can host | The most private way into ChatGPT *and* Claude; nothing about glucose can drift | M–L, and a machine to look after |

What it costs: step 3 isn't "in ChatGPT", and needs a paid ChatGPT plan or a key. Step 4 needs the phone on, and someone who keeps a box alive for
years.

**What would change this**
- OpenAI's tunnel works in the Android app on Plus → step 4 isn't needed for ChatGPT.
- Anthropic opens tunnels to Pro → nor for Claude.
- A sleeping phone doesn't answer within about 8 s → the blind box fails; then way 6 (own account) or 4.
- Many wearers on iPhone → of the ways into the chats, only those that read the relays (4, 6) serve them. Way 4 then with a lawyer's look first.
- The sign-in doesn't work on a phone, or the preview closes → own API key, or a model on the phone.
- Voice stops asking before each write (watch the Claude issue) → chats get better for logging, and our own guard matters more.

## 12. Short experiments before building

| | Proves | How | Time for a person (E) |
|---|---|---|---|
| E1 | Sign in with ChatGPT from an Android app | Emulator, a paid ChatGPT account, one function tool with a made-up reading, Spanish and Catalan | half a day |
| E2 | OpenAI's tunnel in the ChatGPT Android app | Their client on the Mac, a pretend server, ask from the phone, by voice | 1–2 h |
| E3 | Which plan can add a server; what each asks before a write, typed and by voice, locked, in Spanish | A pretend server behind a temporary tunnel, ChatGPT and Claude, made-up data | 2 h |
| E4 | A phone asleep on battery answers a call within 8 s | The relay inbox as the bell, Doze forced, 20 calls | half a day |
| E5 | TLS and a certificate on the phone, through the box | The script of §8 with a real domain and Let's Encrypt's test service | 1 day |

E1 to E3 need the owner's accounts and their OK.

## 13. What I couldn't find out

ChatGPT's real rule for personal plans (its pages disagree) · token size limits · ChatGPT's tool time limit · Catalan in ChatGPT's voice · Grok and
Mistral by voice · whether some glucose app is in ChatGPT's directory after all · Nabu Casa's own description of its encryption · people with diabetes
telling how a connector went over weeks.
