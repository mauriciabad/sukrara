# 20 — Publishing Sukrara: Homebrew, notarized Mac builds, Google Play, F-Droid and the Garmin store

*2026-10-18 · research report, nothing shipped · official docs, policy pages and recent announcements, all read on
2026-10-18 (each claim links to a numbered source; the [Sources](#sources) list gives the date seen)*

## Goal

Sukrara ships today as GitHub Release files: an APK signed with the **debug keystore** (`app.mauri.sukrara.poc`) and
a Mac dmg/zip signed with a free **Apple Development** identity, so macOS says *"Apple could not verify … is free of
malware"*. Before the real app (`app.mauri.sukrara`) is built, the user wants to know how to publish it properly on
every platform it runs on:

1. **Mac**: `brew install` for developers and a plain download for everyone else; Developer ID + notarization,
   Mac App Store, in-app updates.
2. **Android**: Google Play (the user's old developer account was **closed for inactivity**: warned 2024-01-09,
   closed 2024-03-14, fee not refunded, "create a new account"), Google's 2026 **developer verification** for
   sideloaded apps, and the open alternatives (F-Droid, IzzyOnDroid, Obtainium, Accrescent).
3. **Garmin**: the Connect IQ Store for the planned watch app.
4. **Cross-cutting**: Libre/LibreView naming, privacy policy and data-safety answers, GPL obligations, costs, effort.

## Method

Web research only (no app changes): Apple, Homebrew, Sparkle, Google Play Console Help, Android Developers, F-Droid,
IzzyOnDroid, Accrescent and Garmin pages, plus news for timelines that official pages only summarise. Third-party
sources are marked as such. The app's own facts come from the repo: `poc/spikes/showcase-android/app/build.gradle.kts`
(`targetSdk 37`, `minSdk 36`, debug signing, Juggluco's GPLv3 security core compiled from a separate checkout),
the manifest (permissions below), `poc/spikes/menubar/bundle.sh` / `dmg.sh` (Developer ID + notarytool already wired),
the last release (APK 18.9 MB, dmg 11.0 MB) and the Play Store (`app.mauri.sukrara` and `.poc` both return 404, i.e.
unused).

## Result

| Platform | Recommended channel(s) | Blocker today | Cost |
|---|---|---|---|
| Mac, non-developers | Notarized dmg from sukrara.mauri.app / GitHub Releases + **Sparkle 2** in-app updates | Paid Apple Developer Program (Developer ID) | 99 USD/year |
| Mac, developers | **Own tap** `mauriciabad/homebrew-tap` → `brew install --cask mauriciabad/tap/sukrara`; later the official cask | Official cask needs Gatekeeper-passing (notarized) builds + notability | 0 |
| Mac App Store | **Go** (2026-11-11): a sandboxed build without the update check, TestFlight first ([review risk](#mac-app-store-review-risk-2026-11-11-186)). 0.14.5 **rejected** 2026-11-30 for naming Android in the description ([2.3.10](#mac-app-store-rejected-2026-11-30-guideline-2310)) | Resubmitting (description fixed 2026-12-01) | (same 99 USD) |
| Android, everyone | **Google Play** (the reinstated personal account; app created 2026-11-10), Compact for Android Auto and updates through Play ([Flavors](#flavors)) None: **live** since 2026-11 (0.14.5, [the account section](#google-play-the-account-and-app-as-set-up-2026-11-10)) | paid (old account) |
| Android, power users | **GitHub Releases + Obtainium**, **IzzyOnDroid**; the "full" flavor with the updater (#188) | Release key; package registered for developer verification before it is enforced globally (2027) | 0 |
| Android, F-Droid main repo | Later, optional | Build from source incl. Juggluco core + rust-nostr; likely *NonFreeNet* anti-feature | 0 |
| Garmin | Connect IQ Store, free app | Developer account; privacy policy; no medical claims | 0 |

**Total: 99 USD per year (Apple) + 25 USD once (Google Play).** Everything else is free.

## Mac

### Homebrew

**The official cask is closed to Sukrara as it is today.** Homebrew 5.0.0 (2025-11-12) deprecated casks without code
signing and deprecated `--no-quarantine` / `--quarantine`, saying it "does not wish to easily provide circumvention
to macOS security features" [[H1]](https://brew.sh/2025/11/12/homebrew-5.0.0/). On **2026-09-01** Homebrew disabled every cask in `homebrew/cask` that fails
Gatekeeper checks [[H2]](https://github.com/Homebrew/brew/issues/20755)[[H3]](https://github.com/ivoronin/TomatoBar/issues/102); casks "must not require System Integrity Protection or Gatekeeper to be disabled or
bypassed" [[H4]](https://docs.brew.sh/Acceptable-Casks). Only the official tap is affected; maintainers point non-qualifying apps to their own taps [[H2]](https://github.com/Homebrew/brew/issues/20755).
The official cask also has a notability bar (shared GitHub-popularity metrics, with room for "strong independent
public interest") [[H4]](https://docs.brew.sh/Acceptable-Casks), which a young project may not meet yet.

**Own tap: works now, and the official cask later.** What it needs:

| Piece | What |
|---|---|
| Repo | `github.com/mauriciabad/homebrew-tap` with `Casks/sukrara.rb` |
| Cask | `version`, `sha256` of the dmg, `url` to the GitHub Release asset, `name`, `desc`, `homepage`, `app "Sukrara.app"`, `depends_on macos: ">= :sequoia"` (or whatever the widgets need), `auto_updates true` (added by the bump workflow with the first Sparkle release), `zap trash:` for `~/Library/Logs/Sukrara.log`, the App Group container and preferences |
| `livecheck` | `url :url` + `strategy :github_latest` (versioned asset names required) [[H5]](https://github.com/nelsonlove/homebrew-tap/pull/3) |
| Auto-bump | a release workflow in this repo (or a scheduled one in the tap) computes the sha256 and commits the new version; a scoped token with `contents: write` is enough [[H5]](https://github.com/nelsonlove/homebrew-tap/pull/3) |
| Trust | since Homebrew 6.0.0 (2026-06-11) non-official taps need explicit trust; `brew install --cask mauriciabad/tap/sukrara` (fully qualified) trusts that cask automatically, `brew tap` + short name needs `brew trust` [[H6]](https://brew.sh/7.0.0-migration-guide/)[[H7]](https://github.com/Homebrew/brew/pull/22472) |

Until the builds are notarized, a tap cask could strip quarantine in `postflight` (`xattr -dr com.apple.quarantine`),
as several taps do [[H5]](https://github.com/nelsonlove/homebrew-tap/pull/3), but that is exactly the bypass Homebrew removed upstream and it teaches users to trust an
unverified binary. **Recommendation: publish the tap only together with the first notarized build**, then submit to
`homebrew/cask` once notability is plausible; the tap cask moves over unchanged.

**Update (v0.11.14, user's call):** the tap is live with the not-yet-notarized build:
[`mauriciabad/homebrew-tap`](https://github.com/mauriciabad/homebrew-tap), `brew install --cask
mauriciabad/tap/sukrara`. No quarantine stripping: the cask's caveats explain the one-time **Open Anyway** step, the
same as the dmg (tested 2026-10-18 on macOS 27: brew-installed app blocked with *"Sukrara" Not Opened*, runs after the
approval). `brew audit --cask --strict` and `brew style` pass. `.github/workflows/homebrew-tap.yml` bumps `version` +
`sha256` in the tap on every published release (every release is a normal one since 2026-11-12; a GitHub
prerelease, a release candidate, is skipped, like the apps' update checks skip it); it
pushes with a write **deploy key** of the tap, stored here as the secret `HOMEBREW_TAP_DEPLOY_KEY`. **Since 0.12.0**
(#112) the cask installs the notarized `app.mauri.sukrara` dmg from this repo, without the *Open Anyway* caveat, and
its `uninstall` / `zap` name `app.mauri.sukrara`. One-time setup (the repo owner):

```sh
ssh-keygen -t ed25519 -N '' -C 'release workflow → homebrew-tap' -f /tmp/tapkey
gh repo deploy-key add /tmp/tapkey.pub -R mauriciabad/homebrew-tap --allow-write --title 'sukrara release workflow'
gh secret set HOMEBREW_TAP_DEPLOY_KEY -R mauriciabad/sukrara < /tmp/tapkey
rm /tmp/tapkey /tmp/tapkey.pub
```

**The cask's `desc`** still says *Live glucose from a Libre 3 wearer in the menu bar* (seen 2026-12-16). It is in the
tap, not here, and the bump workflow never changes it. Proposed (#315): `desc "Glucose, alerts and insulin pump status in
the menu bar"` (55 characters; Homebrew asks for under 80, without the app's name or a full stop). Send it once the cask
installs 0.22.1, which corrects the pump's data.

### Developer ID + notarization (the real fix for "could not verify")

- **Apple Developer Program: 99 USD per membership year** (local price shown at enrolment), individuals can enrol
  (2FA Apple Account, own credit card; the seller name is the person's legal name) [[A1]](https://developer.apple.com/programs/)[[A2]](https://developer.apple.com/help/account/membership/program-enrollment/). Developer ID
  certificates and notarization cost nothing extra; a free Personal Team cannot notarize [[A3]](https://developer.apple.com/programs/whats-included/).
- **Our scripts already do the rest** (`poc/spikes/menubar/bundle.sh`, `dmg.sh`, NEXT.md §5): once, create a *Developer
  ID Application* certificate and `xcrun notarytool store-credentials sukrara …`; then
  `SIGN_ID="Developer ID Application: … (TEAMID)" NOTARY_PROFILE=sukrara ./bundle.sh && NOTARY_PROFILE=sukrara ./dmg.sh`
  signs (hardened runtime), notarizes and staples the app, then the dmg, and writes the release zip. The App Group
  is team-prefixed, so no provisioning profile is needed.
- **CI** (optional, later): the same commands in a GitHub Actions macOS job with the certificate as a base64 `.p12`
  secret and an App Store Connect API key for notarytool. Keeping it local is fine at one release a week.
- **Side effects**: the paid team may have a different Team ID than the free personal team, so the App Group
  (`<TEAMID>.app.mauri.sukrara…`) and the code signature change: existing Mac users get one more Keychain prompt,
  and the widgets read a new container (the host rewrites it on the next reading). Combine it with the
  `app.mauri.sukrara` rename so it happens once.

### Mac release: Developer ID and notarization

Built 2026-11-10 ([#91](https://github.com/mauriciabad/sukrara/issues/91), notarization first, Sparkle next):
`tools/release/mac-release.sh` switches Developer ID signing and notarization on by itself once the credentials below
exist on the release Mac; until then it builds as before (Apple Development, *Open Anyway*). **The owner creates, once**
(about an hour, as the account holder):

1. **Team ID**: developer.apple.com › Account › *Membership details*. If it isn't `QWUV9H4A3G` (the free personal
   team's), say so before the first notarized release: `TEAM` in `apps/macos/Bundle/bundle.sh`, the team check in
   `tools/release/verify-app.sh` and the App Group `<TEAM>.app.mauri.sukrara` (`SukraraIDs.appGroup` and its test, the
   entitlements: #19) change together, and the widgets read a new container.
2. **Certificate: Developer ID Application.** Not *Developer ID Installer* (Sukrara ships a dmg, not a pkg) and not
   *Apple Distribution* (that's the App Store). Xcode › Settings › Accounts › the paid team › *Manage Certificates…* ›
   + › *Developer ID Application* (the private key is made in the login keychain); or developer.apple.com ›
   Certificates › + › *Developer ID Application* (G2 Sub-CA) with a CSR from Keychain Access › Certificate Assistant ›
   *Request a Certificate From a Certificate Authority*. Check: `security find-identity -v -p codesigning` lists
   `"Developer ID Application: … (<TEAM ID>)"`. Back it up: Keychain Access › My Certificates › that identity ›
   *Export…* as `.p12` with a strong password, into the password manager (like the Android key; never the repo).
3. **App ID and provisioning profile: none for notarization.** The entitlements (a team-prefixed App Group, nothing
   restricted) need no profile. Explicit App IDs (`app.mauri.sukrara`, `app.mauri.sukrara.widget`, macOS) and a
   *Developer ID* provisioning profile only if #19 decides an entitlement needs one (e.g. Time Sensitive
   notifications, which is worth checking while enrolling); that's #19's change, not the release script's.
4. **Notary credentials**, stored in the login keychain as the notarytool profile **`sukrara`**, one of:
   - *App Store Connect API key* (recommended: not tied to the Apple Account's password or 2FA, revocable on its own):
     App Store Connect › Users and Access › Integrations › App Store Connect API › *Team Keys* › + (name
     `sukrara-notary`, access *Developer*); download `AuthKey_<KEY ID>.p8` (offered only once) and note the Key ID and
     the Issuer ID. Then
     `xcrun notarytool store-credentials sukrara --key ~/Downloads/AuthKey_<KEY ID>.p8 --key-id <KEY ID> --issuer <ISSUER ID>`,
     the `.p8` into the password manager, and the download deleted.
   - *App-specific password*: account.apple.com › Sign-In and Security › *App-Specific Passwords* › + (`sukrara-notary`).
     Then `xcrun notarytool store-credentials sukrara --apple-id <Apple Account e-mail> --team-id <TEAM ID>` (it asks
     for the password, so it stays out of the shell history).

   Check: `xcrun notarytool history --keychain-profile sukrara` answers (an empty list the first time).

**What the release then does by itself**: `mac-release.sh` finds the Developer ID identity (`SIGN_ID` picks another by
name or SHA-1) and refuses unless the profile `sukrara` answers (`NOTARY_PROFILE` names another); a Developer ID build
is never released unnotarized. `bundle.sh` signs the widget, then the app, with the hardened runtime and a secure
timestamp, submits the app to notarytool (`--wait`) and staples it. `verify-app.sh --notarized` checks, on the app and
the widget, the Developer ID authority, the hardened runtime, the secure timestamp, the stapled ticket and Gatekeeper's
verdict (`spctl`: *Notarized Developer ID*). `dmg.sh` signs, notarizes and staples the dmg, and `mac-release.sh` checks
its ticket and Gatekeeper's verdict. A rejected submission stops the release (`apps/macos/build/notary.log`; details with
`xcrun notarytool log <submission id> --keychain-profile sukrara`). 0.12.0 was the first notarized release: README ›
Install, the site, docs/DEVELOPMENT.md, the dmg window and the cask no longer mention *Open Anyway* (the dmg window
shows its first-launch help only for a build that isn't notarized), and the cask can aim at the official tap.

**Sparkle**: built on 2026-11-11 (the owner's decision: signed feed, one-click *Install and Relaunch* for the GitHub / Homebrew version, none in the App Store version), see [Sparkle: the update feed](#sparkle-the-update-feed).

### In-app updates: Sparkle 2

Sparkle 2 (current 2.9 line [[S1]](https://sparkle-project.org/documentation/)): `generate_keys` puts an **EdDSA** private key in the login keychain and prints
`SUPublicEDKey`; `SUFeedURL` points at the appcast; `generate_appcast <folder>` signs the archives and writes the
appcast (+ deltas); updates must be served over HTTPS [[S1]](https://sparkle-project.org/documentation/). Developer ID signing is recommended ("if possible") and
needed for key rotation [[S1]](https://sparkle-project.org/documentation/). **Plan**: appcast at `https://sukrara.mauri.app/appcast.xml` (GitHub Pages is HTTPS),
enclosures pointing at the GitHub Release dmg; the EdDSA private key stays on the user's Mac (export a backup to the
password manager). The cask then sets `auto_updates true` so `brew upgrade` doesn't fight Sparkle. Built: see
[Sparkle: the update feed](#sparkle-the-update-feed).

### Sparkle: the update feed

Built 2026-11-11 ([#91](https://github.com/mauriciabad/sukrara/issues/91)), Sparkle **2.11.1** (SwiftPM, exact pin).

**What the app has.** The GitHub version is the `Sukrara` executable, which links `SukraraUpdater` (Sparkle behind
`SukraraApp`'s `UpdaterEngine`); `bundle.sh` embeds `Sparkle.framework` in `Contents/Frameworks`, signs it inside-out
(`Installer.xpc`, `Downloader.xpc` keeping its entitlements, `Autoupdate`, `Updater.app`, the framework; Developer ID,
hardened runtime, secure timestamp) and merges `Bundle/sparkle.plist` into its Info.plist: `SUFeedURL`
`https://sukrara.mauri.app/appcast.xml`, `SUPublicEDKey` `VM8dSc/QTIcaHv5EgT02zW0gWCNg8rr39HqcgIMJNaM=`,
`SUEnableAutomaticChecks` (once a day, no first-launch question) and `SUVerifyUpdateBeforeExtraction` (the dmg is
checked before Sparkle opens it: its EdDSA signature, or only for a key change the dmg's own Developer ID signature of
the same team; after extraction the new app must still match, below). The App Store version is the `SukraraAppStore` executable: no Sparkle
in the binary, the bundle or the Info.plist (`bundle.sh --app-store` and `verify-app.sh --app-store` refuse any).
Dev, fixture, snapshot and test runs never create the updater (`LaunchPlan`). What the person sees:
docs/FEATURES.md › Updates (Mac, GitHub version). Notarization with Sparkle's XPC services inside: accepted on
2026-11-11 (submission `1d7bb1ff-e862-4853-84a7-57e80fcd5176`, `verify-app.sh --notarized` all ok).

**Where the feed lives: GitHub Pages, `website/public/appcast.xml`.** A release asset can't be the feed: a per-release URL would have to be
known before the release exists, and the stable `releases/latest/download/…` URL skipped every 0.x release while they
were prereleases (until 2026-11-12). Pages is HTTPS on the project's own
domain, already serves the site and `.well-known`, deploys on every push to `main` (`.github/workflows/website.yml`;
the site build copies `website/public/` unchanged), and the file is reviewed in
git like the rest. The enclosures stay on GitHub Releases (the same dmg as the download and the cask).

**No channels.** Until 0.14.5 every 0.x release was a GitHub prerelease in Sparkle's `prerelease` channel, which 0.x
installs allowed. Since 2026-11-12 every release is a normal GitHub release, so `appcast.py` writes
items without a channel and the app takes the default channel only (`UpdatesTests`: no item has one). Installs from
before still allow the old channel too, so they take the new items as well.

**A release** (`tools/release/mac-release.sh`, everything it did before plus): once the dmg is notarized and stapled,
Sparkle's `sign_update` (from the SwiftPM artifact, `apps/macos/.build/artifacts/sparkle/Sparkle/bin`) signs it with
the key in the login keychain (macOS may ask once to let `sign_update` use it: *Always Allow*), checks the signature,
checks the keychain's public key is the app's `SUPublicEDKey`, and `tools/release/appcast.py` adds the item to
`website/public/appcast.xml`: version and build, `minimumSystemVersion` 15.0, the channel, the GitHub release page as the full
notes, the version's `apps/macos/CHANGELOG.md` entry as the notes Sparkle shows, and the enclosure
`https://github.com/mauriciabad/sukrara/releases/download/mac-v<version>/Sukrara-<version>.dmg` (the Mac's own release,
docs/48; the items up to 0.17.1 keep their `v<version>` URLs) with its length and EdDSA
signature (re-running replaces that version's item). Only the dmg is the update; the zip stays a plain download. An
unnotarized build never goes in. Then, in this order: publish the GitHub release with that exact dmg (any rebuild
changes the signature: run `mac-release.sh` again), **then** commit `website/public/appcast.xml` and merge it to `main`; Pages
deploys it within minutes and every GitHub install sees the update at its next daily check. Committing it first would
offer a download that isn't there yet. `tools/release/release.py` keeps that order (its `github`, then `sparkle` step) and checks the
dmg on the release is the one the item signs. `UpdatesTests` checks every item (the GitHub URL, a 64-byte signature, the
channel, the build number, newest first).

**The key.** Made on 2026-11-11 with `generate_keys` on the release Mac: the private key is in the login keychain
(a password item, service `https://sparkle-project.org`, account `ed25519`), and a backup is at
`~/.apple-dev/sparkle-eddsa-private.key` (chmod 600). **The owner copies that file into the password manager** (Proton
Pass, with the rest of `~/.apple-dev`). It's printed nowhere and never committed. On a new release Mac:
`apps/macos/.build/artifacts/sparkle/Sparkle/bin/generate_keys -f <backup file>` imports it into that Mac's login
keychain; `generate_keys -p` must print the public key above.

**If the key is lost** (no keychain item, no backup): no update can be EdDSA-signed for the installed copies, because
each checks the key in its own Info.plist. Sparkle's way out is key rotation through Apple code signing (checked in
Sparkle 2.10.1's `AppInstaller.m` / `SUUpdateValidator.m`): an update whose dmg and app are signed by the same
Developer ID team as the installed app may carry a **new** `SUPublicEDKey`, and is then accepted without the old key.
So: `generate_keys` makes a new key (back it up), its public key goes into `Bundle/sparkle.plist`, and the next release
is made as usual (`dmg.sh` signs the dmg with the app's Developer ID, `mac-release.sh` signs it with the new key);
from then on the new key is the one. If the Developer ID certificate is lost too, every Mac has to download the next
dmg by hand (README › Install; the cask still works with `brew upgrade --greedy`). A leaked key: the same rotation, as
fast as possible.

**Homebrew.** `.github/workflows/homebrew-tap.yml` adds `auto_updates true` to the cask with the first release that
has the updater (and keeps it): `brew upgrade` then leaves Sukrara to Sparkle, `brew upgrade --greedy` still upgrades
it. Not before: 0.13.0 has no updater, and a cask with `auto_updates` isn't upgraded by a plain `brew upgrade`, so
0.13.0 installs would stay there. The tap's own README needs no change.

**Checking it end to end without the owner's Mac's app.** A normal launch of a build outside the repo is the owner's
app (their follower key, relays, alerts), so the local check never runs one. It runs two Developer ID builds without a
provisioning profile (`bundle.sh --no-profile`: no invite links, no data-protection keychain) as dev runs in a scratch
folder that has a `.git` marker (isolated data: `SUKRARA_DEV=1`, `SUKRARA_DEV_HOME`), with a local patch that is never
committed: the dev run starts only the updater and checks at once with automatic download on, Sparkle uses its own
defaults domain (`SUDefaultsDomain`), reads a
`http://127.0.0.1` feed, and `updater(_:willInstallUpdateOnQuit:immediateInstallationBlock:)` installs at once. N+1's
dmg is signed with `sign_update` and listed by `appcast.py`. Afterwards the builds are deleted and unregistered
(`lsregister -u`, `pluginkit -r` for the widget). Result on 2026-11-11 (0.13.90 → 0.13.91, Developer ID, Sparkle
2.10.1): the running 0.13.90 found 0.13.91 in the `prerelease` channel, downloaded the 15 MB dmg, verified it, installed
it in place and relaunched in about 3 s; the copy in place was 0.13.91 (13091) with a valid Developer ID signature, and
the relaunched copy (started without `SUKRARA_DEV`) was refused by the launch gate, as a dev copy should be. Then a feed
item "0.13.92" carrying another file's signature: *The update is improperly signed and could not be validated*,
nothing installed. The owner's app and its defaults were untouched (no `SU*` key in `app.mauri.sukrara`).

**In Sukrara.** Added: the above. Discarded, with the reason: `generate_appcast` (it wants every archive in one local
folder and rewrites the whole feed; one item per release from `appcast.py` is simpler and keeps the history in git);
delta updates (a 10 MB dmg once a week doesn't need them, and they'd need the previous archives); a signed feed
(`SURequireSignedFeed`: every hand edit of `website/public/appcast.xml` would then lock all installs out; the archives are
signed and verified before extraction, which is what protects the install); a notification for a found update
(notifications are for glucose; the panel row and Sparkle's window are enough); automatic install on by default (a
follower's alarm should not change under the person without them knowing; it's one switch away); removing Sparkle's
XPC services (unused by a non-sandboxed app, but they're part of the signed framework and notarize fine).

### Provisioning profiles: Time Sensitive alarms, the data-protection keychain, universal links (#19, #34)

Three things only a provisioning profile grants; `Bundle/bundle.sh` adds them when it finds a profile, and the app
reads its own entitlements at launch and falls back without them:

| Entitlement (`Bundle/app-profile.entitlements.in`) | With it | Without (ad hoc, dev, no profile) |
|---|---|---|
| `com.apple.developer.usernotifications.time-sensitive` | alarms break through a Focus (`TimeSensitive`) | normal notifications; the panel, setup and Settings › Alerts say a Focus can hold them back |
| `keychain-access-groups` = `QWUV9H4A3G.app.mauri.sukrara` | the follower key and Juggluco's secret in the data-protection keychain, no prompts after re-signing (`KeychainStore.secrets`) | the login keychain (an ACL on the signature: one prompt per signing change) |
| `com.apple.developer.associated-domains` = `applinks:sukrara.mauri.app` | the web invite clicked anywhere opens the Follow step (`AppLink.universal`) | the web invite opens the page, which offers the `sukrara:` link |

**Owner checklist** (done on 2026-11-10 for Developer ID; repeat when a certificate or profile is renewed):

1. **App IDs** (Certificates, Identifiers & Profiles › Identifiers): `app.mauri.sukrara` with **Time Sensitive
   Notifications** and **Associated Domains**; `app.mauri.sukrara.widget` with nothing extra. No App Groups
   capability (`QWUV9H4A3G.app.mauri.sukrara` is team-prefixed: macOS grants it from the signature) and no Keychain
   Sharing (every profile carries `keychain-access-groups = QWUV9H4A3G.*`, which covers the app's own group).
2. **Profiles**: macOS › **Developer ID**, one per App ID, with the *Developer ID Application* certificate (`Sukrara Mac
   Developer ID`, `Sukrara Mac Widget Developer ID`, valid until 2044-11-05). Only if Apple Development builds should
   keep the entitlements too: a **macOS App Development** profile per App ID with the Apple Development certificate and
   this Mac registered (its *Provisioning UDID*: `system_profiler SPHardwareDataType`).
3. **Where**: `~/.apple-dev/profiles/*.provisionprofile` (`SUKRARA_PROFILES_DIR` for another folder). `bundle.sh`
   picks, per App ID, the unexpired profile that lists the signing certificate (and this Mac, for a development one),
   and without `SIGN_ID` signs with an identity such a profile lists: with the Developer ID profiles above, every
   `bundle.sh` (and so `tools/install.sh mac` and `mac-release.sh`) signs with Developer ID and embeds them. A profile
   missing a capability stops the build with what to enable. The owner keeps a backup of `~/.apple-dev` (the Developer
   ID key, the notary `.p8`, the profiles) in their password manager (Proton Pass), like the Android release key.
4. **Check**: `cd apps/macos && Bundle/bundle.sh` ends with `signed: "Developer ID Application: …", profile "Sukrara Mac
   Developer ID" until …`; `tools/release/verify-app.sh build/Sukrara.app` lists the three entitlements (`codesign -d
   --entitlements :- build/Sukrara.app` shows them all); `Bundle/smoke.sh` launches it offline with its own data and the
   app logs `launched (…; time-sensitive yes, data-protection keychain yes, universal links yes)` (`/usr/bin/log show
   --last 5m --info --predicate 'subsystem == "app.mauri.sukrara"'`). `spctl -a -vv` says *Unnotarized Developer ID*
   until the build is notarized (above); a build made on this Mac has no quarantine, so it launches. All of this ran on
   2026-11-10 with the profiles above; a build without them logs `no` three times.
5. **Site**: `website/public/.well-known/apple-app-site-association` gives `/join` to `QWUV9H4A3G.app.mauri.sukrara` (the
   profile's `TeamIdentifier`; a new team changes it there, in `bundle.sh` `TEAM`, `SukraraIDs.teamID` and
   `verify-app.sh`). GitHub Pages publishes it (the Pages artifact includes hidden files); Macs read it through Apple's CDN,
   `curl -s https://app-site-association.cdn-apple.com/a/v1/sukrara.mauri.app` shows what they see (refreshed within
   about a day of a change).
6. **QA** on the owner's Mac (docs/QA.md Q6, Q8), then close #19: a Focus doesn't hold back an alarm; the follower key
   moved (one Keychain prompt for the old login-keychain item, *Always Allow*); the web invite opens the Follow step.

Once a profile build has run, the follower key is in the data-protection keychain, which a build without the profile
can't read (it would show *not following*). So `bundle.sh` stops when there is a profile for the app that can't sign
the build (expired, another certificate) instead of quietly building without it; `--no-profile` builds without on
purpose. A test build with the profile also claims the invite links: never launch it from Finder, and unregister it
after testing (`lsregister -u <app>`, `pluginkit -r <appex>`).

### Mac App Store: review risk (2026-11-11, #186)

**Finding: go, TestFlight first, then the Mac App Store**, with the listing and in-app texts below. It replaces the
2026-10-18 "not now", which assumed the Mac app talks to LibreView: it doesn't (LibreView, the Nightscout upload and
the local Nightscout-style server are Android only, `only: android` in `contracts/settings/settings.json`; the Mac
has no listening socket on any network; since docs/69 one in its App Group container, for its own helper). What Sukrara for Mac does, against the guidelines [[A4]](https://developer.apple.com/app-store/review/guidelines/):

| Guideline | What it asks | Sukrara for Mac |
|---|---|---|
| 1.4.1 medical | greater scrutiny; accuracy claims must be backed or the app is rejected ("measure … blood glucose … using only the sensors on the device" is not permitted); remind users to check with a doctor; a clearance link if any | Measures nothing: it shows readings the wearer's phone already has (Sukrara for Android over Nostr or Bluetooth, or Juggluco's web server on the home network) and alerts on them. No accuracy claim, no clearance, so none is linked. **Missing: the in-app reminder** (added with the store build: setup's first step and Settings › General) |
| 2.1 completeness | the reviewer must be able to see the app work | Nothing to see without a wearer. Review notes explain it; a demo video (Mac) and, if the owner agrees, a demo invite to a test wearer (an emulator debug build with the synthetic sensor, kept running during review). No demo mode in the app (CLAUDE.md: the release app never shows made-up values) |
| 2.4.5 (i) sandbox | appropriately sandboxed | The store build is sandboxed (below); the widget already was |
| 2.4.5 (iii) login | no auto-launch without consent | *Open at login* is a setup step and a switch the person turns on (`SMAppService`); nothing registers itself |
| 2.4.5 (vii) updates | only through the Mac App Store | The store build has no update check (like Android's Play flavor) |
| 2.4.5 (ii, iv, v, ix) | Xcode tools, one bundle, no downloaded code, no root, all localizations inside | `productbuild` package of the one bundle with the widget inside; nothing downloaded or elevated; en + es in the bundle |
| 4.1(c), 5.2.1 | no other developer's brand in the name or icon | The name is Sukrara, the icon our own; no FreeStyle Libre, Dexcom, Juggluco or Nightscout in name, subtitle, keywords or icon |
| 5.1.1 privacy | a privacy policy link in App Store Connect **and in the app**; consent; a way to withdraw | https://sukrara.mauri.app/privacy (its Mac part updated for this build). **Missing: the in-app link** (added: Settings › General). No account, no analytics |
| 5.1.3 health | no health data for ads or mining; none in iCloud; disclose the health data collected | None collected by the developer; readings stay on the Mac (31 days) and travel only end-to-end encrypted between the wearer and followers. No HealthKit, no iCloud |
| 5.2.2 third-party services | permission under the service's terms | No vendor API on the Mac. Public Nostr relays (open protocol), and Juggluco's web server, a documented feature of an app on the person's own phone, on their own network |

**How comparable apps fare** (seen 2026-11-11). On the Mac App Store: *GlucoseBar* (Dexcom Share and Nightscout in the
menu bar; Health & Fitness; "Data Not Collected"; 16+; "informational purposes only … verify any readings with their
primary CGM solution") [[A6]](https://apps.apple.com/us/app/glucosebar/id6468110131?mt=12), *Sugar Sense: Menu Bar Glucose* (Libre, Dexcom and Nightscout through its own account;
Medical; "Not a medical device … Base treatment decisions on your CGM's own app or a blood glucose meter"; brands only
in the description, not the name or subtitle; no notifications) [[A7]](https://apps.apple.com/us/app/sugar-sense-menu-bar-glucose/id6796828695?mt=12), *Glucose Graph* (Nightscout)
[[A8]](https://apps.apple.com/us/app/glucose-graph/id1668560499?mt=12). On iOS: *nightguard* (a Nightscout client with alarms, Medical, "Don't use this App for medical decisions")
[[A9]](https://apps.apple.com/us/app/nightguard/id1116430352), the official *Dexcom Follow* and *LibreLinkUp*. Gone: *Sugarmate* took itself off the
App Store in 2022 when Dexcom's partner API stopped serving users outside the US [[A10]](https://twitter.com/sugarmateapp/status/1495892882749800450); *Shuggah* (Dexcom data,
reported as a paid copy of xDrip4iOS) disappeared in August 2025 without a public reason [[A11]](https://appshunter.io/ios/app/1586789452)[[A12]](https://www.diabetes.co.uk/forum/threads/shuggah-app-vanished.210952/); *Spike*
(read sensors through Bluetooth transmitters) was never on the store: a TestFlight beta, then an enterprise
certificate Apple revoked in 2019 in a general clamp-down on enterprise distribution [[A13]](https://medium.com/trit1dtech/devastating-news-for-diy-t1d-community-apple-tries-to-clamp-down-on-distribution-of-spike-app-ef57138b6163). The DIY apps that
read sensors or drive pumps (xDrip4iOS, Loop, LoopFollow) stay self-built. **The pattern**: followers that show the
person's own data with a clear disclaimer, alarms included, pass review; the trouble is reading sensors directly and
using a vendor's API outside its terms. Sukrara for Mac does neither. The remaining risks are a reviewer who can't see
data (2.1, answered by the notes and the video) and a reviewer who reads the alerts as a medical claim (1.4.1, answered
by the disclaimer and the listing's wording).

**The listing must say**: what Sukrara for Mac is (a menu bar and widget follower of someone who shares their glucose
with the Sukrara phone app, or of Juggluco on the same network); that it needs that person (no sensor is read
by the Mac); alerts with their limits (a sleeping, offline or muted Mac can't ring: keep the phone's own alarms on);
**not a medical device**: values can be wrong, late or missing, don't base treatment decisions on Sukrara, check the
sensor's own app or a meter and talk to your doctor; no account, no data collected by the developer, end-to-end
encrypted sharing; free software (GPL, the source link); "FreeStyle Libre is a trademark of Abbott; Sukrara isn't
affiliated with Abbott or Juggluco" when the description names them. Category **Medical** (`LSApplicationCategoryType`
already says so). App Privacy: **Data Not Collected** (end-to-end encrypted messages through relays nobody on our side
runs or reads; the readings stay on the Mac). Age rating: whatever the questionnaire gives with *Medical or treatment
information: frequent*.

**The listing must not say**: that it measures or reads glucose from a sensor, or any accuracy figure; that it
replaces the CGM's app, a meter, the phone's alarms or a doctor; dosing or treatment advice ("take insulin", "eat
now"); "FDA", "CE", "approved", "certified", "official", "safe"; a brand (FreeStyle Libre, Libre, Dexcom, Abbott,
Juggluco, Nightscout) in the name, subtitle, keywords or icon; "best" / "#1"; screenshots with real health data (they
are synthetic, CLAUDE.md); **another platform** (Android, Google Play, Wear OS) anywhere in the listing, screenshots
included: App Review rejected 0.14.5 for one "Android phone" in the description (2.3.10, below). The phone app is
"the Sukrara phone app (sukrara.mauri.app)". The review notes aren't shown on the store and may say Android.
`release.py` refuses App Store *What's New* notes that name another platform.

**Review notes** (App Store Connect › App Review Information): "Sukrara for Mac shows the glucose of a person who
shares it from Sukrara for Android (or from Juggluco on the same network). It reads no sensor itself. Without that
person the app opens normally and shows *Not following*; setup, every Settings page and *Send a test alert* work. A
video of it following a test wearer: <link>." Plus the demo invite if the owner keeps a test wearer running. No sign-in
to give: Sukrara has no accounts.

### Mac App Store: the App Store version (2026-11-11, #186)

Built next to the GitHub version, like Android's flavors ([FEATURES › Mac App Store version](FEATURES.md#mac-app-store-version-mac)):

| | GitHub version | App Store version |
|---|---|---|
| Build | `Bundle/bundle.sh` → `tools/release/mac-release.sh` (dmg, notarized) | `Bundle/bundle.sh --app-store` → `tools/release/mac-appstore.sh` (pkg) |
| Binaries | the same `swift build -c release` output | the same |
| `SukraraDistribution` (Info.plist) | `github` | `appStore` |
| Update check | once a day + *Check for Updates…* | none: not started (`ServicesPlan.all(for: .appStore)`), no menu item, no *Check now* |
| About | *0.13.0 · GitHub version* | *0.13.0 · App Store version* |
| Sandbox | no (hardened runtime) | `Bundle/appstore.entitlements.in`: network client, Bluetooth, files the person picks; plus the camera, the microphone, the App Group and the profile's entitlements both versions have |
| Signing | Developer ID + the Developer ID profiles, notarized | Apple Distribution + the Mac App Store profiles; the pkg with Mac Installer Distribution |
| `CFBundleVersion` | `<versionCode>` | `<versionCode>.<yyMMdd>.<HHmm>` (a new one per upload) |
| Checks | `verify-app.sh --notarized` | `verify-app.sh --app-store`, `pkgutil --check-signature`, `altool --validate-app` |

**Same bundle id** (`app.mauri.sukrara`, decided 2026-11-11): one App ID with its capabilities (Time Sensitive, Associated
Domains), so the universal-link file, the App Group (`QWUV9H4A3G.app.mauri.sukrara`), the keychain group and the
widget's id stay one; a person has one Sukrara, and switching keeps the follow (the follower key is in the shared
keychain group). A second id would mean a second App ID, profile set, App Group and site entry, and two Sukraras that
can run side by side and both ring. The cost: the two versions can't be installed at once (TestFlight or the store
replaces the GitHub version in Applications, and `tools/install.sh mac` puts it back), and the App Store version's data
lives in its container, so after a switch the readings come back from the wearer's history and the Mac's own settings
start from the defaults (no migration: CLAUDE.md).

**What the sandbox changed in the shared code**: nothing broke. Every path comes from `homeDirectoryForCurrentUser`,
which is the container in the sandbox (`~/Library/Containers/app.mauri.sukrara/Data`), so readings, treatments, the log
and the alert sounds (`Library/Sounds` of the container, where notifications look for them) move there by themselves;
the App Group, the data-protection keychain, `SMAppService`, the global shortcut (`RegisterEventHotKey`), the camera, the microphone,
Bluetooth, the save panel and `Host.current()` work as before (checked with a sandboxed probe and the smoke run: no
sandbox denial in the log). The Mac app opens no listening socket, so no `network.server`. Fixed on the way, in both
versions, for App Review: the in-app medical reminder (setup's Welcome and About Sukrara, 1.4.1) and the
privacy policy link (About Sukrara, 5.1.1). `Bundle/smoke.sh` now runs a sandboxed bundle with its dev data in a fresh folder
in its container (the only place it may write); CI's mac job builds and smoke-runs it unsigned.

**Not yet checked**: what only a running, online App Store build shows (relays, the phone nearby, Juggluco, alerts with
their sounds, the widget, open at login): QA Q6, Q8, Q22 on the first TestFlight build. The smoke runs here are
offline by design (`LaunchMode`).

### Mac App Store: signing and App Store Connect (state 2026-11-11)

**Done 2026-11-11** (an agent in the owner's signed-in Chrome; the API key `VCB5XBQ3QZ`, access *Developer*, reads
certificates, App IDs, profiles and builds but is refused (403) creating a certificate or a profile, and can't create
the app record):

- **Agreements**: the *Free Apps* agreement is active; *Paid Apps* (not needed) is unsigned. Business also asks for
  the **EU trader status** (Digital Services Act): an App Store version in the EU needs it before review; TestFlight
  doesn't.
- **Certificates**: *Apple Distribution* (`6642XM688S`) and *Mac Installer Distribution* (`36357R8WPQ`, in the
  keychain as "3rd Party Mac Developer Installer"), both until 2027-11-11, from the CSRs in `~/.apple-dev`. Key and
  certificate in `~/.apple-dev` (`apple-distribution.key/.cer`, `mac-installer-distribution.key/.cer`, chmod 600) and
  imported into the login keychain (`security import` of a throwaway `.p12`, `-T codesign/productbuild`).
  *Developer ID Application* and *Apple Development* untouched.
- **App IDs**: unchanged. No App Groups capability needed: validation accepts the team-prefixed group
  (`QWUV9H4A3G.app.mauri.sukrara`), and the Developer ID profiles stay valid. The SwiftPM resource bundle id passed
  too.
- **Profiles** (*Mac App Store Connect*, the Apple Distribution certificate): `Sukrara Mac App Store` (`9YA7458SB6`)
  and `Sukrara Mac Widget App Store` (`323P8KTP7X`), until 2027-11-11, in `~/.apple-dev/profiles/` as
  `Sukrara_Mac_App_Store.provisionprofile` and `Sukrara_Mac_Widget_App_Store.provisionprofile`. They grant what the
  Developer ID ones do (Time Sensitive, Associated Domains, the keychain group).
- **App record**: *Sukrara*, macOS, English (U.S.), `app.mauri.sukrara`, SKU `sukrara-mac`, full access; Apple ID
  `6833533014`.
- **Validation**: the first package was refused (90255, files only root can read): `bundle.sh` copied the profiles
  with their 600 mode. It installs them with 644 now, and `verify-app.sh` checks every file is readable by everyone.
- **TestFlight**: build `0.13.0 (13000.261111.1531)` uploaded and processed (*VALID*); internal group **Owner**
  (the owner's Apple Account, automatic distribution of new builds).

Back up `~/.apple-dev` (both new keys, certificates and profiles) to the password manager with the rest.

**Submitted for App Review 2026-11-13** (*Waiting for Review*; the owner deciding, an agent in Chrome): version
**0.14.5**, build `14005.261112.1554` (its export question answered: standard algorithms, not France), **all 175
countries including France** (the owner's call, while ANSSI's certificate is pending: if App Review or the France
storefront objects, remove France in Pricing and Availability until the certificate is uploaded), free, public
distribution, **automatic release** after approval; App Privacy *Data Not Collected* (published); DSA **non-trader**
(Business › Compliance: a free hobby project, nothing published; can be changed per app); App Review contact entered
by the owner; the review notes' video line deleted (no video). The submit itself was an agent misclick on the
draft-submissions panel before the owner's explicit go (App Review › *Remove from review* withdraws it).

The list below is the plan as it was (items 1, 3, 4 done; item 2 still open):

**The owner, still to do** (nothing here is accepted or submitted by an agent):

1. **Export compliance** of a build uploaded before 0.14.6 (later builds answer it in their Info.plist; TestFlight › the build › *Manage*): *Standard encryption algorithms instead
   of, or in addition to, Apple's* (NIP-44: secp256k1, ChaCha20, HMAC-SHA256; TLS), none proprietary; then *Is your
   app going to be available for distribution in France?*: **No** until ANSSI's certificate is uploaded (yes blocks the
   build until then). Until it's answered the build shows *Missing Compliance* and can't be installed.

   **France (ANSSI)**: French law requires a declaration to ANSSI for supplying encryption software in France, and
   Apple asks for its certificate before the App Store can list Sukrara in France. Filed by the owner on 2026-11-12 on
   demarche.numerique.gouv.fr (file 35378242, "Déclaration relative à un moyen de cryptologie", as an individual; the
   brochures and form answers are in git history, commit 26365c80). Next: the certificate ("attestation de
   déclaration") arrives by email, the owner uploads it in App Store Connect › App Information › *App Encryption
   Documentation*; Apple then gives an `ITSEncryptionExportComplianceCode`, which goes into the App Store build's
   Info.plist together with `ITSAppUsesNonExemptEncryption` YES, and France is added in Pricing and Availability.
   A new kind of encryption in the apps needs a new declaration.
2. **Install from TestFlight** (the TestFlight app on the Mac): first quit Sukrara (TestFlight replaces
   `/Applications/Sukrara.app`, the GitHub version) and delete `~/Library/Containers/app.mauri.sukrara`, which only
   holds the agents' offline smoke runs. QA Q6, Q8 and Q22 on it; `tools/install.sh mac` goes back to the GitHub
   version.
3. **Listing**: entered 2026-11-11, except what only the owner can give
   ([the listing](#mac-app-store-the-listing-entered-2026-11-11) has what's filled and the clicks left).
4. **Submit** for review.

**Next uploads**: `tools/release/release.py` (its `testflight` step), or by hand `tools/release/mac-appstore.sh`
(build, pkg, `altool --validate-app`), then `--upload` (uploads that pkg, builds nothing); each upload
gets a new `CFBundleVersion` and goes to the Owner group by itself: since 0.14.6 the App Store build's Info.plist
answers the export question (`ITSAppUsesNonExemptEncryption` NO, see *One-command release*).

### Mac App Store: rejected 2026-11-30 (guideline 2.3.10)

**App Review, 2026-11-30**: submission `72037e45-d622-44f8-9297-e63c0966c332`, 0.14.5 build `14005.261112.1554`,
reviewed on a MacBook Pro 14-inch after 17 days in the queue (a first submission). The verdict was *Guideline 2.3.10,
Performance, Accurate Metadata*: "The app or metadata includes information about third-party platforms that may not
be relevant for App Store users". The quoted line was the description's *What you need* line, "Someone who shares
their glucose with Sukrara on their Android phone and sends you an invite, or Juggluco on your home network." Apple
asked to "Revise the app's description to remove Android references", or to reply if the interaction had been
misunderstood. Nothing else was raised: no medical (1.4.1), completeness (2.1), sandbox or France question.

**Fixed 2026-12-01**: an agent edited that line in both descriptions through the API (the App Manager key; a
*Rejected* version is editable). en-US now reads "Someone who shares their glucose with the Sukrara phone app
(sukrara.mauri.app) and sends you an invite, or Juggluco on your home network."; es-ES reads "Alguien que comparta su
glucosa con la app Sukrara del móvil (sukrara.mauri.app) y te envíe una invitación, o Juggluco en tu red de casa."
Both descriptions were read back, and neither names Android. No other part of the listing does either (name,
subtitle, promotional text, keywords), and no screenshot shows the About window. A metadata rejection is resubmitted
with the same build ([Apple](https://developer.apple.com/help/app-store-connect/manage-submissions-to-app-review/reply-to-app-review-messages)),
so no new build is needed.

**Left as they are**: the review notes ("the Sukrara app on their Android phone": only App Review sees them, and they
say what the Mac works with) and the About window's *Sukrara for Android* row, the phone app the Mac follows. If App
Review flags that row, reply that the Mac only works with that phone app, which is the interactive functionality
2.3.10 allows.

**Resubmitted 2026-12-01**: the same 0.14.5 build, automatic release after approval, through the API (the owner
chose this over swapping in 0.18.0). The submission was *Unresolved Issues* with one *Rejected* item. Such a
submission can't take a new item, and no other submission can start while it waits
([Apple](https://developer.apple.com/help/app-store-connect/manage-submissions-to-app-review/manage-a-submission-with-unresolved-issues)).
So the item was marked `resolved` and the same submission was submitted again, which is what *Resolve* › *Edit* ›
*Add for Review* › *Resubmit to App Review* does in App Store Connect. The submission and the version are *Waiting
for Review* again. `stores.py`'s `submit_for_review` now does the same for any rejected submission (the `appstore`
step), and `AppStoreVersionTest` covers it.

### Mac App Store: 0.24.0 instead of 0.14.5 (2026-12-25)

0.14.5 had waited 24 days since it was resubmitted. The owner decided on 2026-12-25 to take it out of review and submit
**0.24.0**, build `24000.261225.455`, with a new listing that **names LibreLinkUp, Dexcom Share, CareLink and EasyView
openly** as unofficial connections. Withdrawn at 2:12 PM, submitted at 2:14 PM through the API: *Waiting for Review*,
automatic release after approval.

- **Risk:** those services are read without their makers' permission, which guideline 5.2.2 may ask for (Dexcom's terms
  forbid it: [56](56-dexcom-share.md)). The description and the review notes say that Sukrara isn't authorised by them. If
  App Review asks for an authorisation, there is none: say so, and decide with the owner about a version without them.
- **No test account:** each service holds a real person's health data. The notes point the reviewer to the Settings
  previews with made-up data (2.1).
- **The iPhone doesn't wait for the Mac, nor the Mac for it:** each platform is submitted and reviewed by itself
  ([Apple](https://developer.apple.com/help/app-store-connect/manage-submissions-to-app-review/overview-of-submitting-for-review)).
  They share the name, the subtitle, the categories, the age rating and the privacy link. The subtitle *Glucose in your
  menu bar* has to change with the iPhone's version.
- **While it waits:** no other version can be submitted (`release.py` leaves later ones on TestFlight), and taking it out
  starts the review over.

### Mac App Store: the listing (entered 2026-11-11)

Entered by an agent in the owner's signed-in Chrome (App Store Connect, app 6833533014). Nothing was submitted, and no
agreement, tax, banking, trader-status or export question was touched. The wording follows the
[review risk](#mac-app-store-review-risk-2026-11-11-186) rules and the Play listing: no brand in the name, subtitle or
keywords, no accuracy claim, no dosing advice, the not-a-medical-device statement.

**Filled and saved**

| Where | en-US | es-ES |
|---|---|---|
| App Information › Name / Subtitle | *Sukrara* / `Glucose in your menu bar` | *Sukrara* / `Glucosa en la barra de menús` |
| Promotional text (≤ 170) | `Glucose in your Mac's menu bar, yours or that of someone you look after, with the insulin pump and alerts when it goes low or high. Free, no ads, no tracking.` | `La glucosa en la barra de menús de tu Mac, la tuya o la de quien cuidas, con la bomba de insulina y alertas si está baja o alta. Gratis, sin anuncios ni rastreo.` |
| Keywords (≤ 100) | `diabetes,CGM,blood sugar,widget,alarm,alert,follow,caregiver,family,parent,type 1,T1D,monitor,sugar` | `diabetes,CGM,azúcar,widget,alarma,alerta,seguir,cuidador,familia,padres,tipo 1,DM1,monitor,glucemia` |
| Description | 3765 characters, below | 3993 characters, the same in Spanish (the Mac app's own words: *barra de menús*, *móvil*, *Concentración*, *urgente*) |
| Screenshots | 7 at 2880 × 1800 (`~/Pictures/sukrara-appstore/0.24.0/en/`) | 7 (`…/es/`) |
| Support / Marketing URL | https://sukrara.mauri.app/mac/ / https://sukrara.mauri.app/ | the same |
| App Privacy › Privacy Policy URL | https://sukrara.mauri.app/privacy | the same |

Also: version **0.14.0** (was the default *1.0*; it must equal the build's version, so change it if another build is
submitted), copyright `2026 Maurici Abad`, category **Medical** + **Health & Fitness**, content rights *No third-party
content* (the readings are the person's own data), price **Free** in all 175 regions, *Sign-in required* off, and the
review notes (below).

**Age rating: 16+** (Korea 15+; 17+ on OS versions before 26). Answers: every in-app control, capability, mature theme,
sexuality, violence and chance item *None / No*; **Medical or Treatment Information: Frequent** (the app is about
managing diabetes), **Health or Wellness Topics: Yes** (the card's *Eat carbs* / *Take insulin* pills and the report's
consensus goals are self-care guidance). Judgement calls: *Messaging and Chat: No* and *User-Generated Content: No*
(a treatment note is a ≤ 100-byte log entry seen only by the wearer and the followers they approved, not a messaging or
publishing feature; Play's IARC answer "users exchange text" is broader and stays as it is). *Infrequent* medical
content would lower the rating but isn't true for this app. GlucoseBar is 16+ too.

**Description (en-US)**, as submitted with 0.24.0 on 2026-12-25 (the Spanish text, with the same facts, is in App Store
Connect):

```text
Sukrara shows glucose in your Mac's menu bar, yours or that of someone you look after, and alerts you when it goes too low or too high, changes fast, or stops arriving.

Where the glucose comes from
Sukrara for Mac reads no sensor itself. Choose where it gets the glucose:
• The Sukrara phone app (sukrara.mauri.app), yours or the one of someone who invites you: end-to-end encrypted, over the internet or over Bluetooth nearby.
• Your Nightscout site.
• LibreLinkUp, with your LibreLinkUp account.
• Dexcom Share, with the account of the Dexcom app, where Share must be on with a follower. Nobody has tried it with a real Dexcom yet.
• CareLink, for a MiniMed 780G pump and its sensor.
• Juggluco on your home network.
LibreLinkUp, Dexcom Share, CareLink and EasyView are other companies' services, and Sukrara's connections to them are unofficial. They can change or stop any day. Sukrara says so when one stops.

Glucose at a glance
• The value in its range colour, with its trend arrow, in the menu bar; struck through when it gets old.
• Click it for the glucose, the metrics and a graph that you can scroll back and zoom.
• Desktop widgets with your glucose and the graph.
• VoiceOver reads the value, trend and range in one sentence, and a keyboard shortcut reads the glucose aloud from any app.

Alerts
• Very low, low, high, very high and extremely high, rising or falling fast (off until you turn them on), no data and sensor ended, with your own alert levels or those of the person you follow, and the sounds you choose on this Mac.
• Night alerts with settings of their own.
• Mute them for a while and unmute them from the menu bar, or send a test alert any time.
• When you allow it, the alerts set to ring like an alarm come through a Focus as Time Sensitive notifications. At first those are very low and extremely high.
• A Mac that is asleep, offline or muted can't ring: keep the alarms of the sensor's own app or pump on.

Insulin pump
• Active insulin beside the glucose and along the graph, what the pump is doing, and what's left in it.
• A MiniMed 780G through CareLink, a Medtrum Nano through EasyView, or a pump that AAPS, Loop or Trio sends to your Nightscout site. Nobody has tried the Medtrum or the Nightscout ones with a real pump yet.
• Sukrara only reads a pump. It never controls one and never works out a dose.

Follow someone
• Open their invite link, scan its QR code with the Mac's camera, or pair nearby over Bluetooth and compare a 6-digit code. They approve every follower.
• Sukrara has no account of its own to create, and no server to host.

Treatments and reports
• Insulin, carbs and notes on the graph. Add yours, or theirs when they allow it.
• A glucose report for 1, 7, 14, 30 or 90 days (time in ranges, average, GMI, variability), and CSV export.

Private by design
• Your readings stay on your Mac. Each sign-in is kept there and goes only to its own service. What you log leaves your Mac only for the person you follow or your Nightscout site. The developer receives none of it: no analytics, no ads, no tracking.
• Free and open source (GPL-3.0): github.com/mauriciabad/sukrara
• In English and Spanish.

What you need
• A Mac with Apple silicon and macOS 15 or newer.
• One of the glucose sources above.

Important
Sukrara is not a medical device and does not diagnose, treat, cure, or prevent any medical condition. Values can be wrong, late or missing, and alerts may not ring. Don't base treatment decisions on Sukrara: check the sensor's own app or a blood glucose meter, and ask your doctor or diabetes care team for medical advice. Sukrara is an early preview.

Sukrara is not affiliated with, or authorised by, Juggluco, Nightscout, Abbott, Dexcom, Medtronic, Medtrum or any other sensor or pump maker.
```

The description named *Android* once, under *What you need* ("with Sukrara on their Android phone"), on the reading
that guideline 2.3.10 allows another platform the app really works with. App Review didn't accept it, so the line
now names the Sukrara phone app and its site. The change was made on 2026-12-01 in both languages
([rejected](#mac-app-store-rejected-2026-11-30-guideline-2310)).

**Review notes** (App Review Information › Notes), as submitted with 0.24.0:

```text
What changed since the version you had (0.14.5): new sources (Nightscout, LibreLinkUp, Dexcom Share, CareLink); an insulin pump's active insulin and status, read only, and alerts when the pump of the person followed stops giving insulin; the infusion set's days; a sensor-ended alert; a question to check the set when a high doesn't come down after a bolus; a 90-day glucose report; new Settings pages; and a helper that opens Sukrara again after a crash.

Sukrara for Mac shows glucose in the menu bar. It reads no sensor and measures nothing. The person chooses the source: the Sukrara app on their phone (Android) or on the phone of someone who invites them, a Nightscout site, LibreLinkUp, Dexcom Share, CareLink, or Juggluco on the home network.

Sign-in: Sukrara has no account. LibreLinkUp, Dexcom Share, CareLink, EasyView and Nightscout ask for the person's own account there, which holds a real person's health data, so we have no test account to give. The sign-in is kept in the Keychain and sent only to that service. These connections are unofficial: Sukrara isn't affiliated with or authorised by those companies, and the description says so.

Without a source, the app opens in the menu bar (no Dock icon) and its panel says "Not monitoring" and why. You can still review:
- the setup window, which opens on first launch;
- Settings (click the menu bar item, then Settings…): General, Source, Alerts, Readings, Graph, Metrics, Insulin Pump, Infusion Set;
- Settings > Source > Choose Source…: every source; an online one opens its sign-in (CareLink's is Medtronic's own page). EasyView's is under Choose Pump… > Medtrum Nano;
- Settings > Graph and Settings > Metrics: the glucose and the graph drawn with made-up data, marked Example, so you can see them without a source;
- Settings > Alerts: open an alert and choose Send Test Alert, a real notification with that alert's sound;
- About Sukrara (Settings > General, or right-click the menu bar item): the version, the reminder that Sukrara isn't a medical device, and the privacy policy.

Not a medical device: setup, About and the description say that values can be wrong, late or missing, and tell people to check their sensor's app or a meter and ask their doctor. While glucose is low or high, the panel and the desktop widgets can show a short reminder, "Eat carbs" or "Take insulin". It never works out or suggests an amount, and never controls a pump.

Data: from the phone app, readings travel end-to-end encrypted (NIP-44) through public Nostr relays the developer doesn't run, or over Bluetooth nearby. What the app reads stays on the Mac. Insulin, carbs and notes that the person adds go only to the person they follow, when allowed, or to the Nightscout site they chose as the source (on from the start; Treatments both ways turns it off). No analytics, ads or crash reporting; the developer receives nothing.

Entitlements: network client (the source the person chose), Bluetooth (the phone nearby), camera (scanning an invite QR code, nothing recorded), audio input (Add Treatment has a microphone button: the person says what they took, Apple's on-device speech recognition fills in the form, and they press Save; nothing recorded or sent, and no dose is ever suggested), user-selected files (CSV export, importing a QR code image). A small helper inside the app opens Sukrara again after a crash, never after Quit. Open at login is a switch the person turns on.

Free software (GPL-3.0-or-later) by its only author: https://github.com/mauriciabad/sukrara
```

**Screenshots**: made by `assets/brand/sukrara/appstore/` (the README there has the commands) from `sukrara-snap`
renders with synthetic data only (Marta, the made-up day). The pictures of 0.24.0 are in
`~/Pictures/sukrara-appstore/0.24.0/{en,es}/`, outside the repo:

1. `01-hero`: menu bar + panel
2. `02-alerts`: a low with its mute + Settings › Alerts
3. `03-pump`: the panel with a pump
4. `04-follow`: nearby pairing code
5. `05-widgets`: live and aged
6. `06-report`: Add Treatment + Glucose Report
7. `07-dark`: the scrolled chart

None shows an *Eat carbs* / *Take insulin* pill or an update row. Making them showed the Spanish report's period
picker in English (*7 days*): the catalog key was `%@ days` where the code looks up `%lld days`. It's fixed in the
same change. `LocalizationTests` normalises every specifier to `%@`, so it can't catch that kind of mismatch.

**The owner's clicks, in order** (App Store Connect › Sukrara):

1. **0.14.0 › App Review Information › Contact Information**: first and last name, phone, e-mail. Save. (An agent
   doesn't enter personal contact details.)
2. **The video**: record it as described under *Review notes*, upload it (YouTube *Unlisted*), and put the link in
   place of `[VIDEO LINK TO ADD]` in *Notes*. Save.
3. **The build**: once 0.14.0 is on TestFlight, answer its export question (the first item of the list above). Then
   *Build › Add Build › 0.14.0*. Save.
4. **App Privacy › Get Started**: *No, we do not collect data from this app*, then Save and **Publish**
   ([the reasoning](#privacy-answers-for-both-stores-drafts-2026-11-11)).
5. **Pricing and Availability › Set Up Availability**: the countries. All of them, or leave France out to skip the
   ANSSI declaration. Save.
6. **Business › EU trader status** (Digital Services Act). It's needed before the version can go out in the EU.
7. **0.14.0 › App Store Version Release**: pick manual or automatic release. Then **Add for Review → Submit**.

The website's Mac page (`website/src/content/docs/mac.mdx` › *Get it*) links the App Store once the app is live
(`STORES.appStore` in `website/src/site.ts`).

### iPhone: the App Store, what its version needs (draft, 2026-12-26)

Nothing is submitted and no account was touched. The first version needs the owner's word.

| Asked by | What | In the app | Left |
|---|---|---|---|
| [5.2.1](https://developer.apple.com/app-store/review/guidelines/#intellectual-property), 4.1 | No other maker's logo or name in the icon, the name or the pictures | A service shows its first letter (`IconTile`), its name only says what it is; the Mac's `ServiceIcons` aren't in the bundle. The Libre 3 on the scan's page is Sukrara's own drawing, without Abbott's mark | The listing: names in the description only, with the sentence that Sukrara isn't theirs, as for the Mac |
| [2.3.10](https://developer.apple.com/app-store/review/guidelines/#accurate-metadata) | No word about other systems where it isn't needed | *Your other phone*, not *Android* | The Mac's listing was rejected for this on 2026-11-30: look for *Android* in the iPhone's, and in the app's texts |
| Licences of what is linked (#393) | Each library's text and owners | `App/Licences/Licences.txt`, in About › *Licenses*; `tools/release/iphone-licences.py` writes it, a test fails when a library changed | |
| GPL | The source, and the App Store's terms | The address in About. The GPL code (Swift, and Android's Kotlin compiled in) is the owner's own. The pen reader isn't: it comes from xDrip+, so no build that is given away has it (`SUKRARA_PENS`, `for-xcode.sh` looks into the built framework) until it is written anew from the standard (IEEE 11073-20601) or its authors agree | A change by somebody else to a file that is compiled in needs their permission first |
| [Privacy manifest](https://developer.apple.com/documentation/bundleresources/privacy-manifest-files) | What is collected, and why some APIs are used | `App/PrivacyInfo.xcprivacy`, `Widget/PrivacyInfo.xcprivacy`: nothing collected, no tracking; UserDefaults (CA92.1), file times (C617.1, and 3B52.1 for files the person picks), time since start (35F9.1) | Xcode's privacy report over the first archive |
| [1.4.1](https://developer.apple.com/app-store/review/guidelines/#physical-harm) | Not a medical device, no accuracy that isn't proven | The sentence on the first start's page | The review notes: the sensor measures, Sukrara shows |
| [2.1](https://developer.apple.com/app-store/review/guidelines/#app-completeness) | The reviewer sees it work, without a sensor or a real person's account | Nothing yet: made-up glucose is only in debug builds | **To decide:** a Nightscout site with made-up glucose for the reviewer (recommended: nothing changes in the app), or a video |
| [5.1.3](https://developer.apple.com/app-store/review/guidelines/#health-and-health-research) | Health data never to iCloud, ads or others | No health data goes to iCloud. The key of sharing goes to iCloud Keychain, only after a yes | With Apple Health: its sentences in Info.plist |
| Encryption | As for the Mac: standard algorithms, not in France | | `ITSAppUsesNonExemptEncryption` NO, when the release build is made |

**Privacy labels: *Data Not Collected***, as the Mac's. By [Apple's definition](https://developer.apple.com/app-store/app-privacy-details/), *collect* is
to send data off the device so that the developer or a partner can read it later. What leaves the iPhone goes to the person's own followers,
encrypted end to end; to accounts of their own by their own sign-in; or into their own email, as a report they wrote and saw. **The weak point** is
that report: the developer does read it. Apple lets it go undeclared only when it is optional, rare, not the app's main purpose, and shown to the person
before it goes, with their name or account beside it; an email has all of that. The owner confirms this before the labels are published.
No analytics, no ads, no crash service: MetricKit's record stays on the iPhone.

## Android

### Google Play: the account and app as set up (2026-11-10)

The research below assumed a new account; Google **reinstated the old one** instead, which changes two things: no
"12 testers × 14 days" closed test (the account predates 2023-11-13; the app dashboard offers internal, closed and
open testing at once, with no *Apply for production* step) and no new fee.

- **Account**: personal, developer account ID `5201366068122058756`, owner `mauriciabad1@gmail.com`; identity,
  contact e-mail and phone verified; public developer e-mail `support-googleplay@a.mauri.app`; no account-level policy
  issues. The three 2024 apps (GradeCalc, Begur Secret, Emoji dealer) stay *Removed by Google*; their package names
  are unrelated.
- **App**: *Sukrara*, `app.mauri.sukrara`, Play app ID `4974476015579711409`, default language en-US, Free (can't
  become paid once published), category **Medical**, store contact `support-googleplay@a.mauri.app` +
  https://sukrara.mauri.app. Since 2026 *Create app* takes the package name, so it is reserved for this account.
- **Automatic protection off** (Protected with Play → Automatic protection → *Installer check* off): Play would
  otherwise inject an installer check that tells anyone with a non-Play copy (Aurora Store, backups, transfers) to get
  the app from Play, and ship code that isn't in the source. Sukrara is distributed on GitHub / F-Droid / others too.
- **Play App Signing uses our release key** (Protected with Play → App signing → *Change key* → *Export and upload a
  key from Java keystore*, PEPK with `--rsa-aes-encryption`). Play had generated its own key at app creation; it was
  replaced before any upload. App signing key **and** upload key are both `27:EC:21:…:8D:96`
  (`tools/release/android-cert.sha256`), so every channel shares one signature and `android-release.sh`'s output is
  uploadable as is. Play's Digital Asset Links snippet matches `website/public/.well-known/assetlinks.json`.
- **API access**: Google Cloud project `sukrara-play` with the Google Play Android Developer API enabled; service
  account `sukrara-play-upload@sukrara-play.iam.gserviceaccount.com`, JSON key at **`~/.android/sukrara-play.json`**
  (0600, outside the repo; recreate with `gcloud iam service-accounts keys create`). In Play Console, for Sukrara only: *View
  app information*, *Release apps to testing tracks*, *Manage testing tracks and edit tester lists* and (since
  2026-11-13, for `release.py`'s production step) *Release to production, exclude devices, and use Play App Signing*,
  which Play ties to *Manage policy declarations* and *Manage deep links* (locked on); no store listing. Checked: it
  opens an edit and lists the tracks.
- **App content done**: Ads (none), Advertising ID (not used), Government apps (no), Financial features (none),
  Content rating (IARC, *All Other App Types*: users exchange text — treatment notes reach the wearer's followers —,
  blockable, invited friends only, no location; result all ages / PEGI 3 / ESRB E / USK 0).
- **Entered 2026-11-11** (the owner deciding on screen): Sign in details *No, no part of the app is restricted*
  ([Reviewer access](#google-play-reviewer-access-app-access)); Target audience 13–15, 16–17, 18 and over; Privacy
  policy https://sukrara.mauri.app/privacy; Health apps *Diseases and conditions management* (Play: no regional
  requirements apply); Full-screen intent and Exact alarms (both *Alarm clock*); internal testing release 0.13.0
  (versionCode 13000, tester list *Testers*: the Console account; opt-in link
  https://play.google.com/apps/internaltest/4700763397995090600; the owner uploaded the `.aab` by hand; signing
  certificate `27:EC:21:…:8D:96`). The store listing en-US + es-ES is filled in and saved (2026-11-12, AI asset
  declaration *Don't label assets*).
- **Sent for review 2026-11-13, straight to production** (the owner's decision: 0.x releases are public
  work-in-progress, the polished UI is 1.0; the listing says "still in development"). Data safety submitted by the
  owner as *No data collected* (the own-account exemption). Foreground service (`connectedDevice`): *Continuous data
  transfer to an external device*, video https://www.youtube.com/watch?v=aXdZv9Sv4qo (the 2026-11-11 emulator video,
  accepted by the owner after all; Unlisted on @mauriciabad, comments off). Production release **0.14.5** (14005, the
  bundle already on internal), full rollout, all 177 countries + rest of world; **managed publishing off**, so it
  goes live as soon as Google approves. First production notes (en-US + es-ES, entered in the Console only):
  "First version on Google Play. Sukrara is still in development: the core features are there, and new versions come
  often with improvements and new features. Found a problem or have an idea? Tell me at
  github.com/mauriciabad/sukrara/issues". The Health Connect declaration never appeared. Steps as they were:
  [what the owner does in Play Console](#google-play-what-the-owner-does-in-play-console-in-order).
- **Approved: live in production** (0.14.5, seen by the owner 2026-11-16; Play dates it Nov 13): https://play.google.com/store/apps/details?id=app.mauri.sukrara, linked from
  the README and the website's Android page. No questions from Play about `USE_EXACT_ALARM`, root or LSPosed. Left:
  nothing: item 6's check below passed (2026-11-16). The fixed listing icon (#210) is live since 2026-11-16.

### Google Play: reviewer access (App access)

Updated January 1, 2027. The **Sign in details** declaration now provides instructions for a working [local test source and a phone preview](android-auto-review.md#testing-without-a-physical-sensor). Keep them current with the edition being submitted. No Sukrara account or personal sensor credentials are needed. Never connect the local simulator to a personal monitoring profile.

Historical decision on 2026-11-11, replacing the 2026-11-10 *Restricted* plan of
[#141](https://github.com/mauriciabad/sukrara/issues/141): **"No, no part of the app is restricted"**. Sukrara has no
account or sign-in and every screen opens without a sensor (CGM); without one it just has no data yet (home shows
"Not monitoring: no sensor yet"; setup, every Settings page and each alert's *Send a test alert* work). So no
instructions are entered in App access. The release build still has no demo data (the synthetic sensor is in
`src/debug/` only) and won't get a demo mode: someone could take a made-up 110 for their own glucose during a real low.

**The demo video** is still needed, for the foreground service declaration (both of its tasks ask for a video link;
[declarations](#google-play-data-safety-health-apps-and-permission-declarations-drafts)): at most 2 min, uploaded to
YouTube as *Unlisted* (it must play signed out). The owner records it on their own phone:
[#185](https://github.com/mauriciabad/sukrara/issues/185) has the shot list and how to stage each event. The emulator
video of 2026-11-11 (`~/Movies/sukrara-play/sukrara-review-demo.mp4`, a debug build with the synthetic sensor) was
**rejected by the owner** and isn't used.

How the emulator was staged (still how the store screenshots are made again):

- A fresh install of the play flavor's debug build on an AVD of its own (`play_media`: android-37.0 google_apis,
  1080 × 1920, 420 dpi), wearer role, every permission through the app's own checklist, default thresholds; in setup
  tap *Later* at the sensor step (the synthetic source isn't one of the wearer's sensors), then close home's *Finish
  setup* banner. **Settings › Alerts › Low › *Like an alarm*** on for the lock-screen alert, and the lock screen on
  (`adb shell locksettings set-disabled false`).
- The local relay for the invite (`python3 tools/relay/relay.py --port 7447` and `… -a
  app.mauri.sukrara.debug.RELAYS --es urls ws://10.0.2.2:7447`, docs/DEVELOPMENT.md; never the public relays from a
  debug build).
- The synthetic source: `adb shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver -a
  app.mauri.sukrara.debug.SYNTHETIC --ez on true --ei cycle 110`. The curve crosses the low threshold (70) at cycle
  minute 113, one reading a minute (`cycle 135` is the lowest point, 45 mg/dL).

**Store screenshots** (the same emulator session, made 2026-11-11, entered in the listing draft):
`~/Pictures/sukrara-play/en/` and `…/es/`, eight each, 1080 × 1920 PNG without alpha (Play's phone size for
promotion), System UI demo mode for the status bar: `01-home`, `02-low-alert` (the lock screen with the low alert and
the glucose notification), `03-widgets` (the widgets and the Live Update chip), `04-treatment` (15 g of carbs typed,
never saved), `05-invite`, `06-alerts`, `07-home-dark`, `08-alert-reliability`; a labelled copy of each (a "Test build
· simulated sensor data" band) in `~/Pictures/sukrara-play/labelled/`. The data is the synthetic curve (about 47 % in
range). Spanish through the emulator's language (`cmd locale set-device-locale es-ES`).

**Who keeps it current**: the owner re-records the video (#185's shot list) when home, the alert screen or the
foreground service's notification change visibly, and the screenshots before a release whose listing changes. Health
data in the screenshots is synthetic only; never the owner's screenshots (CLAUDE.md).

### Google Play: a brand-new personal account (research, 2026-10-18)

**The old account is gone.** Inactive accounts (created more than a year ago and never submitted an app, or all apps
under 1,000 lifetime installs plus no verified contacts / no Console use) are closed and the fee is not refunded
[[G1]](https://support.google.com/googleplay/android-developer/answer/11605267). Closure for inactivity is not a termination: Google's 2021 announcement said closed developers "can still open
a new account" but cannot reactivate or migrate the old one [[G2]](https://www.xda-developers.com/google-play-policy-crack-down-on-dormant-accounts/). No official page says whether the **same Google
account/e-mail** can be reused; one third-party guide suggests a fresh e-mail may be needed [[G3]](https://mrhamo.com/blog/reinstate-google-play-developer-account-closed-inactivity/). The one-account-
per-person rule is about simultaneous accounts. **Plan**: try registering with the user's current Google account;
if Play Console refuses or only shows the closed account, use a new Google account (e.g. `play@mauri.app` as a
Workspace/Gmail login). An appeal to reinstate is possible but unlikely to help for an account with no live apps [[G3]](https://mrhamo.com/blog/reinstate-google-play-developer-account-closed-inactivity/).

**Package names**: Play package names "are unique and permanent … can't be deleted or re-used" [[G4]](https://support.google.com/googleplay/android-developer/answer/9859152). Anything the old
account ever uploaded stays blocked forever (the user should check their old package names, but none can be
`app.mauri.*`: the domain and the Sukrara name are from 2026). `app.mauri.sukrara` and `app.mauri.sukrara.poc` are
unused on Play today (both 404, checked 2026-10-18). **Never upload `.poc` to Play** (even a closed test would burn
the name); the first upload should be `app.mauri.sukrara`.

**New-account requirements**

| | Personal (recommended) | Organization |
|---|---|---|
| Fee | 25 USD once [[V2]](https://developer.android.com/developer-verification/guides/faq) | 25 USD once |
| Identity | legal name + address from the Google Payments profile, **verified before publishing**; contact e-mail + phone verified by OTP; Play shows name, country and developer e-mail (full address only if monetized) [[G5]](https://support.google.com/googleplay/android-developer/answer/13628312) | D-U-N-S number required, organization name/address/phone shown publicly [[G5]](https://support.google.com/googleplay/android-developer/answer/13628312) |
| Testing before production | **closed test with ≥ 12 testers opted in continuously for 14 days**, then apply for production access (questions about the app and the test) [[G6]](https://support.google.com/googleplay/android-developer/answer/14151465); open testing unlocks only after that [[G7]](https://www.choicely.com/blog/google-play-12-tester-rule) | Not required (third-party summaries [[G7]](https://www.choicely.com/blog/google-play-12-tester-rule); the official page only speaks about personal accounts created after 2023-11-13 [[G6]](https://support.google.com/googleplay/android-developer/answer/14151465)) |
| Fits the user? | Yes | Only with a registered legal entity; not worth creating one for this |

The 12 × 14 rule applies (account created after 2023-11-13 [[G6]](https://support.google.com/googleplay/android-developer/answer/14151465)); the old account's age doesn't carry over. Count
about **3 weeks** from the first closed-test release to production [[G7]](https://www.choicely.com/blog/google-play-12-tester-rule). Testers: the user, family/followers who
already use Sukrara, the Garmin/diabetes friends — 12 Google accounts that stay opted in (use a Google Group as the
tester list so nobody drops out by accident).

**Policies that matter for this app**

| Topic | Rule | What Sukrara must do |
|---|---|---|
| Target API | New apps/updates must target **API 36+** since 2026-08-31 [[G8]](https://support.google.com/googleplay/android-developer/answer/11926878) | Already `targetSdk 37` |
| Health apps declaration | Every health/medical app fills the form; categories include *Diseases and Conditions Management* and **Medical Device Apps**, the latter including "any software interfacing with medical device hardware"; EEA apps regulated under MDR/IVDR must show device name, manufacturer, IFU, UDI-DI [[G9]](https://support.google.com/googleplay/android-developer/answer/14738291) | Declare *Diseases and Conditions Management*. Whether it must also be *Medical Device Apps* is the key risk (below) |
| Health content | Non-regulated health apps must state in the description that the app is "not a medical device and does not diagnose, treat, cure, or prevent any medical condition"; external hardware must be disclosed; a privacy policy linked in Console **and in the app**, public, not a PDF [[G10]](https://support.google.com/googleplay/android-developer/answer/16679511) | Disclaimer + "requires a FreeStyle Libre 3 sensor" in the listing; privacy page on the site; link in Settings → About |
| `USE_EXACT_ALARM` | Only for apps whose **core** function is an alarm/timer or calendar; everyone else should use `SCHEDULE_EXACT_ALARM` [[G11]](https://support.google.com/googleplay/android-developer/answer/16558241) | Glucose alarms are arguably alarm-clock-like and Juggluco ships alarms on Play, but expect a declaration and possible rejection. Safer: switch the Play build to `SCHEDULE_EXACT_ALARM` + `canScheduleExactAlarms()` prompt (the alert timing doesn't need more). **Decided 2026-11-11: keep `USE_EXACT_ALARM` and declare it** ([Flavors](#flavors)); approved by Play with 0.14.5 (2026-11-16) |
| Foreground service | Each FGS type declared in App content with description, user impact and a **demo video** [[G12]](https://support.google.com/googleplay/android-developer/answer/13392821) | `connectedDevice` (BLE to sensor/followers): record the video (start, notification, stop) |
| Device and Network Abuse | No interfering with other apps / the system; **no self-updating outside Play**, no downloading executable code [[G13]](https://support.google.com/googleplay/android-developer/answer/16559646) | Play flavor without the LSPosed/SystemUI hook, lock-screen widget hook, root status bar, `DUMP`; and without the in-app GitHub update check (`SettingsScreens.kt` calls `api.github.com/…/releases/latest`). **Decided 2026-11-11: the root features stay in the Play build (opt-in, the person's own root), only the update check goes** ([Flavors](#flavors)); approved by Play with 0.14.5 (2026-11-16) |
| Data safety | Required, with a privacy policy, even if nothing is collected; E2E-encrypted data unreadable by the developer is not "collected"; a user-initiated transfer to a third party is not "sharing" [[G14]](https://support.google.com/googleplay/android-developer/answer/10787469) | Nostr readings: E2E encrypted → not collected (relays see public keys, timestamps, IP). LibreView: user-initiated upload of glucose + treatments + account credentials to Abbott → disclose as health data sent at the user's request. BLE/NFC: on-device. No analytics, no ads |
| Signing | New apps are enrolled in **Play App Signing**; the developer may "Provide a copy of your app signing key" instead of a Google-generated one, before the first open/production release [[G15]](https://support.google.com/googleplay/android-developer/answer/9842756) | Upload **our own** release key so GitHub/IzzyOnDroid/F-Droid (reproducible) builds share one signature with Play |

**Is it a medical device?** This is the real risk, not a form field.
- **EU** (the user is in the EEA): software that "drives or influences the use of a device" falls in the same class as
  that device (MDR Annex VIII rule 3.3, MDCG 2019-11) [[R1]](https://health.ec.europa.eu/document/download/b45335c5-1679-4c71-a91c-fc7a4d37f12b_en?filename=mdcg_2019_11_en.pdf). Reading a Libre 3 directly, showing values and alarming
  is close to being the CGM's primary display.
- **US**: FDA's *CGM secondary display* (21 CFR 862.1350, product code PJT) is class II, 510(k)-exempt, for software
  that shows CGM data to a follower; special controls include data-tampering protection and a "no dosing decisions"
  warning [[R2]](https://www.ecfr.gov/current/title-21/chapter-I/subchapter-H/part-862/subpart-B/section-862.1350)[[R3]](https://www.accessdata.fda.gov/scripts/cdrh/cfdocs/cfpcd/classification.cfm?id=PJT). Software that reads the sensor itself is not covered by that exemption (our inference, not a
  ruling).
- **Precedent**: Juggluco (`tk.glucodata`, reads Libre 2/3, Dexcom, alarms, uploads to LibreView) is on Play today,
  100K+ installs, updated 2026-09-20 [[P1]](https://play.google.com/store/apps/details?id=tk.glucodata); a forum post says it was pulled once after an Abbott complaint and later
  returned (second-hand) [[P2]](https://forum.fudiabetes.org/t/juggluco-back-on-play-store/15038). xDrip+ is distributed outside Play (GitHub) [[P3]](https://forum.fudiabetes.org/t/upgrade-to-libre-3-from-libre-2-using-xdrip-on-android/14774).
- **Consequence**: publish as "not a medical device", no dosing language in the listing, keep the badge texts
  (*Eat carbs*, *Take insulin*) out of screenshots or soften them in the Play build, and accept that Play (or Abbott)
  can remove the app; the sideload channel is the fallback. A lawyer's opinion is the only real answer for the final
  app; not needed for an alpha.

### Android developer verification (sideloading)

| Date | What |
|---|---|
| 2026-03-30 | Verification open to all developers in Play Console and the new **Android Developer Console** (for apps distributed only outside Play) [[V1]](https://developer.android.com/developer-verification)[[V3]](https://developer.android.com/blog/posts/android-developer-verification-rolling-out-to-all-developers-on-play-console-and-android-developer-console) |
| 2026-08 | **Limited distribution** accounts (free, no ID, **up to 20 devices**, for students/hobbyists), the developer APIs, and the **advanced flow** launch [[V1]](https://developer.android.com/developer-verification)[[V2]](https://developer.android.com/developer-verification/guides/faq) |
| 2026-09-30 | Enforced on certified devices (Android 7+) in **Brazil, Indonesia, Singapore, Thailand**, initially only for installs from the participating stores [[V1]](https://developer.android.com/developer-verification)[[V2]](https://developer.android.com/developer-verification/guides/faq)[[V4]](https://techaiwire.com/articles/android-developer-verification-enforcement-four-countries/) |
| 2027 | Global rollout for all apps on certified devices [[V1]](https://developer.android.com/developer-verification) |

How it affects GitHub-APK distribution once it reaches Spain (2027): the APK installs normally only if its package is
registered by a verified developer with the APK's signing-key fingerprint [[V2]](https://developer.android.com/developer-verification/guides/faq)[[V5]](https://developer.android.com/developer-verification/guides/open-source-app-registration). **ADB installs are exempt**
[[V2]](https://developer.android.com/developer-verification/guides/faq). Otherwise users need the **advanced flow**: developer options, a one-day wait, then biometric/PIN, "Install
Anyway", enabled for 7 days or indefinitely; with it disabled, updates to unregistered apps fail [[V2]](https://developer.android.com/developer-verification/guides/faq). If a package
name is already registered by someone else, the claim needs extra review [[V2]](https://developer.android.com/developer-verification/guides/faq). Losing the signing key means the
package can't be registered [[V2]](https://developer.android.com/developer-verification/guides/faq). Registration is done in Play Console too ("the single place … including for
apps distributed outside of Play"), so a Play account covers it; F-Droid-signed builds are handled by adding the
platform's key fingerprint next to ours [[V5]](https://developer.android.com/developer-verification/guides/open-source-app-registration).

**For Sukrara**: the full (root) flavor and the Play flavor should be **one package, one key**, registered in the
Play Console account; the limited-distribution tier (20 devices) is too small for public sideloading and isn't
needed once the Play account exists. F-Droid calls the programme an existential threat and won't register apps on
its developers' behalf [[V4]](https://techaiwire.com/articles/android-developer-verification-enforcement-four-countries/)[[F3]](https://f-droid.org/docs/Anti-Features/); that's F-Droid's problem, not ours, as long as we register our own key.

**Checked 2026-11-13** (Play Console › Manage account › Android developer verification): `app.mauri.sukrara` is
**Registered** (since 2026-11-10) with four verified signing keys, our release key `27:EC:21:…:8D:96` among them,
so GitHub / Obtainium / IzzyOnDroid APKs signed with it pass verification wherever it's enforced. The other three
(`3E:C6:16:…:90:7D`, `4B:C4:64:…:1C:0C`, `0D:E9:98:…:77:E1`) aren't the debug key on the release Mac and aren't shown
on the app's App signing page; they were registered on the day the app was created, most likely Play's own keys from
before our key replaced its generated one. They're left as they are (removing a key Play uses could break Play
installs); an F-Droid-signed build would need F-Droid's key added here too. Identity: the account's legal name and
address; trader status *Non-trader* (as on the App Store).

**Seen 2026-11-12**: installing the GitHub APK on the owner's phone showed Google Play
Protect's *App scan recommended* dialog ("Play Protect hasn't seen this app before"), with *Scan app*, *Don't
install app* and *Install without scanning*. At that point Play App Signing used our key and release 0.13.0 was on
internal testing.

### Moving off the debug key

The debug keystore can't be used anywhere public (IzzyOnDroid and Accrescent refuse debug-signed APKs [[F4]](https://izzyondroid.org/docs/general/AppInclusionPolicy/)[[F6]](https://accrescent.app/docs/guide/appendix/requirements/)) and
Play requires an upload key. The plan:

1. Generate a **release keystore** (RSA 4096 or EC P-256) on the user's Mac; back it up (password manager + an
   offline copy). It is the identity of the app forever (developer verification + every channel).
2. Use it for the new package **`app.mauri.sukrara`**. A new package installs **side by side** with
   `app.mauri.sukrara.poc`, so there is no signature clash: nothing is overwritten, but nothing carries over either.
3. Migration for existing alpha users: in the last `.poc` release, show "Sukrara moved: install the new app, then
   uninstall this one". What must carry over: the Nostr device/read keys (already restorable from the password
   manager, investigation 06), settings (add a settings export/import), the LibreView login (re-enter), the sensor
   (re-pair over NFC, works since 0.10.5; force-stop the old app first, like Juggluco). History comes back from the
   followers' backfill and LibreView.
4. (Alternative if the package were kept: APK Signature Scheme v3 key rotation can move an install from the debug key
   to a new key in place. Not worth it given the rename.)

### The Android release key

Steps 1–2 above are done; step 3's migration is dropped (the app starts clean).

- **Where:** `~/.android/sukrara-release.jks` (PKCS12, RSA 4096, valid 30 years, alias `sukrara`), outside the repo,
  made once by `tools/release/make-keystore.sh` (it refuses to overwrite an existing key). Its random password is in
  the macOS Keychain item **`sukrara-android-release`** (account `sukrara`). Public fingerprint:
  `tools/release/android-cert.sha256` (also in `website/public/.well-known/assetlinks.json` for `app.mauri.sukrara`, with the
  debug key's for debug builds).
- **How a release build finds it:** the keystore from `SUKRARA_KEYSTORE` (default the path above), the password from
  the environment variable `SUKRARA_KEYSTORE_PASSWORD` only (Gradle never reads the Keychain); `tools/install.sh` and the
  release scripts fill it from the Keychain item (`security find-generic-password -s sukrara-android-release -w`).
  `tools/release/verify-apk.sh` refuses an APK signed by anything else.
- **Backup:** the owner keeps a backup of the `.jks` file and its password in their password manager (Proton Pass);
  after any change to the key, copy both there again (the password: `security find-generic-password -s
  sukrara-android-release -w`), plus one offline copy. **Losing either = no more updates** for every installed copy:
  Android only installs an update signed by the same key, so users would have to uninstall (losing their data) and
  install a new app.
- **Restore on a new Mac:** put the file back at `~/.android/sukrara-release.jks` (`chmod 600`) and recreate the
  Keychain item: `security add-generic-password -s sukrara-android-release -a sukrara -w` (it prompts for the
  password, so it stays out of the shell history).

### Before every Android release: the release smoke

Run `tools/release/android-smoke.sh --final` on the commit you're about to release (emulator only; it never
touches a phone). It builds the APK with the release key (no key or no pinned Juggluco → the build stops; it never
falls back to the debug key), runs `verify-apk.sh` (signer = `android-cert.sha256`, package / version from `apps/android/VERSION`,
not debuggable, Libre 3 core inside, R8 full mode with the mapping that belongs to this APK, no debug classes or
debug-tool strings, no exported component without a permission beyond the launcher and the alert sound provider,
`POST_PROMOTED_NOTIFICATIONS` declared), then installs it fresh and launches it (see `docs/QA.md` Q10
for every assertion). Keep the mapping (`apps/android/app/build/outputs/mapping/fullRelease/mapping.txt`) with the
release: crash stack traces from the owner's phone are unreadable without it. Keep-rule fixes go to the owning
module's `consumer-rules.pro` (the module that uses the reflective / JNI library), never to a blanket `-keep`.

### Cutting a release

**One command does it** (#187): `tools/release/release.py <app> …` (each app its own version and release, only when
it changed: docs/48-release-versioning.md) on the release Mac, from a clean checkout at `origin/next`, a worktree
included ([docs/DEVELOPMENT.md › Release](DEVELOPMENT.md#release) has the steps; [One-command
release](#one-command-release-187) below has the store parts). What it runs for Android and the Mac, and what a release
by hand would be: with `tools/check/strict` committed, `tools/release/android-release.sh` (signed APK →
`apps/android/app/build/dist/Sukrara-<version>.apk`, verified, and its R8 mapping gzipped next to it as
`Sukrara-<version>-android-mapping.txt.gz`, about 4 MB, with a copy in `~/.android/sukrara-mappings/`), then tag
`v<version>` on `main` and `gh release create v<version> --verify-tag --latest` with those two files; and
`tools/release/mac-release.sh` (bundle → `verify-app.sh` → dmg + zip in `apps/macos/build/`), then tag
`mac-v<version>` and `gh release create mac-v<version> --verify-tag --latest=false` with `Sukrara-<version>.dmg` and
`Sukrara-mac-<version>.zip`. Android's tags stay `v<version>`: every installed GitHub build's updater (up to 0.17.1)
reads only those, and Android's release stays GitHub's *Latest*, which Obtainium and IzzyOnDroid take the APK from. The mapping is a release asset (#96) so it lives as long as the APK it decodes and anyone
reading a crash trace in an issue can use it (`retrace` from the Android SDK's cmdline-tools: `gunzip` it, then `retrace
mapping.txt trace.txt`); it isn't secret (the source is public under the GPL). About lists no download (*Sukrara on
other devices* opens the website, #179). The Android GitHub version's updater (#188) takes only the asset named exactly
`Sukrara-<version>.apk` of a release, and only with the SHA-256 GitHub lists for it (the asset's `digest`, which GitHub
computes on upload): keep that name. **Releases are immutable** since 2026-11-15 (Settings › General › Releases, the
owner's OK; off for the #254 history rewrite on 2026-12-03, when the 13 releases v0.15.0 … v0.19.0, mac-v0.18.0 /
0.19.0, aura-v0.18.1, garmin-app-v0.18.0, garmin-field-v0.18.0 / 0.18.1 and face-sdk-v5.1.0 were deleted after
0.19.1 / 5.1.1 replaced them: those tag names can never be used again; their files are in the owner's backups, their code at these commits: v0.15.0 85b16cd8b, v0.16.0 ae7b45f46, v0.17.0 3b35541ce, v0.17.1 84175fb04, v0.18.0 / mac-v0.18.0 7a98d711e, v0.19.0 / mac-v0.19.0 c15d36cb6, aura-v0.18.1 / garmin-app-v0.18.0 / garmin-field-v0.18.0 / face-sdk-v5.1.0 1935a9848, garmin-field-v0.18.1 f0926cf6e): once published, a release's assets and tag can't change, and GitHub keeps a signed record of them, which
`gh release verify-asset <tag> <file> -R mauriciabad/sukrara` checks a download against (the website's *Check
it's the real Sukrara* shows the command; `gh release create` with the files uploads them to a draft first, so the
one-command release is unaffected). A wrong asset needs a new version. Play builds need no
separate mapping: they are app bundles with the mapping inside (`BUNDLE-METADATA`), which Play reads to deobfuscate
crash reports (the API's `deobfuscationfiles` upload is only for APKs). Every release is a normal one (since
2026-11-12; v0.12.0 … v0.14.5 were switched from prereleases then); Android's becomes *Latest*, the others don't. A Mac
release (`mac-v…`) bumps the Homebrew cask (`homebrew-tap.yml` on *published*), no other release does, nor a GitHub
prerelease (a release candidate; also when dispatched by hand). **Mac notarization switches on by itself** once the Developer ID identity and the notarytool profile exist on
the release Mac ([Mac release: Developer ID and notarization](#mac-release-developer-id-and-notarization)); they do
since 0.12.0, and a Developer ID build is never released unnotarized.

### One-command release (#187)

Built 2026-11-11. `tools/release/release.py` runs the gate and publishes GitHub, Sparkle, Homebrew, Google Play
(production only) and TestFlight. The keys stay on the release Mac. The store calls are in
`tools/release/stores.py` (Python stdlib; the JWTs are signed by `openssl`, the Play key going to it on stdin, the
`.p8` staying in its file; nothing prints a key):

- **Google Play**: Android Publisher v3 with the service account `~/.android/sukrara-play.json` (release rights only:
  it can't change the store listing, `edits.commit` answers 403; that is done in the Console):
  edits.insert → bundles.upload (Play's versionCode and sha256 must be the local bundle's) → tracks.update `production`
  (one release, `status: completed`, the version's name, notes en-US + es-ES from
  `apps/android/fastlane/metadata/android/<lang>/changelogs/<versionCode>.txt`) → edits.commit. A retry checks the existing bundle hash against the local AAB before reusing a version code.
  If Play refuses to send other pending Console changes for review,
  the commit is retried with `changesNotSentForReview=true` and the summary says the Console has changes waiting.
  Checked read-only on 2026-11-11 (`stores.py play-tracks`): the edit opens, `internal` has 0.13.0 (13000,
  *completed*), production / beta / alpha are empty, the only bundle is 13000; the edit was deleted, nothing
  committed. The app isn't a draft app any more (a draft app would only take `status: draft`).
- **TestFlight**: the gate's pkg (its version and build number checked) through `mac-appstore.sh --upload`, then the
  App Store Connect API (key `VCB5XBQ3QZ`, *Developer*) until the build is `VALID`. Checked read-only (`stores.py
  asc-builds`): app 6833533014, build 0.13.0 (13000.261111.1531) `VALID`, `usesNonExemptEncryption` unset (*Missing
  Compliance*).
- **Export compliance is answered by the build** (since 0.14.6): `bundle.sh --app-store` writes
  `ITSAppUsesNonExemptEncryption` NO into the App Store version's Info.plist, so no build asks in TestFlight. That is
  the owner's answer (standard algorithms, not distributed in France) as App Store Connect stores it: build 14003,
  answered by hand on 2026-11-12, reads `usesNonExemptEncryption: false`. Once ANSSI's certificate is approved
  (France (ANSSI) above), it becomes YES plus Apple's `ITSEncryptionExportComplianceCode`. The API can't answer a
  build after upload with the *Developer* key (`PATCH /v1/builds/{id}` returns 403), so a build uploaded before
  0.14.6 is answered by hand.
- **Play production, every release (since 2026-11-13)**: the same versionCode also on `production` (`status:
  completed`, full rollout; managed publishing off, so it goes live once Google approves it); the service account has
  *Release to production*. Each track that already has the versionCode is skipped, so re-running is safe. The owner
  decided 0.x goes to production (public work in progress); the 1.0.0-only `--production` flag is gone.
- **App Store, every release (since 2026-11-13)**: the `appstore` step after `testflight`. It lists the app's App
  Store versions and then: a version already submitted, in review or live is left alone (re-running is safe); while
  **another** version is in review or waiting to release it does nothing (Apple reviews one version at a time; the
  build stays on TestFlight and the summary says so, a later release submits the newest); otherwise the editable
  version (never submitted, rejected, removed from review) is reused or a new one created, as `versionString` =
  the release with `releaseType: AFTER_APPROVAL`, the VALID build attached, *What's New* set on every localization
  from `apps/macos/AppStore/whats-new/<en-US|es-ES>/<versionCode>.txt` (only once a version is live: the first has
  none), and a review submission submitted (an existing draft one reused; one App Review rejected gets its rejected item marked resolved and goes back, [rejected](#mac-app-store-rejected-2026-11-30-guideline-2310)). App Store Connect copies the listing and
  screenshots to each new version (to be confirmed on the first automatic submission). Needs the key with *App Manager* access (*Sukrara release*,
  `~/.apple-dev/release-AuthKey_DVJY683AS9.p8`, the file the scripts pick); the *Developer* key `VCB5XBQ3QZ`
  (*Sukrara notary*) stays for notarization, as `~/.apple-dev/notary-AuthKey_VCB5XBQ3QZ.p8` (notarytool reads it from
  the keychain profile). Replaces the never-run
  `--app-review` flag.

**In Sukrara.** Added: the above. Discarded, with the reason: fastlane / `gcloud` / `google-auth` (none is on the
release Mac; three REST calls and a JWT don't need them, and fewer tools means fewer keys in more places);
GitHub Actions for the uploads (the keys would have to become secrets); running `./gradlew check` and `swift test`
again in the gate (the green Checks run on the same commit ran them); waiting for the version commit's Checks run
before the gate (they run side by side; it's awaited before anything is published); a second `verify-apk.sh` /
`verify-app.sh --notarized` (`android-release.sh` and `mac-release.sh` run them); Spanish Play notes made from the
CHANGELOG (it's English and covers the Mac too).

### Alternatives to Play

| Channel | Fit | Requirements / notes |
|---|---|---|
| **GitHub Releases + Obtainium** | Now | Obtainium tracks GitHub releases and (since 1.7.0, 2026-10-17) verifies the APK signing certificate before installing [[F1]](https://github.com/ImranR98/Obtainium/releases). Needs only versioned, release-signed APKs. Add an "Add to Obtainium" link on the site |
| **IzzyOnDroid** | **No** (checked 2026-11-13) | Its policy: "Vibe-coded apps will be rejected" and the code "should be free of" LLM output [[F4]](https://izzyondroid.org/docs/general/AppInclusionPolicy/); most of Sukrara's commits are co-authored by Claude, so a request would very likely be rejected. Otherwise it would fit: FOSS licence, aimed at end users, APK **< 30 MB** attached to a tagged release (Sukrara: 19 MB), tag = versionName/versionCode, Fastlane metadata (descriptions, icon, screenshots), **release-signed, not debuggable** [[F4]](https://izzyondroid.org/docs/general/AppInclusionPolicy/). Reproducible builds optional but verified when possible [[F4]](https://izzyondroid.org/docs/general/AppInclusionPolicy/). Must not download executables without consent |
| **F-Droid main repo** | Later | FLOSS only, built by F-Droid from source with a free toolchain; no Play Services/trackers [[F2]](https://f-droid.org/docs/Inclusion_Policy/) (Sukrara has none: no `gms`/Firebase in the build). Hard parts: the Juggluco security core comes from a separate checkout (make it a pinned submodule), rust-nostr (`nostr-sdk`) and zxing-cpp native libs must build from source. Likely anti-feature **NonFreeNet** (LibreView upload) [[F3]](https://f-droid.org/docs/Anti-Features/); root features have no anti-feature. Use reproducible builds so F-Droid ships **our** signature (no key split). **Age** (checked 2026-11-13): "actively developed for at least 3 months, unless … proven to have some users" [[F2]](https://f-droid.org/docs/Inclusion_Policy/): first commit 2026-10-15, so from **2027-01-15**. F-Droid forbids auto-updates unless opt-in: the owner's decision (2026-11-13) is no `fdroid` flavor; the GitHub build's updater becomes opt-in instead (done: setup's *Keep Sukrara up to date* step and a banner suggest it; docs/FEATURES.md › Updates (Android, GitHub version)), so one APK, signed with our key (reproducible builds), serves GitHub, Obtainium and F-Droid, and every APK updates every other install. No AI-code rule today. Plan and checklist: [#191](https://github.com/mauriciabad/sukrara/issues/191) |
| **Own F-Droid repo** | Optional | `fdroidserver` repo on GitHub Pages (`sukrara.mauri.app/fdroid/repo`); easy but adds little over Obtainium + IzzyOnDroid |
| **Accrescent** | No | Sign-up allowlisted only; the project says new submissions are unlikely to be accepted for now (funding) [[F5]](https://accrescent.app/blog/posts/the-future-of-accrescent/)[[F6]](https://accrescent.app/docs/guide/appendix/requirements/) |

### Flavors

Built 2026-11-10 (#142): the app module has two product flavors in the `store` dimension, with the same package
`app.mauri.sukrara`, version and release key (`AndroidApplicationConventionPlugin`). What the play flavor contains is
the owner's decision of 2026-11-11 ([#142](https://github.com/mauriciabad/sukrara/issues/142#issuecomment-6784400336),
below). The website and About call them the *GitHub version* and the *Google Play version*.

| Flavor | Channel | Build | Contents |
|---|---|---|---|
| `full` (default) | GitHub releases, Obtainium (later IzzyOnDroid, F-Droid) | `tools/release/android-release.sh` (`:app:assembleFullRelease`, APK) | everything, and the updater (#188: daily check, notification, checked install) |
| `play` | Google Play | `tools/release/play-bundle.sh` (`:app:bundlePlayRelease`, app bundle) | everything except the updater |

**The owner's decision (2026-11-11) and why**

- **Exact alarms: the Play build keeps `USE_EXACT_ALARM`** (no `SCHEDULE_EXACT_ALARM` swap). The missed-reading (no
  data) alarm, the alert repeats and the escalation of an unanswered very low to the followers are user-facing alarms
  scheduled with `setExactAndAllowWhileIdle` (`AlarmPolicy`); they must ring on time while the phone dozes and the
  app is in the background. `SCHEDULE_EXACT_ALARM` isn't enough: on Android 14+ it is denied by default for new
  installs and the person (or a cleaner app) can revoke it, and then the checks fall back to inexact while-idle alarms
  that run minutes late without the person noticing. Play allows `USE_EXACT_ALARM` only where precisely timed alarms
  are the app's core, user-facing function, documented and promoted in the description
  [[G11]](https://support.google.com/googleplay/android-developer/answer/16558241): glucose alarms are Sukrara's core
  function, the listing leads with them, and Play's exact-alarm declaration says so
  ([the draft](#exact-alarm-declaration)). Precedent: Juggluco, on Play, declares `USE_EXACT_ALARM`. **Settled**:
  approved by Play with 0.14.5 (2026-11-16), no questions asked.
- **The root features ship in the Play build too**: the glucose in the status bar (root slot daemon, the LSPosed
  module in System UI: `MonitorModule`'s `SystemUiRoot`, the module's manifest entries, `META-INF/xposed`) and the
  lock-screen widget (#66, the same module). They work only after the person roots their phone, installs LSPosed and
  enables Sukrara's module for System UI: the status-bar value is off by default and also needs root granted to
  Sukrara; the lock-screen widget's setting is on by default (as in the PoC) but shows nothing, and sends nothing to
  System UI, until that module runs. They change only Sukrara's own icons, text and widget in System UI. The listing
  names the user-facing feature briefly and honestly (*glucose in the status bar on supported phones, with advanced
  setup*), not the means; every Play declaration and reviewer question is answered truthfully (root and LSPosed are
  named whenever Play asks how a feature works). Device and Network Abuse ("interfere with … the user's device …
  including … other apps" [[G13]](https://support.google.com/googleplay/android-developer/answer/16559646)) doesn't
  apply: it runs only with the person's explicit setup and consent and touches nothing but Sukrara's own status-bar
  items and its lock-screen widget. **Settled**: approved by Play with 0.14.5 (2026-11-16), no questions asked; they're part of every
  build from now on, new root features included, described the same way.
- **Android Auto** uses Compact in the Play build. The GitHub build also offers Full area. See [production review](android-auto-review.md).
- **No updater in the Play build**: an app from Play may not update itself, or send people to updates, other than
  through Play [[G13]](https://support.google.com/googleplay/android-developer/answer/16559646). The updater is its own
  module, `:update`, a dependency of the `full` flavor only (#188): the Play build has no update check, notification,
  download, worker, receiver or `REQUEST_INSTALL_PACKAGES` (`allow.json` `play_permissions` removes it), and
  `Store.updates()` returns null, so About has no update rows (`ManifestTest`; `verify-apk.sh --play`: no
  `app.mauri.sukrara.update` class in the mapping, no updater in the manifest, no `api.github.com` in the dex).
- **About says which version it is** (*0.12.0 · Google Play version* / *GitHub version*) and links to the website's
  [Versions](https://sukrara.mauri.app/android/#versions) (`website/src/content/docs/android.mdx`: same app and key; who updates
  each; where to get each; anything a store version leaves out, today only the updater). No disabled rows and no
  "install elsewhere to unlock" prompts in the Play build (Device and Network Abuse: no means to reach a non-compliant
  APK).
- **The flavors differ only in the updater** (`Store`): root and exact alarms are the same in both.

Not in either release build, so there is nothing to leave out: `DUMP` (only the debug build's `DebugReceiver` declares
it), `QUERY_ALL_PACKAGES` (the queries are listed one by one in `allow.json`). `REQUEST_INSTALL_PACKAGES` is in the
GitHub build only (the updater installs its checked update with PackageInstaller).

The bundle has no language splits (`bundle.language.enableSplit = false`): Sukrara has its own language setting, and a
split that Play didn't install would leave that choice without strings. arm64 only, like the APK.

**Checks.** `ManifestTest` also reads the play flavor's merged manifest: its permissions are `allow.json`'s with
`play_permissions` applied (excludes the Android Auto surface and navigation permissions), `USE_EXACT_ALARM` and no `SCHEDULE_EXACT_ALARM`, the System UI module's
provider, hello receiver and permission, and the same components as the GitHub build but the updater's receiver. `tools/release/play-bundle.sh`
builds the bundle signed with the release key (password from the Keychain, `--no-daemon`) and checks it: signer =
`android-cert.sha256`, base module only, arm64 only, the Libre 3 core, the R8 mapping in `BUNDLE-METADATA` (Play
deobfuscates crash reports with it), `META-INF/xposed` inside. Then `bundletool validate` and `verify-apk.sh --play` on
bundletool's universal APK when bundletool is there (`$BUNDLETOOL` = the `bundletool-all` jar from its GitHub releases,
or `bundletool` on PATH); without it, `verify-apk.sh --play` on the play APK that Gradle builds from the same R8
output. `verify-apk.sh` checks the System UI module in both builds (`META-INF/xposed`, its manifest entries, every
LSPosed hook class keeps `intercept`) and, with `--play`, no updater (no `app.mauri.sukrara.update` class in the
mapping, no updater receiver or `REQUEST_INSTALL_PACKAGES` in the manifest, no `api.github.com` in the dex); without
it, that the GitHub build has the updater's receiver. It copies `Sukrara-<version>-play.aab` to `apps/android/app/build/dist/` and archives
the mapping in `~/.android/sukrara-mappings/<version>-play-mapping.txt.gz`. CI's `android-play` job runs it with
`--unsigned` (no key, no Juggluco checkout: every check except the signer and the Libre 3 core).

**Uploading** isn't scripted yet: the first upload to internal testing is the owner's ([the order in Play
Console](#google-play-what-the-owner-does-in-play-console-in-order)). A script for later releases can use the service
account (`~/.android/sukrara-play.json`, testing tracks only) with the Android Publisher API (`edits.insert` →
`edits.bundles.upload` → `edits.tracks.update` → `edits.commit`).

Same package and key means a user can switch versions without reinstalling and keeps their data; whichever store has
the newer version code offers it. **Decision: same package** (not `app.mauri.sukrara.full`: two registrations and a
confusing choice).

### Google Play: Data safety, Health apps and permission declarations (drafts)

Derived from the code on 2026-11-10 for the play build (the facts are the privacy page's, `website/src/content/docs/privacy.md`); only the
owner submits them, in Play Console › App content. Play's rules used here [[G14]](https://support.google.com/googleplay/android-developer/answer/10787469): data the app sends off the
device is *collected* (Sukrara has no server, so everything below goes to services the person signs in to); data that
is end-to-end encrypted, so no one in between can read it, doesn't need to be disclosed; a transfer the person starts
to a service they chose isn't *sharing*; data that never leaves the device isn't collected.

**Submitted 2026-11-13 as *No data collected*; the microphone reopens it: [below](#the-microphone-data-safety-changes-2026-12-26-nothing-sent).**
**State (2026-11-11): Data safety is a draft, not submitted, and open.** Saved on page 2: collects or shares data
*Yes*; encrypted in transit *Yes*; *My app does not allow users to create an account*; *Can users login to your app
with accounts created outside of the app?* *No* (the owner's answer); deletion request *Yes*, URL
https://sukrara.mauri.app/privacy. The owner disputes the premise below and will revisit it in depth; judgement call
(1) was not applied. The recommendation (2026-11-11) is *No*, with the table below as the fallback:
[Privacy answers for both stores](#privacy-answers-for-both-stores-drafts-2026-11-11). The two readings:

- **Nothing is collected** (the owner): Sukrara has no server and the developer receives nothing; the follower name is
  an alias; the LibreView e-mail is only a sign-in. The uploads go to services the person signs in to and turns on.
- **The opt-in uploads are collected** (the draft below): Play counts data sent off the device as collected even when
  it goes to a third-party service the person chose, so Health info, e-mail, name and IDs are listed as optional.

Data safety must be submitted before any review (*Send changes for review*).

**Data safety › Data collection and security**

| Question | Answer | Why |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | The opt-in uploads (LibreView, Tidepool, Nightscout) send health data off the phone |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | Every connection is https / wss, platform CAs only (`network_security_config.xml`: cleartext only to 127.0.0.1); Nightscout takes only `https://` sites. The opt-in *Nightscout API › Also on this Wi-Fi* serves plain http to the person's own devices on their network: the phone serving its owner, not collection (say so if Play asks) |
| Do you provide a way for users to request that their data is deleted? | **Yes** | Everything is on the phone (uninstall or *Clear storage*; deleting a treatment also deletes it upstream); uploaded data is deleted in the person's own LibreView / Tidepool / Nightscout account; the developer holds nothing. The privacy policy explains it |
| Account creation | **My app does not allow users to create an account** | No account with the developer; the sharing identity is a key pair made on the phone; LibreView and Tidepool are sign-ins to existing accounts. So no account-deletion URL |

**Data types** (everything not listed: not collected, not shared)

| Category › type | Collected | Shared | Optional | Ephemeral | Purposes | What and where |
|---|---|---|---|---|---|---|
| Health and fitness › Health info | Yes | No | Yes | No | App functionality | Glucose readings, insulin, carbs, treatment notes, sensor starts / changes: LibreView, Tidepool, Nightscout, each only after the person turns it on and signs in |
| Personal info › Email address | Yes | No | Yes | No | App functionality, Account management | LibreView and Tidepool sign-in (also LibreView's sign-in for a new Libre 3 sensor) |
| Personal info › Name | Yes | No | Yes | No | App functionality | The LibreView upload resends the account's own first and last name (which came from LibreView) |
| Personal info › Other info | Yes | No | Yes | No | App functionality | The LibreView upload resends the account's date of birth (which came from LibreView) |
| Personal info › User IDs | Yes | No | Yes | No | App functionality, Account management | The LibreView account and receiver ID, the Tidepool user ID, in those services' requests |
| Device or other IDs | Yes | No | Yes | No | App functionality | A random ID per install (LibreView device ID, Tidepool / Nightscout device name) and the sensor's serial number (LibreView, Nightscout) |
| App info and performance › Diagnostics | Yes | No | Yes | No | App functionality | The phone's battery level and charging state in Nightscout's device status (Nightscout upload only) |

Not collected, and why: sharing with followers (NIP-44 end-to-end encrypted to the followers' keys, relays can't read
it; the profile name and picture travel the same way); Bluetooth sharing (the same encrypted events; *Pair nearby*
shows the wearer's name and an invite code to nearby phones for up to 10 minutes, phone to phone, never to the
developer or a service); Health Connect (written on the device); the calendar event (written to a calendar on the
device; an account calendar the person picks is synced by that account, not by Sukrara); broadcasts and the local
xDrip+ / Nightscout servers (to apps and devices the person picks); the camera (QR codes decoded on the device); the
export file and the password-manager backup (the person's own transfers). No location, contacts, messages, photos,
audio, files, app activity, web history, financial info, advertising ID, analytics or crash logs.

*Judgement calls for the owner*: (1) To not rely on the user-initiated exemption, mark Health info, Email address,
Name, Other info, User IDs and Device or other IDs as **Shared** too (purpose App functionality): the listing only gets
more cautious. (2) A follower's opt-in *Upload the person you follow* sends the wearer's readings to the Tidepool
account the follower signs in to; it is the follower's own transfer of what they received, covered by the Health info
row.

**Security practices**: data encrypted in transit: yes. Independent security review: no. Play Families Policy: no
(not a children's app).

**Health apps declaration** (App content › Health apps; saved 2026-11-11, Play: no regional requirements apply):
**Diseases and conditions management** (diabetes: glucose display, alerts, insulin and carbs log). Not *Medical device apps*: Sukrara isn't cleared or certified as a medical
device and the listing says so. The description carries the statement Play asks for ("Sukrara is not a medical device
and does not diagnose, treat, cure, or prevent any medical condition"), the reminder to ask a healthcare professional,
the hardware it needs (a FreeStyle Libre 3 / 3 Plus, NFC and Bluetooth, or an invite to follow someone) and the
Abbott disclaimer ("FreeStyle Libre and LibreView are trademarks of Abbott. Sukrara is not affiliated with or endorsed
by Abbott.") [[G10]](https://support.google.com/googleplay/android-developer/answer/16679511): see the
[store listing](#google-play-store-listing-drafts-en--es). Privacy policy URL: https://sukrara.mauri.app/privacy (in the
app: Settings › About › *Privacy policy*).

**Health Connect** (App content, after the upload): `WRITE_BLOOD_GLUCOSE` only. Purpose: "Writes the glucose
readings of the person's own sensor to Health Connect, once a minute, so other health apps they choose can use them.
Off until the person turns it on in Share with apps. Sukrara reads nothing from Health Connect." The rationale screen
is the app's `HealthPermissionsRationale` alias of MainActivity.

**Permission declarations that appear after the first upload** (each in English). State on 2026-11-11: full-screen
intent and exact alarms saved; the foreground service not saved (needs the video,
[#185](https://github.com/mauriciabad/sukrara/issues/185)); Health Connect hasn't appeared (neither *Need attention*
nor *Actioned*): watch for it.

| Declaration | Answer |
|---|---|
| Foreground service, type `connectedDevice` | **Not saved.** The form offers *Continuous data transfer to an external device* (video only) or *Other* (video + description); the drafted task *Connected device (Bluetooth)* doesn't exist. Both need the video link (#185). For *Other*, the description: "Sukrara monitors the person's glucose sensor (CGM), or the phone of the person they follow. The foreground service keeps the Bluetooth connection to the sensor (or the connection to the wearer's phone) so each reading and every low or high glucose alarm arrives within a minute while the app is closed. It starts when a sensor is paired or someone is followed, shows the current glucose in its notification the whole time, and stops when the sensor is forgotten or following stops." With the first release after 0.26.1 add (#372; **not sent**, the owner enters it): "When Android doesn't play an alert, for example while the phone is connected to a car or in a call, the app sounds it itself as an alarm for up to 10 seconds." User impact if deferred or stopped: "Readings stop and low glucose alarms, including the very low alarm, don't ring: the person can miss a dangerous low." |
| Full-screen intent (`USE_FULL_SCREEN_INTENT`) | **Since 2026-12-23: *Other***, which has no pre-grant question (the person allows it); in review with 0.26.0. Until then (saved 2026-11-11): core functionality *Alarm clock*, pre-grant at install *Yes*; the form has no text or video field. If Play asks: "Sukrara is a glucose alarm app. The very low glucose alarm, and any alert the person sets to ring like an alarm, is posted with a full-screen intent so that, like an alarm clock, it wakes the screen and shows on the lock screen at once with its alarm sound, because a very low glucose needs immediate action. The person answers it from the lock screen (mute, remind less) or opens the app." (The text was written while the full-screen intent opened the app, behind the lock screen. Since #368 it opens the alarm's own page there: the alert, the glucose, *Treatment*, *Mute*, *Close* and *Open Sukrara*. The text stays true; if Play asks, add "It opens a page of its own with the glucose value and those answers; the rest of the app needs the unlock.") **0.20.0 rejected 2026-12-04** ("Permission use is not directly related to your app's core purpose", internal + production; 0.14.5–0.19.1 passed with the same declaration, 0.20.0 changed nothing here; 0.19.0 stayed live). **Appealed 2026-12-04** (the owner's choice; *I believe this is incorrect*, up to 7 days): glucose alarms are the core, as time-critical as an alarm clock, a very low during sleep is life-threatening; only alarm-level alerts use it (very low and extremely high by default, and kinds set to ring like an alarm), waking the screen onto the lock screen at alarm volume; the person can turn it off; the same declaration passed 0.14.5–0.19.1. **Refused the same day**, under three hours later, by e-mail only ("Re: [ticket] Appeals Confirmation"): Play doesn't count a glucose alarm as an alarm app; remove the permission, or submit a compliant update whose store description says what needs it. It was read only on 2026-12-23, and every release until then skipped Play. The console says it just in *Policy status* › *Appeals* (*Appeal reply sent*); the issue's page keeps saying *Appeal submitted*. An appeal doesn't stop changes from being sent for review. **2026-12-23, the owner's choice:** *Other*, a line in the description (below) and 0.26.0 on internal + production, sent for review. No code: setup and the alert checklist already ask for *Full-screen alerts*, and without it the alarm still rings as a heads-up. If that is refused too: remove the permission from the `play` flavor only (its manifest, and the checklist's row there), never a third try with it (repeated rejections can suspend the app) |
| Exact alarms (`USE_EXACT_ALARM`) | **Saved 2026-11-11**: core functionality *Alarm clock*; no text field. [The exact-alarm text](#exact-alarm-declaration) below is what to answer if Play asks. **It carries the sound too on Android 17** (#372): an app may sound from the background only through a foreground service, and one that started without the person (after a restart) only with this permission and `USAGE_ALARM` ([background audio](https://developer.android.com/about/versions/17/changes/bg-audio)). Whoever drops it from the Play build silences the alerts that Sukrara plays itself there |

#### Exact alarm declaration

Where: Play Console › App content › the exact alarm permission declaration (it appears once a bundle with
`USE_EXACT_ALARM` is uploaded). Saved 2026-11-11 as core functionality **Alarm clock**; the form has no text field,
so this text (English) wasn't entered and is only what to answer if Play asks:

> Sukrara is a glucose alarm app for people with diabetes who wear a continuous glucose monitor. Its core, user-facing
> function is alarms: it rings when glucose goes too low or too high, changes fast, or stops arriving from the sensor
> (the missed-reading alarm), repeats the alarm while glucose stays out of range, and alerts the people the user chose
> when a very low alarm goes unanswered. These alarms are scheduled with setExactAndAllowWhileIdle because they must
> ring on time while the phone is idle and the app is in the background: a late low glucose alarm can be dangerous.
> When Android doesn't play an alarm's sound, the app plays it itself as an alarm for up to 10 seconds.
> The same alarm wakes the phone to fetch the newest glucose the alarms depend on, when it comes from an online service.
> SCHEDULE_EXACT_ALARM is not enough: on Android 14 and later it is denied by default for new installs and can be
> revoked by the user or another app, and the alarms would then fire late without the user noticing. The alarms are
> the first thing the store listing describes, and every alert can be tried in Settings › Alerts › an alert › Send a
> test alert.

Precedent if Play asks: Juggluco, a CGM app on Play, declares `USE_EXACT_ALARM` for the same alarms. Play approved it
with 0.14.5 without asking.

**If Play ever asks about root, LSPosed or the status bar** (it didn't for 0.14.5; a reviewer question, or *App
access* / Device and Network Abuse): answer truthfully, in English:

> Glucose in the status bar is an optional, advanced feature, off by default. It works only on a phone the user has
> rooted themselves, with the LSPosed framework installed and Sukrara's module enabled for System UI by the user, and
> after the user grants Sukrara root when they turn the feature on. It shows the user's own glucose value as status-bar
> icons or text; it doesn't change, read or interfere with any other app, and it sends nothing anywhere. Without root
> the rest of the app works the same, and Settings › Status bar explains what the feature needs.

Not a form, but a policy to keep in mind: `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (the alert checklist's *No battery
restrictions*, which opens Android's own dialog). Play allows it where the core function breaks under Doze; an alerting
glucose monitor is that case.

#### The microphone: Data safety changes (2026-12-26, nothing sent)

For the first version with the treatment form's microphone ([FEATURES.md](FEATURES.md#say-a-treatment-android)). Today's answer is *No data collected* (submitted 2026-11-13). Google's pages, read 2026-12-26:

- "Collect" is "transmitting data from your app off a user's device"; data "only processed locally on the user's device" isn't
  [[G14]](https://support.google.com/googleplay/android-developer/answer/10787469). So ***On this phone* changes nothing**.
- A voice is *Audio files › Voice or sound recordings* ("a user's voice such as a voicemail or a sound recording", G14), and Google's page for developers takes the permission `RECORD_AUDIO` as a sign
  of it ([declare your app's data use](https://developer.android.com/privacy-and-security/declare-data-use)).
- **No page says who answers for the phone's own speech service.** It's another app, chosen by the person or the phone's maker, that takes the sound from the microphone when Sukrara asks; Sukrara never has
  the sound. But it leaves the phone because of Sukrara, and handing data to another app on the phone counts as *sharing* too (G14).
- It isn't *sharing* when the person starts it and expects it, or after a clear notice in the app and a yes (G14). The form's options are both.
- *Ephemeral* data ("only stored in memory and retained for no longer than necessary") must be in the form and isn't shown on the listing (G14). What Google keeps isn't ours to promise.

**Question for the owner:** does the listing go on saying *No data collected*?

| | Answer | For and against |
|---|---|---|
| **Recommended** | ***Yes***, with one type: *Audio files › Voice or sound recordings*. Collected *yes* · shared *no* · processed ephemerally *no* · *users can choose* · purpose *App functionality* | True as anybody would read it, and the privacy policy says the same. Saying too much costs nothing; too little can get the update refused. The listing loses *No data collected* |
| Other | *No* stays | The sound goes from another app, which the person chose. Google's text doesn't say that this is enough |

With *Yes* the form also asks what it skips today: encrypted in transit *Yes* (Google's service sends it, not Sukrara; how wasn't checked), a way to ask for deletion *Yes* (the privacy policy: Sukrara and its developer keep no sound;
at Google it's the person's account), no account creation. LibreView, Tidepool and the rest stay out, for the reasons in
[Privacy answers for both stores](#privacy-answers-for-both-stores-drafts-2026-11-11); a reviewer may ask about them once the answer is *Yes*.

**When:** before that version goes to production, with the privacy policy already on the website.

**Nothing else to send**, as far as these pages say:

- *Permissions declaration*: Google names SMS and the call log as examples of what needs one ([help](https://support.google.com/googleplay/android-developer/answer/9214102)); its policy on sensitive permissions doesn't mention the microphone
  [[G11]](https://support.google.com/googleplay/android-developer/answer/16558241). If the console asks after the upload: "The person taps the microphone in the treatment form and says the insulin or carbs they took; the form fills in and they press Save. It listens only after that tap, with the form in front, and stops by itself."
- *Foreground service*: no `microphone` type. It never listens in the background.
- *Prominent disclosure*: due when people wouldn't expect the use; then in the app, right before Android's question, saying what is used and who gets it, and with a tap as the yes
  ([User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311)). The options do that: *The sound of your voice is sent to Google, which turns it into words*, then *Speak*. Keep them before the permission.
- *Health apps*, content rating, target audience: as they are. The manifest says that a microphone isn't required, so no device drops out.
- *Store text*: nothing in it becomes untrue. A line under *Log effortlessly* is optional, once Play serves that version: "- Or say it: the form fills in and you press Save." / "- O dilo: el formulario se rellena y tú
  pulsas Guardar." es-ES has room; en-US must first lose characters.

### Google Play: store listing (drafts, en + es)

For Play Console › Grow users › Store presence › Main store listing (default language **English (United States) –
en-US**) and a translation **Spanish (Spain) – es-ES** (*Manage translations › Add your own translations*). Play's
limits: app name 30 characters, short description 80, full description 4000; no emoji, no "best" / "#1", no
testimonials or calls to action about ratings. The listing names the alarms in its opening paragraph and gives them
a section of their own because Play requires the core function behind `USE_EXACT_ALARM` to be documented and promoted
in the description [[G11]](https://support.google.com/googleplay/android-developer/answer/16558241) (the declaration
above says they are the first thing it describes; since 2026-11-12 they are the opening paragraph's second sentence).
It names the status bar feature briefly as a user-facing feature and never the means (no "root" / "LSPosed"); the
declarations above say how it works. No dosing language (no *Take insulin*): Sukrara isn't a dosing aid.

**State (2026-11-12)**: everything below is filled in for en-US and es-ES (name, short and full description, icon,
feature graphic, the 8 phone screenshots per language in order) and saved. On 2026-11-12 the
owner rewrote the short and full description in their own voice (with the DIY disclaimer); the texts below are that
version with its spelling and grammar fixed, and its es-ES translation, both entered and saved the same day. The
Review step's **AI asset declaration** (*Don't label assets* / *Label assets as created or edited using AI*) is
answered *Don't label assets*: no AI-generated content (the owner, 2026-11-12).

| Field | en-US | es-ES |
|---|---|---|
| App name (≤ 30) | `Sukrara: glucose & alerts` (25) | `Sukrara: glucosa y alertas` (26) |
| Short description (≤ 80) | `Your glucose and insulin pump in the status bar and widgets. Discreet alarms` (76) | `Tu glucosa y tu bomba de insulina en la barra de estado y widgets. Con alarmas` (78) |
| App icon | `assets/brand/sukrara/android/play-store-512.png` (512 × 512, the Android launcher icon's art, cropped to what launchers show). Live since 2026-11-16 (replacing the earlier render with the glyph at 2/3 size, #210; AI declaration *Don't label assets*) | the same (es-ES has no icon of its own: it uses the default listing's) |
| Feature graphic | `~/Pictures/sukrara-play/feature-graphic.png` (1024 × 500, no alpha: the wordmark beside a synthetic glucose card), source [`assets/brand/sukrara/play/feature-graphic.html`](../assets/brand/sukrara/play/README.md) | the same (its only word is the name) |
| Phone screenshots | `~/Pictures/sukrara-play/en/` (1080 × 1920, synthetic data; [Reviewer access](#google-play-reviewer-access-app-access) says how they were made) | `~/Pictures/sukrara-play/es/` |
| Category / tags | Medical (set); tags: *Diabetes*, *Health* (whatever Play offers closest) | the same |
| Contact | `support-googleplay@a.mauri.app`, https://sukrara.mauri.app (set) | the same |

**Full description, en-US** (3969 characters):

```text
Sukrara shows your continuous glucose monitor (CGM) readings live on your phone, at a glance, with your insulin pump beside them: in the status bar, home screen widgets, lock screen and notifications, so you rarely need to open the app. It has all the alarms you'd expect, with minimal alarm fatigue thanks to smart features and discreet sound packs. Share your glucose with friends and family, or yourself, on Android, Mac and Windows. It's compatible with the DIY diabetes ecosystem (xDrip+, Nightscout...). And it has advanced glucose charts that are beautiful and easy to understand.

Important disclaimer
I made Sukrara for myself and share it with everybody. I use it every day, at my own risk, and it works fine, but I can't guarantee it. Anyone else who uses it does so at their own risk too. The apps are still in development: all the core features are there, but many more improvements and cool features are coming.

Interconnectivity
- Send to LibreView, Tidepool, Nightscout and Health Connect.
- Can act as an xDrip+ or Nightscout API, and broadcast glucose to apps like AAPS.
- Companion apps via Bluetooth when nearby, or Nostr (internet) when far away.
- Can read glucose data from Juggluco.
- Everything stays on your phone by default.

Insulin pumps
Sukrara shows your pump's active insulin and what it's doing. It only reads the pump, it never controls it.
- MiniMed 780G, through CareLink. The only one tried with a real pump so far.
- Any pump AAPS runs on the same phone, or AAPS, Loop or Trio send to your Nightscout site.
- Omnipod 5, from its app on the same phone. Not yet tried with a real one.
- History only: Tandem t:slim X2 and Mobi.
- How to connect each one: sukrara.mauri.app/pumps

Alarms and notifications
- Highly customizable alarms.
- Each alert type has its own sound and vibration.
- Sounds are discreet, with a different intensity for each alert type.
- Pick your favorite sound pack or make your own.
- Minimal alert fatigue: alerts go quiet when you've already acted.
- Optionally, alarms can ring loud, even in Do Not Disturb.
- Unacknowledged very lows can alert the people who follow you.

Log effortlessly
- Supports smart insulin pens:
   - NovoPen Echo® Plus.
   - Tells priming apart from injections.
- Quick log pop-up by tapping the widget, the notification or the Quick Settings tile.

Glucose always at a glance
- In the status bar: chip or icon.
- Anywhere in the status bar with advanced setup.
- Home screen widget. You never need to open the app.
- Lock screen widget with advanced setup. No need to unlock or touch the phone.
- Persistent notification with the widget.
- On your Garmin or Pebble watch, sent from your Android phone.
- In the Mac menu bar or on the Windows taskbar, with alarms.

Data analysis and reports
- Glucose report: time in ranges, avg. glucose, GMI (estimated HbA1c) and glucose variability (CV).
- Your doctor or clinic still gets your data through LibreView or Tidepool.
- Import/export your history and settings.
- Gamification: cool visual effects from 90% time in range.

Widget & glucose chart
- Glucose value and trend.
- Time in range over the last 24 h.
- 12 h glucose chart with range bands and colors.

More
- Battery optimized.
- Sensor expiry reminders.
- In English and Spanish.
- No ads, no analytics, no tracking, no account.
- Free and open source (GPL-3.0). Code on GitHub: mauriciabad/sukrara.
- Actively developed: contact me to add or change features.

Compatible CGM sensors
Abbott's FreeStyle Libre 2, 2+, 3, 3+; Dexcom G6/G7/ONE+; Accu-Chek SmartGuide; Sibionics GS1; CareSens Air; and LinX / AiDEX X. For some, you need to install Juggluco.

Legal
Sukrara is not a medical device and does not diagnose, treat, cure, or prevent any medical condition. Don't make treatment decisions based on it. Use at your own risk. All product and company names mentioned are trademarks of their respective owners. Sukrara is an independent project, not affiliated with them.
```

**Full description, es-ES** (3912 characters):

```text
Sukrara muestra en tu móvil, en directo y de un vistazo, la glucosa de tu monitor continuo (MCG) y tu bomba de insulina: en la barra de estado, widgets, pantalla de bloqueo y notificaciones, así que casi nunca abres la app. Todas las alarmas que esperarías, con mínima fatiga gracias a funciones inteligentes y sonidos discretos. Comparte tu glucosa con familia y amigos, o contigo, en Android, Mac y Windows. Compatible con el ecosistema DIY de diabetes (xDrip+, Nightscout...). Y con gráficas avanzadas, bonitas y fáciles de entender.

Aviso importante
Hice Sukrara para mí y la comparto con todos. La uso a diario bajo mi responsabilidad y funciona bien, pero no puedo garantizarlo. Quien la use, también lo hace bajo la suya. Las apps siguen en desarrollo: lo esencial ya está, pero llegarán muchas más mejoras y novedades.

Interconectividad
- Envía a LibreView, Tidepool, Nightscout y Health Connect.
- Actúa como API de xDrip+ o Nightscout y emite la glucosa a apps como AAPS.
- Apps complementarias por Bluetooth de cerca o Nostr (internet) de lejos.
- Puede leer la glucosa de Juggluco.
- Por defecto, todo se queda en tu móvil.

Bombas de insulina
Sukrara muestra la insulina activa de tu bomba y lo que está haciendo. Solo la lee, nunca la controla.
- MiniMed 780G, con CareLink. La única probada con una bomba real por ahora.
- Cualquier bomba que maneje AAPS en el mismo móvil, o que AAPS, Loop o Trio envíen a tu sitio de Nightscout.
- Omnipod 5, desde su app en el mismo móvil. Nuevo, aún sin probar con uno real.
- Solo historial: Tandem t:slim X2 y Mobi.
- Cómo conectar cada una: sukrara.mauri.app/es/pumps

Alarmas y notificaciones
- Alarmas muy personalizables.
- Cada tipo de alerta con su sonido y vibración.
- Sonidos discretos, con intensidad distinta según la alerta.
- Elige tu paquete de sonidos o crea el tuyo.
- Mínima fatiga: las alertas se callan cuando ya has actuado.
- Opcional: alarmas a todo volumen, incluso en No molestar.
- Una muy baja sin respuesta puede avisar a quienes te siguen.

Registra sin esfuerzo
- Plumas de insulina inteligentes:
   - NovoPen Echo® Plus.
   - Distingue el purgado de las inyecciones.
- Registro rápido tocando el widget, la notificación o el ajuste rápido.

Tu glucosa siempre a la vista
- En la barra de estado: chip o icono.
- En cualquier sitio de la barra de estado, con configuración avanzada.
- Widget de pantalla de inicio. Nunca tienes que abrir la app.
- Widget de pantalla de bloqueo, con configuración avanzada. Sin desbloquear ni tocar el móvil.
- Notificación permanente con el widget.
- En tu reloj Garmin o Pebble, desde tu móvil Android.
- En la barra de menús del Mac o en la barra de tareas de Windows, con alarmas.

Análisis e informes
- Informe: tiempo en rangos, glucosa media, GMI (HbA1c estimada) y variabilidad (CV).
- Tu médico o clínica aún recibe tus datos por LibreView o Tidepool.
- Importa/exporta tu historial y tus ajustes.
- Gamificación: efectos chulos desde el 90 % de tiempo en rango.

Widget y gráfica
- Valor y tendencia de la glucosa.
- Tiempo en rango de las últimas 24 h.
- Gráfica de 12 h con franjas de rango y colores.

Más
- Bajo consumo de batería.
- Recordatorios de caducidad del sensor.
- En inglés y español.
- Sin anuncios, analíticas, rastreo ni cuenta.
- Libre y de código abierto (GPL-3.0). GitHub: mauriciabad/sukrara.
- En desarrollo activo: escríbeme para añadir o cambiar funciones.

Sensores MCG compatibles
FreeStyle Libre 2, 2+, 3 y 3+ de Abbott; Dexcom G6/G7/ONE+; Accu-Chek SmartGuide; Sibionics GS1; CareSens Air; y LinX / AiDEX X. Algunos necesitan Juggluco.

Legal
Sukrara no es un producto sanitario y no diagnostica, trata, cura ni previene ninguna enfermedad. No tomes decisiones de tratamiento basándote en ella. Úsala bajo tu responsabilidad. Los nombres de productos y empresas son marcas de sus propietarios. Sukrara es un proyecto independiente, sin relación con ellos.
```

**Draft update (#451).** Both descriptions include Windows and Pebble. Send these changes only when the Play
build available to users supports the watches named above (Pebble from 0.29.1). The release tool sends release
notes separately. It does not update the main listing. After publishing, check both descriptions in the store.
The `platforms` check covers the drafts, not the live listing.

**Not in Play Console yet (2026-12-16, #315).** The short and the full description above, in both languages, now say
that Sukrara shows insulin pumps; Play still shows the texts saved on 2026-11-12, which don't. The app name, the
pictures and every other field stay. **When to send them:** once Play serves a version with the pump, 0.25.0 or newer
(0.26.0 is in review since 2026-12-23), never before: the listing would promise what Play's version doesn't do. Steps: *Main store listing* › en-US and es-ES › short and full description › *Save* › *Send
for review*.

**Sent 2026-12-23 with 0.26.0**, in the texts of 2026-11-12: "- Alarms can wake the screen, if you allow it." / "- Las
alarmas pueden encender la pantalla, si lo permites." after the Do Not Disturb line, which Play asks for while the app
has the full-screen permission. It took the place of the *Handles edge cases* / *Casos límite* line (4000 characters
at most). The texts above don't have it yet: add it before sending them (es-ES has room, en-US must first lose 42
characters).

#### What to send with 0.25.0 (Android) and 0.22.1 (Mac), field by field

Prepared 2026-12-16 (#329); sent so far: only what the table says. Every other field stays as it is.

| Where | Field | Languages | When |
|---|---|---|---|
| Google Play | Release notes: `apps/android/fastlane/metadata/android/<lang>/changelogs/25000.txt` (the release tool sends them with the build) | en-US, es-ES | not sent: Play went from 0.19.0 to 0.26.0, with 26000.txt (2026-12-23) |
| Google Play | Short description, full description (above) | en-US, es-ES | once Play serves 0.26.0, never before |
| Google Play | The exact-alarm text ([above](#exact-alarm-declaration)) | en | only if Play asks: the form has no text field |
| App Store | Nothing | | while 0.24.0 is in review |
| App Store | *What's New*: `apps/macos/AppStore/whats-new/<lang>/<versionCode>.txt` (the release tool sends it) | en-US, es-ES | with the version that follows 0.24.0 |
| Homebrew | `desc` in the tap's `Casks/sukrara.rb` ([Homebrew](#homebrew)) | en | once the cask installs 0.22.1 |

### Google Play: what the owner does in Play Console, in order

Prepared on 2026-11-11 (#142); entered the same day by an agent with the owner deciding on screen, except the bundle,
which the owner uploaded by hand. The bundle: `apps/android/app/build/dist/Sukrara-<version>-play.aab` from
`tools/release/play-bundle.sh` (signed with the release key = Play's upload key; mapping inside), built from a commit
on `main`. From the next release on, `tools/release/release.py` uploads it to internal testing through the API
([One-command release](#one-command-release-187)).

Done 2026-11-11: App access (*No, no part of the app is restricted*), Target audience (13–15, 16–17, 18 and over),
Privacy policy, Health apps, the store listing en-US + es-ES (draft), internal testing (release 0.13.0, versionCode
13000, *Available to internal testers*, not reviewed; opt-in link
https://play.google.com/apps/internaltest/4700763397995090600), the full-screen intent and exact alarm declarations.
Done 2026-11-12: the store listing's new text (en-US + es-ES), its AI asset declaration (*Don't label assets*), saved.

Done 2026-11-13: all of 1–4 below; the release went to **production**, not open testing (see the account section).

Approved and live (2026-11-16, [the account section](#google-play-the-account-and-app-as-set-up-2026-11-10)); the fixed
listing icon (#210) live since 2026-11-16. Item 6 passed (below); the website's Android page tells GitHub users
how to switch.

The steps, as they were:

1. **App content › Data safety**: settle the open premise. The definitions, flow by flow, and the recommended *No*
   (with this draft as the fallback) are in
   [Privacy answers for both stores](#privacy-answers-for-both-stores-drafts-2026-11-11). Then *Submit*. It's required
   before any review.
2. **The video** ([#185](https://github.com/mauriciabad/sukrara/issues/185), recorded on the owner's phone), uploaded
   to YouTube as *Unlisted* (check it plays signed out); then **App content › Foreground service permissions**
   (`connectedDevice`): *Continuous data transfer to an external device* or *Other* with
   [the description](#google-play-data-safety-health-apps-and-permission-declarations-drafts), and the link. Save.
3. **Health Connect** declaration, if it appears: [the text above](#google-play-data-safety-health-apps-and-permission-declarations-drafts).
4. **Publishing overview**: *Send changes for review*. Answer any question from Play truthfully (root and LSPosed: the
   text above).
6. Install from the internal-testing link on a **spare** phone or emulator first (on the owner's daily phone it would
   replace the GitHub version: same package and key, the data stays), check Settings › About says *Google Play
   version*. **Done 2026-11-16** on the `medium_phone` emulator (Android 16, Play Store, the owner's account), with
   the GitHub release APKs against Play's 0.14.5:
   - GitHub 0.14.4 installed from the browser (installer Chrome): the listing says *The app installed on your device
     didn't come from Google Play. You can update the app from the original source or from Google Play.* with
     **Update from Play**, then *Update this app from Play?* (*…will be added to your Play library…*). It updates in
     place: installer `com.android.vending`, Play's splits, `firstInstallTime` kept; About *0.14.5 · Google Play
     version*, no updater (no `REQUEST_INSTALL_PACKAGES`), setup without *Keep Sukrara up to date*.
   - GitHub 0.14.4 installed by Sukrara's own updater (installer `app.mauri.sukrara`; the updater doesn't claim update
     ownership): plain **Update**, same result (this account already had Sukrara in its library from the first case).
   - GitHub **0.14.5** (the same version as Play): only **Open**. Nothing to switch to until the next version; then it
     is the first case. Not tested: Obtainium installs, and Play → GitHub on a real phone (adb skips the prompts).
   Open testing as a beta: dropped, no Play beta track: every release goes straight to production (the owner, 2026-11-16).

## Garmin

Sukrara's Connect IQ apps (its watch faces, Sukrara Aura so far; Sukrara, the watch app; Sukrara data field; docs/47)
go to the **Connect IQ Store**, each its own listing:

- Garmin developer account (18+, accurate registration info), **no fee** for free apps; paid apps go through the
  Merchant Service with an annual fee [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html).
- Upload the `.iq` from *Monkey C: Export Project* with every supported device in the manifest; Garmin reviews it
  before it appears in the store and notifies on approval; it can refuse or remove apps at its discretion [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html)[[C2]](https://developer.garmin.com/connect-iq/submit-an-app/).
- **Privacy policy required** if the app collects data; no keeping user data longer than needed [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html).
- **Medical**: comply with FDA and other laws, and **must not seek regulatory permissions or make determinations that
  could make Garmin's products regulated** [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html) — so the listing must be a display/convenience app with a "not a
  medical device" statement, never "alarm" or "diagnosis" claims. Precedent: CGM watch faces fed by
  xDrip/Juggluco servers are in the store (investigation 08; Kerfstok, CGM+).
- No Garmin marks in the app's marketing without consent [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html). The `Communications` permission (web requests to the
  phone's local server) is shown on the store page.
- Effort: small once the app exists (screenshots for 2–3 device sizes, description, privacy link).
- **Approved: live on the store** (the owner, 2026-11-24): all three apps, Sukrara Aura, Sukrara (the watch app)
  and the Sukrara data field, version 0.17.0, submitted 2026-11-23, so about a day of review. Links in
  [the listings](#connect-iq-store-the-listings), the README and the website. Left for the owner: step 4 of
  [the owner's steps](#connect-iq-store-the-owners-steps) (delete a beta app from the dashboard if one was ever
  uploaded, remove sideloaded copies from the watch).

### Connect IQ: CI and publishing (2026-11-16; every app 2026-11-23)

The owner: "Would be nice if we configure the ci as well as automatic deployments/publishing (or at least leave it
ready to complete later)". Built: Checks' `garmin` job and release.py's Garmin path; the setup and the owner's steps
are in [DEVELOPMENT.md › Garmin face on CI](DEVELOPMENT.md#garmin-face-on-ci) and [› Release](DEVELOPMENT.md#release).

**What CI needs.** The SDK is a public download listed in `sdks.json` [[C3]](https://developer.garmin.com/downloads/connect-iq/sdks/sdks.json); `monkeyc` is Java. The
device files (`compiler.json` & co., without which `monkeyc -d <device>` can't build) and the simulator's fonts come
only through the SDK Manager with a Garmin sign-in; the SDK Manager has no CLI, and a Garmin forum thread still
complains that CI ends up needing the developer's credentials [[C4]](https://forums.garmin.com/developer/connect-iq/f/discussion/303170/connectiq-docker-image-and-github-action). The Linux simulator (9.3.0) links
WebKitGTK 4.0 (`libwebkit2gtk-4.0.so.37`, read from the binary), which Ubuntu ships up to 22.04, and runs headless
under Xvfb [[C5]](https://github.com/matco/connectiq-tester); `monkeydo` needs a running simulator and its exit code doesn't say whether the tests passed
(the last line says `PASSED` / `FAILED`) [[C5]](https://github.com/matco/connectiq-tester)[[C6]](https://nettek.ca/blog/monkeyc-and-monkeydo-garmin-linux/). Screenshots of the simulator are scriptable on
macOS and Windows by window grabs (ciqkit, not on Linux yet) [[C7]](https://github.com/JohannesHoh/ciqkit) or in a container under Xvfb by a GTK hook
(rules_ciq) [[C8]](https://github.com/semolina-solutions/rules_ciq).

**How the device files reach CI** (blast radius = what a leak of the credential gives away):

| Option | Blast radius | Reliability, upkeep | Verdict |
|---|---|---|---|
| The owner's Garmin account, password as a secret | Everything: the watch, health and dive data, the store's developer identity (the agreement forbids sharing its login, II.a.1 [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html)) | Breaks with two-step verification, which the CLI can't answer [[C9]](https://github.com/dnullproject/ues-widget/issues/14) | No |
| **A Garmin account only for CI** (no watch, no data, no 2-step), password as secrets, signed in by [`connect-iq-sdk-manager-cli`](https://github.com/lindell/connect-iq-sdk-manager-cli) | An empty account that can download SDK files | Never expires; used only on a cache miss; breaks if Garmin blocks scripted sign-ins (Cloudflare blocked Garmin Connect libraries' sign-ins from March 2026 [[C10]](https://github.com/matin/garth/discussions/222)[[C11]](https://github.com/cyberjunky/python-garminconnect/issues/337)) | **Chosen** (others: [[C12]](https://github.com/stefiix92/coachd/pull/31)[[C13]](https://github.com/BartSte/garmin-connect-iq)) |
| The same account's token from a browser sign-in (`token.json`, OAuth client `CIQ_SDK_MANAGER`) | That account's SDK Manager token; no password stored | Refresh lifetime undocumented; a refreshed token can't be written back to the secret, so it is replaced by hand when it expires [[C14]](https://github.com/EnO33/foulee/issues/466) | Fallback (`GARMIN_CI_TOKEN`) when sign-ins are blocked |
| A public image with Garmin's device files (connectiq-tester-resources) | None of ours | Redistributes Garmin's Program Materials, which the agreement forbids (I.b) [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html)[[C7]](https://github.com/JohannesHoh/ciqkit); a third party's image | No |
| A self-hosted runner on the release Mac (files already there) | The owner's Mac runs this public repo's workflow code | GitHub advises against self-hosted runners for public repositories [[C22]](https://docs.github.com/en/actions/security-for-github-actions/security-guides/security-hardening-for-github-actions#hardening-for-self-hosted-runners) | No |

The CLI (Apache-2.0, v0.8.4, 2026-02) is pinned by version and sha256; its sign-in is a form post to
`sso.garmin.com` with `clientId=ConnectIqSdkManager`, then `services.garmin.com/api/oauth/token` (read in its source).
The agreement hash is the MD5 the SDK Manager takes of the agreement's text: pinned, so a new agreement stops the job
until someone reads it. Caching (GitHub drops entries unused for 7 days) keeps sign-ins to a new device or a long
pause.

**The developer key.** Every build is signed; the store ties an app to the key of its first upload and refuses a
version signed with another ("All app versions have to be signed with the same key pair"); Garmin keeps only the
public key, so a lost key means a new listing that existing users must move to [[C15]](https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/402228/developer-key-lost). CI therefore never gets it:
its builds only run in the simulator and use a key made for the run. The store key stays on the release Mac
(`~/.connectiq/sukrara-developer-key.der`, backup in the password manager, like the Android release key), and
`tools/release/garmin-key.sha256` pins its public SHA-256; `garmin-release.sh` refuses any other key. Projects that
release from CI keep it as a base64 or GPG-encrypted secret [[C16]](https://github.com/EnO33/foulee/issues/467)[[C17]](https://github.com/blackshadev/garmin-connectiq-release-action); Sukrara's releases already run on the
release Mac with the other keys, so a CI copy would add a place to leak it and save nothing.

**Store upload.** There is no upload API: uploads go through the developer dashboard (moved to
`apps-developer.garmin.com` [[C18]](https://forums.garmin.com/developer/connect-iq/b/news-announcements/posts/changes-to-the-connect-iq-store)), Garmin reviews each upload and the store shows it once approved [[C2]](https://developer.garmin.com/connect-iq/submit-an-app/). A
request for an upload API (May 2026) is *Acknowledged* with no answer [[C19]](https://forums.garmin.com/developer/connect-iq/i/bug-reports/connect-iq-upload-applications-updates-to-store-with-the-batch-api); others keep the last step by hand with
a checklist [[C16]](https://github.com/EnO33/foulee/issues/467)[[C20]](https://github.com/oleg-koval/connectiq-starter). Scripting the dashboard was rejected at first (the owner's full developer account in a browser robot,
two-step verification, Cloudflare, an undocumented form that changes, a stray click submitting the wrong build); the
owner asked for it on 2026-12-15 (#313), and [the upload script](#connect-iq-store-the-upload-script) answers each of
those. *Beta apps* (a separate app id, only the developer's account sees it, no review) [[C21]](https://forums.garmin.com/developer/connect-iq/f/discussion/3643/beta-testing-uploaded-app/55912) are uploaded
the same way, so they don't automate anything either; useful only to try the face's phone settings before a public
version.

**The flow.** Every pushed change: the `garmin` job builds and tests the apps and the barrel. A release
(`release.py aura garmin-app …`: each Garmin app and the barrel is its own app with its own version, released only
when it changed, docs/48): the `version` step writes the app's version into its manifest; the preconditions check
each app's listing; the gate builds, per app, the store package and a zip of every watch's sideload `.prg` with the
store key (debug code compiled out), or the SukraraFace barrel; `github` puts them on the app's own normal GitHub
release (`aura-v…`, `garmin-app-v…`, `garmin-field-v…`, `face-sdk-v…`: the zips for people who sideload, the barrel
for other faces' developers); the `garmin` step uploads each app's version with the script, and `summary` says which version the store shows. If
Garmin publishes an upload API, that step becomes a call like `play` and `appstore`.

### Connect IQ store: what it asks and checks (research 2026-11-16, 2026-11-23)

| Topic | What the store wants | Source |
|---|---|---|
| Account | A Garmin account signed in at `apps-developer.garmin.com`; the first upload asks for a unique **developer name** (shown on every app and review; the owner chose `mauri.app`, 2026-11-16). No fee for free apps; the *Merchant Account* tab is only for paid apps. The Developer License Agreement is accepted by the upload itself ("By submitting this app, you agree…") | the dashboard, [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html) |
| Upload | Step 1: the `.iq` (from `monkeyc -e`, every product in the manifest), *App Version* (≤ 20 characters, higher on every upload), the *Beta App* box. Step 2, once the file is verified: the description and images | the dashboard, [[C2]](https://developer.garmin.com/connect-iq/submit-an-app/) |
| Beta app | Its own app id in the manifest; only the developer's account sees it, never reviewed, updated as often as wanted; the public app is a separate upload with the real id and the box unticked. Install it by opening `apps.garmin.com/en-US/apps/<id>` on the phone | [[C23]](https://developer.garmin.com/connect-iq/core-topics/beta-apps/), [[C21]](https://forums.garmin.com/developer/connect-iq/f/discussion/3643/beta-testing-uploaded-app/55912), [[C24]](https://github.com/andreiyurik/garmin-russia-trains/pull/4) |
| Updates | Same key forever ("Signature check failed" otherwise), same app id ("App-id deviates"), a higher version | [[C15]](https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/402228/developer-key-lost), [[C25]](https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/443221/two-apps-stuck-in-pending-since-aug-31-replacement-upload-rejected-with-a-misleading-manifest-id-error/2059294) |
| Store icon | 500 × 500, sRGB, 10 px margin, no text, no Garmin branding; for a watch face "a preview of the watch face often works best". The guidelines (2026-11-23): "Choose a simple, solid background color" and "Do not choose black or transparent backgrounds (transparent backgrounds allow the Connect IQ background color to show)"; not enforced: many popular icons are transparent (Race Screen, Helix, Black Grid, GraVision, Futura, Google Maps, Dotscout). **Sukrara's icons are transparent and fill the 500 × 500 edge to edge, no margin: the owner's decision of 2026-11-23, over the guidelines' solid background and 10 px margin.** ≤ 300 KB (the form's *Cover Image*) | [[C26]](https://developer.garmin.com/brand-guidelines/connect-iq/), [[C27]](https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/427625/i-want-nice-things-reasonable-image-size-limitations) |
| Animated icon | The icon (the *Cover Image*) can be an **animated PNG** (APNG): the store serves it unchanged and the web store plays it (seen on Dotscout's listing, 5 frames of 2 s, 55 KB, live since 2026-10-17; its repo keeps `docs/store/store-icon-animated-500.png`, one shared 256-colour palette for the 300 KB limit). An animated GIF is turned into a still. Screenshots and heroes: no animated one seen. The Connect IQ phone app: not checked | [[C55]](https://apps.garmin.com/en-US/apps/838d7c3f-df37-4d58-80c7-28e9404f1c11), [[C56]](https://github.com/AlFontal/dotscout-garmin/blob/main/docs/store-listing.md), [[C57]](https://forums.garmin.com/developer/connect-iq/f/discussion/321980/animated-cover-image-in-app-store), [[C58]](https://forums.garmin.com/developer/connect-iq/f/discussion/5994/animated-gif-as-cover-in-the-app-store) |
| How the store shows them (measured 2026-11-23 on a 2× screen) | The listing page: each screenshot in a 216 × 180 CSS px box (a 1000 × 500 one at 216 × 108); click one and a lightbox shows it up to 890 × 612 CSS px (`object-fit: contain`), so a 2:1 one at 890 × 445, 1780 × 890 device px. The icon at 144 CSS px. The developer preview serves the uploaded files unchanged (our icon byte for byte). Popular listings: Helix 720 × 961 and 1000 × 500 JPEGs, GraVision 1500 × 844 JPEGs (114–142 KB), Running Data Field 1280 × 998 JPEGs, Wikiloc and Race Screen 500 × 500 PNGs | the store pages in Chrome |
| Hero image | 1440 × 720, one per language when it has text; the featured carousel uses it (name + tagline); ≤ 2 MB (forum) | [[C26]](https://developer.garmin.com/brand-guidelines/connect-iq/), [[C28]](https://forums.garmin.com/developer/connect-iq/b/news-announcements/posts/we-want-you-to-feel-seen), [[C27]](https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/427625/i-want-nice-things-reasonable-image-size-limitations) |
| Screenshots | **At most 5 per app** (the upload form, 2026-11-23); no documented size; ≤ 150 KB each (forum). **One set for every language**: the store's app record holds `screenshotFileIds` once and a `heroImageFileId` per locale (a listing in 28 languages has one set of 5), so words in a screenshot are English. The web store shows them 180 px high in their own aspect (500 × 500 and 1000 × 500 are common; a 2022 thread saw non-square ones squashed, no longer so) | [[C27]](https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/427625/i-want-nice-things-reasonable-image-size-limitations), [[C29]](https://github.com/EnO33/foulee/issues/468), [[C41]](https://apps.garmin.com/en-US/apps/7444d838-74cd-4fef-af80-d82c2e306f9e), [[C42]](https://forums.garmin.com/developer/connect-iq/f/discussion/289275/how-to-take-screenshots-with-watch-frame-for-the-store) |
| What screenshots show (2026-11-23) | Nearly every popular listing shows the screen **in a watch**, mostly Garmin's own product renders (bezel with GARMIN, which Sukrara may not use): komoot, Wikiloc, Race Screen, Dozen Run, Helix, GraVision, Black Grid, Futura; the forum asks for screenshots "with the watch frame" and tools exist only for that. Popular faces add **a picture with every part named** (the watch in the middle, names left and right with lines: Helix, GraVision, Black Grid, Running Data Field) and a row of variants; CGM listings mix bare captures, named parts (AndroidAPS) and lifestyle photos | [[C42]](https://forums.garmin.com/developer/connect-iq/f/discussion/289275/how-to-take-screenshots-with-watch-frame-for-the-store), [[C43]](https://apps.garmin.com/en-US/apps/42c7615d-5dc8-46e0-8945-85085bf23ae9), [[C44]](https://apps.garmin.com/en-US/apps/c823674b-3a55-46b8-b352-c0a1a301d9cd), [[C45]](https://apps.garmin.com/en-US/apps/6a30651b-ca67-41a5-96dc-60634983fc93), [[C46]](https://apps.garmin.com/en-US/apps/3d163641-8b13-456e-84c3-470ecd781fb1) |
| Kinds of app | The store labels each listing above its title: WATCH FACE, DEVICE APP, DATA FIELD (in English on the Spanish store too); its filter adds Widget and Music. Garmin's manuals: *Watch Faces*, *Device Apps* ("such as glances"), *Data Fields*; the developer docs add *Glances* and *Complications*. Spanish: the Spanish store keeps the English labels (its type filter: Watch face, Device App, Widget, Data Field) and its home says *pantallas de reloj*; Garmin's Spanish fēnix 8 manual: *Pantallas para el reloj*, *Aplicaciones de dispositivo* ("widgets en un vistazo"), *Campos de datos*, its watch face menu *Pantalla para el reloj* with the face's *Datos* (no word for complications); its prose also says *esfera del reloj* ("personalizar la esfera del reloj", fēnix 6 and Instinct manuals). Sukrara's Spanish hero lines: *Pantalla de reloj*, *Aplicación de dispositivo*, *Vistazo*, *Campo de datos*; *Complicaciones* (no Garmin Spanish word) and *esfera* in the descriptions, as Garmin's prose | [[C45]](https://apps.garmin.com/en-US/apps/6a30651b-ca67-41a5-96dc-60634983fc93), [[C47]](https://developer.garmin.com/connect-iq/articles/connect-iq-basics/App_Types.html), [[C48]](https://www8.garmin.com/manuals/webhelp/GUID-0221611A-992D-495E-8DED-1DD448F7A066/EN-US/GUID-C3289B5E-1A70-4BB2-A7F0-9B16CF60D75D.html), [[C49]](https://www8.garmin.com/manuals/webhelp/GUID-C001C335-A8EC-4A41-AB0E-BAC434259F92/ES-XM/GUID-C3289B5E-1A70-4BB2-A7F0-9B16CF60D75D.html), [[C50]](https://www8.garmin.com/manuals/webhelp/GUID-EECCAC99-90D6-4AB1-9A3A-EC433D3365E2/ES-XM/GUID-A220800C-E71B-40EC-B1D2-D3BCFB50EFCB.html), [[C51]](https://www8.garmin.com/manuals/webhelp/GUID-EECCAC99-90D6-4AB1-9A3A-EC433D3365E2/ES-XM/GUID-2EA4B09F-BC09-4EA6-BA87-5911680F66BE.html), [[C52]](https://www8.garmin.com/manuals/webhelp/GUID-A298EB1C-21D9-430F-8D06-A2CC74E5D5E9/ES-XM/GUID-46FB0A0C-A5CF-459F-B3A6-D2F084033E5A.html) |
| CGM+ GB's faces | The app's glucose complications use CGM+ GB's long labels and data (`CGM-GB-value`, `-data` with the unit, trend, limits, reading time, old and too old; `-graph`, 288 values newest first; contracts/watchface/app/SPEC.md §10), and its developer page has faces find them by long label, so those faces should show Sukrara's. The listing doesn't say so: it would be a compatibility claim with a third-party app (no certification, above) and it isn't checked on a real CGM+ GB face | [[C53]](https://watchface.io/docs/cgm/developer), [[C54]](https://watchface.io/docs/cgm-glucose-monitors) |
| Description | Plain text, no markdown, ≤ 4000 characters, checked only after the CAPTCHA (count it first) | [[C30]](https://forums.garmin.com/developer/connect-iq/f/discussion/7753/ciq-store-doesn-t-enforce-4000-char-limit-while-typing-only-after-captcha) |
| What a description must say | Every feature, requirement and dependency ("if the app's core features do not work without …, you must disclose that"), the compatible devices, no Garmin partnership or affiliation claim, whether it needs payment | [[C31]](https://developer.garmin.com/connect-iq/app-review-guidelines/) §4 |
| Medical | An app for "diagnosis, cure, mitigation, treatment or prevention" needs regulatory clearance; otherwise the description, features and functionality must not indicate it, "informational purposes only". Also §1b: nothing that creates a false sense of security | [[C31]](https://developer.garmin.com/connect-iq/app-review-guidelines/) §1b–c, [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html) |
| Dive watches | Apps for the Descent may not be intended only for use during a dive | [[C31]](https://developer.garmin.com/connect-iq/app-review-guidelines/) §1b |
| Privacy | A privacy policy when the app collects data; it must say data goes to the developer, not Garmin; don't move its URL without a redirect | [[C31]](https://developer.garmin.com/connect-iq/app-review-guidelines/) §3c, [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html) Exhibit A |
| Permissions | Shown on the store page from the manifest: Communications as "Send/receive information to/from the Internet" (a face may use it only in the background, hence *Background*) | [[C32]](https://forums.garmin.com/developer/connect-iq/f/discussion/6588/where-does-the-permission-send-receive-information-to-from-the-internet-come-from), [[C33]](https://forums.garmin.com/developer/connect-iq/f/discussion/6328/how-to-specify-permissions-for-watch-face-deployment) |
| Brand | No Garmin branding in the icon without permission; IP of others only with permission; other images aren't covered (ask Garmin through its contact form) | [[C26]](https://developer.garmin.com/brand-guidelines/connect-iq/), [[C31]](https://developer.garmin.com/connect-iq/app-review-guidelines/) §3a |
| Review | Officially up to 3 days; since October 2026 a backlog of 7–14 days, new faces and updates alike; Sukrara's first three apps: about a day (submitted 2026-11-23, approved 2026-11-24) | [[C34]](https://the5krunner.com/2026/10/16/connect-iq-store-delays/), [[C35]](https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/445602/in-review-delay-multiple-watch-faces-pending-approval-some-for-7-days-already) |

**Other CGM faces in the store** say it the same way: Sugar Sense ("It is not a medical device and is not intended to
diagnose, treat, cure, or prevent any disease", confirm with the CGM app or a meter, never rely on it for alarms)
[[C36]](https://apps.garmin.com/en-US/apps/5bf02aaf-f9da-40d9-aded-76bb8158fb52), GlucoPulse ("not a medical device",
not for insulin dosing) [[C37]](https://apps.garmin.com/en-US/apps/b309a480-c7f4-4dca-b2ec-ca1f4fd63cc2).

**What follows for Sukrara Aura.** The listing follows the [Mac App Store listing](#mac-app-store-the-listing-entered-2026-11-11)
and the Play one: no accuracy claim, no dosing words, the not-a-medical-device paragraph, the owner's own-risk line,
not affiliated with Garmin or any sensor maker. *Garmin Connect* is named once, as the requirement the guidelines ask
to disclose; never "Garmin" in the title, icon or images. The images show the screens in a watch of our own (the
reference bezel prints GARMIN) and no *Carbs* / *Insulin* pill (the pill stays in the description as "the state of Sukrara's alerts"). The
Communications permission is explained in the description, since the store words it as the internet while the face
only reaches Sukrara on the same phone.

**More of what it asks** (research 2026-11-23, for the watch app, the data field and the SukraraFace barrel):

| Topic | What the store wants | Source |
|---|---|---|
| Languages | The listing takes a description and a hero per language; Garmin recommends localizing the app, the hero and the description (at least English, Spanish, German, French, Italian, Chinese, Japanese). Sukrara has en and es | [[C28]](https://forums.garmin.com/developer/connect-iq/b/news-announcements/posts/we-want-you-to-feel-seen), [[C38]](https://forums.garmin.com/developer/connect-iq/i/bug-reports/ciq-fitcontribution-and-ciq-store-translations-are-not-displayed-on-gcm-and-gc-web) |
| Featured | The carousel draws from the hero: the app's name, a tagline saying what it is, one image per locale; ask in the forum to be featured | [[C28]](https://forums.garmin.com/developer/connect-iq/b/news-announcements/posts/we-want-you-to-feel-seen) |
| Icon, apps and data fields | "Focus on a consistent brand identity" (a face preview is for faces): the app and the data field both show Sukrara's glyph | [[C26]](https://developer.garmin.com/brand-guidelines/connect-iq/) |
| Payment, support | Say whether a primary feature needs payment; explain the support policy and keep to it ("Free, with no purchases and no ads"; "Help and questions: … I answer as time allows") | [[C31]](https://developer.garmin.com/connect-iq/app-review-guidelines/) §2b, §4d |
| Devices, other systems | Disclose the supported devices accurately; no compatibility claim with a third-party system without its certification. So no sensor brand in a title, icon or image, and no "certified" or "official"; the descriptions say as a plain fact what Sukrara on the phone reads (FreeStyle Libre 3 directly; FreeStyle Libre 2, Dexcom G7 and others through Juggluco; Nightscout: README › Compatible CGM sensors), with the trademark line and no endorsement (the coordinator's brief, 2026-11-23; nominative use, as on Play) | [[C31]](https://developer.garmin.com/connect-iq/app-review-guidelines/) §4a–b |
| Search (2026-11-23) | No keyword or tag field. The store's search (web and phone app) matches each word on its own, in the title and the description, in the visitor's language; whole phrases don't count. **The title ranks first**: for *glucose*, *cgm*, *diabetes*, *blood sugar* and *libre* every top result has the word in its title (Glucose Bridge, SweetWatch CGM, Diabetes Sport, Blood Sugar Logger, Libre 3 Kerfstok), short titles first, then description-only matches (Flint Elite for *glucose*); results are capped, so common words crowd out. The iOS app has missed description-only matches. The Spanish store ranks the localized titles: for *glucosa*, Dotscout: Esfera de glucosa, Glucosa – CGM: Nightscout, xDrip+, Juggluco, Astra Glucose Pro – Esfera de glucosa CGM. Popular glucose listings name themselves *Brand – CGM Glucose Watch Face / Data Field*, many with sensor brands (Sugar Sense - CGM Glucose Libre Dexcom Nightscout, GGlance - CGM WatchFace Libre Dexcom) | the store's search in Chrome; [[C59]](https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/438108/app-not-appearing-in-search-results-after-1-week-world-cup-2026-countdown), [[C60]](https://forums.garmin.com/developer/connect-iq/i/bug-reports/connect-iq-store-search-results-sort-by-most-relevant), [[C61]](https://forums.garmin.com/developer/connect-iq/i/bug-reports/app-cannot-be-found-in-the-ios-connect-iq-store-search) |
| Activity data | No overriding of data the watch records (speed, distance…): the data field adds its own glucose field to the activity, nothing else | [[C31]](https://developer.garmin.com/connect-iq/app-review-guidelines/) §2a |
| Upload size | No documented limit; 5 MB and later 15 MB were refused years ago, 22 MB uploads work, around 43–46 MB time out (a new app's upload is then discarded). The watch app's `.iq` is 22 MB and the data field's 14 MB (73 watches each, 2026-11-23). If one times out: a faster connection, or a first upload with fewer watches and the rest as an update | [[C39]](https://forums.garmin.com/developer/connect-iq/i/bug-reports/bug-can-t-upload-app-above-certain-size), [[C40]](https://forums.garmin.com/developer/connect-iq/f/discussion/212864/15mb-upload-limit-for-app-iq-file) |
| Part numbers | A store package lists one entry per part number, not per device (the MARQ (Gen 2) has two): 9 watches are 10 entries for Aura, 73 are 93 for the app and the data field | the `.iq`'s manifest, 2026-11-23 |

### Connect IQ store: the listings

One listing per app (docs/47 "Choice": a data field is its own app), each its own **Upload an App**. The texts and
the list of images are files, so release.py prints them and checks them (`listing_problems`, in the preconditions and
`test_release.py`): every field, each description within 4000 bytes in plain text, the required sentences, no Garmin
in the title, each image at its size and weight.

| | Sukrara Aura | Sukrara (watch app) | Sukrara data field |
|---|---|---|---|
| Listing | [`apps/garmin/aura/store/`](../apps/garmin/aura/store/) | [`apps/garmin/app/store/`](../apps/garmin/app/store/) | [`apps/garmin/field/store/`](../apps/garmin/field/store/) |
| Store page (`apps.json` `store`; submitted 2026-11-23 with 0.17.0, #247; **approved, live** 2026-11-24) | [`2859fe48-7e9e-4e52-ae2a-a319fa76fcfc`](https://apps.garmin.com/en-US/apps/2859fe48-7e9e-4e52-ae2a-a319fa76fcfc) | [`c8c7b5e9-35e6-4941-b811-3bf7c9238c9a`](https://apps.garmin.com/en-US/apps/c8c7b5e9-35e6-4941-b811-3bf7c9238c9a) | [`bae83264-c160-4498-8a4d-492b4ea7d630`](https://apps.garmin.com/en-US/apps/bae83264-c160-4498-8a4d-492b4ea7d630) |
| Title (en / es, ≤ 50) | Sukrara Aura – CGM Glucose Watch Face / Sukrara Aura – Esfera de glucosa CGM | Sukrara – CGM Glucose Glance & Insulin Log / Sukrara – Glucosa CGM: vistazo e insulina | Sukrara Glucose – CGM Blood Sugar Data Field / Sukrara Glucosa – Campo de datos CGM |
| Name on the watch and on the hero | Sukrara Aura (`AppName`, `heroTitle`) | Sukrara | Sukrara Glucose / Sukrara Glucosa (the owner, 2026-11-23) |
| Images | [`docs/img/aura/store/ciq/`](img/aura/store/ciq/) | [`docs/img/app/store/ciq/`](img/app/store/ciq/) | [`docs/img/field/store/ciq/`](img/field/store/ciq/) |
| Icon (500 × 500, animated PNG, 1.6 s a frame, transparent, edge to edge) | the face through a day: very high and rising, falling fast, in range, breakfast, a correction (the dial follows) | its watch with page 1 first, then your numbers, the glance, the list, logged | its watch with the whole screen first, then half, a band, a small slot with a low, its own alert |
| Hero (1440 × 720, en, es) | *Watch face* over the title; the face high and rising steeply (the aura spreads), *Your glucose on your wrist*, *Straight from your phone, no internet*, previews of the five dials that follow the glucose (not black nor the map) | *Device app · Glance · Complications · Alerts*; page 1 with the report (your numbers) in front, *Your glucose on your wrist · Log insulin and carbs*, *no internet* | *Data field*; the field on a run's data screen with its own alert in front, *Your glucose during your workout · Saved with the activity*, *no internet* |
| Screenshots (5) | its parts named (dial, battery, glucose, time in range, seconds, your fields, rail, the last hours, what to do, last treatment); every range's colour with the pill's states, treatments, the arrow and the line, other fields and dials (8); the dial following the glucose (5 moments); works without internet; the sensor's end and warm-up, an old reading, phone away, always-on, night, private (8) | page 1's parts named; the glance and the complications; ranges, pills, an old reading, a new sensor, the alert as it opens, a square screen (8); logging and mute (5); works without internet | its parts named; whole / half / small slot; its own alert; works without internet; very low, very high, an old reading, MIP |
| Category | Watch face (the type) | the closest to Health & Fitness the form offers | the same |
| Privacy / support | /privacy/ (es /es/privacy/) / /garmin/aura/ | /privacy/ / /garmin/ | the same |
| Contact e-mail | `support-garmin@a.mauri.app` | the same | the same |
| Price | Free | Free | Free |

The images come from [`assets/brand/sukrara/connectiq/render.mjs`](../assets/brand/sukrara/connectiq/render.mjs)
(`node assets/brand/sukrara/connectiq/render.mjs [aura|app|field]`): the reference renderers with synthetic data, no
Carbs / Insulin pill (`render.mjs` refuses to draw one: a low or high moment has alerts waiting, muted or nothing to
say). Decided 2026-11-23 from the owner's two reviews and the research above: every screen **in a watch of our own**
(a graphite case, a plain bezel without marks or numbers, five buttons, a strap; the Venu Sq 2's square), since
listings show watches and Garmin's renders print GARMIN; the first screenshot of each app **names its parts** in
Sukrara's own words (Aura's places come from the website's adapter, the app's and the field's are picked by eye in
`render.mjs`); then **groups**, several things in one picture (the store takes 5): every range's colour with the
pill's states and treatments, the dial following the glucose and its trend, the sensor's end and warm-up with old
readings and the screen modes; the faces at moments of the website's made-up day (`day.json`, real episodes), each
picture different; a **works without internet** picture (your CGM → Sukrara on the phone → the watch) and the hero's
line *Straight from your phone, no internet*; over each hero's title the kind of app in the store's own words. The **alert** is shown as it works (#256): the app's picture says the alert
arrives as a notification and opening it shows this screen; only the data field's alert shows by itself. The
screenshots are one set for all languages, so their words and the screens are English (the reference renderer draws
English); the heroes have a Spanish version. **Screenshots are JPEGs drawn at 2×** and saved at the widest of 1800 / 1600 / 1400 / 1200 / 1000 px that fits 150 KB at quality 50 or better (2026-11-23: the owner found them "very low resolution": the store's lightbox showed our 1000 × 500 256-colour PNGs at 1780 px on a 2× screen, 1.8× upscaled; now 1400–1800 px), and one or two screens are in a watch while more are the screens alone, larger (the owner, 2026-11-23); the icons are animated PNGs with one 256-colour palette with alpha (`apng()`), transparent around the face or the watch, which touch the edges (the owner's choice; `--frames <dir>` keeps each frame to look at, on a light and a dark page). Run
it again after a screen's design changes, look at every picture, commit them with the change; a label's line points
at a place picked by eye, so check them after a layout change.

What every text says, by the rules above:

- **The words people search for, in the title and the first lines** (2026-11-23, the owner: "the store listings dont do seo well"): the brand, then what it is in the store's words and the searchers' (*CGM*, *glucose*, *watch face*, *data field*, *glance*; Spanish *glucosa*, *esfera* as the Spanish listings and searchers say, *campo de datos*, *vistazo*); the first paragraph adds *blood sugar* / *azúcar en sangre*, *diabetes*, *continuous glucose monitor* / *monitor continuo de glucosa* (*MCG*), *widget*, *insulin*, and the sensors Sukrara reads, each once and in a sentence that says what the app does. No list of terms, no competitor's name, no sensor brand in a title. The watch app's title leaves out *Alerts* (the owner, 2026-11-23: "not a relevant feature in garmin"); its description still says how alerts reach the watch.
- What it does for the person, then **what you need**: Sukrara on an Android phone reading the sensor, Garmin Connect
  on the same phone, **no iPhone**; the watches (Aura's nine by name; the app's and the field's families, the store
  lists the 73).
- **No internet**, in the first paragraph: each reading goes straight from Sukrara on the phone to the watch as it
  arrives, no internet needed. No timing promise (a message takes seconds, and §1b forbids a false sense of
  security), no other app named.
- **Not a medical device** ("does not diagnose, treat, cure or prevent any condition; it is for information only"),
  values can be wrong, late or missing, check the sensor's app or a meter, the owner's own-risk line, not affiliated
  with Garmin or any sensor maker. *Garmin Connect* only as the requirement; never Garmin in a title, icon or image.
- **Alerts** (§1b, no false sense of security): the watch shows the alert Sukrara rings on a locked phone as Garmin's
  notification (the bell in its colour, the value, the trend, the phone's actions; opening it shows the app's alert
  screen, #256; only the data field shows its own alert by itself) and doesn't replace the phone's alerts; it can be late or not arrive; the watches without alerts of their own (API 5.0: the
  Venu 2 family, Venu Sq 2, D2 Air X10). Aura sounds no alerts.
- **Logging**: "log", "records what you enter; it gives no dosing advice". No screenshot or hero shows an amount to
  take; the logged-entry screens show the person's own entry.
- **Every permission explained**, since the store shows Communications as the internet while the apps only reach
  Sukrara on the same phone: Aura Background, Communications, ComplicationSubscriber (the fields), UserProfile (sleep
  and wake times for night mode); the app Background, Communications, ComplicationPublisher, Notifications; the data
  field Background, Communications, FitContributor (glucose saved in the activity, synced to the person's Garmin
  account: the privacy policy says so), DataFieldAlert.
- **Complications** by what they show, never by another app's name.
- Free, no purchases, no ads, open source; en and es; help at the website or a GitHub issue.

Before an upload, check against the builds: the setting names (`apps/garmin/<app>/resources*/strings`), the watches in
the manifests, the screens' words. A new device, setting or screen changes the texts (both languages) and, for a
screen, the pictures.

### Connect IQ store: the build

- `tools/release/garmin-release.sh <aura|app|field> <version>` → `apps/garmin/bin/dist/<Name>-<version>.iq` (the
  public app id; `SukraraAura`, `Sukrara`, `SukraraField`) and `<Name>-<version>-sideload.zip` (one release `.prg`
  per watch, `<Name>-<watch>.prg`, each through `verify_prg.sh`); needs `tools/release/garmin-key.sha256` and the
  manifest at that version. `<app> --beta` → `<Name>-beta.iq` under the app's beta id (`contracts/watchface/payload/apps.json`).
- Every `.iq` is checked before it is kept: it unpacks (a 7-zip; `bsdtar`), carries the expected app id and version,
  its part numbers are exactly those of the manifest's devices (the SDK's `compiler.json`; one device can have
  several), its `dev_key.pub` is the store key's public key, and each `.prg` in it passes `verify_prg.sh` (the id, no
  debug code).
- `tools/release/garmin-release.sh sdk` → `SukraraFace-<its version>.barrel`, its own release `face-sdk-v<version>`
  (GARMIN-FACES.md links the newest, rewritten by the release): `build.sh sdk release` for every product of
  `apps/garmin/sdk/manifest.xml`, checked to be the SukraraFace barrel of that version. Not signed. Its version is its own (the payload's major; docs/GARMIN-FACES.md › Versions).
- Dry run on the release Mac, 2026-11-23, version 0.16.0 (the manifests'): Aura 9 watches in 1 min (`.iq` 6.3 MB,
  zip 5.5 MB), the app 73 in 10 min (22 MB, 14 MB), the data field 73 in 5 min (14 MB, 10 MB), the barrel in 12 s
  (8 KB; a copy of the sample face built against it). Nothing was uploaded.
- **The beta gets pushes like the public app** (#199): the phone pushes to every Sukrara app id Garmin Connect says is
  installed, the beta ids included, and opens the 5-minute fetch while a watch has any of them.
- **The pin.** `tools/release/garmin-key.sha256` (the store key's public SHA-256,
  `1e34106fdcd521d2f6676bf5b0f3d92691a8535cbe667f44064b886e7cdf111f`): committed 2026-11-23 for 0.17.0, the first
  public release of all three; `garmin-release.sh` signs only with that key.

### Connect IQ store: the owner's steps

Marked **[owner]**: only the owner does it. The developer account is set up (`apps-developer.garmin.com`, developer
name `mauri.app`, 2026-11-16).

**Each release** (`release.py`; the gate built the files, `github` put them on the release): the `garmin` step runs
[the upload script](#connect-iq-store-the-upload-script). **[owner]** signs in when Garmin asks. By hand, if the script
stops: the app's page at https://apps-developer.garmin.com/developer/dashboard › **Upload New Version**, with the
`.iq`, the version and the What's new in both languages (the app's CHANGELOG entry as plain text: links as their label,
no `**` / `*` / backticks, #233; the Spanish file); never again for a version whose file went in (*Edit details*
instead). Garmin reviews each version, which stays off the store until approved. The form (2026-12-04): step 1 takes the file and the version (**Upload and
publish** verifies it: app id, signature, version, devices, **and at once creates the version on the listing**: below);
step 2 is the whole listing, prefilled, with a What's new
per language tab (English, Español: both hold the previous version's text, so write both; plain text, no Markdown).
Its tab buttons only switch the tab, **Submit** at the bottom sends. Afterwards a small upload shows "Version update
pending" at once; a big one (the watch app's 23 MB, the field's 15 MB) keeps showing the old version for a while:
the upload page's "Latest app version" says the new one is in.

**A new app**: its first upload is by hand, before its entry in `contracts/watchface/payload/apps.json` lands (the
phone's Garmin page and setup and the website link every entry's listing, so an entry needs its id; the store build,
`garmin-release.sh <app> <version>`, doesn't read the registry):

1. **Upload an App**: *Choose file* `apps/garmin/bin/dist/<Name>-<version>.iq`, *App Version* the release's,
   **Beta App unticked**. **[owner]** **Continue** (it uploads the file and accepts the Developer License Agreement).
2. Step 2, the listing, from `apps/garmin/<app>/store/`: title, description (`description-en.txt`, and
   `description-es.txt` where the form has Spanish), category, icon, hero per language, screenshots in order, privacy
   and support links, price. An agent may fill it in with the owner watching; note here what the form really asks.
3. **[owner]** **Submit**. Garmin reviews it (7–14 days lately) and e-mails when it is approved.
4. The listing's id (the last part of its `apps.garmin.com/<locale>/apps/<id>` link; the dashboard shows it once
   submitted) goes into the entry's `store`. After approval, delete any beta app from the dashboard and a sideloaded
   copy from the watch (the store copy replaces it: same id, same key).

A beta (optional, only the owner's account sees it, no review): `tools/release/garmin-release.sh <app> --beta`, then
**Upload an App** with `<Name>-beta.iq`, **Beta App** ticked; install it from `apps.garmin.com/en-US/apps/<beta id>`
on the phone.

### Connect IQ store: the upload script

`tools/release/garmin-upload.py` (#313, 2026-12-16). `--dry-run`, `--finish` and what each stop means: its own text.

**What *Upload and publish* does** (the reason the dry run stops before it). The public store serves its developer
pages' code too (`apps.garmin.com/_next/static/…/developer/[uid]/apps/[aid]/update-….js` and its form chunk). On an
update, one click sends the file to `iqFiles/validate` and, once valid, posts `developers/<developer>/apps/<app>/version`
with it, before step 2 appears. *Submit* only puts the listing's details (titles, descriptions, What's New…). Another
developer saw the same from outside: step 1 done and step 2 abandoned left the new version live with the old release's
notes, and its number couldn't be used again [[C61]](https://github.com/wkusnierczyk/garmin-matrix-time/issues/121). So:

- **The dry run** checks the file, fills step 1 and stops; then it opens the listing's *Edit details*, which is the same
  step 2 form without an upload, fills in What's New and stops before *Submit*. Not tried: Garmin's validation (*Status:
  Verified*) and both requests.
- **A run that stops between the two** leaves the version with the previous What's New: `--finish` sends only step 2.

**What it refuses**

| Risk | Answer |
|---|---|
| Another app's listing | The ids come only from the registries; the form's title must be the listing's; in the browser, every request that changes something is refused unless it is this step's for this listing (`Guard`) |
| The wrong file or version | The `.iq`'s own app id (not the beta's), version and key are read first; the version must be above the form's *Latest app version* (pending ones count); a version still in review stops it (what a second upload does to it isn't known) |
| Another field changed | Every field of step 2 is read before and after typing What's New; a difference stops it before *Submit* |
| The form changes | Exact ids and exact button texts, one match each, or it stops with a screenshot; nothing similar is clicked |
| The account | The person signs in in an ordinary Chrome window on its own profile: no debug port, nothing connected (with the port open, Garmin's security check came back every time: 2026-12-16). They quit it, and only then the script starts Chrome again, connected, on a public page, and asks Garmin which account it is (`…/developers`: 403 signed out, else its `userId`). `--restore-last-session` (Chrome's *Continue where you left off*) keeps a sign-in that would end with the window. Codes, captchas, the cookie window and Garmin's notices are the person's. It doesn't disguise itself: if Garmin refuses the connected browser, it stops and the upload is by hand |
| The session | `~/.garmin-dev/chrome`, mode 700, refused inside a repository; never printed, and addresses are printed without their query. While it runs, Chrome's debug port is open on this Mac only. Screenshots (`~/.garmin-dev/runs`, the last 10 runs) show the listing's form, never a sign-in page: never commit them |

**Spanish What's New: where it lives.** `apps/garmin/<app>/store/whats-new/es/<versionCode>.txt`, as the Play and App
Store notes are a file per version code and language. A Spanish line in every change file was the other option: it would
put the translation next to the English, but every change of every app would need one, also those no store shows.

**Proven only against a stand-in** (`tools/release/test_garmin_upload.py`, pages built from that code): all of the above.
To be seen on the real site: that the sign-in lasts between runs, that Garmin accepts the connected browser, the app
page's *Version update pending*, and the first real upload.

## Pebble's store

Sukrara's Pebble apps ([68](68-pebble.md)): the watch app, the watch face and the plugin, each a listing of its own. Checked 2026-12-26 by reading
only: Pebble's guides, the source of its `pebble` tool, public workflows and their runs, the store's public API. **In the store since
26 December 2026**, unlisted at first: [Sukrara](https://apps.repebble.com/82b7883a21334dfd97676ab9), [Sukrara Hills](https://apps.repebble.com/4155651f8f7548f58abec041),
[Sukrara Tilt](https://apps.repebble.com/f951f6054eff4a75be236f81), [Sukrara glucose](https://apps.repebble.com/17d235db86ed48f78eadaf36).

- Free, **no review**: a version is live at once. Pebble can take an app down later. No rule about health apps ([policies](https://developer.repebble.com/legal/program-policies/)).
- One language (English), one listing for every watch. Only the newest version is given out, so each has to keep every watch.
- What is published stays public: a [daily archive](https://appstore-api.repebble.com/) of the store goes to archive.org.

### GitHub publishes, without a password

**Yes, the store takes GitHub's own word for who is asking** (OpenID Connect, "trusted publishing"). Pebble's guides don't say it, they only name a
token that lives an hour; the proof is outside them:

| | |
|---|---|
| The tool | `publish.py` asks GitHub for the identity when no token is given, made out to `https://appstore-api.repebble.com` ([pebble-tool #92](https://github.com/coredevices/pebble-tool/pull/92), by Pebble's founder, 27 October): "The App Store API accepts these tokens from workflows registered as trusted publishers" |
| Pebble itself | [its own apps](https://github.com/coredevices/pebble-apps/blob/main/.github/workflows/publish.yml) go out this way at every push; [the run of 26 December](https://github.com/coredevices/pebble-apps/actions/runs/51879577983) put Timer 1.2.10 in the store |
| Others | [lslt 0.9.0](https://github.com/smndhm/watchfaces/actions/runs/51846876044) (25 December: `200`, `"success": true`, and the public listing shows it with the same time), [QuickBus 0.2.0](https://github.com/jsrijith/quickbus/actions/runs/46831936476). The file the store gives out for QuickBus is its GitHub release's, byte for byte |
| Where it is linked | the dashboard, *Settings › Publish from GitHub Actions*: repository, workflow file, branch ([#92](https://github.com/coredevices/pebble-tool/pull/92), [one maker's notes](https://github.com/seqian/pebble-clickup-plugin#releases)). Some write of it as a setting of the app: not seen, it is behind the sign-in |
| Not linked | `401 {"error":"Unauthorized"}`, on the first question already ([a run](https://github.com/arfct/arcminute-watchface/actions/runs/46550491827)). Nothing is changed by it |
| A run that a tag or a release starts | refused: the entry names a branch ([one maker](https://github.com/Marrrrtthias/brebble-bring-for-pebble/pull/32), [another](https://github.com/HakierGrzonzo/pebbenote#readme)). Started on `main` it works |
| A job with an `environment:` | nobody was seen to succeed with one. It takes the branch's place in what GitHub says of a run, so ours has none |
| A new listing | refused with 401, one maker [writes](https://github.com/joshspicer/pebble-round-timeline/blob/main/.github/workflows/publish.yml), and Pebble's own workflow asks for it "once by hand" too: a workflow adds versions to an app that is there. **The first version is always a person's** |
| Versions | three numbers are fine (1.2.10), each at most 255, each once |

**The other way, not taken**: the *refresh token* that `pebble login` leaves, kept as a secret, from which each run makes a token for an hour. It
[never runs out by itself](https://firebase.google.com/docs/auth/admin/manage-sessions), and whoever has it is the person at Pebble: they can publish any version of every app of
theirs, make new ones, and read the account. GitHub's identity can add versions, from one file on one branch, for some minutes. If Pebble ever
takes this away: the version by hand in the dashboard, from the GitHub release's file. Only if that becomes too much, the token, as a secret of a
GitHub *environment* that only `main` may use.

### How a version goes out

`tools/release/release.py pebble-app …` ([DEVELOPMENT.md › Release](DEVELOPMENT.md#release)), as every app's:

1. The release commit's Checks run builds the four files (job `pebble`), and GitHub signs that it did (job `pebble-release`). A `.pbw` has no
   signature of its own.
2. `github`: that file, checked again, on the app's own GitHub release (`pebble-app-v…`, `pebble-hills-v…`, `pebble-tilt-v…`, `pebble-plugin-v…`).
3. `pebble`: starts [`pebble-store.yml`](../.github/workflows/pebble-store.yml) on `main`. It takes the release's file, refuses one that GitHub
   didn't build from that commit, sends it with the CHANGELOG entry and the screenshots, and reads the store until it gives out **that very
   file** ([`pebble_store.py`](../tools/release/pebble_store.py)). `release.py` waits for the same.

No push, tag or release ever publishes. *Actions › Pebble store › Run workflow* is a dry run unless told otherwise: everything but the sending, the
store's answer to our identity included. Everything the store can answer is tested against a stand-in (`test_pebble_store.py`, in every Checks run).

**Whoever can change `pebble-store.yml` on `main` can publish as us.** So nothing of others runs in it, and it must never be renamed or moved: the
store knows it by its name.

### The listings

`apps/pebble/<app>/store`: `listing.json` and `description.txt`. `python3 tools/release/pebble_store.py check` says what is missing. A version sends its
notes and screenshots; **name, text, category, icons and banners are changed by hand** in the dashboard, and the upload warns when the text there is another.

| | |
|---|---|
| Names | *Sukrara* for the app, *Sukrara Hills* and *Sukrara Tilt* for the faces, *Sukrara glucose* for the plugin. No "Pebble" in a title: the [agreement](https://developer.repebble.com/legal/distribution/) (4.2) wants permission for that |
| Category | *Health & Fitness* for the app; a face has none; a plugin's comes from its file |
| Screenshots | GIF, which keeps moving in the store, or PNG ([Pebble's guide](https://developer.repebble.com/guides/appstore-publishing/preparing-a-submission/)); exactly the screen (144×168, 180×180, 200×228, 260×260), no watch around it, at most 5 a watch: `assets/brand/sukrara/pebble/<app>/<watch>_<name>.gif`. The listing's `screenshots` name them in the store's order; the first Pebble has a list of its own (`screenshotsOn`), since the app is one page there. The first one is the face's picture in every list and search, so it opens on its best screen |
| How much | each picture at most 4.4 MB; and **a version sends the screenshots of all seven watches in one form with its file, which the store refuses over 4.5 MB**: `check` stops at 3.4 MB of pictures |
| Icons | 80×80 and 144×144 for the app and the plugin. **Always ours**: the store draws one from the name when none is sent |
| Banner | 720×320, one for each watch (`<watch>_banner.png`), one for the plugin (`banner.png`) |
| Companion app | Sukrara for Android: name, Google Play, a 144×144 icon |

**The pictures** are the watches' own screens on one made-up day, moving, and the banners carry a screen on past its watch; in the colours our
software draws (imitating a display made yellow cream and red a dusty pink, and the listings looked like any other's). They come from
one place, [`assets/brand/sukrara/pebble`](../assets/brand/sukrara/pebble/render.py), again after a screen changes:

```sh
python=~/.local/share/uv/tools/pebble-tool/bin/python watches=aplite,basalt,chalk,diorite,emery,flint,gabbro
for app in app hills tilt; do
  apps/pebble/build.sh $app --screens
  for script in apps/pebble/test/screens/screens.py assets/brand/sukrara/pebble/frames.py; do   # the approved screens, then the day
    $python $script $app $watches <folder>
  done
done
uv run assets/brand/sukrara/pebble/render.py <folder>
```

Then look at every one, and bring the banners to the dashboard by hand.

**The other glucose listings** say what the number comes from and how it looks when old, then a line that it is no medical device; the best of them
([Dexcom Monitor](https://apps.repebble.com/b5a5c53d284b4a3eadd902b0)) ends with where to look before treating. The liked faces open with one sentence and show the
rest in pictures. Ours: one sentence, what you need, what it does, the permissions, what it is not. **Before they go
out**: they say *the Pebble app, or Gravel*, true only once `pebble.json` has the Pebble app's certificate. Until then, *Gravel* alone for the app and the
faces, since nearly everybody who reads them has Pebble's own app.

### The first publication: the owner's steps

Done on 26 December 2026, with version 0.2.0; the owner chose to publish before anybody had it on a wrist. For another app, the same way.

| | Decide | Recommended |
|---|---|---|
| 1 | Which sign-in: GitHub, Google or Apple? | **GitHub.** It is public already, beside this code, so it tells nothing new, and it isn't the account of everyday life. The same one each time. (Apple hides the address, but whether Pebble's mail gets through is unknown) |
| 2 | Which name do people see? | **`mauri.app`**, as on Garmin. It is beside every app and in the address of the maker's page. The files also carry *Maurici Abad* as author (`package.json`), as this code does |
| 3 | May people write from the store? | **Yes.** No page shows the address: Pebble passes the message on. Answer from Sukrara's support address, since an answer shows the one it comes from (**?**) |
| 4 | Who finds it at first? | **Unlisted**: only who has the link. *Listed* once it was installed from there and Sukrara for Android with the Pebble page is out |

Then, in this order:
1. **The owner** opens [the dashboard](https://developer.repebble.com/dashboard) in Chrome and signs in with GitHub. Everything after this can be done by an agent in that window.
2. *Settings*: the name; then *Publish from GitHub Actions*: repository `mauriciabad/sukrara`, workflow `.github/workflows/pebble-store.yml`, branch `main`.
3. `release.py pebble-app pebble-hills pebble-tilt pebble-plugin`: four GitHub releases with their files, and nothing in the store.
4. *New* for each, the plugin too: the form knows the kind from the file, shows the icons only for an app and a plugin, and takes a banner for each watch. `pebble_store.py first <app>` says what goes in each field. **The owner's word before each *Submit App***: it is live at once.
5. Their ids into `pebble.json` (`store`): the website then leads to the store instead of the files; the button of `pebble-store.yml`, dry: it has to say that the
   store takes the identity.
6. Install all four from their links, on a phone that never had them. Then Android's release, then *Listed*.

**What Pebble learns.** Of the owner: the address and the name of the account. Of people: the Pebble app and the store know which apps are on whose
watch, and measure a face's use (the store publishes its battery cost and time on the wrist), so with Pebble's own app its maker can know that
somebody wears a glucose app; the values never reach it from our app or face. Gravel, or a file from GitHub, tells it less.

## Web and update channels

- **sukrara.mauri.app as the install hub**: one *Download* page that detects the platform: Play badge, "APK /
  Obtainium / IzzyOnDroid" for power users, notarized dmg, `brew install --cask mauriciabad/tap/sukrara`, Garmin
  store link. Keep the README buttons pointing at the same assets (the `website.yml` link rewriting already exists).
- **Channels**: `stable` (Play production, Sparkle `appcast.xml`, cask) and `beta` (Sparkle `appcast-beta.xml` via
  `sparkle:channel`, GitHub pre-releases); no Play beta track: every release goes straight to production (the owner, 2026-11-16).
- **Privacy page** https://sukrara.mauri.app/privacy (`website/src/content/docs/privacy.md`, HTML, not PDF [[G10]](https://support.google.com/googleplay/android-developer/answer/16679511); since 2026-11-10):
  what stays on the device, what each opt-in feature sends where (Nostr relays: end-to-end encrypted events, public
  keys, timing, IP; LibreView, Tidepool, Nightscout: what each upload carries; Health Connect, apps on the phone, the
  calendar, the password manager, the export), followers, the Mac app, how long things last and how to delete them, no
  analytics / ads / crash data, the contact address. Linked from the site's home page and Settings › About. The same
  page serves Play, Garmin and the Mac app; a feature that sends something new changes it in the same commit.

### Search engines: what the owner does (2026-12-16, #329)

Both consoles need the owner's accounts. Do it once 0.25.0's website is live (the Pumps page says *0.25.0 or newer*).

**Google Search Console** (https://search.google.com/search-console)

1. *Add property* › *Domain* › `mauri.app`. Copy the TXT record it shows into Cloudflare: zone `mauri.app`, type `TXT`, name `@`.
   Then *Verify*, and leave the record there. (Not a *Domain* property for `sukrara.mauri.app`: that name is a CNAME to GitHub
   Pages, and a CNAME can't have a TXT beside it.)
2. *Add property* › *URL prefix* › `https://sukrara.mauri.app/`. It verifies by itself, since the domain is yours.
3. *Sitemaps* › enter `https://sukrara.mauri.app/sitemap-index.xml` › *Submit*.
4. Paste each address into the search field at the top (*URL inspection*) › *Request indexing*. There is a daily limit, so in this
   order: `https://sukrara.mauri.app/pumps/`, `https://sukrara.mauri.app/es/pumps/`, `https://sukrara.mauri.app/`,
   `https://sukrara.mauri.app/es/`, `https://sukrara.mauri.app/features/`, `https://sukrara.mauri.app/es/features/`.

**Bing Webmaster Tools** (https://www.bing.com/webmasters)

1. Sign in › *Import* from Google Search Console › pick `sukrara.mauri.app`. It brings the verification and the sitemap.
2. *Sitemaps*: if `https://sukrara.mauri.app/sitemap-index.xml` isn't listed, *Submit sitemap*.
3. *URL Submission*: the same six addresses.

A week later, ask Google *does Sukrara work with the MiniMed 780G* again: its answer should cite `/pumps/`, not the old report
about choosing a pump.

## Cross-cutting

### Privacy answers for both stores (drafts, 2026-11-11)

These are drafts for the owner's decision. Nothing here is saved in either console. The owner disputes that Sukrara
"collects" anything, so this checks that premise against each store's own definitions, one data flow at a time.
Paths below are under `apps/android/` (A) or `apps/macos/` (M).

**The definitions**

- **Google** [[G14]](https://support.google.com/googleplay/android-developer/answer/10787469):
  - Sending data from the app off the device counts as *collecting* it, whether it goes to the developer or to a third
    party.
  - Not in scope: data processed only on the device, and data that is end-to-end encrypted so that nobody but the
    sender and the recipient can read it.
  - The Data safety FAQ adds a third case: an upload the person makes directly to their own cloud account, governed by
    that provider's terms and privacy policy, which the developer never gets. That needn't be declared either.
  - A transfer the person starts, and expects, isn't *sharing*.
- **Apple** [[A14]](https://developer.apple.com/app-store/app-privacy-details/):
  - *Collecting* is sending data off the device in a way that lets the developer, or its "third-party partners",
    access it beyond serving the request in real time.
  - Third-party partners are the analytics, ad and SDK vendors whose code is in the app.
  - Data processed only on the device isn't collected.

**Android (the Play build)**

| Flow (default) | Where it goes, evidence | Who can read it | Google: collected? |
|---|---|---|---|
| Sharing over relays (on once sharing is set up) | Readings, alerts, treatments and notes, the profile, mirrored settings: NIP-44 to the read key the followers get in a gift wrap (A `core/protocol/…/event/EventFactory.kt:87-95`, `share/…/crypto/SdkNostrCrypto.kt:58-61`). The backup goes to the wearer's own key (`EventFactory.kt:78-81`). Public relays nobody on our side runs (`core/protocol/…/Wire.kt:45`) | Only the wearer and the approved followers. The relays see the envelope: random public keys, IP, time, size, kind, expiry, the app version | **No**: the end-to-end exemption. The envelope is transport metadata on servers the developer doesn't run. A strict reader could call the long-lived public key a *Device or other ID* (fallback below) |
| Bluetooth (on once someone follows) | The same encrypted events to devices nearby. During *Pair nearby* (≤ 10 min), the name, picture, invite code and relays, readable nearby (`share/…/ShareOwnerModule.kt:132`, `share/…/ble/NearbyServerCore.kt:289-301`) | The content: only the followers. The pairing offer: anyone in range, for 10 minutes, after the person opens it | **No**: end-to-end encrypted, device to device. The pairing offer is a transfer the person starts and sees |
| Invite link / QR | The person hands it over. Its secret is in the `#`, never sent to the website | Whoever gets it | **No**: the person's own transfer |
| LibreView sign-in and upload (off) | E-mail and password, readings, treatments, notes, the sensor's number, an install ID, and the name and date of birth the account already has. To Abbott, over TLS, into the person's own account (A `integrations/…/libreview/LibreViewUploader.kt:49-53`, `…/LibreViewClient.kt:180-189`) | Abbott, under its own privacy policy. Never the developer | **Debatable.** The bare definition says yes (off the device, to a third party). The own-account FAQ says no: the person's own account, the provider's terms, and the developer never gets it. Not *shared* either way |
| Tidepool (off; a follower's *Upload the person you follow*, off) | The same kinds of data to `api.tidepool.org` (A `integrations/…/tidepool/TidepoolUploader.kt:49-54`) | Tidepool, under its own privacy policy | As LibreView |
| Nightscout (off) | Readings, treatments, sensor changes, battery, a device name, to the person's own site, https only (A `integrations/…/nightscout/NightscoutUploader.kt:45-53`, `…/NsConfig.kt:62-63`) | The person's own server | **No**: it's literally the person's own storage, the FAQ case |
| Health Connect, calendar, broadcasts, xDrip+ server, Nightscout API (all off) | On the phone (the API binds to the Wi-Fi only with *Also on this Wi-Fi*, off: A `integrations/…/localserver/NightscoutApiServer.kt:447-448`) | Apps the person picks; their own devices | **No**: on the device or the person's own devices |
| Android backup | Off (A `app/src/main/AndroidManifest.xml:28-29`, `data_extraction_rules.xml`). The key backup goes to the person's own password manager | — | **No** |
| Crash reports, analytics, ads | None: no SDK that phones home (A `gradle/libs.versions.toml`). Play's own vitals are Google's, not the app's | — | **No** |
| Updater | Not in the Play build (A `app/build.gradle.kts:36`, `app/src/play/…/Store.kt:25`) | — | — |

**Mac (the App Store version)**

| Flow (default) | Where it goes, evidence | Apple: collected? |
|---|---|---|
| Following over relays | Follow request with name and picture, profile updates, requests for new keys and missed readings: all NIP-59 gift wraps to the wearer (M `Sources/SukraraShare/Follower/FollowerSession.swift:130-160`, `…/Protocol/NostrSDKCrypto.swift:58-72`). The entries added, if allowed: NIP-44 to the read key | **No**: neither the developer nor any partner can read it. The relays aren't the developer's partners: no vendor code, an open protocol |
| Bluetooth nearby | Mac to the wearer's phone | **No** |
| Juggluco on this network (off) | GETs to the person's own phone on the home network, private addresses only. The API secret only as a hash (M `Sources/SukraraShare/Lan/JugglucoApi.swift:32-39`) | **No**: their own devices |
| Updates, analytics, crash reports, iCloud, HealthKit | None. The App Store executable links no updater (M `Package.swift:67`, `Sources/SukraraAppStore/main.swift:8`). The sandbox is network client, Bluetooth and user-selected files (`Bundle/appstore.entitlements.in`). Keychain items are this-device-only | **No** |

**Precedent.** Juggluco (on Play, with LibreView and Nightscout uploads) declares "No data collected" and "No data
shared" [[P4]](https://play.google.com/store/apps/datasafety?id=tk.glucodata&hl=en). GlucoseBar (Mac App Store, Dexcom
Share and Nightscout) shows *Data Not Collected* [[A6]](https://apps.apple.com/us/app/glucosebar/id6468110131?mt=12).

**Recommendation**

- **Apple: Data Not Collected.** This one is clear-cut: there's no partner code, and everything that leaves the Mac is
  end-to-end encrypted or stays on the person's own devices.
- **Google: "No"**, the owner's reading.
  - The relays are covered by the end-to-end exemption.
  - Nightscout is covered by the own-account FAQ.
  - The integrations and the backup stay on the person's own devices or accounts.
  - LibreView and Tidepool are the person's own accounts, under the provider's own privacy policy, and the developer
    never gets them.
- **The two weak points**, if a reviewer reads strictly:
  - LibreView and Tidepool are health services, not the FAQ's "drive or cloud storage".
  - The relays see a long-lived random public key.
- **If Play rejects the Data safety form**, the fallback is the conservative draft in
  [Google Play: Data safety…](#google-play-data-safety-health-apps-and-permission-declarations-drafts), minus Name and
  Other info if preferred. That draft says *Yes*, encrypted in transit, deletion possible, and lists the opt-in uploads
  as collected, optional, for *App functionality*, not shared. Optionally add *Device or other IDs* for the relay key.
  Saying more than needed carries no penalty; saying less than Play thinks is true does.
- **The privacy page must match either answer.** It lists every flow and says the developer receives nothing. It was
  corrected on 2026-11-11 where the code said more:
  - Bluetooth is on by default once someone follows.
  - The GitHub version's daily update check.
  - The backup encrypted to the wearer's own key.
  - What the relays see.
  - LibreView setting the active sensor.
  - The Mac's Juggluco search.

**The exact clicks**

- **Play Console › App content › Data safety** (the saved draft says *Yes*):
  1. *Data collection and security*: **Does your app collect or share any of the required user data types? → No**.
     The data-type pages go away.
  2. Next, Preview, **Submit**.
- **App Store Connect › Sukrara › App Privacy**:
  1. **Get Started → No, we do not collect data from this app**, then Save.
  2. **Publish**. The Privacy Policy URL https://sukrara.mauri.app/privacy is already set for en-US and es-ES.

**Names and trademarks.** Abbott claims "Libre", the butterfly logo, the sensor's look and the colour yellow; use is
allowed only to identify Abbott's products [[T1]](https://play.google.com/store/apps/details?id=com.abbott.adc.freestyle.libre.us). Apple forbids third-party brands in the app name/icon without
approval [[A4]](https://developer.apple.com/app-store/review/guidelines/); Garmin forbids its marks in marketing without consent [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html). So: the name stays **Sukrara**, the icon
never shows a sensor or yellow butterfly, listings say "works with FreeStyle Libre 3 sensors" (nominative use, like
Juggluco's listing [[P1]](https://play.google.com/store/apps/details?id=tk.glucodata)) plus "FreeStyle Libre and LibreView are trademarks of Abbott. Sukrara is not affiliated with
or endorsed by Abbott" (already in the README disclaimer). No "LibreView" in titles or screenshots' headlines.

**GPL-3.0-or-later in stores.** Distributing binaries requires the Corresponding Source. Play, the Mac dmg and the
Connect IQ store all allow a link: each release must tag the exact commit **and** the Juggluco revision compiled into
the native core (today an unpinned local checkout: pin it as a submodule or record the hash in the release notes),
and the app's About page links to the source. GPL's "no further restrictions" conflicts with store terms only for the
Mac App Store (the long-standing App Store/GPL debate). That debate is about distributing *someone else's* GPL code
under the App Store's terms; the Mac binary contains only the owner's own code (every commit under `apps/macos` is
his) plus NostrSDK (MIT) and Apple's frameworks, and a copyright holder isn't bound by his own licence, so he can ship
it there. An outside contribution to the Mac app needs the contributor's permission for the App Store (an additional
permission in that change) before it ships there. Juggluco's own GPLv3 code is compatible (Android only).

**Costs**

| Item | Cost | When |
|---|---|---|
| Apple Developer Program (Developer ID, notarization) | 99 USD / year [[A1]](https://developer.apple.com/programs/) | before the first notarized release |
| Google Play developer account (personal) | 25 USD once [[V2]](https://developer.android.com/developer-verification/guides/faq) | before the closed test |
| Android Developer Console | 0 (not needed: Play Console registers outside-Play apps too) [[V2]](https://developer.android.com/developer-verification/guides/faq)[[V3]](https://developer.android.com/blog/posts/android-developer-verification-rolling-out-to-all-developers-on-play-console-and-android-developer-console) | — |
| Homebrew tap, IzzyOnDroid, F-Droid, Obtainium | 0 | — |
| Garmin Connect IQ (free app) | 0 [[C1]](https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html) | — |
| D-U-N-S / legal entity | not needed (personal account) | — |
| **Total** | **99 USD/year + 25 USD once** | |

**Effort and timeline**

| Step | Who | Effort | Calendar |
|---|---|---|---|
| Enrol in Apple Developer Program | user | 30 min + approval (hours–days) | week 1 |
| Developer ID cert + notarytool profile, first notarized dmg | user (cert, keychain) + agent | 1 h | week 1 |
| Homebrew tap + cask + auto-bump workflow | agent | 2 h | week 1 |
| Sparkle 2 + appcast on the site + EdDSA key | agent (user keeps the key) | 1 day | week 2 |
| Play developer account + identity verification | user | 1 h + verification (days) | week 1–2 |
| Release keystore, `play`/`full` flavors, rename to `app.mauri.sukrara`, migration screen | agent (user stores the key) | 2–3 days | week 2 |
| Privacy page, listing texts, screenshots (synthetic data), Health/FGS/exact-alarm/data-safety forms, FGS demo video | agent drafts, user submits | 1 day | week 2 |
| Closed test: 12 testers × 14 days, then production access + review | user recruits testers | — | weeks 3–5 |
| IzzyOnDroid request (Fastlane metadata, release-signed APK) | agent | 0.5 day | week 3 |
| F-Droid main repo (reproducible build, submodules) | agent | 2–4 days | later |
| Connect IQ store | user (account) + agent | 0.5 day | when the watch app exists |

## Recommendation

**Mac**: pay for the Apple Developer Program and ship **notarized** dmg/zip with **Sparkle 2** updates from the
website; serve developers with an **own Homebrew tap** from the same release; submit to `homebrew/cask` once it's
notable. **Mac App Store** (2026-11-11, #186): go, as a second, sandboxed build of the same app
([review risk](#mac-app-store-review-risk-2026-11-11-186)), TestFlight first.

**Android**: one release key, package **`app.mauri.sukrara`**, two flavors. **Google Play** (the reinstated account,
production only, live since 0.14.5) for everyone; **GitHub + Obtainium** and **IzzyOnDroid** for the full flavor (with
its own update check; the root features are in both); register the package and key for developer verification in the same Play Console account before the
2027 global rollout. F-Droid main repo later, with reproducible builds.

**Garmin**: Connect IQ Store, free, display-only claims.

**Next steps, in order**

1. *(user)* Enrol in the Apple Developer Program (99 USD/year, legal name as seller).
2. *(user)* Create the Developer ID Application certificate and the `sukrara` notarytool profile (NEXT.md §5).
3. *(agent)* First notarized release with the existing scripts; Homebrew tap + cask + auto-bump; README/site
   `brew` instructions.
4. *(agent)* Sparkle 2 in the Mac app, appcast on sukrara.mauri.app. *(user)* keeps the EdDSA private key backup.
5. ~~*(user)* Create the Google Play developer account~~ Done 2026-11-10: the old account was reinstated, the app
   created, our key set for Play App Signing, API access set up ([as set up](#google-play-the-account-and-app-as-set-up-2026-11-10)).
6. *(user)* Generate and back up the release keystore (an agent can script it; the user owns the file and passwords).
7. *(agent)* Rename to `app.mauri.sukrara`, `play`/`full` flavors, `SCHEDULE_EXACT_ALARM` in `play`, migration screen
   in the last `.poc` build, settings export/import, Juggluco core pinned. Done: the rename, settings export / import,
   the pinned core, the flavors and `tools/release/play-bundle.sh` (2026-11-10, [Flavors](#flavors)); the migration
   screen was dropped (the app starts clean). The owner then kept `USE_EXACT_ALARM` and the root features in `play`
   (2026-11-11); `play` only leaves out the updater.
8. *(agent)* Privacy page, store listing (with the not-a-medical-device statement and Abbott disclaimer), synthetic
   screenshots, Fastlane metadata, FGS demo video script; drafts of the Health apps, data safety, FGS and exact-alarm
   answers. *(user)* submits the forms (only the account owner can). Done: the privacy page and the drafts
   ([Data safety, Health apps and permission declarations](#google-play-data-safety-health-apps-and-permission-declarations-drafts)).
   Done 2026-11-11: the store listing (en + es), the exact-alarm, FGS and full-screen-intent texts, the phone
   screenshots and the feature graphic (outside the repo), entered in Play Console the same day except Data safety
   and the FGS declaration ([Play Console, in order](#google-play-what-the-owner-does-in-play-console-in-order)). Open:
   the demo video (the emulator one was rejected; the owner records it, #185), an upload script.
9. ~~Recruit 12 testers, closed test 14 days~~ Not required for the reinstated account; internal testing for
   the first builds, then production directly (no beta track).
10. Our key is the Play App Signing key (done 2026-11-10); developer verification for outside-Play installs follows
    from the Play registration of `app.mauri.sukrara` with that key.
11. ~~*(agent)* IzzyOnDroid inclusion request~~ Dropped 2026-11-13: IzzyOnDroid rejects AI-written apps (above). Obtainium link on the site.
12. F-Droid main repo from 2027-01-15 (its 3-month rule; [#191](https://github.com/mauriciabad/sukrara/issues/191)); Connect IQ store when the watch app exists *(user creates the Garmin account)*.

**Only the user can**: pay (Apple, Google), verify identity (Apple, Google Payments profile), own the accounts
(Apple ID with 2FA, Play Console, Garmin), create the Developer ID certificate on their Mac, hold the release
keystore and Sparkle EdDSA key, submit policy declarations, recruit testers, and decide on medical-device risk.

## Risks

- **Medical-device classification** (EU MDR rule 3.3 / Play's "software interfacing with medical device hardware")
  could force a "Medical Device Apps" declaration Sukrara can't back with a certification → Play rejection or
  removal. Mitigation: display/convenience framing, the sideload channel as fallback.
- **Abbott**: a trademark or ToS complaint can pull the Play listing (reported for Juggluco [[P2]](https://forum.fudiabetes.org/t/juggluco-back-on-play-store/15038)); the LibreView
  upload uses an unofficial API.
- **Closed-test drop-outs** restart the 14-day clock [[G6]](https://support.google.com/googleplay/android-developer/answer/14151465)[[G7]](https://www.choicely.com/blog/google-play-12-tester-rule).
- **Developer verification** may tighten (the advanced flow is new, and F-Droid's position is unresolved [[V4]](https://techaiwire.com/articles/android-developer-verification-enforcement-four-countries/));
  losing the release key makes the package unregistrable [[V2]](https://developer.android.com/developer-verification/guides/faq) — two backups.
- **Team ID change** on the Mac when moving to the paid team (Keychain prompt, new App Group container).
- **Homebrew tap trust** rules have changed twice in 2026 [[H6]](https://brew.sh/7.0.0-migration-guide/); recheck the cask instructions on each Homebrew major.

## Sources

All seen **2026-10-18**. "3rd-party" = not the platform owner.

- [H1] Homebrew 5.0.0 release notes — https://brew.sh/2025/11/12/homebrew-5.0.0/
- [H2] Homebrew/brew #20755, removing `--no-quarantine` — https://github.com/Homebrew/brew/issues/20755
- [H3] TomatoBar #102, cask disabled 2026-09-02 (3rd-party) — https://github.com/ivoronin/TomatoBar/issues/102
- [H4] Homebrew, Acceptable Casks — https://docs.brew.sh/Acceptable-Casks
- [H5] Example taps: livecheck, auto-bump, postflight quarantine (3rd-party) — https://github.com/nelsonlove/homebrew-tap/pull/3, https://github.com/EricAndrechek/homebrew-tap, https://github.com/HibernalGlow/homebrew-tap
- [H6] Homebrew 7.0.0 migration guide (tap trust) — https://brew.sh/7.0.0-migration-guide/
- [H7] Homebrew/brew #22472, `brew trust` — https://github.com/Homebrew/brew/pull/22472
- [A1] Apple Developer Program — https://developer.apple.com/programs/
- [A2] Apple, Enrollment — https://developer.apple.com/help/account/membership/program-enrollment/
- [A3] Apple, Membership details (Developer ID, notarization) — https://developer.apple.com/programs/whats-included/
- [A4] App Review Guidelines (1.4.1, 2.4.5, 2.5, 4.1, 5.1.3, 5.2) — https://developer.apple.com/app-store/review/guidelines/
- [A5] Bluetooth sandbox entitlement — https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.device.bluetooth
- [A6]–[A13] seen 2026-11-11 (3rd-party): GlucoseBar — https://apps.apple.com/us/app/glucosebar/id6468110131?mt=12; Sugar Sense: Menu Bar Glucose — https://apps.apple.com/us/app/sugar-sense-menu-bar-glucose/id6796828695?mt=12; Glucose Graph — https://apps.apple.com/us/app/glucose-graph/id1668560499?mt=12; nightguard — https://apps.apple.com/us/app/nightguard/id1116430352; Sugarmate's removal — https://twitter.com/sugarmateapp/status/1495892882749800450; Shuggah's removal — https://appshunter.io/ios/app/1586789452, https://www.diabetes.co.uk/forum/threads/shuggah-app-vanished.210952/; Spike's certificate — https://medium.com/trit1dtech/devastating-news-for-diy-t1d-community-apple-tries-to-clamp-down-on-distribution-of-spike-app-ef57138b6163
- [A14] Apple, App privacy details on the App Store (seen 2026-11-11) — https://developer.apple.com/app-store/app-privacy-details/
- [S1] Sparkle documentation (2.9) — https://sparkle-project.org/documentation/
- [G1] Play Console Help, Closure of inactive developer accounts — https://support.google.com/googleplay/android-developer/answer/11605267
- [G2] XDA, inactive-account policy (2021, 3rd-party) — https://www.xda-developers.com/google-play-policy-crack-down-on-dormant-accounts/
- [G3] Reinstating / new account after inactivity closure (3rd-party) — https://mrhamo.com/blog/reinstate-google-play-developer-account-closed-inactivity/, https://magiskmodule.gitlab.io/blog/google-play-console-has-old-inactive-account-in-it-how-do-i-create-a-new-developer-account-to-publish-app/
- [G4] Play Console Help, Create and set up your app (package names) — https://support.google.com/googleplay/android-developer/answer/9859152
- [G5] Play Console Help, account types and required information — https://support.google.com/googleplay/android-developer/answer/13628312
- [G6] Play Console Help, App testing requirements for new personal developer accounts — https://support.google.com/googleplay/android-developer/answer/14151465
- [G7] 12-tester rule explained, organization exemption (3rd-party) — https://www.choicely.com/blog/google-play-12-tester-rule, https://ontest.app/blog/google-play-12-testers-14-days-requirement-explained
- [G8] Play Console Help, Target API level requirements — https://support.google.com/googleplay/android-developer/answer/11926878
- [G9] Play Console Help, Health apps declaration form — https://support.google.com/googleplay/android-developer/answer/14738291
- [G10] Play Console Help, Health Content and Services — https://support.google.com/googleplay/android-developer/answer/16679511
- [G11] Play Console Help, Permissions and APIs that access sensitive information (exact alarms) — https://support.google.com/googleplay/android-developer/answer/16558241
- [G12] Play Console Help, Foreground service and full-screen intent requirements — https://support.google.com/googleplay/android-developer/answer/13392821
- [G13] Play policy, Device and Network Abuse — https://support.google.com/googleplay/android-developer/answer/16559646
- [G14] Play Console Help, Data safety section — https://support.google.com/googleplay/android-developer/answer/10787469
- [G15] Play Console Help, Play App Signing — https://support.google.com/googleplay/android-developer/answer/9842756
- [V1] Android developer verification — https://developer.android.com/developer-verification
- [V2] Developer verification FAQ — https://developer.android.com/developer-verification/guides/faq
- [V3] Android Developers Blog, verification rolling out to all developers — https://developer.android.com/blog/posts/android-developer-verification-rolling-out-to-all-developers-on-play-console-and-android-developer-console
- [V4] Enforcement in four countries; F-Droid 2.0 (3rd-party) — https://techaiwire.com/articles/android-developer-verification-enforcement-four-countries/, https://pinggy.io/blog/f_droid_2_0_android_developer_verification/
- [V5] Register your app on open source platforms — https://developer.android.com/developer-verification/guides/open-source-app-registration
- [R1] MDCG 2019-11 (software qualification/classification, MDR Annex VIII 3.3) — https://health.ec.europa.eu/document/download/b45335c5-1679-4c71-a91c-fc7a4d37f12b_en?filename=mdcg_2019_11_en.pdf
- [R2] 21 CFR 862.1350 — https://www.ecfr.gov/current/title-21/chapter-I/subchapter-H/part-862/subpart-B/section-862.1350
- [R3] FDA product code PJT — https://www.accessdata.fda.gov/scripts/cdrh/cfdocs/cfpcd/classification.cfm?id=PJT
- [P1] Juggluco on Google Play — https://play.google.com/store/apps/details?id=tk.glucodata
- [P2] FUDiabetes forum, Juggluco back on Play (3rd-party) — https://forum.fudiabetes.org/t/juggluco-back-on-play-store/15038
- [P3] xDrip+ installed from GitHub (3rd-party) — https://forum.fudiabetes.org/t/upgrade-to-libre-3-from-libre-2-using-xdrip-on-android/14774
- [P4] Juggluco's Data safety on Google Play (seen 2026-11-11) — https://play.google.com/store/apps/datasafety?id=tk.glucodata&hl=en
- [F1] Obtainium releases (1.7.0) — https://github.com/ImranR98/Obtainium/releases
- [F2] F-Droid Inclusion Policy — https://f-droid.org/docs/Inclusion_Policy/
- [F3] F-Droid Anti-Features — https://f-droid.org/docs/Anti-Features/
- [F4] IzzyOnDroid App Inclusion Policy / new app inclusions — https://izzyondroid.org/docs/general/AppInclusionPolicy/, https://izzyondroid.org/contributing/NewAppInclusions/
- [F5] Accrescent, The Future of Accrescent — https://accrescent.app/blog/posts/the-future-of-accrescent/
- [F6] Accrescent publishing requirements — https://accrescent.app/docs/guide/appendix/requirements/
- [C1] Garmin Connect IQ Developer Agreement (Exhibit A) — https://developer.garmin.com/downloads/connect-iq/sdks/agreement.html
- [C2] Garmin, Submit an app — https://developer.garmin.com/connect-iq/submit-an-app/
- [C3]–[C22] seen 2026-11-16: Garmin's SDK list — https://developer.garmin.com/downloads/connect-iq/sdks/sdks.json;
  [C4] Garmin forum, ConnectIQ Docker image and GitHub Action — https://forums.garmin.com/developer/connect-iq/f/discussion/303170/connectiq-docker-image-and-github-action;
  [C5] matco/connectiq-tester (Dockerfile, tester.sh) — https://github.com/matco/connectiq-tester;
  [C6] monkeyc and monkeydo on Linux (3rd-party) — https://nettek.ca/blog/monkeyc-and-monkeydo-garmin-linux/;
  [C7] ciqkit — https://github.com/JohannesHoh/ciqkit; [C8] rules_ciq — https://github.com/semolina-solutions/rules_ciq;
  [C9] ues-widget #14, the CLI can't answer 2FA — https://github.com/dnullproject/ues-widget/issues/14;
  [C10] garth, Deprecating Garth — https://github.com/matin/garth/discussions/222;
  [C11] python-garminconnect #337, 429 at sign-in — https://github.com/cyberjunky/python-garminconnect/issues/337;
  [C12] coachd #31, CI with a dedicated account — https://github.com/stefiix92/coachd/pull/31;
  [C13] BartSte/garmin-connect-iq, CI with the CLI — https://github.com/BartSte/garmin-connect-iq;
  [C14] foulee #466, token.json from a browser sign-in — https://github.com/EnO33/foulee/issues/466;
  [C15] Garmin forum, Developer Key lost (Garmin's answer) — https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/402228/developer-key-lost;
  [C16] foulee #467, release workflow, manual upload — https://github.com/EnO33/foulee/issues/467;
  [C17] garmin-connectiq-release-action — https://github.com/blackshadev/garmin-connectiq-release-action;
  [C18] Garmin, Changes to the Connect IQ Store — https://forums.garmin.com/developer/connect-iq/b/news-announcements/posts/changes-to-the-connect-iq-store;
  [C19] Garmin forum, upload API request — https://forums.garmin.com/developer/connect-iq/i/bug-reports/connect-iq-upload-applications-updates-to-store-with-the-batch-api;
  [C20] connectiq-starter ("not automatable") — https://github.com/oleg-koval/connectiq-starter;
  [C21] Garmin forum, beta apps — https://forums.garmin.com/developer/connect-iq/f/discussion/3643/beta-testing-uploaded-app/55912;
  [C22] GitHub, self-hosted runners and public repositories — https://docs.github.com/en/actions/security-for-github-actions/security-guides/security-hardening-for-github-actions#hardening-for-self-hosted-runners
- [C23]–[C37] seen 2026-11-16: [C23] Garmin, Beta Apps — https://developer.garmin.com/connect-iq/core-topics/beta-apps/;
  [C24] garmin-russia-trains #4, beta app id and install workaround — https://github.com/andreiyurik/garmin-russia-trains/pull/4;
  [C25] Garmin forum, "App-id deviates" — https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/443221/two-apps-stuck-in-pending-since-aug-31-replacement-upload-rejected-with-a-misleading-manifest-id-error/2059294;
  [C26] Garmin, Connect IQ brand guidelines (icon, hero) — https://developer.garmin.com/brand-guidelines/connect-iq/;
  [C27] Garmin forum, image size limits — https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/427625/i-want-nice-things-reasonable-image-size-limitations;
  [C28] Garmin, We want you to feel seen (hero images) — https://forums.garmin.com/developer/connect-iq/b/news-announcements/posts/we-want-you-to-feel-seen;
  [C29] foulee #468, store visuals — https://github.com/EnO33/foulee/issues/468;
  [C30] Garmin forum, 4000-character limit — https://forums.garmin.com/developer/connect-iq/f/discussion/7753/ciq-store-doesn-t-enforce-4000-char-limit-while-typing-only-after-captcha;
  [C31] Garmin, Connect IQ App Review Guidelines (2021-10-13) — https://developer.garmin.com/connect-iq/app-review-guidelines/;
  [C32] Garmin forum, the Internet permission's wording — https://forums.garmin.com/developer/connect-iq/f/discussion/6588/where-does-the-permission-send-receive-information-to-from-the-internet-come-from;
  [C33] Garmin forum, watch face permissions — https://forums.garmin.com/developer/connect-iq/f/discussion/6328/how-to-specify-permissions-for-watch-face-deployment;
  [C34] the5krunner, Connect IQ store delays (2026-10-16) — https://the5krunner.com/2026/10/16/connect-iq-store-delays/;
  [C35] Garmin forum, review delays — https://forums.garmin.com/developer/connect-iq/f/connect-iq-web-store/445602/in-review-delay-multiple-watch-faces-pending-approval-some-for-7-days-already;
  [C36] Sugar Sense Watch Face (store listing) — https://apps.garmin.com/en-US/apps/5bf02aaf-f9da-40d9-aded-76bb8158fb52;
  [C37] GlucoPulse (store listing) — https://apps.garmin.com/en-US/apps/b309a480-c7f4-4dca-b2ec-ca1f4fd63cc2
- [C38]–[C40] seen 2026-11-23: [C38] Garmin forum, store translations — https://forums.garmin.com/developer/connect-iq/i/bug-reports/ciq-fitcontribution-and-ciq-store-translations-are-not-displayed-on-gcm-and-gc-web;
  [C39] Garmin forum, uploads above a certain size — https://forums.garmin.com/developer/connect-iq/i/bug-reports/bug-can-t-upload-app-above-certain-size;
  [C40] Garmin forum, the 15 MB limit — https://forums.garmin.com/developer/connect-iq/f/discussion/212864/15mb-upload-limit-for-app-iq-file
- [T1] Abbott trademark notice (via its Play listings and site, 3rd-party summary) — https://play.google.com/store/apps/details?id=com.abbott.adc.freestyle.libre.us
