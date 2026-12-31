# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Deterministic guards for the repo rules in CLAUDE.md. Python 3.9 stdlib only; run through tools/check/run.sh.

Scope: the per-app rules scan the apps (apps/*) and contracts/; the frozen PoC (poc/) is checked by java, secrets and
large only (it is frozen). A file named by a registry (surfaces.json, allow.json) that doesn't exist is a 'pending
file' NOTE (counted in one line; --pending lists them) while tools/check/strict is absent; once it exists, it fails.

Modes
  --staged              the index (pre-commit): static rules fail, coupling rules only remind
  --commit-msg FILE     coupling rules with the message's trailers (commit-msg hook); strict for merge commits, and for
                        words once tools/check/words-strict is there
  --range A..B          a branch / push / PR: everything strict (CI, tools/install.sh)
  --merge-of SHA        re-judge a past merge commit the way the commit-msg hook judges a merge
  --pending             list every pending file (otherwise only counted)
  --only NAME           `coupling` (the rules on what changed together: parity, features, changes, words), `static` (all
                        the others), or one static check by the name it reports (what its self-tests run)
Checks
  parity      path groups that must change together (parity.json), skip: 'Parity-skip: <group>: <reason>'
  features    app code changes need docs/FEATURES.md, skip: 'Features-skip: <reason>'
  changes     a change to an app's paths (contracts/apps/apps.json) without a change file (changes/*.md) naming the
              app, skip: 'Changes-skip: <reason>': a NOTE, a failure once tools/check/features-strict exists (nobody is
              asked about the other apps without one); a change file that doesn't parse (its apps, kind, bullet;
              changes/README.md) fails
  words       one word per thing (GLOSSARY.md, read by this check): a text the change adds or edits (Android strings en and
              es, the Mac's string catalog, the Garmin apps' strings, the website's pages and interface words, store
              texts) never has a word that is in bold on one of its '_Avoid_' lines: wrong in any sense, in that
              language, plurals and Spanish verb forms included. The other words to avoid are wrong for one thing only:
              a NOTE lists them, with the thing (except allow.json 'words_common', right nearly everywhere). Right
              after all: allow.json 'words_ok' (the phrase it is right in, the reason), or 'Words-skip: <word>:
              <reason>' for the change. Not judged: a text that was already there (also moved), search words
              (*_keywords), code, links, docs. The glossary itself: no word in bold is part of a name.
              A NOTE for all of it while tools/check/words-strict is absent; once it exists, it fails.
  twins       the Windows app follows the Mac app file by file (apps/windows/PORTING.md, twins.json): every Mac source
              file is listed with its Windows twin, as pending (with its feature) or as the Mac's alone (with why), and
              apps/windows/PARITY.md is up to date (whole tree); a change to a Mac file that has a twin changes the twin
              too, skip: 'Parity-skip: windows: <reason>' (a twin changed alone is only told)
  parity-globs  every glob in parity.json (group sides, features) matches a tracked file: a dead glob turns its group
              off without a word. Whole tree.
  java        no .java source (Android is Kotlin only)
  header      new source files carry the GPL SPDX header (a file moved out of poc/ counts as new); vendored upstream
              code (allow.json 'vendored': path, license, its header text, NOTICE, reason) carries upstream's license
              header instead, and its NOTICE is tracked (paths)
  secrets     nsec/private keys/tokens in added lines; secrets/, keys, APKs, build dirs as paths
  large       blobs over allow.json large_bytes
  rewritten   the history from before the #254 rewrite never comes back: none of tools/check/rewritten.json's old
              commits is an ancestor of what's checked (a stale branch, worktree or stash merged into the new history
              would bring every old picture back). Only where those commits exist (an old clone): a fresh clone passes.
  images      new images only under docs/img, poc/spikes/*/evidence, assets/brand, res, website/src/assets; full-phone
              captures flagged; a new or changed docs picture is WebP (allow.json img_webp, except img_webp_ok) and
              within IMG_BUDGET (img_budget, except img_budget_ok); tools/img/webp.py converts
  looks       the drawings of what a person wears: the Android drawables and the catalogue code are what tools/looks/gen.py
              makes of contracts/sensor/sensors.json, contracts/pump/{sets,pumps}.json, contracts/pens/pens.json and the
              Mac's SVGs
  pebble      the Pebble apps (apps/pebble): the files gen.py writes from the contracts are current, no JavaScript, test
              code or log line in the app and the face
  assistants  the spoken commands, as code in Kotlin and Swift, are what tools/assistants/gen.py makes of
              contracts/assistants/sentences
  strings     new hardcoded UI text in Android Kotlin; each module's values/ and values-es/ keys in sync
  cleartext   the app permits cleartext only to loopback (network_security_config, for Juggluco): every
              http:// / ws:// literal or "http"/"ws" scheme in Android Kotlin and Mac Swift, and every place that opens a
              connection, must be on allow.json's cleartext_ok / network_ok lists (with the reason). Whole tree.
  card-surface  one graph everywhere and the freshness steps everywhere (the user, 2026-10-21: a badge moved on one
              surface only; the status bar kept a 20-min-old value as if current; "things like this cannot happen
              again"). Whole tree, every app, from THE registry contracts/graph/surfaces/surfaces.json:
              a file that calls the card renderer (GlucoseCard.draw / image / face) must be a registered file of the
              surface it names; the CardSurface enums list exactly the registry; a glyph surface takes its value from
              GlucoseCard.face (a place that only speaks: from THE sentence, A11y, naming its surface, which asks
              GlucoseCard.face itself); every surface is rendered by the cross-surface tests (the registry's 'tests').
  card-api    outside the renderer's files ('owners'), the renderer's namespaces (every top-level Kotlin object /
              Swift enum in them that paints, i.e. has a function taking a Canvas / CGContext, found automatically
              so a new painter is covered the moment it exists; plus the registry's 'api' keys, e.g. Freshness)
              may only be used through the members 'api' lists: a surface never lays out or draws a card element
              itself, nor judges a reading's age (Freshness.of / look) or uses an old staleness threshold.
  card-text   no file (outside the renderer and the tests) writes a glucose value itself (string templates /
              drawText / Text with sgv or mgdl, LO / HI literals): it shows the look's text (GlucoseCard.face), so a
              new surface that skips the renderer fails too. Data and event text (CSV, logs, an alert's reading) is
              listed in the registry's value_text_ok with the reason; a single line is marked '// card-ok: <why>'.
  trend       THE trend (#204, contracts/trend): one module per platform works it out (Android :core:model
              TrendRate.kt, Mac SukraraCore TrendRate.swift) at one place (allow.json 'trend_annotate_ok'), and every arrow,
              word, output and alert reads the reading's trend. Fails on: the sensor's own rate (`sensorRate`) in app code
              outside allow.json 'sensor_rate_ok' (the model, storage, the wire codecs, device records; each with the
              reason); a write of a reading's trend (Kotlin `copy(… trend =` / `Reading(… trend =`, also wrapped over
              lines, or a fifth `Reading(` argument; Swift `Reading(… trend:`; the
              Mac's setter is internal to SukraraCore) outside
              TrendRate; `TrendRate.annotate(` outside 'trend_annotate_ok'; a Nightscout direction name or a trend arrow
              glyph in a string literal outside the TrendAngle files (Android graph/TrendAngle.kt, Mac SukraraGraph
              Freshness.swift) and allow.json 'trend_names_ok' (the xDrip+ broadcast's own rule). Whole tree.
  clock       every clock time goes through THE clock formatter with the one 24-hour setting (Android :core:graph
              ClockText.kt, Mac SukraraCore Clock.swift, Windows Sukrara.Core Clock.cs; no own hour24 flag or time
              formatter elsewhere)
  debug       debug code is compiled out of release builds: Android DebugReceiver / DebugFakes / DebugRelays / Synthetic* in
              src/debug (never named in src/main or src/release, manifests included); Mac debugsend / DebugFakes /
              Synthetic* only inside #if DEBUG or in the snapshot / test targets
  debug-docs  docs/FEATURES.md, docs/QA.md and docs/DEVELOPMENT.md name only debug commands the code has (#111: they
              kept `cmd sensorEnd`, `--es stage`, … long after the code dropped them): every `--e<type> <extra>` is one
              a command in Android src/debug reads, with that type; every command (`debug.NAME`, `NAME --e…`,
              `NAME …`, `DebugReceiver NAME`, a bare `NAME` in a sentence about debug commands) is one of DebugFakes'
              actions, and each doc names all of them; every `sukrara-snap <surface>` is one of its surfaces (`-es` =
              Spanish); every SUKRARA_* switch is read by some code or tool. A line that isn't about these is marked
              debug-docs-ok. Whole files.
  settings    THE settings schema contracts/settings/settings.json (the user, 2026-10-21: settings must not diverge
              across platforms): generated SettingsSpec.kt/.swift up to date; every entry on both platforms or 'only'
              with the reason; alert 'path's are fields of contracts/alerts/SPEC.md §3 and options 'alertKind' its
              kinds; 'mirrorExcept' only on mirrored '{kind}' rows; no stored key written by hand
              (Android *PreferencesKey("…"), Mac forKey: "…" / @AppStorage("…"), Windows new SettingSpec<…>("…")): keys come from SettingsSpec.Keys;
              number settings only through the one input pattern (NumberDialog / NumberSettingRow; NumberSpec values
              only from the generated file). Whole tree.
  states      complete flows (the user, 2026-10-21: "There's no way to unmute! On any platform"): every '## ' feature
              section of docs/FEATURES.md has a '**States and exits**' paragraph (each state a user can enter, where
              it shows, how to change and leave it, on every platform), unless allow.json 'states_pending' lists the
              section with the reason. A new section fails without one; a listed section that has one fails too
              (take it off the list). Whole file at the change's revision.
  durations   every user-visible duration goes through THE formatter (the user, 2026-10-21: "Showing 60 min and 120
              min is long, 1 h and 2 h is better. This applies everywhere in the UI; the mistake is repeated in many
              places"): Android :core:model Durations.kt, Mac SukraraCore Durations.swift, Windows Durations.cs, cases in contracts/settings/durations.json.
              Fails on a minute count written by hand: a string template / format with a number followed by min / m
              (Kotlin, Swift, C#), a minutes placeholder in strings.xml outside the duration_* keys, the Words duration
              formats used outside Durations. Logs and data are exempt (log calls, tests, a line marked
              '// duration-ok: <why>', allow.json 'durations_ok' files with the reason). Whole tree.
  greyed      nothing is greyed without its reason (docs/SETTINGS.md §2; the owner, 2026-12-16: "users may not understand
              why it is disabled"). Android: outside :core:designsystem, an `enabled =` given to anything but a gesture or
              back handler (GREY_NOT_UI) is only the `usable` of a `Greyable(reason) { usable -> … }` around it; no
              composable takes an `enabled: Boolean` (it takes `greyed: Greyed?`, the shared rows have nothing else), nor
              fades itself (alpha 0.38, `alphaForEnabled`) or sets `disabled()`. Mac: `.disabled(` and `isEnabled =` only in
              Greyed.swift: everything else is `.greyed(reason)`. Windows: `IsEnabled =` (C#, XAML) only in Greyable.cs. An empty reason fails. What isn't a greyed control is in
              allow.json 'greyed_ok' (path, a piece of the line, the reason). Whole tree.
  back        every page goes back the same way (#341: "Many new settings pages don't have proper back gesture animation";
              docs/FEATURES.md "Screen motion"). Android app source: Back is ScreenHost's and the open pages are
              AppBackStack's, so only their files touch the platform's back (BackHandler, NavigationBackHandler,
              OnBackPressedCallback, onBackPressed…), a back stack (NavBackStack, NavDisplay, NavHost) or ScreenHost
              itself, and a new AppRoute says its parent to compile (sealed). A page's own Back is
              PageBackHandler; a back arrow outside the shared scaffold calls LocalPageBack. No manifest turns the
              back gesture's preview off. What isn't a page (a window, a site in
              a WebView) is in allow.json 'back_ok' (path, a piece of the line, the reason). Whole tree.
  fixtures    the source fixtures are their generator's output: for each contracts/sources/<source>/generate.py whose
              folder changed, the folder at the change's revision is copied to a temp dir, the generator runs there
              (python3 -I) and every .json it writes must equal the committed one (edit the generator, never its
              output). Stdlib generators only write next to themselves.
  compose-rule  an Android test takes its Compose rule from androidx.compose.ui.test.junit4.v2 (#300). The first
              version's goes on in whatever thread a background load ends in, so a page that loads an app's icon was now
              and then drawn by two threads at once and the test failed. Changed files.
  format      changed Mac Swift files pass `swift format lint --strict` (apps/macos/.swift-format; fix with
              `swift format --in-place`). Skipped with a NOTE where no Swift toolchain is installed (the Linux CI
              rules job: the mac job lints the whole package). Kotlin formatting is Spotless in `./gradlew check`;
              `run.sh --format` runs both platforms over the whole tree.
  prerelease  every alpha / beta / rc / dev version in the Android version catalog (apps/android/gradle/libs.versions.toml
              [versions]) is listed in allow.json 'prerelease_ok' with that exact version and the reason no stable one
              will do (#81: a beta UI library shipped in a release candidate). A listed entry that is stable now, or
              names a version the catalog doesn't have, fails too (take it off the list). android-release.sh prints the
              list for the release notes. Whole file.
  paths       every file and folder these checks name (Clock, Durations, SettingsSpec, the registries, …) is tracked: a
              check pointed at a moved file guards nothing (#88: the durations check named a model path that no
              longer existed). A pending file while tools/check/strict is absent, a failure once it exists. The
              folders / globs they scan and qa.json's paths match a tracked file. Whole tree.
  room-schema no migrations, ever (the owner, 2026-11-10: "a fresh start, no backwards compatibility for anything,
              databases included"): a database of another version is replaced by an empty one (DataModule's
              destructive fallback; DatabaseSchemaTest). A committed Room schema (apps/android/*/schemas/<database>/
              <version>.json) never changes (phones have that version's identity hash: Room refuses a changed schema
              under the same version); a schema change bumps the version, commits the new file and deletes the old
              one (only the current version is kept, so an old one goes only when a newer one replaces it). No
              migration code in Android sources (Migration, addMigrations, AutoMigration, runMigrationsAndValidate).
  reused      a setting shown in a second place says what it does there (the owner, 2026-11-15: Graph's "Sensor
              time left" row reused in Sensor end without words for that page). Mac: a control's label (Toggle,
              Picker, LabeledContent, Stepper, label: / title:) written in two files of the settings and setup windows
              is one setting in two places: it is listed in allow.json 'reused_ok' with the words each place has (its
              section header, footer or own label); a listed label in fewer than two files fails too. Android: the
              settings search index is checked by SameWordsTest (a row on two kinds of page differs in title or group).
              Whole tree.
  platforms   public apps (apps.json grouped by features.json) have one page per platform in apps/pages.json,
              in English and Spanish on the website and in both Google Play descriptions (docs/20). Each app's
              tests compare its About links with these pages. Whole tree.
  parity-features  who has which feature (docs/64-feature-parity.md): THE registry contracts/features/features.json, judged
              by tools/features/features.py. Whole tree: every FEATURES.md section, Features page tile, setting, surface,
              source and pump belongs to a feature, and every platform people use says whether it has it, or why not. A
              change: a new change file names its 'features'; a platform that has one of them too and isn't in the change
              is answered (its app in 'apps', 'part: … #issue' in the registry, or 'not-<platform>: <reason>'); a platform
              gains a feature only with its own files, or 'Registry-fix: <reason>'. A NOTE for all of it while
              tools/check/features-strict is absent; once it exists, it fails.
  qa          prints the docs/QA.md sections the change touches
"""
import collections
import fnmatch
import functools
import html
import importlib.util
import json
import os
import re
import shutil
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "release"))
import versions  # noqa: E402  the registry of apps and the change files (tools/release/versions.py)
sys.path.insert(0, os.path.join(HERE, "..", "windows"))
import twins  # noqa: E402  each Mac file's Windows twin (tools/windows/twins.py)
sys.path.insert(0, os.path.join(HERE, "..", "features"))
import features  # noqa: E402  the registry of features (tools/features/features.py)

ROOT = subprocess.run(["git", "rev-parse", "--show-toplevel"], cwd=HERE, capture_output=True, text=True,
                      check=True).stdout.strip()


ANDROID = "apps/android/"
MAC = "apps/macos/"
CONTRACTS = "contracts/"
POC = "poc/"
STRICT = "tools/check/strict"
ANDROID_MAIN = ANDROID + "*/src/main/*"  # fnmatch: '*' crosses '/'
ANDROID_KT = ANDROID + "*/src/main/kotlin/*.kt"
MAC_SOURCES = MAC + "Sources/"
WIN = "apps/windows/"
WIN_SOURCES = WIN + "src/"
# The iPhone app: its own Swift. The rules, the card and the network are the Mac's packages, and apps/ios/App/Mac holds
# links to the Mac app's own files: checked there, once (parity.json 'shared').
IOS = "apps/ios/"
IOS_SOURCES = (IOS + "App/", IOS + "Widget/", IOS + "Shared/", IOS + "Sensor/Sources/")
SWIFT_SOURCES = (MAC_SOURCES,) + IOS_SOURCES
GLOSSARY = "GLOSSARY.md"
KT_MODEL = ANDROID + "core/model/src/main/kotlin/app/mauri/sukrara/core/model/"


def git(*args, binary=False, ok=False):
    r = subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=not binary)
    if r.returncode and not ok:
        sys.exit("git %s failed: %s" % (" ".join(args), r.stderr if not binary else r.stderr.decode()))
    return r.stdout if r.returncode == 0 else ("" if not binary else b"")


def load(name):
    with open(os.path.join(HERE, name)) as f:
        return json.load(f)


def match(path, globs):
    return any(fnmatch.fnmatchcase(path, g) for g in globs)


RENAMES = ("-M", "-l0")


class Blobs:
    """File contents through one `git cat-file --batch` process, each blob read once: the whole-tree checks read every
    app file several times, and a process per read took minutes. Specs are `<rev>:<path>`, `:<path>` the index
    (GIT_INDEX_FILE included, as the self-tests use)."""

    def __init__(self):
        self.proc = None
        self.cache = {}

    def get(self, spec):
        if spec not in self.cache:
            if self.proc is None:
                self.proc = subprocess.Popen(["git", "cat-file", "--batch"], cwd=ROOT, stdin=subprocess.PIPE,
                                             stdout=subprocess.PIPE)
            self.proc.stdin.write(spec.encode() + b"\n")
            self.proc.stdin.flush()
            line = self.proc.stdout.readline()
            head = line.split()
            data = None
            if line.endswith((b" missing\n", b" ambiguous\n")) or len(head) != 3 or not head[2].isdigit():
                pass  # no such file at that revision (the spec, which may hold spaces, is echoed back)
            elif head[1] == b"blob":
                data = self.proc.stdout.read(int(head[2]))
                self.proc.stdout.read(1)  # the newline after the contents
            else:  # a tree / commit: not a file
                self.proc.stdout.read(int(head[2]) + 1)
            self.cache[spec] = data
        return self.cache[spec]


BLOBS = Blobs()


class Change:
    """Files (path -> (status, new mode)) and added lines (path -> [(line, text)]) between two trees."""

    def __init__(self, diff_args, rev):
        self.rev = rev  # "" = the index, else a commit
        self.base = diff_args[0] if len(diff_args) == 2 else "HEAD"  # what it is compared with
        self.files = {}
        self.origin = {}  # renamed / copied path -> where it came from
        self.sha = {}  # path -> new blob id
        self.score = {}  # renamed / copied path -> similarity (100: the same bytes)
        self._sizes = None
        # Renames are detected (a moved file is R and its unchanged lines aren't "added"), so a tree move such as
        # spikes/ -> poc/spikes/ isn't re-checked as thousands of new files. -l0: no rename-detection limit.
        for line in git("diff", "--raw", "--no-abbrev", *RENAMES, "--no-ext-diff", *diff_args).splitlines():
            meta, _, paths = line.partition("\t")
            path = paths.split("\t")[-1]
            parts = meta.split()
            if len(parts) >= 5:
                self.files[path] = (parts[4][0], parts[1])
                self.sha[path] = parts[3]
                if parts[4][0] in "RC":
                    self.origin[path] = paths.split("\t")[0]
                    self.score[path] = int(parts[4][1:] or 0)
        self.added = {}
        path, n = None, 0
        for line in git("diff", "-U0", "--no-color", *RENAMES, "--no-ext-diff", *diff_args).splitlines():
            if line.startswith("+++ "):
                path = line[6:] if line.startswith("+++ b/") else None
            elif line.startswith("@@"):
                m = re.search(r"\+(\d+)", line)
                n = int(m.group(1)) if m else 0
            elif line.startswith("+") and path:
                self.added.setdefault(path, []).append((n, line[1:]))
                n += 1

    def new(self, path):
        """Added, or moved / copied out of the frozen PoC into an app (a move doesn't make PoC code clean)."""
        st = self.files[path][0]
        return st == "A" or (st in "RC" and self.origin.get(path, "").startswith(POC) and not path.startswith(POC))

    def changed(self, path):
        """Added, modified, or moved with other bytes (a plain move or copy keeps what was already judged)."""
        st = self.files[path][0]
        return st in "AM" or (st in "RC" and self.score.get(path, 0) < 100)

    def live(self):
        """Added or modified regular files (no deletions, no symlinks, no submodules)."""
        return [p for p, (s, mode) in self.files.items() if s != "D" and mode.startswith("100")]

    def blob(self, path, binary=False):
        data = BLOBS.get("%s:%s" % (self.rev, path))
        if binary:
            return data or b""
        # as text mode read it: UTF-8 with universal newlines
        return (data or b"").decode("utf-8", "replace").replace("\r\n", "\n").replace("\r", "\n")

    def size(self, path):
        """Blob size; all changed files' sizes come from one `git cat-file --batch-check` (a tree move has thousands)."""
        if self._sizes is None:
            shas = sorted({s for s in self.sha.values() if s.strip("0")})
            out = subprocess.run(["git", "cat-file", "--batch-check=%(objectname) %(objectsize)"], cwd=ROOT,
                                 input="\n".join(shas) + "\n", capture_output=True, text=True).stdout
            self._sizes = {}
            for line in out.splitlines():
                sha, _, n = line.partition(" ")
                if n.isdigit():
                    self._sizes[sha] = int(n)
        return self._sizes.get(self.sha.get(path, ""), 0)


class Report:
    def __init__(self, list_pending=False):
        self.items = []
        self.pending_files = []
        self.list_pending = list_pending

    def pending(self, files, path, check, what):
        """True (and noted) when a file a registry names doesn't exist yet: a NOTE while tools/check/strict is absent,
        then a failure."""
        if path in files:
            return False
        if STRICT in files:
            self.add("FAIL", check, "%s doesn't exist (%s). Fix the registry or write the file." % (path, what))
        elif path not in [p for p, _, _ in self.pending_files]:
            self.pending_files.append((path, check, what))
        return True

    def add(self, level, check, text):
        self.items.append((level, check, text))

    def failed(self):
        return any(lv == "FAIL" for lv, _, _ in self.items)

    def show(self):
        for lv, check, text in self.items:
            print("%s [%s] %s" % (lv, check, text.replace("\n", "\n    ")))
        if self.pending_files:
            print("NOTE [pending] %d files named by the registries don't exist yet (fail once %s exists)%s" % (
                len(self.pending_files), STRICT, ":" if self.list_pending else "; run.sh --pending lists them."))
            if self.list_pending:
                for path, check, what in self.pending_files:
                    print("    %s  (%s: %s)" % (path, check, what))


def trailers(messages, key):
    out = []
    for m in messages:
        out += [v.strip() for v in re.findall(r"(?im)^%s:[ \t]*(.+)$" % re.escape(key), m)]
    return out


def skipped(values, group, groups):
    """A 'Parity-skip: <group>: reason' covers that group; one without a known group name covers all."""
    for v in values:
        m = re.match(r"([\w-]+)\s*:\s*(\S.*)", v)
        if m and m.group(1) in groups:
            if m.group(1) == group:
                return True
        elif v:
            return True
    return False


def check_parity(ch, messages, strict, rep):
    """Judged on the change alone: a counterpart merged earlier in the round doesn't count (it may be older work);
    a branch that only ports or only starts a change says so with a Parity-skip trailer."""
    cfg = load("parity.json")
    names = {g["name"] for g in cfg["groups"]}
    skips = trailers(messages, "Parity-skip")
    shared = cfg["shared"]

    def side(g, s):
        """'mac', or 'mac (iphone too)' where all it names is built into the iPhone app as well."""
        both = s == shared["side"] and all(match(p, shared["files"]) for p in g["sides"][s])
        return "%s (%s too)" % (s, shared["with"]) if both else s
    for g in cfg["groups"]:
        touched = {s: sorted(p for p in ch.files if match(p, globs)) for s, globs in g["sides"].items()}
        trig = [s for s in g.get("trigger", list(g["sides"])) if touched[s]]
        missing = [s for s in g["sides"] if not touched[s]]
        if not trig or not missing or skipped(skips, g["name"], names):
            continue
        lines = [g["why"] + "."]
        for s in g["sides"]:
            if touched[s]:
                lines.append("changed %s: %s" % (side(g, s), ", ".join(touched[s][:4]) + (" …" if len(touched[s]) > 4 else "")))
        for s in missing:
            lines.append("NOT changed %s: %s" % (side(g, s), ", ".join(g["sides"][s])))
        lines.append("Port the change, or add a commit-message trailer:  Parity-skip: %s: <reason>" % g["name"])
        level = "FAIL" if strict and g.get("level") == "fail" else "WARN"
        rep.add(level, "parity:" + g["name"], "\n".join(lines))


def load_twins(ch):
    """apps/windows/twins.json at the change's revision ({} when it isn't there)."""
    text = ch.blob(twins.TWINS)
    return json.loads(text)["files"] if text.strip() else {}


def check_twins_coupling(ch, messages, strict, rep):
    """twins, the coupling rule: see the module doc. Judged on the change alone, as check_parity."""
    mac, win = twins.one_sided(ch.files, load_twins(ch))
    if skipped(trailers(messages, "Parity-skip"), "windows", {g["name"] for g in load("parity.json")["groups"]} | {"windows"}):
        return
    if mac:
        rep.add("FAIL" if strict else "WARN", "twins", "The Windows app does what the Mac app does (apps/windows/PORTING.md), but these changed on the Mac only:\n"
                + "\n".join("%s  (its twin: %s)" % (m, ", ".join(t)) for m, t in mac[:12]) + ("\n…" if len(mac) > 12 else "")
                + "\nPort the change, or add a commit-message trailer:  Parity-skip: windows: <reason>")
    if win:
        rep.add("NOTE", "twins", "%d Windows file(s) changed without the Mac file they follow (%s%s): if what Sukrara does changed, the\n"
                "Mac does it too." % (len(win), ", ".join(w for w, _ in win[:3]), " …" if len(win) > 3 else ""))


def check_twins(ch, rep):
    """twins, the list: see the module doc. Whole tree at the change's revision."""
    files = tree_files(ch)
    if not any(f.startswith(WIN) for f in files):
        return
    listed, features = load_twins(ch), ch.blob(twins.FEATURES)
    bad = twins.problems(files, listed, features)
    for b in bad:
        rep.add("FAIL", "twins", b)
    if not bad:
        lines = {f: (ch.blob(twins.MAC + f) or "").count("\n") for f in listed}
        if ch.blob(twins.PARITY) != twins.parity(listed, features, lines):
            rep.add("FAIL", "twins", "%s is stale: run python3 tools/windows/twins.py and commit it." % twins.PARITY)


def check_parity_globs(ch, rep):
    """A glob that matches no tracked file never fires: the group looks guarded and isn't (r-parity: three such groups)."""
    cfg = load("parity.json")
    files = tree_files(ch)
    named = [(g["name"] + " " + side, globs) for g in cfg["groups"] for side, globs in g["sides"].items()]
    named += [("features " + k, v) for k, v in cfg["features"].items() if not k.startswith("_")]
    named.append(("shared", cfg["shared"]["files"]))
    for where, globs in named:
        for glob in globs:
            if not any(fnmatch.fnmatchcase(p, glob) for p in files):
                rep.add("FAIL", "parity-globs", "tools/check/parity.json %s: '%s' matches no tracked file. Point it at the\n"
                        "real files, or drop the side / group (say why in _about) when that platform has no such code." % (where, glob))


def check_features(ch, messages, strict, rep):
    """Judged on the change alone (a long integration branch touching FEATURES.md once must not cover everything)."""
    f = load("parity.json")["features"]
    every = set(ch.files)
    readme = any(match(p, f["readme"]) for p in every)
    if readme and not any(match(p, f["site"]) for p in every):
        rep.add("NOTE", "features", "README.md changed but not the website's Features page (website/src/content/docs/features.mdx\n"
                "and es/): if what Sukrara does changed, the page says so too.")
    code = sorted(p for p in ch.files if match(p, f["code"]))
    if not code:
        return
    if not any(match(p, f["docs"]) for p in every) and not trailers(messages, "Features-skip"):
        rep.add("FAIL" if strict else "WARN", "features",
                "App code changed (%s%s) but docs/FEATURES.md did not.\n"
                "Every behaviour change updates the catalog in the same change; for refactors/tests/fixes that keep\n"
                "the behaviour add a trailer:  Features-skip: <reason>" % (", ".join(code[:3]), " …" if len(code) > 3 else ""))
    if not readme:
        rep.add("NOTE", "features", "README.md not changed: if what Sukrara does changed, the README and the website's Features page\n"
                "say so too.")


def registry_apps(ch):
    """contracts/apps/apps.json at the change's revision ([] when it isn't there)."""
    text = ch.blob(versions.REGISTRY)
    return versions.load_apps(text) if text.strip() else []


def check_change_files(ch, rep):
    """Every change file the change adds or edits parses: apps of the registry, kind fix | feature, a bullet."""
    apps = registry_apps(ch)
    for p in sorted(ch.live()):
        if versions.is_change_file(p):
            try:
                versions.parse_change(ch.blob(p), [a["id"] for a in apps] or None)
            except ValueError as e:
                rep.add("FAIL", "changes", "%s: %s (the format: changes/README.md)" % (p, e))


def check_changes(ch, messages, strict, rep):
    """A change to an app's paths (contracts/apps/apps.json) comes with a change file naming the app, or says why not
    with 'Changes-skip: <reason>' (internal work: refactors, tests, tooling). A NOTE while tools/check/features-strict is
    absent; once it exists it fails: without a change file nobody is asked about the other apps (docs/64)."""
    if trailers(messages, "Changes-skip"):
        return
    named = set()
    for p in ch.live():
        if versions.is_change_file(p):
            try:
                named.update(versions.parse_change(ch.blob(p))["apps"])
            except ValueError:
                pass  # check_change_files says what's wrong
    for app in registry_apps(ch):
        touched = sorted(p for p in ch.files if versions.concerns(app, p))
        if touched and app["id"] not in named:
            rep.add("FAIL" if strict and features.STRICT in tree_files(ch) else "NOTE", "changes",
                    "%s changed (%s%s) without a change file naming %s: add changes/<slug>.md\n"
                    "(changes/README.md) if a person notices it, else the trailer  Changes-skip: <reason>"
                    % (app["name"], ", ".join(touched[:3]), " …" if len(touched) > 3 else "", app["id"]))


def check_platforms(ch, rep):
    """#451: a platform's first public app needs a page even while its feature parity is still 'building'."""
    def fail(message):
        rep.add("FAIL", "platforms", message)

    path = "contracts/apps/pages.json"
    try:
        apps = registry_apps(ch)
        platforms = json.loads(ch.blob(features.REGISTRY))["platforms"]
        pages = json.loads(ch.blob(path))
        known = {a["id"] for a in apps}
        public = {a["id"] for a in apps if not a.get("unreleased")}
        claimed = collections.Counter(a for p in platforms for a in p["apps"])
        for app in sorted(set(claimed) | known):
            if claimed[app] != 1 or app not in known:
                fail("%s: each app in %s must belong to exactly one platform in %s." % (app, versions.REGISTRY, features.REGISTRY))
        expected = {p["id"]: p["name"] for p in platforms if public.intersection(p["apps"])}
    except (ValueError, KeyError, TypeError) as e:
        return fail("Check %s, %s and %s: %s" % (versions.REGISTRY, features.REGISTRY, path, e))
    if pages != expected:
        fail("%s must list the public platforms: %s. Update About, both website languages and store copy." %
             (path, json.dumps(expected, ensure_ascii=False)))
    for slug, name in expected.items():
        for prefix, title in [("", "Sukrara for "), ("es/", "Sukrara para ")]:
            file = "website/src/content/docs/%s%s.mdx" % (prefix, slug)
            if "title: " + title + name not in ch.blob(file).splitlines():
                fail("%s needs its own page titled %s%s." % (file, title, name))

    # Check only the current Play drafts. Watch listings describe a dependency; Apple's listing deliberately
    # avoids other platforms (docs/20, App Review 2.3.10). A mention elsewhere in the report doesn't count.
    report = ch.blob("docs/20-publishing.md")
    for lang in ("en-US", "es-ES"):
        label = "docs/20-publishing.md: Google Play full description, " + lang
        found = re.search(r"\*\*Full description, " + lang + r"\*\* \((\d+) characters\):\n\n```text\n(.*?)\n```", report, re.S)
        if not found:
            fail(label + " is missing.")
            continue
        count, text = found.groups()
        if len(text) > 4000 or len(text) != int(count):
            fail("%s is %d characters (says %s, limit 4000)." % (label, len(text), count))
        for platform in platforms:
            name = platform["name"]
            mentioned = re.search(r"\b" + re.escape(name) + r"\b", text)
            if platform["id"] in expected and not mentioned:
                fail("%s: missing %s." % (label, name))
            elif platform["id"] not in expected and mentioned:
                fail("%s: %s is not public." % (label, name))


def check_feature_registry(ch, rep):
    features.check_tree(ch.blob, rep, features.STRICT in tree_files(ch))


def check_feature_change(ch, messages, strict, rep):
    """The change files it adds, against the registry: which platforms with the same feature are left without a word."""
    added = []
    for p in sorted(ch.live()):
        if versions.is_change_file(p) and ch.files[p][0] == "A":
            try:
                added.append((p, versions.parse_change(ch.blob(p))))
            except ValueError:
                pass  # check_change_files says what's wrong
    apps = {a["id"]: a for a in registry_apps(ch)}
    features.check_change(ch.blob, lambda p: (BLOBS.get("%s:%s" % (ch.base, p)) or b"").decode("utf-8"), added,
                          lambda app: app in apps and any(versions.concerns(apps[app], p) for p in ch.files),
                          bool(trailers(messages, "Registry-fix")), rep, strict and features.STRICT in tree_files(ch))


SECRET_PATHS = re.compile(r"(^|/)(secrets|build|\.build|\.gradle|\.kotlin|\.cxx)/|\.(jks|keystore|p12|pem|key|apk|aab|ipa|dmg)$"
                          r"|(^|/)(local\.properties|info\.dat|sensor\.json)$")
SECRET_TEXT = [
    (re.compile(r"\bnsec1[02-9ac-hj-np-z]{50,}"), "a Nostr private key (nsec1…)"),
    (re.compile(r"\bncryptsec1[02-9ac-hj-np-z]{50,}"), "an encrypted Nostr key (ncryptsec1…)"),
    (re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----"), "a PEM private key"),
    (re.compile(r"\b(ghp|gho|ghs)_[A-Za-z0-9]{30,}|\bgithub_pat_[A-Za-z0-9_]{30,}"), "a GitHub token"),
    (re.compile(r"\bAKIA[0-9A-Z]{16}\b"), "an AWS key"),
    (re.compile(r"\bxox[abp]-[A-Za-z0-9-]{10,}"), "a Slack token"),
]
HEADER_HELP = ("    // Sukrara — https://github.com/mauriciabad/sukrara\n    // Copyright (C) 2026 Maurici Abad\n"
               "    // SPDX-License-Identifier: GPL-3.0-or-later\n    (# for py / sh / yml, <!-- --> for xml)")
# upstream license headers start after a comment opener / XML declaration and a copyright line or two
VENDORED_HEAD_LINES = 20


def vendored_entry(path, allow):
    """The allow.json 'vendored' entry whose path covers [path] (upstream code with its own license), or None."""
    return next((v for v in allow.get("vendored", []) if fnmatch.fnmatchcase(path, v["path"])), None)
IMAGE = re.compile(r"\.(png|jpe?g|webp|gif|heic)$", re.I)
# The docs pictures' size budget per file (allow.json img_budget: where it applies); tools/img/webp.py encodes to it.
IMG_BUDGET = 300 * 1024
IMG_FIX = "python3 -I tools/img/webp.py %s  (lossless WebP, near-lossless over the budget; rewrites the references)"
UI_TEXT = re.compile(r'\bText\(\s*"((?:[^"\\]|\\.)*)"'
                     r'|setTextViewText\([^,]+,\s*"((?:[^"\\]|\\.)*)"'
                     r'|\b(?:title|text|contentDescription|placeholder|supportingText)\s*=\s*"((?:[^"\\]|\\.)*)"'
                     r'|makeText\([^,]+,\s*"((?:[^"\\]|\\.)*)"')
NOT_WORDS = re.compile(r"\$\{[^}]*\}|\$\w+|mg/dL|mmol/L|Sukrara|Libre 3|dBm|n?c?r?y?p?t?sec1|https?://\S+")
STRING_KEY = re.compile(r'<(string|plurals)\s+name="([^"]+)"([^>]*)>')
# Debug commands that replace the sensor or make up data must not exist in a release build (2026-10-18: `cmd sensorEnd` on
# the user's release build faked a sensor over the real one; 2026-10-19: the release app never shows a value, an alert,
# a treatment or a sensor state that isn't real). The apps compile them out: Android src/debug, Mac #if DEBUG / test targets.
DEBUG_NAMES = re.compile(r"\b(DebugReceiver|DebugFakes|DebugRelays|Synthetic\w*)\b")
DEBUG_FILE = re.compile(r"(^|/)(DebugReceiver|DebugFakes|DebugRelays|Synthetic\w*)\.kt$")
MAC_DEBUG_NAMES = re.compile(r"\b(debugsend|DebugFakes|Synthetic\w*)\b")
# the Garmin apps (apps/garmin/<app>, apps/garmin/shared): each release jungle builds its app's source/ and the shared
# folders it names; the face's debug case loader is apps/garmin/aura/source-cases, the tests are test/ folders
GARMIN_SOURCE = "apps/garmin/"
GARMIN_DEBUG_SOURCE = "apps/garmin/aura/source-cases/"
GARMIN_NOT_RELEASE = re.compile(r"^apps/garmin/[^/]+/(source-cases|test|build)/|^apps/garmin/shared/test/")
GARMIN_JUNGLE = re.compile(r"^apps/garmin/(aura|app|field)/monkey\.jungle$")
GARMIN_DEBUG_NAMES = re.compile(r"\b(AuraCases\w*|AuraDump|AuraCaseTable)\b")
ANDROID_DEBUG_DIRS = ("/src/debug/", "/src/test/", "/src/androidTest/", "/src/testDebug/")
MAC_DEBUG_TARGETS = (MAC + "Tests/", MAC_SOURCES + "sukrara-snap/")  # the iPhone has none: its App/Debug is inside #if DEBUG
WIN_DEBUG_TARGETS = (WIN + "tests/", WIN_SOURCES + "Sukrara.Snap/")
# Windows: code that makes data up
WIN_DEBUG_NAMES = re.compile(r"\b(\w*Synthetic\w*|FixtureWearer|Fake\w+)\b")


def outside_debug(text):
    """(line number, text) of Swift or C# lines that a release build compiles: not inside an `#if DEBUG` branch, also one that
    asks for more (`#if DEBUG && targetEnvironment(simulator)`)."""
    out, stack = [], []  # one entry per open #if: is the current branch `DEBUG`?

    def debug(condition):
        return "||" not in condition and "DEBUG" in [c.strip() for c in condition.split("&&")]

    for n, l in enumerate(text.splitlines(), 1):
        s = l.strip()
        if s.startswith("#if"):
            stack.append(debug(s[3:]))
            continue
        if s.startswith(("#elseif", "#elif")):  # Swift, C#
            if stack:
                stack[-1] = debug(s[7:])
            continue
        if s.startswith("#else"):
            if stack:
                stack[-1] = False
            continue
        if s.startswith("#endif"):
            if stack:
                stack.pop()
            continue
        if not any(stack) and not s.startswith("//"):
            out.append((n, l))
    return out


def check_debug(ch, rep):
    """debug: see the module doc. Whole tree at the change's revision."""
    for p in tree_files(ch):
        if p.startswith(ANDROID) and not any(d in p for d in ANDROID_DEBUG_DIRS):
            if DEBUG_FILE.search(p):
                rep.add("FAIL", "debug", "%s: debug fakes live in the module's src/debug/ only (compiled out of release builds)." % p)
                continue
            if not (p.endswith(".kt") or p.endswith("AndroidManifest.xml")) or "/src/" not in p:
                continue
            for n, l in code_lines(ch.blob(p) or ""):
                m = DEBUG_NAMES.search(l)
                if m:
                    rep.add("FAIL", "debug", "%s:%d names %s outside src/debug: a release build must not contain debug fakes\n"
                            "(they replace the sensor or make up data). Register it from src/debug (its own manifest / code)." % (p, n, m.group(1)))
        elif p.startswith(SWIFT_SOURCES) and p.endswith(".swift") and not p.startswith(MAC_DEBUG_TARGETS):
            for n, l in outside_debug(ch.blob(p) or ""):
                m = MAC_DEBUG_NAMES.search(l)
                if m:
                    rep.add("FAIL", "debug", "%s:%d %s outside #if DEBUG: debug commands and fakes are compiled out of release\n"
                            "builds (wrap it in #if DEBUG, or move it to the sukrara-snap / test targets)." % (p, n, m.group(1)))
        elif p.startswith(WIN_SOURCES) and p.endswith(".cs") and not p.startswith(WIN_DEBUG_TARGETS):
            for n, l in outside_debug(ch.blob(p) or ""):
                m = WIN_DEBUG_NAMES.search(re.sub(r'"(?:[^"\\]|\\.)*"', '""', l))
                if m:
                    rep.add("FAIL", "debug", "%s:%d %s outside #if DEBUG: made-up data and fakes are compiled out of release builds\n"
                            "(wrap it in #if DEBUG, or move it to Sukrara.Snap / the tests)." % (p, n, m.group(1)))
        elif p.startswith(GARMIN_DEBUG_SOURCE) and p.endswith(".mc"):
            text = ch.blob(p) or ""
            for m in re.finditer(r"(?m)^((?:\(:\w+\)\s*\n)*)(?:module|class|function)\s+(\w+)", text):
                if "(:debug)" not in m.group(1):
                    rep.add("FAIL", "debug", "%s: %s without (:debug): everything in apps/garmin/aura/source-cases/ is\n"
                            "debug-only, so a release build strips it even if a jungle ever names the folder." % (p, m.group(2)))
        elif p.startswith(GARMIN_SOURCE) and p.endswith(".mc") and not GARMIN_NOT_RELEASE.search(p):
            for n, l in code_lines(ch.blob(p) or ""):
                m = GARMIN_DEBUG_NAMES.search(l)
                if m:
                    rep.add("FAIL", "debug", "%s:%d names %s: the Garmin face's debug code (the case loader) lives in\n"
                            "apps/garmin/aura/source-cases/ only, which no release jungle builds." % (p, n, m.group(1)))
        elif GARMIN_JUNGLE.search(p):
            text = ch.blob(p) or ""
            if re.search(r"source-cases|build/cases|test", text) or \
                    not re.search(r"(?m)^base\.sourcePath = source(;\.\./shared/[a-z]+|;\.\./sdk/source/read)*$", text):
                rep.add("FAIL", "debug", "%s must build source/ and shared folders only ('base.sourcePath = source;\n"
                        "../shared/<folder>…', and the SukraraFace barrel's ../sdk/source/read: the default takes every\n"
                        "folder, the debug case loader's source-cases/, the tests and build/ too)." % p)


# The docs that name debug commands (#111: they listed `cmd sensorEnd`, `--es stage`, … long after the code dropped them).
DEBUG_DOCS = ("docs/FEATURES.md", "docs/QA.md", "docs/DEVELOPMENT.md")
SNAP_MAIN = MAC_SOURCES + "sukrara-snap/main.swift"
# code: DebugFakes' actions (`PREFIX + "SYNTHETIC" to ::synthetic`) and the extras its commands read
CODE_COMMAND = re.compile(r'\bPREFIX\s*\+\s*"([A-Z][A-Z0-9_]*)"')
CODE_EXTRA = re.compile(r'\bget(String|Int|Long|Boolean|Float|Double)Extra\(\s*"(\w+)"')
SNAP_CASE = re.compile(r'^\s*case\s+"([a-z][a-z-]*)"\s*:', re.M)
EXTRA_TYPE = {"s": "String", "i": "Int", "l": "Long", "z": "Boolean", "f": "Float", "d": "Double"}
# docs: `am broadcast` extras, the action, a command written as `NAME --e…` / `NAME …` / `DebugReceiver NAME`, a bare
# `NAME` on a line about debug commands, `sukrara-snap <surface>|…`, SUKRARA_* environment switches
DOC_EXTRA = re.compile(r"--e([szilfd])\s+([A-Za-z_]\w*)")
DOC_ACTION = re.compile(r"\bdebug\.([A-Z][A-Z0-9_]*)\b")
DOC_COMMAND = re.compile(r"`(?:DebugReceiver\s+)?([A-Z][A-Z0-9]*(?:_[A-Z0-9]+)*)(?=\s+(?:\[?--e[szilfd]\b|…))")
DOC_BARE = re.compile(r"`([A-Z][A-Z0-9]*(?:_[A-Z0-9]+)*)`")
DOC_DEBUG_MARK = re.compile(r"DebugReceiver|DebugFakes|[Dd]ebug commands?\b|[Dd]ebug builds?:")
# the end of a sentence (outside code spans), a paragraph or a list item
SENTENCE_END = re.compile(r"`[^`\n]*(?:\n[^`\n]*)?`|\.\s|\n\s*\n|\n\s*- ")


def sentence_ends(text):
    """Where each sentence of a Markdown text ends (scanned from the start, so code spans pair up)."""
    return [m.start() for m in SENTENCE_END.finditer(text) if not m.group(0).startswith("`")] + [len(text)]
DOC_SNAP = re.compile(r"\bsukrara-snap\s+([a-z][a-z-]*(?:\|[a-z][a-z-]*)*)")
DOC_ENV = re.compile(r"\bSUKRARA_[A-Z0-9_]*[A-Z0-9]\b")


def check_debug_docs(ch, rep):
    """debug-docs: see the module doc. The three docs and the code at the change's revision."""
    files = tree_files(ch)
    android = "\n".join(ch.blob(p) or "" for p in files
                        if p.startswith(ANDROID) and "/src/debug/" in p and p.endswith(".kt"))
    commands = set(CODE_COMMAND.findall(android))
    extras = {}
    for kind, name in CODE_EXTRA.findall(android):
        extras.setdefault(name, set()).add(kind)
    snap = ch.blob(SNAP_MAIN) or ""
    surfaces = set(SNAP_CASE.findall(snap))
    found = git("grep", "-h", "-o", "-I", "-E", *(["--cached"] if not ch.rev else []), "-e", "SUKRARA_[A-Z0-9_]+",
                *([ch.rev] if ch.rev else []), "--", "apps", "tools", ".github", ok=True)
    env = set(DOC_ENV.findall(found))
    if not commands:
        return rep.add("FAIL", "debug-docs", "can't find DebugFakes' commands (PREFIX + \"NAME\") in %s*/src/debug/." % ANDROID)
    known = "known: %s" % ", ".join(sorted(commands))
    for doc in DEBUG_DOCS:
        text = ch.blob(doc)
        if not text:
            continue
        lines = text.splitlines()

        def at(i):
            n = text.count("\n", 0, i) + 1
            return n, "debug-docs-ok" in lines[n - 1]

        def fail(i, what):
            n, ok = at(i)
            if not ok:
                rep.add("FAIL", "debug-docs", "%s:%d %s. Fix the doc to what the code has, or add it to the code first\n"
                        "(Android app/src/debug DebugFakes, Mac sukrara-snap / LaunchMode); a line that isn't about these\n"
                        "commands is marked debug-docs-ok." % (doc, n, what))
        for m in DOC_EXTRA.finditer(text):
            flag, name = m.groups()
            if name not in extras:
                fail(m.start(), "names the debug extra '--e%s %s', which no debug command reads (%s)"
                     % (flag, name, ", ".join(sorted(extras))))
            elif EXTRA_TYPE[flag] not in extras[name]:
                fail(m.start(), "passes '%s' as --e%s, but the code reads it with get%sExtra"
                     % (name, flag, "/".join(sorted(extras[name]))))
        named = {(m.start(1), m.group(1)) for rx in (DOC_ACTION, DOC_COMMAND) for m in rx.finditer(text)}
        ends = sentence_ends(text)
        for mark in DOC_DEBUG_MARK.finditer(text):
            end = next(e for e in ends if e > mark.start())
            named |= {(m.start(1), m.group(1)) for m in DOC_BARE.finditer(text, mark.start(), end)}
        for i, name in sorted(named):
            if name not in commands:
                fail(i, "names the debug command %s, which DebugFakes doesn't have (%s)" % (name, known))
        missing = commands - {name for _, name in named}
        if missing:
            rep.add("FAIL", "debug-docs", "%s doesn't name the debug command(s) %s: each of %s lists every command\n"
                    "DebugFakes has (FEATURES.md 'Sensor reminders and countdowns', QA.md 'Emulator', DEVELOPMENT.md\n"
                    "'Debug and test code')." % (doc, ", ".join(sorted(missing)), ", ".join(DEBUG_DOCS)))
        for m in DOC_SNAP.finditer(text):
            for s in m.group(1).split("|"):
                base = s[:-3] if s.endswith("-es") and '"-es"' in snap else s
                if base not in surfaces:
                    fail(m.start(), "names sukrara-snap's surface '%s', which it doesn't have (%s)" % (s, ", ".join(sorted(surfaces))))
        for m in DOC_ENV.finditer(text):
            if m.group(0) not in env:
                fail(m.start(), "names the switch %s, which no code or tool reads" % m.group(0))


CLEARTEXT = re.compile(r"""["'](?:http|ws)(?:["':])""", re.I)
NETWORK = re.compile(r"openConnection\(|newWebSocket\(|Request\.Builder\(|\.toURL\(")
MAC_NETWORK = re.compile(r"URLSession\(|URLSession\.shared|webSocketTask\(|NWConnection\(")
WIN_NETWORK = re.compile(r"\bnew (?:HttpClient|SocketsHttpHandler|HttpClientHandler|ClientWebSocket|TcpClient|UdpClient|Socket)\b"
                         r"|\b(?:HttpClient|ClientWebSocket|WebView2) \w+ = new\(|EnsureCoreWebView2Async|WebRequest\.Create")
# a certificate accepted by our own code: never, nowhere
WIN_TLS = re.compile(r"ServerCertificateCustomValidationCallback|RemoteCertificateValidationCallback|DangerousAccept")


def check_cleartext(ch, rep):
    """cleartext: whole-tree scan of the Android app's main Kotlin, the Mac app's Swift and the Windows app's C# (not only
    the change): a cleartext URL or scheme, or a new place that opens connections, fails unless allow.json lists that exact spot with
    its reason."""
    allow = load("allow.json")
    clear_ok, net_ok = allow["cleartext_ok"], allow["network_ok"]
    where = ["--cached"] if not ch.rev else []
    out = git("grep", "-n", "-I", "-E", "-i", *where, "-e", r"(\"|')(http|ws)(\"|'|:)|openConnection\(|newWebSocket\(|Request\.Builder\(|\.toURL\(",
              *([ch.rev] if ch.rev else []), "--", ANDROID + "*.kt", ok=True)
    mac = git("grep", "-n", "-I", "-E", "-i", *where, "-e", r"(\"|')(http|ws)(\"|'|:)|URLSession\(|URLSession\.shared|webSocketTask\(|NWConnection\(",
              *([ch.rev] if ch.rev else []), "--", *(d + "*.swift" for d in SWIFT_SOURCES), ok=True)
    win = []
    for p in tree_files(ch):
        if p.startswith(WIN_SOURCES) and p.endswith(".cs") and not p.startswith(WIN_DEBUG_TARGETS):
            for n, l in code_lines(ch.blob(p) or ""):
                if WIN_TLS.search(l):
                    rep.add("FAIL", "cleartext", "%s:%d judges a server's certificate itself. Windows does it: remove it." % (p, n))
                if CLEARTEXT.search(l) or WIN_NETWORK.search(l):
                    win.append("%s:%d:%s" % (p, n, l))
    files = set(tree_files(ch))
    for e in clear_ok + net_ok:
        rep.pending(files, e["path"], "cleartext", "allow.json entry")
    nsc = NSC
    xml = ch.blob(nsc)  # the index when checking staged changes
    if re.search(r'<base-config[^>]*cleartextTrafficPermitted="true"', xml):
        rep.add("FAIL", "cleartext", "%s permits cleartext app-wide. Keep the base config off and allow cleartext\n"
                "only per domain (loopback today), with the reason in tools/check/allow.json." % nsc)
    for line in out.splitlines() + mac.splitlines() + win:
        if ch.rev and line.startswith(ch.rev + ":"):
            line = line[len(ch.rev) + 1:]
        path, _, rest = line.partition(":")
        n, _, text = rest.partition(":")
        if text.lstrip().startswith(("//", "*", "/*")) or \
                not (match(path, [ANDROID_MAIN]) or path.startswith((*SWIFT_SOURCES, WIN_SOURCES))):
            continue
        for m in CLEARTEXT.finditer(text):
            if not any(e["path"] == path and e["contains"] in text for e in clear_ok):
                rep.add("FAIL", "cleartext", "%s:%s builds or accepts a cleartext URL (%s…). The app permits cleartext only to\n"
                        "loopback (network_security_config); use https:// / wss://, or add this\n"
                        "exact spot to tools/check/allow.json cleartext_ok with the reason." % (path, n, text.strip()[:60]))
                break
        opens = MAC_NETWORK if path.endswith(".swift") else WIN_NETWORK if path.endswith(".cs") else NETWORK
        if opens.search(text) and not any(e["path"] == path for e in net_ok):
            rep.add("FAIL", "cleartext", "%s:%s opens a connection in a file not on tools/check/allow.json network_ok. Make sure the\n"
                    "URL can only be https:// / wss:// (or loopback), then list the file with the reason." % (path, n))


SURFACES = CONTRACTS + "graph/surfaces/surfaces.json"
# old staleness thresholds (the freshness steps are Freshness.look's)
LEGACY_STALE = re.compile(r"\bSTALE_AFTER\w*|\bstaleAfter\b|(?<!\bcontext\.)\bisStale\b")  # context.isStale: iOS's own word on a Live Activity
# a glucose value turned into text: Kotlin "${r.sgv}" / "$sgv" / sgv.toString(), Swift "\(x.mgdl)" / format(x.mgdl), LO/HI
# literals, and a value drawn as text (drawText / Text with an sgv)
VALUE_FORMAT = re.compile(r'"[^"\n]*\$\{?[\w.?!]*\bsgv\b[^"\n]*"|\bsgv\.toString\(\)|"[^"\n]*\\\([^)]*\b(?:sgv|mgdl)\b[^)]*\)[^"\n]*"'
                          r'|\bunit\.format\([^)]*\bmgdl\b|"(?:LO|HI)"|(?:drawText|\bText)\s*\(.*\bsgv\b'
                          r'|\$"[^"\n]*\{[^}"]*\b(?:Sgv|Mgdl)\b|\b(?:Sgv|Mgdl)\.ToString\(')
# renderer calls a surface makes (Kotlin, Swift and C#)
RENDER_CALL = re.compile(r"\bGlucoseCard\.(draw|image|face|picture|widgetImage|Draw|Image|PictureOf|Face)\s*\(")


def tree_files(ch):
    """Every tracked file at the change's revision (the index for --staged)."""
    if getattr(ch, "_tree", None) is None:
        out = git("ls-files", "--cached", ok=True) if not ch.rev else git("ls-tree", "-r", "--name-only", ch.rev, ok=True)
        ch._tree = out.splitlines()
    return list(ch._tree)


@functools.lru_cache(maxsize=None)  # ten checks read the same two thousand files
def code_lines(text):
    """(line number, text) without comment lines and with trailing // comments cut (good enough for both languages)."""
    out = []
    for n, l in enumerate(text.splitlines(), 1):
        st = l.lstrip()
        if st.startswith(("//", "*", "/*", "///")):
            continue
        out.append((n, re.sub(r"\s//\s.*$", "", l) if "//" in l else l))
    return out


def call_text(code, k, start=0, limit=24):
    """The text of the call starting on code line index k at column start, up to its closing parenthesis (at most limit
    lines: the formatters put one argument per line)."""
    joined, depth, started = "", 0, False
    for i, (_, l) in enumerate(code[k:k + limit]):
        if i == 0:
            l = l[start:]
        for ch_ in l:
            joined += ch_
            if ch_ == "(":
                depth += 1; started = True
            elif ch_ == ")":
                depth -= 1
                if started and depth == 0:
                    return joined
        joined += " "
    return joined


def governed(owner_texts, lang):
    """The renderer's namespaces, found automatically: every top-level Kotlin `object X` / Swift `enum X` / C# `static
    class X` in the owners that paints (has a function taking a Canvas / CGContext). New painters are governed the moment
    they exist."""
    names = set()
    head = re.compile({"swift": r"enum (\w+)\b[^{]*\{", "kt": r"(?:internal |private )?object (\w+)",
                       "cs": r"(?:public |internal )?static (?:partial )?class (\w+)"}[lang])
    painter = re.compile({"swift": r"static func \w+\((?:[^()]|\([^()]*\))*CGContext",
                          "kt": r"fun (?:<[^>]*> )?\w+\((?:[^()]|\([^()]*\))*\bCanvas\b",
                          "cs": r"static [\w<>?\[\], ()]+? \w+\((?:[^()]|\([^()]*\))*\bCanvas\b"}[lang], re.S)
    for text in owner_texts:
        lines = text.splitlines()
        for k, l in enumerate(lines):
            m = head.match(l)
            if not m:
                continue
            body = []
            for b in lines[k + 1:]:
                if b.startswith("}"):
                    break
                body.append(b)
            if painter.search("\n".join(body)):
                names.add(m.group(1))
    return names


def check_card(ch, rep):
    """card-surface + card-api + card-text: see the module doc. Whole tree at the change's revision."""
    try:
        reg = json.loads(ch.blob(SURFACES) or "{}")
    except ValueError:
        rep.add("FAIL", "card-surface", "%s is not valid JSON." % SURFACES)
        return
    files = set(tree_files(ch))
    # the Garmin faces: their own renderers; every registered file and test exists, and only the registered files lay out
    # or draw a face
    garmin = reg.get("garmin") or {}
    drawers = set()
    for s in garmin.get("surfaces", []):
        for f in s.get("files", []) + s.get("tests", []):
            rep.pending(files, f, "card-surface", "surface %s (garmin)" % s["id"])
        drawers |= set(s.get("files", []))
    for p in sorted(f for f in files if f.startswith(GARMIN_SOURCE) and f.endswith(".mc") and f not in drawers
                    and not GARMIN_NOT_RELEASE.search(f)):
        for n, l in code_lines(ch.blob(p) or ""):
            if re.search(r"\bAuraDraw\.draw\(|\bnew AuraModel\(", l):
                rep.add("FAIL", "card-surface", "%s:%d lays out or draws the face outside its registered files (%s garmin)."
                        % (p, n, SURFACES))
    for plat, lang in (("android", "kt"), ("mac", "swift"), ("iphone", "swift"), ("windows", "cs")):
        swift = lang == "swift"
        cfg = reg.get(plat)
        if not cfg:
            rep.add("FAIL", "card-surface", "%s: no '%s' registry." % (SURFACES, plat))
            continue
        if rep.pending(files, cfg["enum"], "card-surface", "%s CardSurface enum" % plat):
            continue  # no renderer yet on this platform: nothing can call it
        owners = sorted(p for p in files if match(p, cfg["owners"]))
        tests = cfg["tests"]
        surfaces = cfg["surfaces"]
        # the platform's enum lists exactly the registry (+ the tests' own surface)
        enum_text = ch.blob(cfg["enum"])
        if swift:
            body = re.search(r"enum CardSurface\b[^{]*\{(.*?)\n\}", enum_text, re.S)
            consts = dict(re.findall(r"case (\w+) = \"([\w-]+)\"", body.group(1))) if body else {}
        elif lang == "cs":
            body = re.search(r"enum CardSurface\b[^{]*\{(.*?)\n\}", enum_text, re.S)
            consts = {name: raw for raw, name in re.findall(r"\[Raw\(\"([\w-]+)\"\)\]\s*(\w+)", body.group(1))} if body else {}
        else:
            body = re.search(r"enum class CardSurface\b.*?\{(.*?);", enum_text, re.S)
            consts = dict(re.findall(r"(\w+)\(\"([\w-]+)\"", body.group(1))) if body else {}
        by_id = {v: k for k, v in consts.items()}
        # platforms that draw with one renderer (the Mac and the iPhone) share its enum: it lists the places of all
        every = {s["id"] for c in reg.values() if isinstance(c, dict) and c.get("enum") == cfg["enum"] for s in c["surfaces"]}
        if set(consts.values()) - {"test"} != every:
            rep.add("FAIL", "card-surface", "%s: CardSurface (%s) and %s %s (%s) list different surfaces. Every place that\n"
                    "shows the card or its value is registered in both." % (cfg["enum"], ", ".join(sorted(consts.values())), SURFACES,
                                                                         plat, ", ".join(sorted(every))))
        const = (lambda c: "." + c) if swift else (lambda c: "CardSurface." + c)
        file_of = {}
        for s in surfaces:
            for f in s["files"]:
                rep.pending(files, f, "card-surface", "surface %s (%s)" % (s["id"], plat))
                file_of.setdefault(f, []).append(s)
        sources = sorted(p for p in files if match(p, cfg["sources"]) and p not in owners and not match(p, tests))
        texts = {p: ch.blob(p) for p in sources}
        api = reg[cfg["api"]]["api"] if isinstance(cfg["api"], str) else cfg["api"]  # another platform's, the same renderer
        value_ok = {e["path"] for e in cfg.get("value_text_ok", [])}
        for e in cfg.get("value_text_ok", []):
            rep.pending(files, e["path"], "card-text", "value_text_ok (%s)" % plat)
        names = governed([ch.blob(o) for o in owners if o.endswith((".kt", ".swift", ".cs"))], lang) | set(api)  # owners hold fonts too
        ref = re.compile(r"(?<![\w])(?:[A-Za-z_][\w]*\.)*(%s)\.(\w+)" % "|".join(sorted(names))) if names else None
        for p, text in texts.items():
            code = [(n, l) for n, l in code_lines(text)]
            raw = text.splitlines()
            mine = file_of.get(p, [])
            mine_consts = {by_id.get(s["id"]) for s in mine}
            for k, (n, l) in enumerate(code):
                m = RENDER_CALL.search(l)
                if m:
                    if not mine:
                        rep.add("FAIL", "card-surface", "%s:%d calls the card renderer (GlucoseCard.%s) but isn't a registered surface. Every\n"
                                "place that shows the card or its value is in %s (and the CardSurface enum), with its sizes,\n"
                                "and is rendered by the cross-surface tests." % (p, n, m.group(1), SURFACES))
                    else:
                        call = call_text(code, k, m.start())
                        named = re.findall(r"CardSurface\.(\w+)" if not swift else r"surface:\s*\.(\w+)", call)
                        if not named and not re.search(r"\.surface\(\)|surface:\s*\w+|\bsurface\b", call):
                            rep.add("FAIL", "card-surface", "%s:%d asks the card renderer without naming its surface." % (p, n))
                        for c in named:
                            if c not in mine_consts:
                                rep.add("FAIL", "card-surface", "%s:%d asks the renderer as %s, which isn't registered for this file in %s." % (
                                    p, n, const(c), SURFACES))
            if ref:
                for n, l in code:
                    for m in ref.finditer(l):
                        obj, member = m.group(1), m.group(2)
                        if lang == "cs" and l[m.start()].islower():
                            continue  # C#: a property that has the type's name (light.Ink.A), not the renderer's type
                        if member not in api.get(obj, []):
                            rep.add("FAIL", "card-api", "%s:%d uses %s.%s, an internal of the card renderer. Surfaces only choose the size, their\n"
                                    "place's settings and the CardPart, and take the value from GlucoseCard.face; the card's layout,\n"
                                    "drawing and freshness stay in the renderer (%s 'api' lists what a surface may call; adding to\n"
                                    "it needs the same thinking as a new surface)." % (p, n, obj, member, SURFACES))
            for n, l in code:
                if LEGACY_STALE.search(l) and "card-ok" not in raw[n - 1]:
                    rep.add("FAIL", "card-api", "%s:%d uses an old staleness threshold. The freshness steps are GlucoseCard.face's." % (p, n))
            # no file formats a glucose value itself (a new surface that skips the renderer included), except data and
            # event text listed in the registry's value_text_ok
            if p not in value_ok:
                for n, l in code:
                    if VALUE_FORMAT.search(l) and "card-ok" not in raw[n - 1]:
                        rep.add("FAIL", "card-text", "%s:%d (%s) writes a glucose value itself. Show the look's text (GlucoseCard.face)\n"
                                "so it follows the card (LO / HI, struck at 5 min, gone at 20 min); a file that writes values as\n"
                                "data or event text goes on %s value_text_ok with the reason, a single line is marked\n"
                                "'// card-ok: <why>'." % (p, n, ("surface " + ", ".join(s["id"] for s in mine)) if mine else "not a registered surface", SURFACES))
            if not swift and re.search(r"CardSurface\.(TEST|Test)\b", text):
                rep.add("FAIL", "card-surface", "%s: CardSurface.TEST is for tests only." % p)
        # each surface names itself in its files; a glyph surface asks GlucoseCard.face, or speaks THE sentence (A11y
        # asks GlucoseCard.face for the surface it is given)
        for s in surfaces:
            c = by_id.get(s["id"])
            if s.get("pending") or any(f not in files for f in s["files"]):
                continue  # not built yet (Windows: twins.json says when), or noted above
            joined = "\n".join(ch.blob(f) for f in s["files"])
            if c and not re.search(re.escape(const(c)) + r"\b", joined):
                rep.add("FAIL", "card-surface", "surface '%s' (%s) never names %s in its files %s: move the entry to the files that\n"
                        "draw it, or remove the surface from %s and the enum." % (s["id"], plat, const(c), ", ".join(s["files"]), SURFACES))
            # the surface among the call's own arguments (no nested call before it)
            spoken = c is not None and re.search(r"\b(?:A11y\.\w+|GlucoseCard\.accessibilityLabel)\([^()]*" + re.escape(const(c)) + r"\b", joined)
            if s["kind"] == "glyph" and not re.search(r"GlucoseCard\.[fF]ace\(", joined) and not spoken:
                rep.add("FAIL", "card-surface", "glyph surface '%s' (%s) must take the value / trend / freshness from GlucoseCard.face." % (s["id"], plat))
        # every surface is rendered by a cross-surface test
        harness = "\n".join(ch.blob(p) for p in sorted(files) if match(p, tests))
        for s in surfaces:
            c = by_id.get(s["id"])
            if s.get("pending") or any(f not in files for f in s["files"]):
                continue  # the surface isn't written yet
            if c and const(c) not in harness and ('"%s"' % s["id"]) not in harness:
                rep.add("FAIL", "card-surface", "surface '%s' (%s) isn't rendered by the %s cross-surface tests: add its real entry\n"
                        "path to the test's runner." % (s["id"], plat, plat))


# Android: the card renderer owns clock formatting (brief 08); the time *source* interface is :core:model Clock
CLOCK_KT = ANDROID + "core/graph/src/main/kotlin/app/mauri/sukrara/graph/ClockText.kt"
CLOCK_SWIFT = MAC_SOURCES + "SukraraCore/Clock.swift"
CLOCK_CS = WIN_SOURCES + "Sukrara.Core/Clock.cs"
# files that write times as data or log text (not the user's clock): path -> why. Add an entry with the reason.
CLOCK_OK = {}


def app_code(p):
    """'kt' / 'swift' / 'cs' for app source (Android main Kotlin, Mac Sources and Windows src outside the test / snapshot
    targets), else None."""
    if p.endswith(".kt") and match(p, [ANDROID_KT]):
        return "kt"
    if p.endswith(".swift") and p.startswith(SWIFT_SOURCES) and not p.startswith(MAC_DEBUG_TARGETS):
        return "swift"
    if p.endswith(".cs") and p.startswith(WIN_SOURCES) and not p.startswith(WIN_DEBUG_TARGETS):
        return "cs"
    return None


# the formatter's own setting (Android ClockText.hour24, Mac Clock.hour24, Windows Clock.Hour24) is the one allowed read
LOCAL_HOUR24 = re.compile(r"(?<!Clock\.)(?<!ClockText\.)\b[hH]our24\b")
KT_TIME_FMT = re.compile(r"is24HourFormat\(|getTimeFormat\(|ofLocalizedTime\(|SimpleDateFormat\(\s*\"[^\"]*[Hhk]{1,2}:mm")
SWIFT_TIME_FMT = re.compile(r"time:\s*\.(shortened|standard|complete)|\.timeStyle|fromTemplate:\s*\"[^\"]*[Hhj]")

CS_TIME_FMT = re.compile(r"\bTo(?:Short|Long)TimeString\(|\b(?:Short|Long)TimePattern\b|\bToString\(\"(?:[tTgG]\"|[fF]\"\s*[,)])|"
                         r"\"[^\"\n]*(?<![A-Za-z])(?:HH?|hh?):mm")
TIME_FMT = {"kt": KT_TIME_FMT, "swift": SWIFT_TIME_FMT, "cs": CS_TIME_FMT}


def check_clock(ch, rep):
    """clock: every clock time goes through THE clock formatter with the one 24-hour setting (the user, 2026-10-21: the
    value widget wrote "08:59" beside the chart cards' "8:59 AM"). No own hour24 flag, is24HourFormat or time
    formatter outside it (Android :core:graph ClockText.kt, Mac SukraraCore Clock.swift, Windows Sukrara.Core Clock.cs;
    the app injects the system setting on a line that names ClockText.hour24Source / Clock.hour24Source). Whole tree; data / log formats are
    listed in CLOCK_OK."""
    for p in tree_files(ch):
        lang = app_code(p)
        if not lang or p in (CLOCK_KT, CLOCK_SWIFT, CLOCK_CS) or p in CLOCK_OK:
            continue
        for n, l in code_lines(ch.blob(p) or ""):
            if "Clock.hour24Source" in l or "ClockText.hour24Source" in l:
                continue
            if "yyyy" in l:  # ISO / wire timestamps are data, not the user's clock
                continue
            bad = TIME_FMT[lang].search(l) or LOCAL_HOUR24.search(l)
            if bad:
                rep.add("FAIL", "clock", "%s:%d formats a clock time or reads the 24-hour setting itself (%s). Use the clock\n"
                        "formatter (Android ClockText, Mac and Windows Clock: time / dateTime / minuteOfDay / hourLabel,\n"
                        "Freshness.timeText)\n"
                        "with its default setting."
                        % (p, n, bad.group(0)))


TREND_KT = KT_MODEL + "TrendRate.kt"
TREND_SWIFT = MAC_SOURCES + "SukraraCore/Model/TrendRate.swift"
TREND_CS = WIN_SOURCES + "Sukrara.Core/Model/TrendRate.cs"
# the TrendAngle files: the one place a band becomes a text arrow or a Nightscout direction name
TREND_ANGLE = (ANDROID + "core/graph/src/main/kotlin/app/mauri/sukrara/graph/TrendAngle.kt",
               MAC_SOURCES + "SukraraGraph/Freshness.swift",
               WIN_SOURCES + "Sukrara.Graph/Freshness.cs")
SENSOR_RATE = re.compile(r"\b[sS]ensorRate\b")
# a reading's trend written: Kotlin copy(… trend = …) / Reading(… trend = …) (a data class: no other way); Swift
# Reading(… trend: …) and C# with { … Trend = … } (their setter is internal to the core: the compiler stops the rest)
KT_TREND_CALL = re.compile(r"\b(copy|Reading)\(")
KT_TREND_ARG = re.compile(r"\s*trend\s*=(?!=)")
# Reading(t, mgdl, sensorRate, source, trend): a fifth argument is the trend
KT_READING_ARGS = 5


def top_args(call):
    """The top-level arguments of a call's text `name(a, b(c, d), e)` (as call_text gives it): ['a', 'b(c, d)', 'e']."""
    i = call.find("(")
    if i < 0:
        return []
    args, cur, depth, quote = [], "", 0, None
    for c in call[i + 1:]:
        if quote:
            cur += c
            if c == quote:
                quote = None
            continue
        if c in "\"'":
            quote = c
        elif c in "([{":
            depth += 1
        elif c in ")]}":
            if depth == 0:
                break
            depth -= 1
        elif c == "," and depth == 0:
            args.append(cur)
            cur = ""
            continue
        cur += c
    if cur.strip():
        args.append(cur)
    return [a.strip() for a in args]


def kt_trend_written(code, k):
    """A Kotlin `copy(…)` / `Reading(…)` call starting on code line k writes a trend: a `trend =` argument (also on its
    own line, as ktlint wraps a long call) or a fifth argument to Reading (by position)."""
    line = code[k][1]
    for m in KT_TREND_CALL.finditer(line):
        if re.search(r"\b(?:class|fun)\s+$", line[:m.start()]):
            continue  # the declaration itself
        args = top_args(call_text(code, k, m.start()))
        if any(KT_TREND_ARG.match(a) for a in args):
            return True
        if m.group(1) == "Reading" and len(args) >= KT_READING_ARGS:
            return True
    return False
SWIFT_TREND_WRITE = re.compile(r"\bReading\([^)]*\btrend:")
CS_TREND_WRITE = re.compile(r"\{[^{}]*\bTrend\s*=(?![=>])")
TREND_ANNOTATE = re.compile(r"\bTrendRate\.[aA]nnotate\s*\(")
TREND_NAME = re.compile(r'"(?:DoubleUp|SingleUp|FortyFiveUp|Flat|FortyFiveDown|SingleDown|DoubleDown)"')
TREND_GLYPH = re.compile(r'"[^"\n]*[⇈↑↗↘↓⇊][^"\n]*"|"→"')


def check_trend(ch, rep):
    """trend: see the module doc. Whole tree at the change's revision."""
    allow = load("allow.json")
    rate_ok = allow.get("sensor_rate_ok", {})
    annotate_ok = allow.get("trend_annotate_ok", {})
    names_ok = allow.get("trend_names_ok", {})
    for p in tree_files(ch):
        lang = app_code(p)
        if not lang:
            continue
        kt = lang == "kt"
        own = p in (TREND_KT, TREND_SWIFT, TREND_CS)
        code = code_lines(ch.blob(p) or "")
        for k, (n, l) in enumerate(code):
            if not own and kt and kt_trend_written(code, k):
                rep.add("FAIL", "trend", "%s:%d writes a reading's trend. Only TrendRate.annotate does (%s), at the one\n"
                        "place readings are read." % (p, n, TREND_KT))
            if not own and p not in rate_ok and SENSOR_RATE.search(l):
                rep.add("FAIL", "trend", "%s:%d reads the sensor's own rate (sensorRate). Every arrow, word, output and alert\n"
                        "reads the reading's trend (Reading.rate / .trend, contracts/trend); the sensor's rate is only stored,\n"
                        "sent and written to device records: a file that must is listed in allow.json sensor_rate_ok with\n"
                        "the reason." % (p, n))
            if not own and not kt and (SWIFT_TREND_WRITE.search(l) if lang == "swift" else
                                       p.startswith(WIN_SOURCES + "Sukrara.Core/") and CS_TREND_WRITE.search(l)):
                rep.add("FAIL", "trend", "%s:%d writes a reading's trend. Only TrendRate.annotate does (%s), at the one\n"
                        "place readings are read." % (p, n, TREND_SWIFT if lang == "swift" else TREND_CS))
            if not own and p not in annotate_ok and TREND_ANNOTATE.search(l):
                rep.add("FAIL", "trend", "%s:%d calls TrendRate.annotate. THE trend is worked out at one place per platform\n"
                        "(allow.json trend_annotate_ok, with the reason); everything else reads Reading.trend." % (p, n))
            if p not in TREND_ANGLE and p not in names_ok:
                bad = TREND_NAME.search(l) or TREND_GLYPH.search(l)
                if bad:
                    rep.add("FAIL", "trend", "%s:%d writes a trend arrow or Nightscout direction itself (%s). They come from\n"
                            "the trend's band through TrendAngle (text / symbol / nightscout / nightscoutTrend; %s);\n"
                            "an output with its own rule is listed in allow.json trend_names_ok with the reason."
                            % (p, n, bad.group(0), " / ".join(TREND_ANGLE)))


DURATIONS_KT = KT_MODEL + "Durations.kt"
DURATIONS_SWIFT = MAC_SOURCES + "SukraraCore/Durations.swift"
DURATIONS_CS = WIN_SOURCES + "Sukrara.Core/Durations.cs"
DURATIONS_LEVEL = "FAIL"
# a number (template, interpolation or format directive) followed by a minute unit inside a string literal
KT_MINUTES = re.compile(r"(\$\{[^}\"]*\}\s?|\$[A-Za-z_]\w*\s|%(\d\$)?d\s?)(min|mins|minutes|m)\b")
SWIFT_MINUTES = re.compile(r"(\\\([^\"]*?\)|%(\d\$)?d)\s?(min|mins|minutes|m)\b")
CS_MINUTES = re.compile(r"\{[^{}\"]*\}\s?(min|mins|minutes|m)\b")
XML_MINUTES = re.compile(r"%(\d\$)?d\s?(min|mins|minutes|minutos|m)\b")
LOG_CALL = re.compile(r"\b(log|Log\.[a-z]|log\.[a-z]|logger|print|NSLog|EventLog\.[a-z]+|Logger\.[a-z]+)\s*\(|\bStrings\.log\b|\brec\.[aA]dd\(")


def check_durations(ch, rep):
    """durations: see the module doc. Whole tree at the change's revision."""
    ok_files = load("allow.json").get("durations_ok", {})
    for p in tree_files(ch):
        lang = app_code(p)
        xml = match(p, [ANDROID + "*/src/main/res/values*/strings.xml"])
        if not (lang or xml) or p in (DURATIONS_KT, DURATIONS_SWIFT, DURATIONS_CS) or p in ok_files:
            continue
        text = ch.blob(p) or ""
        if xml:
            for n, l in enumerate(text.splitlines(), 1):
                # the name is optional (an <item>), but when it's there the group must get it: a lazy optional group
                # matched nothing and let the duration_* formats themselves be flagged
                m = re.search(r'<(string|item)\b(?:[^>]*?\bname="([^"]+)")?[^>]*>(.*)', l)
                if not m or (m.group(2) or "").startswith("duration_"):
                    continue
                if XML_MINUTES.search(m.group(3)):
                    rep.add(DURATIONS_LEVEL, "durations", "%s:%d writes minutes by hand (%s). Take the duration as %%1$s and pass\n"
                            "Durations.text(min) (\"1 h 30 min\"), or Durations.compact on the card." % (p, n, m.group(3).strip()[:60]))
            continue
        pattern, home = {"kt": (KT_MINUTES, DURATIONS_KT), "swift": (SWIFT_MINUTES, DURATIONS_SWIFT),
                         "cs": (CS_MINUTES, DURATIONS_CS)}[lang]
        raw = text.splitlines()  # code_lines cuts the comment that holds the mark
        for n, l in code_lines(text):
            if "duration-ok:" in raw[n - 1] or LOG_CALL.search(l):
                continue
            for lit in re.findall(r'"(?:[^"\\]|\\.)*"', l):
                if pattern.search(lit):
                    rep.add(DURATIONS_LEVEL, "durations", "%s:%d writes minutes by hand (%s): use Durations.text / compact (%s),\n"
                            "which writes 60 min as \"1 h\"." % (p, n, lit[:60], home))
                    break


GREYED_MAC = MAC_SOURCES + "SukraraApp/Windows/Greyed.swift"
GREYED_IOS = IOS + "App/Parts/Greyed.swift"
GREYED_KT = ANDROID + "core/designsystem/src/main/kotlin/app/mauri/sukrara/designsystem/rows/Greyed.kt"
# Windows: the one file that greys (the reason itself is Sukrara.App/Windows/Greyed.cs)
GREYED_CS = WIN_SOURCES + "Sukrara/Settings/Greyable.cs"
# `enabled` of things nobody sees greyed: gestures, back and NFC handling
GREY_NOT_UI = {"PageBackHandler", "BackHandler", "PredictiveBackHandler", "NfcReaderMode", "SwipeToDelete", "scrollable"}
KT_GREY_LOOK = re.compile(r"\balpha\([^)]*\b0?\.3[0-9]*f|\balphaForEnabled\(|(?<![.\w])disabled\(\)")
EMPTY_REASON = re.compile(r"\b(?:Greyed\(\s*(?:reason\s*[:=]\s*)?|greyedUnless\([^\n\"]*,\s*|\.[uU]nless\([^\n\"]*,\s*)\"\s*\"")


def callee_of(text, k):
    """The name called with the argument at text[k] (`Button` of `Button(a, enabled = b)`), '' when it isn't one, and
    where its parenthesis is."""
    depth = 0
    for i in range(k - 1, -1, -1):
        c = text[i]
        if c in ")}]":
            depth += 1
        elif c in "({[":
            if depth == 0:
                m = re.search(r"(\w+)(?:<[^<>]*>)?\s*$", text[:i]) if c == "(" else None
                return (m.group(1) if m else ""), i
            depth -= 1
    return "", 0


def in_greyable(text, k):
    """text[k] is inside the `{ usable -> … }` of a Greyable( … )."""
    depth = 0
    for i in range(k - 1, -1, -1):
        c = text[i]
        if c in ")}]":
            depth += 1
        elif c in "({[":
            if depth:
                depth -= 1
            elif c == "{" and re.match(r"\{\s*usable\s*->", text[i:]):
                head = text[:i].rstrip()
                if head.endswith(")"):
                    d = 0
                    for j in range(len(head) - 1, -1, -1):
                        d += (head[j] == ")") - (head[j] == "(")
                        if d == 0:
                            return bool(re.search(r"\bGreyable\s*$", head[:j]))
    return False


def check_greyed(ch, rep):
    """greyed: see the module doc. Whole tree at the change's revision."""
    ok = load("allow.json").get("greyed_ok", [])
    used = set()

    def bad(p, n, line, why):
        for i, e in enumerate(ok):
            if e["path"] == p and e["contains"] in line:
                used.add(i)
                return
        rep.add("FAIL", "greyed", "%s:%d %s (%s).\nA greyed control says why (docs/SETTINGS.md §2)." % (p, n, why, line.strip()[:70]))

    files = tree_files(ch)
    for p in files:
        lang = app_code(p)
        if p.endswith(".xaml") and p.startswith(WIN_SOURCES):
            # comments out, their lines kept
            text = re.sub(r"<!--.*?-->", lambda m: "\n" * m.group(0).count("\n"), ch.blob(p) or "", flags=re.S)
            for n, l in enumerate(text.splitlines(), 1):
                if re.search(r"\bIsEnabled\s*=|\bProperty=\"IsEnabled\"", l):
                    bad(p, n, l, "dims a control without a reason: a Greyable with its Greyed.Unless(usable, …)")
            continue
        if not lang or p in (GREYED_MAC, GREYED_IOS, GREYED_KT, GREYED_CS):
            continue
        text = ch.blob(p) or ""
        if lang == "cs":
            for n, l in code_lines(text):
                if re.search(r"\bIsEnabled\s*=(?![=>])", l):
                    bad(p, n, l, "dims a control without a reason: a Greyable with its Greyed.Unless(usable, …)")
                if EMPTY_REASON.search(l):
                    bad(p, n, l, "has an empty reason")
            continue
        if lang == "swift":
            if not p.startswith((MAC_SOURCES + "SukraraApp/",) + IOS_SOURCES):
                continue
            for n, l in code_lines(text):
                if re.search(r"\.disabled\(|\.isEnabled\s*=[^=]", l):
                    bad(p, n, l, "dims a control without a reason: .greyed(.unless(usable, \"Needs …\"))")
                if EMPTY_REASON.search(l):
                    bad(p, n, l, "has an empty reason")
            continue
        if "androidx.compose" not in text:
            continue
        shared = p.startswith(ANDROID + "core/designsystem/")
        code = code_lines(text)
        joined, at = "", []
        for n, l in code:
            at.append((len(joined), n, l))
            # strings emptied, so a bracket in one doesn't count (a ${…} template keeps its length out of it too)
            joined += re.sub(r'"(?:[^"\\]|\\.)*"', '""', l) + "\n"

        def where(k):
            lo = [x for x in at if x[0] <= k][-1]
            return lo[1], lo[2]

        for m in re.finditer(r"\benabled:\s*(?:\(\w+\)\s*->\s*)?Boolean\b", joined):
            name, i = callee_of(joined, m.start())
            if name in GREY_NOT_UI or not re.search(r"@Composable\b(?:(?!\n[ \t]*\n)[\s\S])*\bfun\s[^(]*$", joined[:i]):
                continue
            n, l = where(m.start())
            bad(p, n, l, "%s takes a Boolean: give it `greyed: Greyed?`" % name)
        for m in re.finditer(r"\b(enabled|confirmEnabled)\s*=\s*(?=[^=\s])", joined):
            name, i = callee_of(joined, m.start())
            if not name or name in GREY_NOT_UI or (shared and m.group(1) == "enabled"):
                continue
            value = re.match(r"\w+(?=\s*[,)\n])", joined[m.end():])
            if value and (value.group(0) == "true" or (value.group(0) == "usable" and in_greyable(joined, i))):
                continue
            if not joined[i + 1:m.start()].rstrip().endswith((",", "")) or re.search(r"\b(?:val|var)\s*$", joined[:m.start()]):
                continue
            n, l = where(m.start())
            bad(p, n, l, "greys %s without a reason: Greyable(greyedUnless(…, \"Needs …\")) { usable -> … }, or the row's `greyed =`" % name)
        for n, l in code:
            if not shared and KT_GREY_LOOK.search(l):
                bad(p, n, l, "greys by hand")
            if EMPTY_REASON.search(l):
                bad(p, n, l, "has an empty reason")
    present = set(files)
    for i, e in enumerate(ok):
        if i not in used and e["path"] in present:
            rep.add("FAIL", "greyed", "allow.json greyed_ok lists %s '%s', which isn't there any more: take it off the list."
                    % (e["path"], e["contains"]))


BACK_HOST = ANDROID + "core/designsystem/src/main/kotlin/app/mauri/sukrara/designsystem/motion/ScreenHost.kt"
BACK_PAGES = ANDROID + "app/src/main/kotlin/app/mauri/sukrara/AppPages.kt"
BACK_RAW = re.compile(r"(?<!\w)(?:Predictive|Navigation)?BackHandler\b|\bNavigationEventHandler\b|\bOnBackPressedCallback\b|\bonBackPressed\w*|"
                      r"\bOnBackInvoked\w*|\bonBackInvoked\w*")
BACK_ARROW = re.compile(r"\bIcon\(.*\b(?:\w*_ic_(?:arrow_)?back\b|ArrowBack\b)")
BACK_STACK = re.compile(r"\bNavBackStack\b|\brememberNavBackStack\b|\bNavDisplay\b|\bNavHost\b|\bScreenHost\s*(?:<[^(]*>)?\s*(?=[({])")


def check_back(ch, rep):
    """back: see the module doc. Whole tree at the change's revision."""
    ok = load("allow.json").get("back_ok", [])
    used = set()
    files = tree_files(ch)

    def bad(p, n, line, why):
        for i, e in enumerate(ok):
            if e["path"] == p and e["contains"] in line:
                used.add(i)
                return
        rep.add("FAIL", "back", "%s:%d %s (%s).\nEvery page goes back the same way (docs/FEATURES.md \"Screen motion\")."
                % (p, n, why, line.strip()[:70]))

    for p in files:
        if p.startswith(ANDROID) and p.endswith("AndroidManifest.xml"):
            for n, l in enumerate((ch.blob(p) or "").splitlines(), 1):
                if re.search(r"enableOnBackInvokedCallback\s*=\s*\"false\"", l):
                    bad(p, n, l, "turns the back gesture's preview off")
            continue
        if app_code(p) != "kt" or p == BACK_HOST:
            continue
        text = ch.blob(p) or ""
        for n, l in code_lines(text):
            if l.startswith("import "):
                continue
            if BACK_ARROW.search(l) and "LocalPageBack.current" not in text:
                bad(p, n, l, "draws a back arrow that isn't the page's Back: LocalPageBack.current ?: onBack")
            if BACK_RAW.search(l):
                bad(p, n, l, "handles Back by itself: PageBackHandler (closes = true when it leaves the page)")
            elif p != BACK_PAGES and BACK_STACK.search(l):
                bad(p, n, l, "keeps pages of its own: an AppRoute opened with AppBackStack.push")
    present = set(files)
    for i, e in enumerate(ok):
        if i not in used and e["path"] in present:
            rep.add("FAIL", "back", "allow.json back_ok lists %s '%s', which isn't there any more: take it off the list."
                    % (e["path"], e["contains"]))


SETTINGS_SCHEMA = CONTRACTS + "settings/settings.json"
SETTINGS_KT = ANDROID + "core/model/src/main/kotlin/app/mauri/sukrara/settings/SettingsSpec.kt"
SETTINGS_SWIFT = MAC_SOURCES + "SukraraCore/Settings/SettingsSpec.swift"
SETTINGS_CS = WIN_SOURCES + "Sukrara.Core/Settings/SettingsSpec.cs"
GARMIN = "apps/garmin/"
ALERT_SPEC = CONTRACTS + "alerts/SPEC.md"
KEY_NAME = re.compile(r"^[a-z][A-Za-z0-9]*$")
# a stored key written by hand (keys come from SettingsSpec.Keys)
KT_LITERAL_KEY = re.compile(r"\b(?:boolean|int|long|float|double|string|stringSet|byteArray)PreferencesKey\(\s*\"")
SWIFT_LITERAL_KEY = re.compile(r"\bforKey:\s*\"|@AppStorage\(\s*\"")
CS_LITERAL_KEY = re.compile(r"\bSettingSpec<[^>]*>\s*(?:\w+\s*=\s*new\s*)?\(\s*\"")
# a number setting's input outside the one pattern (NumberDialog / NumberSettingRow)
KT_NUMBER_INPUT = re.compile(r"\b(NumberRange|IntChoiceDialog|NumberChoiceDialog|Slider)\(|KeyboardType\.(Number|Decimal)\b"
                             r"|\blistOf\(\s*-?\d+(?:\.\d+)?\s*[,)]")
# the iPhone's inputs are iOS's own (a wheel, a stepper, a typed level): a stepper's range is the schema's, on its line
IOS_NUMBER_INPUT = re.compile(r"\bStepper\((?!.*\bSettingsSpec\.)|TextField\([^)]*\bvalue:|ForEach\(\s*(\d+\s*\.\.[.<]\s*\d|\[\s*-?\d)")
SWIFT_NUMBER_INPUT = re.compile(r"\bStepper\(|TextField\([^)]*\bvalue:|ForEach\(\s*(\d+\s*\.\.[.<]\s*\d|\[\s*-?\d)")
CS_NUMBER_INPUT = re.compile(r"\bnew\s+(?:NumberBox|Slider)\b|\b(?:NumberBox|Slider)\s+\w+\s*=\s*new\(")
# the settings screens: every page of :feature:settings and a placed widget's own settings
KT_SETTINGS_SCREENS = [ANDROID + "feature/settings/src/main/*", ANDROID + "widgets/src/main/*/WidgetConfigActivity.kt"]
SWIFT_SETTINGS_SCREENS = (MAC_SOURCES + "SukraraApp/Windows/Settings/*", IOS + "App/Settings/*")
CS_SETTINGS_SCREENS = WIN_SOURCES + "Sukrara/Settings/*"


def alert_fields(spec):
    """(fields, kinds) of the alert settings JSON in SPEC.md §3: the dotted leaf paths with each alert kind written
    '{kind}' (an empty object, sounds.kinds, holds one entry per kind), and the kinds."""
    m = re.search(r"## 3\..*?```json\n(.*?)```", spec or "", re.S)
    if not m:
        return None, None
    obj = json.loads(m.group(1))
    kinds = set(obj.get("alerts", {}))
    out = set()

    def walk(v, prefix):
        if isinstance(v, dict):
            for k, x in v.items():
                walk(x, prefix + [k])
            if not v:
                out.add(".".join(prefix + ["{kind}"]))
        else:
            out.add(".".join(prefix))
    walk(obj, [])
    return {normal_field(f, kinds) for f in out}, kinds


def normal_field(path, kinds):
    """alerts.low.mgdl -> alerts.{kind}.mgdl; night.alerts.low.mgdl -> night.alerts.{kind}.mgdl (the night set, #38)"""
    parts = path.split(".")
    if len(parts) > 2 and parts[0] == "alerts" and parts[1] in kinds:
        parts[1] = "{kind}"
    elif len(parts) > 3 and parts[:2] == ["night", "alerts"] and parts[2] in kinds:
        parts[2] = "{kind}"
    return ".".join(parts)


PEBBLE = "apps/pebble/"
PEBBLE_WATCH = re.compile(r"^apps/pebble/(app|faces|hills|tilt|shared)/")
# what only the tests have: the contracts' cases as data
PEBBLE_TEST_NAMES = re.compile(r"\b(sk_cases\.h|sk_flat|SK_CASES|SK_WRITES)\b")
PEBBLE_LOG = re.compile(r"\b(APP_LOG|app_log|printf|console\.\w+)\s*\(")


def check_pebble(ch, rep):
    """pebble: the Pebble apps (apps/pebble, docs/68). Whole tree at the change's revision:
    - what apps/pebble/tools/gen.py writes (the C decoder and cases, the phone's plan, the plugin's constants, the packed
      bytes) is what the contracts say; a packed form that is out keeps its version's bytes;
    - no JavaScript in the app or the face: nothing of ours there may go online or reach the Pebble app's log;
    - no test code in them, and nothing written to the log: the Pebble app keeps it, and it goes out with a bug report."""
    files = tree_files(ch)
    if PEBBLE + "tools/gen.py" not in files:
        return
    spec = importlib.util.spec_from_file_location("pebble_gen", os.path.join(HERE, "..", "..", PEBBLE, "tools", "gen.py"))
    gen = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(gen)
    try:
        for path, want in gen.outputs(ch.blob).items():
            if ch.blob(path) != want:
                rep.add("FAIL", "pebble", "%s is stale or edited by hand: run python3 apps/pebble/tools/gen.py and commit it." % path)
    except gen.Stop as e:
        rep.add("FAIL", "pebble", "apps/pebble/tools/gen.py: %s" % e)
    for p in files:
        if PEBBLE_WATCH.match(p) and p.endswith((".js", ".mjs", ".ts")):
            rep.add("FAIL", "pebble", "%s: no JavaScript in the Pebble app or face: with it the Pebble app logs our messages\n"
                    "and could send them on (docs/68 \"The link\"). The plugin is apps/pebble/plugin." % p)
        if not (PEBBLE_WATCH.match(p) and p.endswith((".c", ".h")) or p.startswith(PEBBLE + "plugin/src/")):
            continue
        for n, l in code_lines(ch.blob(p) or ""):
            if PEBBLE_TEST_NAMES.search(l):
                rep.add("FAIL", "pebble", "%s:%d names the tests' cases: made-up readings are never in a build (apps/pebble/test)." % (p, n))
            if PEBBLE_LOG.search(l):
                rep.add("FAIL", "pebble", "%s:%d writes to the log, which the Pebble app keeps and sends with a report: take it out." % (p, n))


def check_settings(ch, rep):
    """settings: THE schema (contracts/settings/settings.json; the user, 2026-10-21: "make something that makes sure
    settings don't diverge across platforms"). Whole tree at the change's revision:
    - the generated SettingsSpec.kt / .swift / .cs match the schema (tools/settings/gen.py);
    - every entry is on both platforms, or on one with 'only': {platform, reason}; number refs and defaults are valid;
      keys are camelCase; an alert entry's 'path' is the same on both platforms and a field of SPEC.md §3, and every
      SPEC §3 field has an entry;
    - no stored key is written by hand: Android *PreferencesKey("…"), Mac forKey: "…" / @AppStorage("…") outside the
      generated file (keys come from SettingsSpec.Keys; SettingsSchemaTest on both apps covers the models);
    - number settings use the one input pattern: no NumberSpec made by hand; in the settings screens no Slider /
      number keyboard / literal number list (Android) and no Stepper / numeric TextField / literal number ForEach (Mac)
      outside NumberDialog / NumberSettingRow (a non-number line is marked // settings-ok: <why>)."""
    text = ch.blob(SETTINGS_SCHEMA)
    if not text:
        return
    try:
        schema = json.loads(text)
    except ValueError as e:
        return rep.add("FAIL", "settings", "%s is not valid JSON: %s" % (SETTINGS_SCHEMA, e))
    sys.path.insert(0, os.path.join(HERE, "..", "settings"))
    import gen  # noqa: E402  (tools/settings/gen.py, stdlib only)
    generated = [(SETTINGS_KT, gen.kotlin(schema)), (SETTINGS_SWIFT, gen.swift(schema)),
                 (SETTINGS_CS, gen.csharp(schema))]
    generated += [(os.path.relpath(p, gen.ROOT).replace(os.sep, "/"), text) for p, text in gen.garmin_outputs(schema).items()]
    for path, want in generated:
        if ch.blob(path) != want:
            rep.add("FAIL", "settings", "%s is stale or edited by hand: run python3 tools/settings/gen.py and commit it." % path)
    numbers = schema.get("numbers", {})
    for name, n in numbers.items():
        lo, hi, step = n.get("min"), n.get("max"), n.get("step")
        if lo is None or hi is None or not step or lo > hi:
            rep.add("FAIL", "settings", "number %s: needs min <= max and step > 0." % name)
            continue
        special = {float(k) for k in n.get("special", {})}

        def valid(v):
            on = abs((v - lo) / step - round((v - lo) / step)) < 1e-6
            return v in special or v in n.get("presets", []) or (n.get("custom", True) and lo <= v <= hi and on)
        if not valid(n.get("default")):
            rep.add("FAIL", "settings", "number %s: default %s isn't a valid value." % (name, n.get("default")))
    for name, o in schema.get("options", {}).items():
        if name.startswith("_"):
            continue
        vals = o.get("values") or []
        if not vals or len(set(vals)) != len(vals):
            rep.add("FAIL", "settings", "options %s: needs a non-empty list of distinct values." % name)
    fields, kinds = alert_fields(ch.blob(ALERT_SPEC))
    paths, seen = set(), set()
    for s in schema.get("settings", []):
        sid = s.get("id", "?")
        if sid in seen:
            rep.add("FAIL", "settings", "setting %s is listed twice." % sid)
        seen.add(sid)
        if s.get("number") and s["number"] not in numbers:
            rep.add("FAIL", "settings", "setting %s: number '%s' isn't in 'numbers'." % (sid, s["number"]))
        # Windows keeps a Mac row in the Mac's place (gen.windows_place): it counts by itself only where the Mac has none
        on = [p for p in ("android", "mac", "garmin") if s.get(p)] + (["windows"] if s.get("windows") and not s.get("mac") else [])
        # the iPhone has what a person can set there: whether it must have it is its feature's word (parity-features)
        places = on + (["iphone"] if s.get("iphone") else [])
        on = on or places
        if "iphoneNo" in s and (s.get("iphone") or len(str(s["iphoneNo"]).strip()) < 10):
            rep.add("FAIL", "settings", "setting %s: 'iphoneNo' says why the iPhone has none of it, and then it has no 'iphone' place." % sid)
        only = s.get("only") or {}
        if not on:
            rep.add("FAIL", "settings", "setting %s is on no platform." % sid)
        elif len(on) == 1 and (only.get("platform") != on[0] or len(only.get("reason", "").strip()) < 10):
            rep.add("FAIL", "settings", "setting %s exists on %s only: add it to the other platform, or give\n"
                    "'only': {\"platform\": \"%s\", \"reason\": \"why it can't be there\"}." % (sid, on[0], on[0]))
        elif len(on) == 2 and only:
            rep.add("FAIL", "settings", "setting %s is on both platforms but says 'only' %s." % (sid, only.get("platform")))
        if s.get("mirror") and not s.get("wire"):
            rep.add("FAIL", "settings", "setting %s is mirrored from the wearer but has no 'wire' key." % sid)
        if "mirrorExcept" in s:
            bad = [k for k in s["mirrorExcept"] if kinds is not None and k not in kinds]
            if not s.get("mirror") or "{kind}" not in (s.get("wire") or "") or not s["mirrorExcept"] or bad:
                rep.add("FAIL", "settings", "setting %s: 'mirrorExcept' lists alert kinds (%s §1) a mirrored '{kind}' row\n"
                        "doesn't take from the wearer%s." % (sid, ALERT_SPEC, ": not kinds %s" % ", ".join(bad) if bad else ""))
        for p in places:
            for k in s[p]["key"].split(","):
                if s[p]["store"] != "system" and not KEY_NAME.match(k):
                    rep.add("FAIL", "settings", "setting %s: %s key '%s' isn't a camelCase name." % (sid, p, k))
            # a platform's own default: the same setting starting elsewhere, only with the reason and a real difference
            if "default" in s[p] or "defaultReason" in s[p]:
                own, shared = s[p].get("default"), s.get("default")
                if len(s[p].get("defaultReason", "").strip()) < 20:
                    rep.add("FAIL", "settings", "setting %s: the %s 'default' needs a 'defaultReason' (why this platform starts\n"
                            "elsewhere)." % (sid, p))
                if type(own) is not type(shared) or own == shared:
                    rep.add("FAIL", "settings", "setting %s: the %s 'default' must be a different value of the row's type\n"
                            "(else drop it and keep the row's 'default')." % (sid, p))
        ps = {s[p].get("path") for p in places}
        if len(ps) > 1:
            rep.add("FAIL", "settings", "setting %s: the platforms address different fields (%s)." % (sid, ", ".join(sorted(map(str, ps)))))
        path = next(iter(ps), None)
        if path:
            paths.add(normal_field(path, kinds or set()))
            if fields is not None and normal_field(path, kinds) not in fields:
                rep.add("FAIL", "settings", "setting %s: path '%s' isn't a field of the alert settings JSON (%s §3)." % (sid, path, ALERT_SPEC))
    if fields is None:
        rep.add("FAIL", "settings", "%s §3: can't find the alert settings JSON example." % ALERT_SPEC)
    else:
        for f in sorted(fields - paths):
            rep.add("FAIL", "settings", "%s §3 field '%s' has no entry in %s." % (ALERT_SPEC, f, SETTINGS_SCHEMA))
        listed = (schema.get("options", {}).get("alertKind") or {}).get("values") or []
        if set(listed) != kinds:
            rep.add("FAIL", "settings", "%s options 'alertKind' (%s) aren't the alert kinds of %s §3 (%s)."
                    % (SETTINGS_SCHEMA, ", ".join(listed), ALERT_SPEC, ", ".join(sorted(kinds))))
    for p in tree_files(ch):
        lang = app_code(p)
        if not lang or p in (SETTINGS_KT, SETTINGS_SWIFT, SETTINGS_CS):
            continue
        src = ch.blob(p) or ""
        screens, input_name, declared, literal, number_input = {
            "kt": (KT_SETTINGS_SCREENS, "NumberDialog", "fun NumberDialog(", KT_LITERAL_KEY, KT_NUMBER_INPUT),
            "swift": (SWIFT_SETTINGS_SCREENS, "NumberSettingRow", "struct NumberSettingRow", SWIFT_LITERAL_KEY,
                      IOS_NUMBER_INPUT if p.startswith(IOS) else SWIFT_NUMBER_INPUT),
            "cs": ([CS_SETTINGS_SCREENS], "NumberSettingRow", "class NumberSettingRow", CS_LITERAL_KEY, CS_NUMBER_INPUT),
        }[lang]
        screen = match(p, screens) and declared not in src
        # the iPhone's debug builds read their launch arguments (-example, -scene) through UserDefaults: no setting
        release = {n for n, _ in outside_debug(src)} if p.startswith(IOS) else None
        raw = src.splitlines()
        for n, l in code_lines(src):
            if release is not None and n not in release:
                continue
            if re.search(r"\bNumberSpec(?:\s+\w+\s*=\s*new)?\(", l) and not re.search(r"\b(?:class|struct|record) NumberSpec\b", l):
                rep.add("FAIL", "settings", "%s:%d makes a NumberSpec by hand. Number formats come from %s (generated)."
                        % (p, n, SETTINGS_SCHEMA))
            if literal.search(l) and "settings-ok:" not in raw[n - 1]:
                rep.add("FAIL", "settings", "%s:%d writes a stored key by hand. Take it from SettingsSpec.Keys (add the setting to\n"
                        "%s and run tools/settings/gen.py), or mark a non-setting key // settings-ok: <why>." % (p, n, SETTINGS_SCHEMA))
            bad = screen and number_input.search(l)
            if bad and "settings-ok:" not in raw[n - 1]:
                rep.add("FAIL", "settings", "%s:%d a number setting's input outside the one pattern (%s). Use %s with its\n"
                        "SettingsSpec number, or mark a non-number line // settings-ok: <why>."
                        % (p, n, bad.group(0).strip(), input_name))


def check_looks(ch, rep):
    """looks: see the module doc. Only for a change that touches a drawing, its list or the generator."""
    if not any("ds_look_" in p or "Looks/" in p or "pump_look_" in p or "SensorCatalog." in p or "SetCatalog." in p or "PumpCatalog." in p or "PenCatalog." in p or "pump_pic_" in p
               or p.startswith(("tools/looks/", "contracts/sensor/sensors", "contracts/pump/sets", "contracts/pump/pumps", "contracts/pens/pens"))
               for p in ch.files):
        return
    import importlib.util
    path = os.path.join(HERE, "..", "looks", "gen.py")
    spec = importlib.util.spec_from_file_location("looks_gen", path)
    gen = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(gen)
    try:
        want = gen.outputs(lambda p: ch.blob(p) or "")
    except Exception as e:  # a missing drawing, a contract that doesn't parse
        return rep.add("FAIL", "looks", "tools/looks/gen.py can't read the contract or a drawing: %r" % e)
    for p, text in want.items():
        if ch.blob(p) != text:
            rep.add("FAIL", "looks", "%s is stale or edited by hand: run python3 tools/looks/gen.py and commit it." % p)


def check_assistants(ch, rep):
    """assistants: see the module doc. Only for a change of the commands, their code or the generator."""
    if not any(p.startswith(("contracts/assistants/sentences/", "tools/assistants/")) or "/SentenceRules." in p for p in ch.files):
        return
    import importlib.util
    spec = importlib.util.spec_from_file_location("assistants_gen", os.path.join(HERE, "..", "assistants", "gen.py"))
    gen = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(gen)
    try:
        want = gen.outputs(lambda p: ch.blob(p) or "")
    except Exception as e:  # commands that don't parse
        return rep.add("FAIL", "assistants", "tools/assistants/gen.py can't read the commands: %r" % e)
    for p, text in want.items():
        if ch.blob(p) != text:
            rep.add("FAIL", "assistants", "%s is stale or edited by hand: run python3 tools/assistants/gen.py and commit it." % p)


NSC = ANDROID + "app/src/main/res/xml/network_security_config.xml"


def check_paths(ch, rep):
    """paths: see the module doc. The files these checks read or exempt by name, and the folders / globs they scan."""
    files = tree_files(ch)
    present = set(files)
    named = [CLOCK_KT, CLOCK_SWIFT, CLOCK_CS, DURATIONS_KT, DURATIONS_SWIFT, DURATIONS_CS, SETTINGS_SCHEMA, SETTINGS_KT, SETTINGS_SWIFT, SETTINGS_CS, ALERT_SPEC,
             SURFACES, CATALOG, NSC, GLOSSARY, "docs/FEATURES.md", "contracts/settings/durations.json", TREND_KT, TREND_SWIFT,
             TREND_CS, *TREND_ANGLE, GREYED_KT, GREYED_MAC, GREYED_IOS, GREYED_CS]
    allow = load("allow.json")
    named += sorted(allow.get("durations_ok", {}))
    for key in ("sensor_rate_ok", "trend_annotate_ok", "trend_names_ok"):
        named += sorted(allow.get(key, {}))
    named += sorted(CLOCK_OK)
    for p in named:
        rep.pending(present, p, "paths", "named by tools/check/check.py")
    # the iPhone app compiles files of the Mac app through links: each leads to one, and parity.json says it is both's
    shared = load("parity.json")["shared"]["files"]
    for p in files:
        if p.startswith(IOS) and p.endswith(".swift") and (ch.blob(p) or "").startswith("../"):
            to = os.path.normpath(os.path.join(os.path.dirname(p), ch.blob(p).strip())).replace(os.sep, "/")
            if to not in present:
                rep.add("FAIL", "paths", "%s links to %s, which isn't there (renamed? moved?): the iPhone app doesn't build. Link it anew." % (p, to))
            elif not to.startswith(IOS) and not match(to, shared):  # its own file, for a package of tests: nothing to say
                rep.add("FAIL", "paths", "%s links to %s: add it to 'shared' in tools/check/parity.json and, when the app is built\n"
                        "from it, to the iPhone's 'build' in contracts/apps/apps.json, so that a change to it is known to change the iPhone too." % (p, to))
    for v in allow.get("vendored", []):
        if v["notice"] not in present:
            rep.add("FAIL", "paths", "allow.json vendored '%s': its NOTICE %s isn't tracked. Vendored code ships with\n"
                    "upstream's notice and the list of Sukrara's changes (Apache-2.0 4(b), 4(d))." % (v["path"], v["notice"]))
        if not any(fnmatch.fnmatchcase(p, v["path"]) for p in files):
            rep.add("FAIL", "paths", "allow.json vendored '%s' matches no tracked file: take the entry off the list."
                    % v["path"])
    for glob in (ANDROID_KT, KT_MODEL + "*.kt", *(d + "*.swift" for d in SWIFT_SOURCES), WIN_SOURCES + "*.cs", *KT_SETTINGS_SCREENS, *SWIFT_SETTINGS_SCREENS, *MAC_REUSED,
                 *SWIFT_FORMATTED, *(d + "*" for d in MAC_DEBUG_TARGETS), *(g for g, _, _ in WORD_TEXTS)):
        if not any(fnmatch.fnmatchcase(p, glob) for p in files):
            rep.add("FAIL", "paths", "tools/check/check.py scans '%s', which matches no tracked file: point it at the\n"
                    "real files (a check that reads nothing passes silently)." % glob)
    for entry in load("qa.json")["map"]:
        for glob in entry["paths"]:
            if not any(fnmatch.fnmatchcase(p, glob) for p in files):
                rep.add("FAIL", "paths", "tools/check/qa.json '%s' (%s) matches no tracked file: the QA reminder never\n"
                        "shows for that code. Point it at the real files." % (glob, "; ".join(entry["qa"])))


ROOM_SCHEMAS = ANDROID + "*/schemas/*/*.json"
ROOM_MIGRATION = re.compile(r"\b(Migration\s*\(|addMigrations\b|AutoMigration\b|AutoMigrationSpec\b|"
                            r"runMigrationsAndValidate\b|import\s+androidx\.room\.migration\.)")


def schema_version(path):
    name = os.path.basename(path)
    return int(name[:-5]) if name.endswith(".json") and name[:-5].isdigit() else None


def check_room_schema(ch, rep):
    """room-schema: see the module doc."""
    files = None
    for p, (st, _) in sorted(ch.files.items()):
        if not match(p, [ROOM_SCHEMAS]) or st not in "MDR":
            continue
        if st == "M":
            rep.add("FAIL", "room-schema", "%s changed: phones have databases of that version and Room refuses a changed\n"
                    "schema under the same version. Bump the @Database version instead (the new <version>.json\n"
                    "replaces this one; phones get an empty database, no migration)." % p)
            continue
        # a version bump often shows as a rename N.json -> N+1.json (the files are alike): the old one went
        old = ch.origin.get(p, p) if st == "R" else p
        files = tree_files(ch) if files is None else files
        folder, v = os.path.dirname(old), schema_version(old)
        newer = [f for f in files if os.path.dirname(f) == folder and (schema_version(f) or 0) > (v or 0)]
        if v is None or not newer:
            rep.add("FAIL", "room-schema", "%s %s without a newer version replacing it: the committed schema is the\n"
                    "current database version. Keep it until a version bump commits the next <version>.json."
                    % (old, "moved" if st == "R" else "deleted"))
    for p in ch.live():
        if p.startswith(ANDROID) and p.endswith(".kt") and "/src/" in p:
            for n, line in code_lines(ch.blob(p)):
                if ROOM_MIGRATION.search(line):
                    rep.add("FAIL", "room-schema", "%s:%d: no migrations (a database of another version is replaced by an\n"
                            "empty one; history comes back through Import history). Bump the version only." % (p, n))
                    break


def image_size(head):
    """(width, height) from a PNG's or WebP's first 32 bytes, or None."""
    if head[:8] == b"\x89PNG\r\n\x1a\n" and len(head) >= 24:
        return int.from_bytes(head[16:20], "big"), int.from_bytes(head[20:24], "big")
    if head[:4] != b"RIFF" or head[8:12] != b"WEBP" or len(head) < 30:
        return None
    kind = head[12:16]
    if kind == b"VP8L":  # lossless: 14-bit width - 1, 14-bit height - 1 after the 0x2f signature
        b = int.from_bytes(head[21:25], "little")
        return (b & 0x3FFF) + 1, ((b >> 14) & 0x3FFF) + 1
    if kind == b"VP8X":  # extended: 24-bit canvas width - 1, height - 1
        return int.from_bytes(head[24:27], "little") + 1, int.from_bytes(head[27:30], "little") + 1
    if kind == b"VP8 ":  # lossy: after the frame tag and start code
        return int.from_bytes(head[26:28], "little") & 0x3FFF, int.from_bytes(head[28:30], "little") & 0x3FFF
    return None


OLD_COMPOSE_RULE = re.compile(r"^import androidx\.compose\.ui\.test\.junit4\.create\w*ComposeRule\b", re.M)


def check_static(ch, rep):
    allow = load("allow.json")
    live = ch.live()
    for p in live:
        st = ch.files[p][0]
        if p.endswith(".java"):
            rep.add("FAIL", "java", "%s: Android is Kotlin only (JNI/C is fine). Rewrite it in Kotlin." % p)
        if p.startswith(ANDROID) and p.endswith(".kt") and OLD_COMPOSE_RULE.search(ch.blob(p)):
            rep.add("FAIL", "compose-rule", "%s: import the Compose rule from androidx.compose.ui.test.junit4.v2: the old one goes\n"
                    "on in the thread a background load ends in, and the test fails now and then." % p)
        if SECRET_PATHS.search(p):
            rep.add("FAIL", "secrets", "%s: never commit secrets/, keys, APKs/dmgs, build dirs, local.properties." % p)
        if ch.new(p) and not p.startswith(POC) and os.path.splitext(p)[1] in allow["header_exts"] \
                and not match(p, allow["header_exempt"]):
            vendor = vendored_entry(p, allow)
            if vendor is not None:
                if vendor["header"] not in "\n".join(ch.blob(p).splitlines()[:VENDORED_HEAD_LINES]):
                    rep.add("FAIL", "header", "%s: vendored %s file without upstream's license header ('%s' in its\n"
                            "first %d lines; allow.json vendored). Keep the header the upstream file has, and note\n"
                            "what Sukrara changed in %s." % (p, vendor["license"], vendor["header"],
                                                             VENDORED_HEAD_LINES, vendor["notice"]))
            elif "SPDX-License-Identifier: GPL-3.0-or-later" not in "\n".join(ch.blob(p).splitlines()[:8]):
                rep.add("FAIL", "header", "%s: new source file without the GPL header:\n%s" % (p, HEADER_HELP))
        size = ch.size(p)
        if size > allow["large_bytes"] and not match(p, allow["large_ok"]):
            rep.add("FAIL", "large", "%s: %d KB. Shrink it (crop/resize/pngquant) or list it in tools/check/allow.json large_ok." % (p, size // 1024))
        if IMAGE.search(p) and ch.changed(p) and not p.startswith(POC):
            webp = match(p, allow["img_webp"]) and not match(p, [e["path"] for e in allow["img_webp_ok"]])
            if webp and not p.lower().endswith(".webp"):
                rep.add("FAIL", "images", "%s: docs pictures are WebP (allow.json img_webp). Convert it:\n  %s\n"
                        "A store / platform picture that must stay PNG or JPEG goes on allow.json img_webp_ok with the reason."
                        % (p, IMG_FIX % p))
            if size > IMG_BUDGET and match(p, allow["img_budget"]) \
                    and not match(p, [e["path"] for e in allow["img_budget_ok"]]):
                how = ("encode its PNG / JPEG source with  " + IMG_FIX % "<source>") if p.lower().endswith(".webp") \
                    else IMG_FIX % p
                rep.add("FAIL", "images", "%s: %d KB, over the pictures' budget of %d KB. Crop it, scale it down or\n"
                        "  %s\n(or allow.json img_budget_ok with the reason)" % (p, size // 1024, IMG_BUDGET // 1024, how))
        if IMAGE.search(p) and ch.new(p) and not p.startswith(POC):
            if not match(p, allow["images_ok"]) and p not in allow["images_extra"]:
                rep.add("FAIL", "images", "%s: images go to docs/img/**, assets/brand/**, res/ or website/src/assets/**\n"
                        "(allow.json images_ok; synthetic data only), or allow.json images_extra with the reason." % p)
            dims = image_size(ch.blob(p, binary=True)[:32])
            if dims:
                w, h = dims
                if w >= 900 and h >= 1.9 * w:
                    rep.add("WARN", "images", "%s: %dx%d looks like a full phone screenshot. Crop it (no other apps'\n"
                            "notifications) and make sure it shows synthetic/emulator data, never the user's real glucose." % (p, w, h))
    for p, lines in ch.added.items():
        if p not in live or match(p, allow["secret_ok"]):
            continue
        for n, text in lines:
            for rx, what in SECRET_TEXT:
                if rx.search(text):
                    rep.add("FAIL", "secrets", "%s:%d looks like %s. Remove it (and rotate it if it was real)." % (p, n, what))
    for p, lines in ch.added.items():
        if p not in live or not match(p, allow["strings_scope"]) or "/src/test/" in p:
            continue
        warn = match(p, allow["strings_warn_only"])
        for n, text in lines:
            if "i18n-ok" in text or text.lstrip().startswith("//"):
                continue
            for m in UI_TEXT.finditer(text):
                lit = next(g for g in m.groups() if g is not None)
                if re.search(r"[A-Za-z]{2,}", NOT_WORDS.sub("", lit)):
                    rep.add("WARN" if warn else "FAIL", "strings",
                            '%s:%d hardcoded UI text "%s". Put it in the module res/values/strings.xml + values-es,\n'
                            "or mark the line // i18n-ok if it is not user-visible text." % (p, n, lit[:60]))
    # each module's English and Spanish keys match (checked when either file changes)
    def keys(path):
        return {m.group(2) for m in STRING_KEY.finditer(ch.blob(path) or "") if 'translatable="false"' not in m.group(3)}
    modules = {p.split("/src/main/res/")[0] for p in ch.files
               if match(p, [ANDROID + "*/src/main/res/values/strings.xml", ANDROID + "*/src/main/res/values-es/strings.xml"])}
    for mod in sorted(modules):
        en, es = mod + "/src/main/res/values/strings.xml", mod + "/src/main/res/values-es/strings.xml"
        k_en, k_es = keys(en), keys(es)
        if k_en - k_es:
            rep.add("FAIL", "strings", "%s: missing in values-es: %s" % (mod, ", ".join(sorted(k_en - k_es)[:12])))
        if k_es - k_en:
            rep.add("FAIL", "strings", "%s: only in values-es (stale): %s" % (mod, ", ".join(sorted(k_es - k_en)[:12])))


def check_states(ch, rep):
    """states: see the module doc."""
    text = ch.blob("docs/FEATURES.md")
    if text is None:
        return
    pending = {e["section"]: e.get("reason", "") for e in load("allow.json").get("states_pending", [])}
    sections = re.split(r"(?m)^## ", text)[1:]
    names = []
    for sec in sections:
        name = sec.split("\n", 1)[0].strip()
        names.append(name)
        has = "**States and exits**" in sec
        if not has and name not in pending:
            rep.add("FAIL", "states", "docs/FEATURES.md '## %s' has no **States and exits** paragraph.\n"
                    "List every state a user can enter, where it shows, and how to change it and leave it (undo, cancel,\n"
                    "turn off, unmute, go back) on every platform and surface (CLAUDE.md 'Complete flows')." % name)
        elif has and name in pending:
            rep.add("FAIL", "states", "docs/FEATURES.md '## %s' has its **States and exits** now: take it off\n"
                    "tools/check/allow.json states_pending." % name)
    for name in pending:
        if name not in names:
            rep.add("FAIL", "states", "tools/check/allow.json states_pending lists '## %s', which docs/FEATURES.md doesn't have." % name)


MAC_REUSED = (MAC_SOURCES + "SukraraApp/Windows/Settings/*.swift", MAC_SOURCES + "SukraraApp/Windows/Setup/*.swift")
MAC_CONTROL_LABEL = re.compile(r'(?:\b(?:Toggle|Picker|LabeledContent|Stepper)\(\s*|\b(?:label|title):\s*)L10n\.t\(\s*"([^"\\]+)"')


def check_reused(ch, rep):
    """reused: see the module doc."""
    files = collections.defaultdict(set)
    for path in tree_files(ch):
        if not match(path, MAC_REUSED):
            continue
        for _, line in code_lines(ch.blob(path)):
            for m in MAC_CONTROL_LABEL.finditer(line):
                files[m.group(1)].add(path)
    allowed = load("allow.json").get("reused_ok", {})
    for label, where in sorted(files.items()):
        if len(where) > 1 and not allowed.get(label):
            rep.add("FAIL", "reused", "Mac: \"%s\" labels a control in %s: one setting in two places. Give the second place\n"
                    "words for where it is (its own label, a section header or a footer that says what it does there),\n"
                    "then list it in tools/check/allow.json reused_ok as \"%s\": \"the words each place has\"."
                    % (label, ", ".join(sorted(where)), label))
    for label in sorted(allowed):
        if len(files.get(label, ())) < 2:
            rep.add("FAIL", "reused", "tools/check/allow.json reused_ok lists \"%s\", which isn't in two Mac settings / setup\n"
                    "files any more: take it off the list." % label)


# words: the texts a person reads, whose language is the file's (None: the file says which)
WORD_TEXTS = (
    (ANDROID + "*/src/main/res/values/strings.xml", "en", "xml"),
    (ANDROID + "*/src/main/res/values-es/strings.xml", "es", "xml"),
    ("apps/garmin/[!s]*/resources/strings/strings.xml", "en", "xml"),
    ("apps/garmin/[!s]*/resources-spa/strings/strings.xml", "es", "xml"),
    (MAC_SOURCES + "*.xcstrings", None, "xcstrings"),
    (MAC + "Bundle/es.lproj/InfoPlist.strings", "es", "plist"),
    (WIN_SOURCES + "Sukrara.App/Resources/Strings.json", None, "pairs"),
    (IOS + "*.xcstrings", None, "xcstrings"),
    ("website/src/content/i18n/en.json", "en", "json"),
    ("website/src/content/i18n/es.json", "es", "json"),
    ("website/src/content/docs/es/*.md*", "es", "markdown"),
    ("website/src/content/docs/*.md*", "en", "markdown"),
    (ANDROID + "fastlane/metadata/android/en-US/*.txt", "en", "lines"),
    (ANDROID + "fastlane/metadata/android/es-ES/*.txt", "es", "lines"),
    (MAC + "AppStore/whats-new/en-US/*.txt", "en", "lines"),
    (MAC + "AppStore/whats-new/es-ES/*.txt", "es", "lines"),
    ("apps/garmin/*/store/description-en.txt", "en", "lines"),
    ("apps/garmin/*/store/description-es.txt", "es", "lines"),
    ("apps/garmin/*/store/whats-new/es/*.txt", "es", "lines"),
    ("apps/garmin/*/store/listing.json", None, "json"),
    ("apps/pebble/words.json", None, "pairs"),
    ("apps/pebble/*/store/description.txt", "en", "lines"),
)
# The switch: without this file the words check only prints NOTEs. Turn it on once the texts of #319 and #315 are fixed:
#   git rev-parse HEAD > tools/check/words-strict
# The commit in it is where it starts to count: a text the tree had there isn't new, however far back a range starts.
WORDS_STRICT = "tools/check/words-strict"
WORDS_SINCE = "cf7e64fd28bca36f8936bcb3c6d6f6c2522ae16c"  # the same, until the switch is there
# search words find a setting by its old names too, so they hold them on purpose
WORDS_KEYWORDS = re.compile(r"_keywords$")
# the attributes of a website tag that a person reads (icon, href, shot… aren't)
WORDS_ATTR = re.compile(r'\b(?:title|description|alt|lead|label|before|after|text|caption|tagline)=(?:"([^"]*)"|\'([^\']*)\')')
WORDS_FRONT = re.compile(r"^\s*-?\s*(?:title|description|tagline|text|label|alt):\s*(.*)$")
WORDS_PLAIN = str.maketrans("áéíóúüñÁÉÍÓÚÜÑ", "aeiouunAEIOUUN")  # letter for letter: positions stay
# a Spanish verb's endings after its stem (without accents: WORDS_PLAIN), and the pronouns that join them
WORDS_VERB = {
    "a": "a|as|an|amos|ais|o|e|es|en|emos|eis|ad|ar|ara|aras|aran|are|aremos|aria|arias|arian|ando|ad[oa]s?|aba|abas|aban"
         "|abamos|aste|aron",
    "e": "o|e|es|en|emos|eis|a|as|an|amos|ed|er|era|eras|eran|ere|eremos|eria|erian|iendo|id[oa]s?|ia|ias|ian|iste|io|ieron",
    "i": "o|e|es|en|imos|is|a|as|an|amos|id|ir|ira|iras|iran|ire|iremos|iria|irian|iendo|id[oa]s?|ia|ias|ian|iste|io|ieron",
}


def words_clean(text):
    """A text as a person reads it: no markup, escapes, code, links' addresses or hosts; one line."""
    text = re.sub(r"<!\[CDATA\[|\]\]>", "", text)
    text = html.unescape(re.sub(r"<[^>]+>", "", text))
    text = re.sub(r"\\u0020|\\n|\\t", " ", text).replace("\\", "")
    text = re.sub(r"`[^`]*`|https?://\S+|\S+@\S+\.\w+", " ", text)
    return re.sub(r"\s+", " ", text).strip()


def words_xml(text, lang):
    text = re.sub(r"<!--.*?-->", lambda m: re.sub(r"[^\n]", " ", m.group(0)), text, flags=re.S)
    for m in re.finditer(r"<(string|plurals|string-array)\s([^>]*)>(.*?)</\1>", text, re.S):
        key = re.search(r'\b(?:name|id)="([^"]+)"', m.group(2))
        if not key or 'translatable="false"' in m.group(2) or WORDS_KEYWORDS.search(key.group(1)):
            continue
        items = [m.group(3)] if m.group(1) == "string" else re.findall(r"<item[^>]*>(.*?)</item>", m.group(3), re.S)
        for item in items:
            yield "%d %s" % (text.count("\n", 0, m.start()) + 1, key.group(1)), lang, item


def words_units(node):
    """The texts of one language of a string catalog entry: itself, its plurals and its substitutions."""
    if isinstance(node, dict):
        if "stringUnit" in node:
            yield node["stringUnit"].get("value", "")
        for k, v in node.items():
            if k != "stringUnit":
                yield from words_units(v)


def words_xcstrings(text, _):
    lines = {m.group(1): n for n, l in enumerate(text.splitlines(), 1)
             for m in [re.match(r'    ("(?:[^"\\]|\\.)*") ?: ?\{', l)] if m}
    for key, entry in json.loads(text).get("strings", {}).items():
        where = "%d" % lines.get(json.dumps(key, ensure_ascii=False), 0)
        both = entry.get("localizations", {})
        for lang in ("en", "es"):
            for value in words_units(both[lang]) if lang in both else [key] if lang == "en" else []:
                yield where, lang, value


def words_json(text, lang):
    def walk(node, key, lang):
        if isinstance(node, str):
            if lang and not node.startswith("http"):
                yield key, lang, node
        elif isinstance(node, list):
            for v in node:
                yield from walk(v, key, lang)
        elif isinstance(node, dict):
            for k, v in node.items():
                yield from walk(v, key if k in ("en", "es") else k, k if k in ("en", "es") else lang)
    yield from walk(json.loads(text), "", lang)


def words_markdown(text, lang):
    """A page line by line: front matter, prose, and the attributes of its tags that a person reads."""
    text = re.sub(r"\{/\*.*?\*/\}|<!--.*?-->|^```.*?^```", lambda m: re.sub(r"[^\n]", " ", m.group(0)), text,
                  flags=re.S | re.M)
    front = text.startswith("---\n")
    for n, line in enumerate(text.splitlines(), 1):
        if n > 1 and front:
            if line.strip() == "---":
                front = False
                continue
            m = WORDS_FRONT.match(line)
            line = m.group(1) if m else ""
        elif line.startswith(("import ", "export ", "---")):
            continue
        read = [next(g for g in m.groups() if g is not None) for m in WORDS_ATTR.finditer(line)]
        line = re.sub(r"\]\([^)]*\)", "]", re.sub(r"<[^>]*>?", " ", line))  # tags and links' addresses
        yield from ((str(n), lang, t) for t in [line] + read)


def words_lines(text, lang):
    yield from ((str(n), lang, l) for n, l in enumerate(text.splitlines(), 1))


def words_plist(text, lang):
    for n, line in enumerate(text.splitlines(), 1):
        m = re.match(r'\s*"(\w+)"\s*=\s*"(.*)";', line)
        if m:
            yield "%d %s" % (n, m.group(1)), lang, m.group(2)


def words_pairs(text, _):
    """The Windows app's own texts: {"English": "Spanish"}."""
    for en, es in json.loads(text or "{}").items():
        yield en, "en", en
        yield en, "es", es


WORDS_READERS = {"xml": words_xml, "xcstrings": words_xcstrings, "json": words_json, "markdown": words_markdown,
                 "lines": words_lines, "plist": words_plist, "pairs": words_pairs}


def words_read(path, text):
    """[(where, language, text)] of a file a person reads; [] for any other."""
    for glob, lang, reader in WORD_TEXTS:
        if fnmatch.fnmatchcase(path, glob):
            try:
                found = [(where, la, words_clean(t)) for where, la, t in WORDS_READERS[reader](text, lang)]
            except ValueError:
                return []  # broken JSON: the app's build says so
            return [f for f in found if f[2]]
    return []


def words_rx(word, lang):
    """A glossary word in a text: whole words, with or without accents, any case (all capitals: that case), its plural
    (an English verb's -s), a Spanish verb in every form. Never inside a host name, a path or another word."""
    parts = []
    for token in word.split():
        plain = token.translate(WORDS_PLAIN)
        if token.isupper():
            parts.append(re.escape(plain))
        elif lang == "es" and len(token) > 4 and token[-2:] in ("ar", "er", "ir"):
            parts.append("(?i:%s(?:%s)(?:(?:me|te|se|nos|os|les?|l[oa]s?){1,2})?)" % (re.escape(plain[:-2]), WORDS_VERB[token[-2]]))
        else:
            plural = "e?s" if lang == "es" or re.search(r"(?:[sxz]|[cs]h)$", plain) else "s"
            parts.append("(?i:%s(?:%s)?)" % (re.escape(plain), plural))
    return re.compile(r"(?<![\w./@-])%s(?![\w/@]|[.-]\w)" % r"[\s-]+".join(parts))


def glossary(text):
    """GLOSSARY.md -> {(language, word): {"hard", "terms", "rx"}}, [mistakes]. An entry is its name line (`**Name** ·
    Nombre:`), what it is, and `_Avoid_: english, words · palabras, españolas` (`_Avoid_: · palabras` with Spanish
    only); brackets are remarks, **bold** is wrong in any sense."""
    words, names, bad = {}, [], []
    for block in re.split(r"\n\s*\n", text):
        head = re.match(r"\*\*[^\n]*?(?:\n[^\n]*?)??:(?=\n|$)", block)
        if not head:
            continue
        name = re.sub(r"\s+", " ", head.group(0)).replace("**", "").rstrip(":")
        for pair in name.split(", ") if name.count(" · ") > 1 else [name]:
            en, _, es = pair.partition(" · ")
            names += [(lang, n) for lang, part in (("en", en), ("es", es)) for n in part.split(", ") if n]
        avoid = re.search(r"(?ms)^_Avoid_:(.*)", block)
        if not avoid:
            continue
        line = re.sub(r"\([^)]*\)", "", re.sub(r"\s+", " ", avoid.group(1)))
        sides = re.split(r"\s·(?:\s|$)", line)
        if len(sides) > 2:
            bad.append("%s: more than one · in its _Avoid_ line" % name)
            continue
        for lang, side in zip(("en", "es"), sides):
            for raw in (w.strip() for w in side.split(",")):
                word = raw.strip("*").strip()
                if not word:
                    continue
                entry = words.setdefault((lang, word), {"hard": False, "terms": [], "rx": words_rx(word, lang)})
                entry["hard"] |= raw.startswith("**")
                entry["terms"].append(name)
    for (lang, word), entry in sorted(words.items()):
        if entry["hard"]:
            bad += ["**%s** is wrong in any sense, and it is in the name %s" % (word, n)
                    for la, n in names if la == lang and entry["rx"].search(n.translate(WORDS_PLAIN))]
    return words, bad


def check_words(ch, messages, strict, rep):
    """words: see the module doc. Until WORDS_STRICT is there nothing it finds, and no mistake of its own, fails a run."""
    on = WORDS_STRICT in tree_files(ch)
    try:
        find_words(ch, messages, "NOTE" if not on else "FAIL" if strict else "WARN",
                   on and ch.blob(WORDS_STRICT).strip() or WORDS_SINCE, rep)
    except Exception as e:
        if on:
            raise
        rep.add("NOTE", "words", "didn't run: %r" % e)


def find_words(ch, messages, level, since, rep):
    text = ch.blob(GLOSSARY)
    if not text:
        return
    words, bad = glossary(text)
    allow = load("allow.json")
    allowed, common = allow.get("words_ok", []), allow.get("words_common", {})
    if GLOSSARY in ch.files or "tools/check/allow.json" in ch.files:
        hard = {w for (_, w), e in words.items() if e["hard"]}
        bad += [] if hard else ["no word in bold: the check has nothing to fail on"]
        bad += ["tools/check/allow.json words_ok needs a word in bold in %s, the phrase it is right in (with the word) and\n"
                "the reason: %s" % (GLOSSARY, json.dumps(a, ensure_ascii=False)) for a in allowed
                if a.get("word") not in hard or not a.get("reason") or not any(
                    e["rx"].search(a.get("in", "").translate(WORDS_PLAIN)) for (_, w), e in words.items() if w == a.get("word"))]
        bad += ["tools/check/allow.json words_common lists \"%s\" (%s), which %s doesn't avoid, or has in bold" % (w, la, GLOSSARY)
                for la, listed in common.items() for w in listed if words.get((la, w), {"hard": True})["hard"]]
        for b in bad:
            rep.add(level, "words", "%s: %s" % (GLOSSARY, b) if "allow.json" not in b else b)
    paths = [p for p in ch.files if any(fnmatch.fnmatchcase(p, g) for g, _, _ in WORD_TEXTS)]
    live = set(ch.live())
    if not live.intersection(paths):
        return
    revs = [ch.base]
    if subprocess.run(["git", "merge-base", "--is-ancestor", ch.base, since], cwd=ROOT, capture_output=True).returncode == 0:
        revs.append(since)
    known = set()
    for p in paths:
        was = ch.origin.get(p, p)
        for rev in revs:
            old = BLOBS.get("%s:%s" % (rev, was)) or b""
            known.update((la, t) for _, la, t in words_read(was, old.decode("utf-8", "replace")))
    new = [(p, where, la, t) for p in sorted(live.intersection(paths)) for where, la, t in words_read(p, ch.blob(p))
           if (la, t) not in known]
    skips = {v.partition(":")[0].strip().lower() for v in trailers(messages, "Words-skip") if v.partition(":")[2].strip()}
    notes = []
    for (lang, word), entry in sorted(words.items()):
        if word in common.get(lang, []):
            continue
        fine = [re.compile(re.escape(a["in"].translate(WORDS_PLAIN)), re.I) for a in allowed if a.get("word") == word]
        hits = []
        for p, where, la, t in new:
            if la != lang:
                continue
            plain = t.translate(WORDS_PLAIN)
            inside = [m.span() for rx in fine for m in rx.finditer(plain)]
            m = next((m for m in entry["rx"].finditer(plain) if not any(a <= m.start() and m.end() <= b for a, b in inside)), None)
            if m:
                hits.append("%s:%s  %s%s%s" % (p, where, "…" if m.start() > 40 else "", t[max(0, m.start() - 40):m.end() + 40],
                                               "…" if m.end() + 40 < len(t) else ""))
        if not hits:
            continue
        if not entry["hard"]:
            notes.append("%s %s (%d), not for %s: %s" % (lang, word, len(hits), " / ".join(entry["terms"]), hits[0]))
        elif word.lower() not in skips:
            rep.add(level, "words", "\"%s\" is a word %s rules out. Write: %s\n%s\n"
                    "Right here after all: tools/check/allow.json words_ok (the phrase and why), or for this change the trailer\n"
                    "Words-skip: %s: <reason>" % (word, GLOSSARY, " / ".join(entry["terms"]),
                                                  "\n".join(hits[:8] + ["… and %d more" % (len(hits) - 8)] * (len(hits) > 8)), word))
    if notes:
        rep.add("NOTE", "words", "words %s avoids for one thing only; check what they mean here:\n%s" % (GLOSSARY, "\n".join(notes)))


CATALOG = ANDROID + "gradle/libs.versions.toml"
PRERELEASE = re.compile(r"(?i)-(alpha|beta|rc|dev|eap|snapshot)")


def rewritten_in(head):
    """The first old-history commit (tools/check/rewritten.json) that `head` contains, or None."""
    olds = os.environ.get("SUKRARA_REWRITTEN_OLD", "").split() or load("rewritten.json").get("old", [])  # env: selftest
    for old in olds:
        if subprocess.run(["git", "cat-file", "-e", old + "^{commit}"], cwd=ROOT, capture_output=True).returncode:
            continue  # not in this clone: nothing can bring it in from here
        if subprocess.run(["git", "merge-base", "--is-ancestor", old, head], cwd=ROOT, capture_output=True).returncode == 0:
            return old
    return None


def rewritten_text(head, old):
    return ("%s contains %s, a commit of the history from before the #254 rewrite (every old\n"
            "picture comes back with it). It came from a stale branch, worktree or stash: redo its work on top of\n"
            "origin/next (cherry-pick its own commits) instead of merging it." % (head, old[:12]))


def check_rewritten(ch, rep):
    """rewritten: see the module doc."""
    head = ch.rev or "HEAD"
    old = rewritten_in(head)
    if old:
        rep.add("FAIL", "rewritten", rewritten_text(head, old))


def refuse_rewritten(head):
    """Check rewritten before any merge-base: the old history shares no commit with the new one, so a range or merge
    that brings it has no merge base and would otherwise stop at a bare git error."""
    old = rewritten_in(head)
    if old:
        rep = Report()
        rep.add("FAIL", "rewritten", rewritten_text(head, old))
        rep.show()
        print("\nChecks failed (tools/check/run.sh). Fix them; the rules and why are in CLAUDE.md.")
        sys.exit(1)


def check_prerelease(ch, rep):
    """prerelease: see the module doc."""
    text = ch.blob(CATALOG)
    if not text:
        return
    section = re.search(r"(?ms)^\[versions\][ \t]*$(.*?)(?=^\[|\Z)", text)
    versions = dict(re.findall(r'(?m)^[ \t]*([\w.-]+)[ \t]*=[ \t]*"([^"]+)"', section.group(1))) if section else {}
    allowed = load("allow.json").get("prerelease_ok", {})
    for name, version in sorted(versions.items()):
        entry = allowed.get(name)
        if PRERELEASE.search(version):
            if entry is None:
                rep.add("FAIL", "prerelease", "%s: %s = \"%s\" is a pre-release. Use the newest stable version, or list it in\n"
                        "tools/check/allow.json prerelease_ok as \"%s\": {\"version\": \"%s\", \"reason\": \"why no stable one will do\"}\n"
                        "(android-release.sh prints the list for the release notes)." % (CATALOG, name, version, name, version))
            elif entry.get("version") != version or not entry.get("reason"):
                rep.add("FAIL", "prerelease", "tools/check/allow.json prerelease_ok '%s' must name the catalog's version %s and say\n"
                        "why (it names %s)." % (name, version, entry.get("version")))
        elif entry is not None:
            rep.add("FAIL", "prerelease", "%s: %s = \"%s\" is stable now: take it off tools/check/allow.json prerelease_ok."
                    % (CATALOG, name, version))
    for name in sorted(set(allowed) - set(versions)):
        rep.add("FAIL", "prerelease", "tools/check/allow.json prerelease_ok lists '%s', which %s doesn't have." % (name, CATALOG))


SWIFT_FORMATTED = ("apps/macos/Sources/*.swift", "apps/macos/Tests/*.swift", "apps/ios/*.swift")


def check_fixtures(ch, rep):
    """fixtures: see the module doc. Folders the change touched, at its revision."""
    import tempfile
    tree = tree_files(ch)
    gens = [p for p in tree if re.fullmatch(r"contracts/sources/[^/]+/generate\.py", p)]
    for gen in gens:
        folder = gen[: -len("generate.py")]
        files = [p for p in tree if p.startswith(folder) and "/" not in p[len(folder):]]
        if not any(p in ch.files for p in files):
            continue
        with tempfile.TemporaryDirectory() as root:
            # the repository's layout, so a generator can read another contract it builds on (../../sensor/life.json)
            for p in tree:
                if p.startswith("contracts/") and (p in files or (not p.startswith(folder) and p.endswith(".json"))):
                    os.makedirs(os.path.dirname(os.path.join(root, p)), exist_ok=True)
                    with open(os.path.join(root, p), "wb") as f:
                        f.write(ch.blob(p, binary=True))
            tmp = os.path.join(root, folder)
            committed = {p[len(folder):]: ch.blob(p) for p in files if p.endswith(".json")}
            for name in committed:
                os.remove(os.path.join(tmp, name))
            run = subprocess.run([sys.executable, "-I", os.path.join(tmp, "generate.py")], cwd=tmp,
                                 capture_output=True, text=True)
            if run.returncode != 0:
                rep.add("FAIL", "fixtures", "%s failed: %s" % (gen, (run.stderr or run.stdout).strip()[-400:]))
                continue
            for name, text in committed.items():
                out = os.path.join(tmp, name)
                got = open(out, encoding="utf-8").read() if os.path.exists(out) else None
                if got != text:
                    rep.add("FAIL", "fixtures", "%s%s isn't what %s writes: change the generator and run it\n"
                            "(python3 -I %s), never the JSON by hand." % (folder, name, gen, gen))


def check_format(ch, rep):
    """format: see the module doc."""
    files = [p for p in ch.live() if match(p, SWIFT_FORMATTED)]
    if not files:
        return
    swift = shutil.which("swift")
    if swift is None:
        rep.add("NOTE", "format", "%d Swift file(s) not linted: no Swift toolchain here (CI's mac job lints them)." % len(files))
        return
    # from this file, not ROOT: inside a hook GIT_DIR is set and ROOT can resolve to tools/check
    config = os.path.normpath(os.path.join(HERE, "..", "..", "apps/macos/.swift-format"))
    for p in files:
        r = subprocess.run([swift, "format", "lint", "--strict", "--configuration", config, "--assume-filename", p, "-"],
                           input=ch.blob(p), capture_output=True, text=True)
        if r.returncode != 0:
            found = (r.stderr or r.stdout).strip().splitlines()
            rep.add("FAIL", "format", "%s is not formatted (swift format --in-place --recursive Sources Tests in apps/macos):\n%s"
                    % (p, "\n".join(found[:5])))


def qa(ch):
    out = []
    for entry in load("qa.json")["map"]:
        if any(match(p, entry["paths"]) for p in ch.files):
            out += [q for q in entry["qa"] if q not in out]
    if out:
        print("QA reminder (docs/QA.md, check by hand before saying it works): " + "; ".join(sorted(out)))


# The static checks, in the order they run, with the names each reports (--only takes one of them)
STATIC = (
    (check_static, ("java", "compose-rule", "secrets", "header", "large", "images", "strings")),
    (check_change_files, ("changes",)),
    (check_paths, ("paths",)),
    (check_room_schema, ("room-schema",)),
    (check_parity_globs, ("parity-globs",)),
    (check_twins, ("twins",)),
    (check_debug, ("debug",)),
    (check_debug_docs, ("debug-docs",)),
    (check_cleartext, ("cleartext",)),
    (check_card, ("card-surface", "card-api", "card-text")),
    (check_clock, ("clock",)),
    (check_trend, ("trend",)),
    (check_settings, ("settings",)),
    (check_looks, ("looks",)),
    (check_pebble, ("pebble",)),
    (check_assistants, ("assistants",)),
    (check_states, ("states",)),
    (check_reused, ("reused",)),
    (check_durations, ("durations",)),
    (check_greyed, ("greyed",)),
    (check_back, ("back",)),
    (check_prerelease, ("prerelease",)),
    (check_rewritten, ("rewritten",)),
    (check_fixtures, ("fixtures",)),
    (check_format, ("format",)),
    (check_platforms, ("platforms",)),
    (check_feature_registry, ("parity-features",)),
)


def run_static(ch, only, rep):
    for check, names in STATIC:
        if only not in (None, "static") and only not in names:
            continue
        first = len(rep.items)
        check(ch, rep)
        for name in sorted({name for _, name, _ in rep.items[first:]} - set(names)):
            rep.add("FAIL", name, "%s reports as '%s', a name STATIC (tools/check/check.py) doesn't list for it: --only %s\n"
                    "would skip it." % (check.__name__, name, name))


def main(argv):
    mode, arg, only, strict = "range", None, None, os.environ.get("SUKRARA_STRICT") == "1"
    list_pending = False
    i = 0
    while i < len(argv):
        a = argv[i]
        if a == "--staged":
            mode = "staged"
        elif a in ("--range", "--commit-msg", "--only", "--merge-of"):
            if i + 1 >= len(argv):
                sys.exit("%s needs a value" % a)
            if a == "--only":
                only = argv[i + 1]
            else:
                mode, arg = a[2:], argv[i + 1]
            i += 1
        elif a == "--strict":
            strict = True
        elif a == "--pending":
            list_pending = True
        elif a in ("-h", "--help"):
            print(__doc__)
            return 0
        else:
            sys.exit("unknown argument %s (see --help)" % a)
        i += 1
    if only not in (None, "coupling", "static") and not any(only in names for _, names in STATIC):
        sys.exit("--only %s: no such static check (see --help)" % only)

    messages = []
    main_ref = git("rev-parse", "-q", "--verify", "origin/main", ok=True).strip()
    if mode == "staged":
        ch = Change(["--cached"], "")
    elif mode == "merge-of":  # re-judge a past merge commit as the commit-msg hook would have (calibration)
        p1, p2 = git("rev-parse", arg + "^1", arg + "^2").split()
        refuse_rewritten(p2)
        ch = Change([git("merge-base", p1, p2).strip(), p2], p2)
        messages = git("log", "--format=%B%x00", "%s..%s" % (p1, p2)).split("\0") + [git("log", "-1", "--format=%B", arg)]
        strict = True
    elif mode == "commit-msg":
        with open(arg) as f:
            messages = [f.read()]
        merge_head = git("rev-parse", "-q", "--verify", "MERGE_HEAD", ok=True).strip()
        if merge_head:  # a merge brings in a whole branch: judge the branch, strictly
            refuse_rewritten(merge_head)
            base = git("merge-base", "HEAD", merge_head).strip()
            ch = Change([base, merge_head], merge_head)
            messages += git("log", "--format=%B%x00", "HEAD.." + merge_head).split("\0")
            strict = True
        else:
            ch = Change(["--cached"], "")
    else:
        if arg is None:
            arg = "origin/main..HEAD" if main_ref else "HEAD~1..HEAD"
        a, _, b = arg.partition("..")
        b = b.lstrip(".") or "HEAD"
        refuse_rewritten(b)
        base = git("merge-base", a, b).strip()
        ch = Change([base, b], b)
        messages = git("log", "--format=%B%x00", "%s..%s" % (a, b)).split("\0")
        strict = True

    rep = Report(list_pending)
    if only in (None, "coupling"):
        check_parity(ch, messages, strict, rep)
        check_twins_coupling(ch, messages, strict, rep)
        check_features(ch, messages, strict, rep)
        check_changes(ch, messages, strict, rep)
        check_feature_change(ch, messages, strict, rep)
        check_words(ch, messages, mode != "staged", rep)
    if only != "coupling":
        run_static(ch, only, rep)
    rep.show()
    if only in (None, "coupling"):
        qa(ch)
    if rep.failed():
        print("\nChecks failed (tools/check/run.sh). Fix them; the rules and why are in CLAUDE.md.")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
