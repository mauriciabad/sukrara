#!/usr/bin/env -S uv run --locked --script
# /// script
# requires-python = ">=3.10"
# dependencies = ["playwright==1.66.1"]
# ///
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Uploads Sukrara's Garmin apps to the Connect IQ store, which has no upload API (docs/20-publishing.md › Connect IQ
store: the upload script): drives Garmin's developer site in Google Chrome. release.py's `garmin` step calls it.

    tools/release/garmin-upload.py <app>… --dry-run   checks everything and sends nothing; screenshots
    tools/release/garmin-upload.py <app>…             uploads and submits each app's version
    tools/release/garmin-upload.py <app>… --finish    only step 2, for a version whose file is in but whose What's New
                                                      was never submitted (a run that stopped half-way)

<app>: aura, garmin-app, garmin-field (contracts/apps/apps.json). Per app: apps/garmin/bin/dist/<Name>-<version>.iq
(garmin-release.sh builds it), the manifest's version, What's New in English (its CHANGELOG entry as plain text) and in
Spanish (apps/garmin/<app>/store/whats-new/es/<versionCode>.txt). Nothing else of the listing changes.

Garmin's form has two steps and the first one already publishes: *Upload and publish* creates the version on the
listing, *Submit* (step 2) only sends the listing's texts. So a dry run stops before *Upload and publish*, then looks
at step 2 on the listing's *Edit details* page (the same form, nothing uploaded) and stops before *Submit*. A version
whose step 2 fails is already on the listing with the previous What's New: --finish completes it.

The person signs in in an ordinary Chrome with its own profile (~/.garmin-dev/chrome, this user only: it holds the
session) and quits it; only then the script starts Chrome again, connected, with the sign-in that was saved. It never
sees or types a password, and what's the person's (a code, a captcha, the cookie window, a notice) is left to them. It
doesn't disguise itself: if Garmin refuses a connected browser, it stops.
Screenshots: ~/.garmin-dev/runs (the last 10 runs).

It stops, with a screenshot, at anything it doesn't expect, and never clicks something similar. Requests that would
change anything at Garmin are refused unless they are the ones this step sends for this app (Guard).

Tests: uv run tools/release/test_garmin_upload.py (a local stand-in of Garmin's pages; needs Google Chrome).
"""
import argparse
import dataclasses
import datetime
import json
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.parse
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import release  # noqa: E402
import versions  # noqa: E402

HOME = os.path.expanduser("~/.garmin-dev")
RUNS_KEPT = 10
LANGS = {"en": "English", "es": "Español"}  # the listing's language tabs
API = "/api/ciq-developerservices/"


class Stop(Exception):
    pass


@dataclasses.dataclass
class Site:
    """Garmin's developer site; the tests give a local stand-in and short waits."""
    base: str = "https://apps-developer.garmin.com"
    developer: str = "87c7df7d-9d58-4fff-a75e-d5a34c239bf5"  # mauri.app, public on the store pages
    sign_in_s: float = 900
    start_s: float = 60  # Chrome's first start after a boot is slow: never the short page_s of the tests
    page_s: float = 60
    upload_s: float = 1800  # 23 MB, then Garmin's validation
    submit_s: float = 300
    settle_s: float = 1.0
    cookies_s: float = 6  # the cookie window opens this late after a page

    @property
    def host(self):
        return urllib.parse.urlsplit(self.base).netloc

    def form(self, listing, page):
        return "%s/en-US/developer/%s/apps/%s/%s" % (self.base, self.developer, listing, page)

    def app(self, listing):
        return "%s/en-US/apps/%s" % (self.base, listing)


@dataclasses.dataclass
class Upload:
    """One app's upload, everything checked before a browser opens (prepare)."""
    app: str  # apps.json's id
    name: str
    listing: str  # the store listing's id
    title: str
    manifest_id: str
    version: str
    iq: str
    notes: dict  # {language: What's New}


# --- before the browser ----------------------------------------------------------------------------------------------

def read(root, rel):
    with open(os.path.join(root, rel), encoding="utf-8") as f:
        return f.read()


def iq_file(iq, name):
    """The bytes of a file inside an .iq (a 7-zip, which bsdtar reads)."""
    r = subprocess.run(["bsdtar", "-xOf", iq, name], capture_output=True)
    return r.stdout if r.returncode == 0 else b""


def iq_problems(iq, manifest_id, version, key_sha256):
    """Why this .iq isn't the app's release ([] when it is): missing, another app's or a beta's id, another version,
    another key. garmin-release.sh checked it when it built it; this catches a file swapped or mixed up since."""
    if not os.path.isfile(iq):
        return ["no %s: build it with tools/release/garmin-release.sh" % iq]
    manifest = iq_file(iq, "manifest.xml").decode("utf-8", "replace")
    m = re.search(r"<iq:application\b[^>]*>", manifest)
    if not m:
        return ["%s isn't a Connect IQ package (no manifest inside)" % iq]
    out = []
    for key, want in (("id", manifest_id.replace("-", "")), ("version", version)):
        got = re.search(r'\s%s="([^"]*)"' % key, m.group(0))
        if not got or got.group(1) != want:
            out.append("%s has app %s %s, not %s" % (iq, key, got.group(1) if got else "none", want))
    pub = subprocess.run(["openssl", "pkey", "-pubin", "-inform", "DER", "-pubout", "-outform", "DER"],
                         input=iq_file(iq, "dev_key.pub"), capture_output=True).stdout
    if release.hashlib.sha256(pub).hexdigest() != key_sha256:
        out.append("%s isn't signed with the store key (tools/release/garmin-key.sha256)" % iq)
    return out


def prepare(app_id, root=release.ROOT):
    """The Upload of an app, or Stop with everything wrong about it. Only the registry's Garmin apps exist."""
    apps = versions.by_id(versions.load_apps(read(root, versions.REGISTRY)))
    ours = [i for i in apps if apps[i].get("garmin")]
    if app_id not in ours:
        raise Stop("%s isn't one of Sukrara's Connect IQ listings (%s)" % (app_id, ", ".join(ours)))
    app, registry = apps[app_id], read(root, release.GARMIN_REGISTRY)
    entry = next(a for a in json.loads(registry)["apps"] if a["app"] == app["garmin"])
    garmin = release.garmin_apps(registry)[app["garmin"]]
    version = versions.read_version(app, read(root, app["version"]))
    iq = os.path.join(root, release.release_files(app, version, garmin)["iq"])
    problems = iq_problems(iq, entry["id"], version, read(root, "tools/release/garmin-key.sha256").strip())
    notes = {}
    try:
        notes = {"en": release.garmin_notes_en(read(root, app["changelog"]), version),
                 "es": release.read_garmin_notes_es(root, app["garmin"], version)}
    except ValueError as e:
        problems.append(str(e))
    for lang, text in notes.items():
        problems += ["What's New (%s) %s" % (lang, p) for p in release.garmin_notes_problems(text)]
    if problems:
        raise Stop("%s %s:\n  - %s" % (app["name"], version, "\n  - ".join(problems)))
    title = json.loads(read(root, "apps/garmin/%s/store/listing.json" % app["garmin"]))["title"]["en"]
    return Upload(app_id, app["name"], entry["store"], title, entry["id"], version, iq, notes)


def private_dir(path, root=release.ROOT):
    """Makes the folder this user's alone. Never inside the repository."""
    real = os.path.realpath(path)
    if os.path.commonpath([real, os.path.realpath(root)]) == os.path.realpath(root):
        raise Stop("%s is inside the repository: it holds a live session" % path)
    os.makedirs(real, mode=0o700, exist_ok=True)
    if os.stat(real).st_uid != os.getuid():
        raise Stop("%s belongs to another user" % path)
    os.chmod(real, 0o700)
    return real


def new_run(home):
    """A folder for this run's screenshots; the oldest runs' go."""
    runs = private_dir(os.path.join(home, "runs"))
    for old in sorted(os.listdir(runs))[:-(RUNS_KEPT - 1)]:
        shutil.rmtree(os.path.join(runs, old), ignore_errors=True)
    return private_dir(os.path.join(runs, datetime.datetime.now().strftime("%Y%m%d-%H%M%S-%f")))


# --- the browser -----------------------------------------------------------------------------------------------------

def chrome_path():
    for p in ("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome", shutil.which("google-chrome"),
              shutil.which("google-chrome-stable")):
        if p and os.path.exists(p):
            return p
    raise Stop("no Google Chrome")


def quiet(error):
    """An error's first line without any address's query (a sign-in ticket travels there)."""
    return re.sub(r"\?[^\s\"')]+", "?…", str(error).strip().splitlines()[0] if str(error).strip() else "?")


def attention(title, lines):
    """What the person has to do, impossible to miss in a terminal (with its bell)."""
    bar = "=" * 100
    print("\a\n%s\n  %s\n%s\n%s\n" % (bar, title, "\n".join("    " + x for x in lines), bar), flush=True)


def account(page, site):
    """The id of the developer signed in, as Garmin answers it to its own pages; None: signed out; "": it can't be told
    yet (the page is moving). Garmin refuses the question (401 / 403, in JSON) to anyone signed out; a refusal that is
    a page is a security check, which isn't the script's to answer."""
    try:
        status, who, json_ = page.evaluate("""async url => {
            const r = await fetch(url, {redirect: 'manual'});
            let who = null, json = true;
            try { who = (await r.json()).userId || null; } catch (e) { json = false; }
            return [r.status, who, json];
        }""", site.base + API + "developers")
    except Exception:
        return ""
    if status in (403, 429, 503) and not json_:
        raise Stop("Garmin answers the browser the script is connected to with a security check. The script doesn't get "
                   "around it: upload by hand (docs/20-publishing.md › Connect IQ store: the owner's steps)")
    if status == 200 and not who:
        raise Stop("Garmin's answer about the signed-in account has no userId any more: nothing was done")
    return str(who).lower() if status == 200 else None if status in (0, 401, 403) else ""


class Chrome:
    """Google Chrome on our own profile, in two kinds of run that never overlap. The person signs in in an ordinary
    Chrome: no debug port, nothing connected, and it's theirs until they quit it. The script's Chrome has the port
    (Playwright connects to it) and starts on a public page, never on the sign-in. If Garmin doesn't take the saved
    sign-in there, that's its answer: the script stops."""

    def __init__(self, site, home, landing, args=()):
        self.site, self.landing, self.args = site, landing, list(args)
        self.profile = private_dir(os.path.join(home, "chrome"))
        self.proc = self.playwright = self.browser = self.port = None
        self.cookies_seen = False

    def __enter__(self):
        try:
            who = self.connect()
            if who != self.site.developer:
                self.close()
                self.sign_in(who)
                print("\n  Chrome opens once more, now for the script…", flush=True)
                who = self.connect()
            if who != self.site.developer:
                raise Stop("not signed in: " + (
                    "the account in the window doesn't own Sukrara's listings" if who else
                    "after the sign-in window was closed, Garmin says nobody is signed in. Either the sign-in wasn't "
                    "finished, or Garmin doesn't keep it for a browser a script is connected to (then upload by hand: "
                    "docs/20-publishing.md › Connect IQ store: the owner's steps)") + ". Nothing was done")
        except BaseException:
            self.__exit__()
            raise
        return self

    def launch(self, url, *more):
        # --restore-last-session is Chrome's own "Continue where you left off": it keeps a sign-in that would end with
        # the window. It would reopen the tabs too (the sign-in page, in the script's Chrome): their list goes first
        shutil.rmtree(os.path.join(self.profile, "Default", "Sessions"), ignore_errors=True)
        self.proc = subprocess.Popen(
            [chrome_path(), "--user-data-dir=" + self.profile, "--no-first-run", "--no-default-browser-check",
             "--restore-last-session", "--window-size=1280,1000", *more, *self.args, url],
            stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def sign_in(self, who):
        """The person's Chrome, until they quit it."""
        self.launch(self.site.base + "/en-US/developer/dashboard")
        started = time.time()
        attention(
            "WRONG GARMIN ACCOUNT: our Chrome window is signed in to one that doesn't own Sukrara's listings." if who else
            "SIGN IN TO GARMIN, in the Chrome window that just opened (not your usual one: it's a separate one).",
            [("1. Sign out there (the menu at the top right), then sign in" if who else "1. Sign in")
             + " with the developer account (mauri.app) and tick Remember me.",
             "2. Wait until you see the developer dashboard.",
             "3. QUIT that Chrome: hold Cmd+Q in that window. Closing the window isn't enough.",
             "The script goes on once you have quit it; it waits up to %d minutes." % (self.site.sign_in_s // 60),
             "Nothing is connected to this window. If Garmin's security check keeps coming back even here, just quit it."])
        self.to_front()
        while self.proc.poll() is None:
            if time.time() - started > self.site.sign_in_s:
                raise Stop("not signed in: that Chrome was still open after %d minutes. Nothing was done"
                           % (self.site.sign_in_s // 60))
            time.sleep(0.2)
        if time.time() - started < 1:
            raise Stop("Chrome closed at once: quit the one an earlier run left open, then run this again")
        self.proc = None

    def connect(self):
        """The script's Chrome, on a public page of the developer site; the account Garmin says is signed in."""
        port_file = os.path.join(self.profile, "DevToolsActivePort")
        if os.path.exists(port_file):
            os.unlink(port_file)
        self.launch(self.landing, "--remote-debugging-port=0")
        deadline, self.port = time.time() + self.site.start_s, None
        while self.port is None:
            if os.path.exists(port_file):
                with open(port_file) as f:
                    lines = f.read().splitlines()
                if len(lines) >= 2:
                    self.port = int(lines[0])
                    break
            if self.proc.poll() is not None:
                raise Stop("Chrome closed at once: quit the one an earlier run left open, then run this again")
            if time.time() > deadline:
                raise Stop("Chrome didn't start")
            time.sleep(0.1)
        for name in ("DEBUG", "PWDEBUG", "DEBUGP"):  # Playwright's logs would print the session's cookies
            os.environ.pop(name, None)
        from playwright.sync_api import sync_playwright
        if not self.playwright:
            self.playwright = sync_playwright().start()
        self.browser = self.playwright.chromium.connect_over_cdp("http://127.0.0.1:%d" % self.port)
        self.context = self.browser.contexts[0]
        while True:
            for page in self.context.pages:
                if urllib.parse.urlsplit(page.url).netloc == self.site.host:
                    who = account(page, self.site)
                    if who != "":
                        return who
            if time.time() > deadline:
                raise Stop("Garmin's developer site didn't open")
            time.sleep(0.2)

    def to_front(self):
        """Our Chrome, by its process: the person's own Chrome has the same name. macOS may still refuse."""
        if sys.platform == "darwin" and not any(a.startswith("--headless") for a in self.args):
            subprocess.run(["osascript", "-l", "JavaScript", "-e",
                            "ObjC.import('AppKit'); $.NSRunningApplication.runningApplicationWithProcessIdentifier(%d)"
                            ".activateWithOptions(3)" % self.proc.pid], capture_output=True)

    def close(self):
        """Quits Chrome cleanly, so that the sign-in is saved."""
        try:
            if self.browser:
                self.browser.new_browser_cdp_session().send("Browser.close")
        except Exception:
            pass
        if self.proc and self.proc.poll() is None:
            if not self.browser:
                self.proc.terminate()
            for stop in (self.proc.terminate, self.proc.kill, lambda: None):
                try:
                    self.proc.wait(45)  # a busy Mac takes a while; killed, the sign-in may be lost
                    break
                except subprocess.TimeoutExpired:
                    stop()
        self.proc = self.browser = None

    def __exit__(self, *_):
        self.close()
        try:
            if self.playwright:
                self.playwright.stop()
        except Exception:
            pass


class Guard:
    """Refuses, in the browser, every request that would change something at Garmin, unless `allowed` names it: this
    step's requests for this one listing. What a click does is Garmin's page's business; what leaves is checked here."""

    def __init__(self, site):
        self.site, self.allowed, self.sent, self.refused = site, [], [], []

    def validate(self, u):
        return ("POST", API + "iqFiles/validate", {"appId": u.listing, "appVersion": u.version, "isNewAppVersion": "true"})

    def version(self, u):
        return ("POST", "%sdevelopers/%s/apps/%s/version" % (API, self.site.developer, u.listing), {})

    def details(self, u):
        return ("PUT", "%sdevelopers/%s/apps/%s" % (API, self.site.developer, u.listing), {})

    def allows(self, method, url):
        parts = urllib.parse.urlsplit(url)
        if method in ("GET", "HEAD", "OPTIONS"):
            return True
        if method == "POST" and API not in parts.path:
            return True  # the page's own sign-in, age check and error reports; the listing's calls are all under API
        query = dict(urllib.parse.parse_qsl(parts.query))
        return any(method == m and parts.path == path and all(query.get(k) == v for k, v in want.items())
                   for m, path, want in self.allowed)

    def handle(self, route):
        method, path = route.request.method, urllib.parse.urlsplit(route.request.url).path
        if not self.allows(method, route.request.url):
            self.refused.append("%s %s" % (method, path))
            route.abort()
            return
        if method != "GET" and API in path:
            self.sent.append((method, path))
        route.continue_()

    def install(self, context):
        """For every tab from now on; a later app's guard answers before this one's."""
        context.route(re.compile("^" + re.escape(self.site.base) + "/"), self.handle)

    def published(self, u):
        """Whether the request that creates the version has left."""
        return self.version(u)[:2] in self.sent


# every field of the open language tab and the rest of the form, What's New excepted: {name: value}
FIELDS_JS = """() => {
  const form = document.querySelector('#appDetailsForm'), out = {};
  [...form.querySelectorAll('input, textarea, select')].forEach((e, i) => {
    if (e.id.startsWith('app-whats-new-')) return;
    const files = e.type === 'file' ? [...e.files].map(f => f.name) : [];
    out[(e.id || e.name || e.type || e.tagName) + ' #' + i] = JSON.stringify([e.value, !!e.checked, files]);
  });
  [...form.querySelectorAll('img')].forEach((e, i) => { out['image #' + i] = e.getAttribute('src'); });
  return out;
}"""


class Uploader:
    """One app's walk through Garmin's form."""

    def __init__(self, site, chrome, u, run, dry):
        self.site, self.chrome, self.u, self.run, self.dry = site, chrome, u, run, dry
        self.guard = Guard(site)
        self.guard.install(chrome.context)
        self.page = chrome.context.new_page()
        self.shots = 0
        self.would_stop = []

    # looking
    def say(self, text):
        print("  " + text, flush=True)

    def on_site(self):
        return urllib.parse.urlsplit(self.page.url).netloc == self.site.host

    def shot(self, what):
        """A screenshot of the developer site (never of a sign-in page); its path, or why there's none."""
        if not self.on_site():
            return "no screenshot: the page isn't the developer site"
        self.shots += 1
        path = os.path.join(self.run, "%s-%d-%s.png" % (self.u.app, self.shots, what))
        try:
            self.page.screenshot(path=path, full_page=True, timeout=30000)
        except Exception as e:
            return "no screenshot: " + quiet(e)
        self.say("screenshot: " + path)
        return path

    def problem(self, text):
        """A dry run notes what would stop the real one and looks on; the real one stops."""
        if not self.dry:
            raise Stop(text)
        self.say("WOULD STOP: " + text)
        self.would_stop.append(text)

    def until(self, what, probe, seconds, seen=lambda: ""):
        """Waits for probe() to give something; `seen` adds what was there instead to the message."""
        deadline = time.time() + seconds
        while True:
            self.check_refused()
            got = probe()
            if got:
                return got
            self.signed_in(what, ask=False)
            deadline += self.notices()
            if time.time() > deadline:
                self.signed_in(what)
                raise Stop("%s: not there after %d s%s" % (what, seconds, seen()))
            self.page.wait_for_timeout(200)

    def signed_in(self, what, ask=True):
        """Stops when the sign-in is gone: Garmin moved to its sign-in page, or (ask) says the account is another."""
        who = account(self.page, self.site) if ask and self.on_site() else self.site.developer if self.on_site() else None
        if who not in (self.site.developer, ""):
            raise Stop("%s: not signed in %s. Run it again and sign in in the Chrome window"
                       % (what, "with the account that owns the listings" if who else "to Garmin"))

    def check_refused(self):
        if self.guard.refused:
            raise Stop("the page tried to send %s, which isn't part of this step: refused, it never reached Garmin"
                       % ", ".join(self.guard.refused))

    def one(self, locator, what):
        """The one visible element, or Stop: none, or more than one, is a page that changed."""
        self.until(what, lambda: locator.count() == 1 and locator.is_visible(), self.site.page_s,
                   lambda: " (%d on the page, 1 expected)" % locator.count())
        return locator

    def text(self):
        return re.sub(r"[ \t]+", " ", self.page.locator("body").inner_text())

    def errors(self):
        """What the form shows in red, one line."""
        found = self.page.locator("[class*='rror']:visible, [class*='lert']:visible, [role=alert]:visible")
        lines = [re.sub(r"\s+", " ", t).strip() for t in found.all_inner_texts()]
        return "; ".join(dict.fromkeys(x for x in lines if x))[:600] or "no message"

    def button(self, text):
        """The form's one action button, only when it says exactly this."""
        b = self.one(self.page.locator("[data-tid='upload_continue_btn'] button"), "the form's button")
        got = b.inner_text().strip()
        if got != text:
            raise Stop("the form's button says %r, not %r" % (got, text))
        return b

    def notices(self):
        """A window over the page is the person's to answer: Garmin's cookie choices (TrustArc) and its developer
        verification (Not Now / Get Started). Returns the seconds it took."""
        started = time.time()
        for what, window in (("cookie window", self.page.locator(".truste_overlay:visible, .truste_box_overlay:visible")),
                             ("notice", self.page.get_by_role("button", name="Not Now", exact=True))):
            if not window.count() or not window.first.is_visible():
                continue
            attention("ANSWER GARMIN'S %s, in the Chrome window." % what.upper(),
                      ["The choice is yours; the script never makes it.",
                       "This goes on by itself once it's closed; it waits up to %d minutes." % (self.site.sign_in_s // 60)])
            self.page.bring_to_front()
            self.chrome.to_front()
            while window.count() and window.first.is_visible():
                if time.time() - started > self.site.sign_in_s:
                    raise Stop("nobody answered Garmin's %s" % what)
                if not self.on_site():
                    break
                self.page.wait_for_timeout(300)
        return time.time() - started

    def goto(self, url, what):
        self.page.goto(url, wait_until="domcontentloaded", timeout=self.site.page_s * 1000)
        self.signed_in(what)
        if not self.chrome.cookies_seen:  # it opens seconds after the first page: wait for it here, not under a click
            self.chrome.cookies_seen = True
            end = time.time() + self.site.cookies_s
            while time.time() < end:
                end += self.notices()
                self.page.wait_for_timeout(200)

    def open(self, url, ready, what):
        self.goto(url, what)
        self.one(self.page.locator(ready), what)
        path = urllib.parse.urlsplit(self.page.url).path
        if not self.on_site() or path.split("/")[-3:] != urllib.parse.urlsplit(url).path.split("/")[-3:]:
            raise Stop("%s: the address is %s, not this app's" % (what, path))

    # the steps
    def open_update(self):
        """Step 1 of this app; the listing's newest version, pending ones included."""
        self.open(self.site.form(self.u.listing, "update"), "#app-version", "step 1 (App Version)")
        title = self.one(self.page.locator("h1"), "the form's title").inner_text().strip()
        if title != "Update app " + self.u.title:
            raise Stop("the form is for %r, not for %r (apps/garmin/…/store/listing.json's title)" % (title, self.u.title))
        m = re.findall(r"\(Latest app version: (\d+\.\d+\.\d+)\)", self.text())
        if len(m) != 1:
            raise Stop("step 1 doesn't say the listing's latest version")
        return m[0]

    def app_page(self):
        """What the app's page says about a version in review."""
        self.goto(self.site.app(self.u.listing), "the app's page")
        self.one(self.page.get_by_role("button", name="Upload New Version", exact=True), "the app's page")
        return "Version update pending" in self.text() or "App pending" in self.text()

    def attach(self):
        # Chrome reads the file itself (Playwright would send a big one through the debug connection, piece by piece)
        if self.page.locator("input#fileInput[type=file]").count() != 1:
            raise Stop("step 1 has no file field")
        cdp = self.page.context.new_cdp_session(self.page)
        field = cdp.send("Runtime.evaluate", {"expression": "document.querySelector('input#fileInput')"})
        cdp.send("DOM.setFileInputFiles", {"files": [self.u.iq], "objectId": field["result"]["objectId"]})
        cdp.detach()
        self.one(self.page.locator("#app-version"), "App Version").fill(self.u.version)
        got = self.page.evaluate("() => [...document.querySelector('#fileInput').files].map(f => [f.name, f.size])")
        want = [[os.path.basename(self.u.iq), os.path.getsize(self.u.iq)]]
        if got != want or self.page.locator("#app-version").input_value() != self.u.version:
            raise Stop("the form has the file %s, not %s" % (got, want))
        b = self.button("Upload and publish")
        self.until("Upload and publish to be enabled", b.is_enabled, self.site.page_s)
        self.say("step 1: %s (%.1f MB), App Version %s" % (want[0][0], want[0][1] / 1e6, self.u.version))
        self.shot("step1")
        return b

    def publish(self, b):
        """*Upload and publish*, until Garmin verified the file. From here on the version is on the listing."""
        u = self.u
        self.guard.allowed = [self.guard.validate(u), self.guard.version(u)]
        self.notices()
        self.say("uploading; Garmin validates the file…")
        b.click(timeout=self.site.page_s * 1000)
        started = time.time()
        done = self.page.locator("[data-tid='upload_success_alert']")
        version_field = self.page.locator("#app-version")

        def probe():
            if done.count():
                return "verified"
            if time.time() - started > 3 * self.site.settle_s and version_field.count() and version_field.is_enabled():
                return "refused"
            return None
        if self.until("Garmin's validation", probe, self.site.upload_s) == "refused":
            raise Stop("Garmin refused the file: " + self.errors())
        self.guard.allowed = []
        self.check_refused()
        said = [line.strip().replace("-", "").lower() for line in self.text().splitlines()]  # the id comes with or without -
        for want in ("Manifest AppID: " + u.manifest_id, "Status: Verified", "Signature: Verified",
                     "Version: " + u.version):
            if want.replace("-", "").lower() not in said:
                raise Stop("Garmin's check of the file doesn't say %r: %s" % (want, self.errors()))
        self.say("Status: Verified")
        self.shot("verified")

    def tab(self, lang):
        self.one(self.page.locator("#appDetailsForm").get_by_role("button", name=LANGS[lang], exact=True),
                 "the %s tab" % LANGS[lang]).click(timeout=self.site.page_s * 1000)
        return self.one(self.page.locator("textarea#app-whats-new-" + lang), "What's New in " + LANGS[lang])

    def fields(self):
        """{tab: every field but What's New}, once the form stopped filling itself in."""
        out = {}
        for lang in LANGS:
            self.tab(lang)
            last = [None]

            def probe():
                now = self.page.evaluate(FIELDS_JS)
                same, last[0] = now == last[0], now
                if not same:
                    self.page.wait_for_timeout(self.site.settle_s * 1000)
                return same
            self.until("the listing's fields to load", probe, self.site.page_s)
            out[lang] = last[0]
        return out

    def live_notes(self):
        return {lang: self.tab(lang).input_value().strip() for lang in LANGS}

    def write_notes(self):
        """Step 2: What's New in each language, and nothing else."""
        self.one(self.page.locator("#appDetailsForm"), "step 2 (the listing's details)")
        title = self.one(self.page.locator("h1"), "the form's title").inner_text().strip()
        if title != "Edit App Details":
            raise Stop("step 2's title is %r, not 'Edit App Details'" % title)
        self.tab("en")
        title = self.one(self.page.locator("#app-title-en"), "the listing's title").input_value()
        if title != self.u.title:
            raise Stop("step 2 is for %r, not for %r" % (title, self.u.title))
        taken = self.page.locator("#lang-select option:disabled").evaluate_all("o => o.map(e => e.value)")
        if sorted(taken) != sorted(LANGS):
            raise Stop("the listing has the languages %s, not %s" % (taken, sorted(LANGS)))
        before = self.fields()
        for lang, text in self.u.notes.items():
            self.tab(lang).fill(text)
            self.say("step 2: What's New in %s, %d characters" % (LANGS[lang], len(text)))
        after = self.fields()
        for lang in LANGS:
            changed = [k for k in {**before[lang], **after[lang]} if before[lang].get(k) != after[lang].get(k)]
            if changed:
                raise Stop("something besides What's New changed on the form (%s: %s)" % (lang, ", ".join(changed)))
            if self.tab(lang).input_value() != self.u.notes[lang]:
                raise Stop("What's New in %s doesn't hold the text typed" % LANGS[lang])
            self.shot("step2-" + lang)
        b = self.button("Submit")
        self.until("Submit to be enabled", b.is_enabled, self.site.page_s)
        return b

    def submit(self, b):
        self.notices()
        self.guard.allowed = [self.guard.details(self.u)]
        b.click(timeout=self.site.page_s * 1000)

        def probe():
            if urllib.parse.urlsplit(self.page.url).path.endswith("/apps/" + self.u.listing) \
                    and "/developer/" not in self.page.url:
                return "sent"
            return "refused" if re.search(r"We found one or more errors|your message couldn’t be submitted",
                                          self.text()) else None
        if self.until("Garmin to take the submission", probe, self.site.submit_s) == "refused":
            raise Stop("Garmin refused the submission: " + self.errors())
        self.guard.allowed = []
        self.say("submitted")

    def verify(self):
        """Read back from Garmin: the version is the listing's newest and What's New is ours."""
        pending = self.app_page()
        self.shot("app-page")
        got = self.open_update()
        if got != self.u.version:
            raise Stop("after submitting, the listing's latest version is %s, not %s" % (got, self.u.version))
        self.open(self.site.form(self.u.listing, "edit"), "#appDetailsForm", "Edit details")
        if self.live_notes() != self.u.notes:
            raise Stop("after submitting, the listing's What's New isn't the one sent")
        self.say("done: %s %s is on the listing%s" % (self.u.name, self.u.version, ", Version update pending" if pending
                                                      else "; the app's page doesn't say pending yet (a big file "
                                                           "takes a while)"))

    def dry_run(self):
        u = self.u
        if self.app_page():
            self.problem("a version is still in review (Version update pending)")
        latest = self.open_update()
        self.say("the listing's latest version: " + latest)
        if versions.parse_version(u.version) <= versions.parse_version(latest):
            self.problem("%s isn't newer than the listing's %s" % (u.version, latest))
        self.attach()
        self.say("not pressed: Upload and publish. It already creates the version on the listing, so its validation "
                 "(Status: Verified) isn't tried")
        self.open(self.site.form(u.listing, "edit"), "#appDetailsForm", "Edit details")
        self.write_notes()
        self.check_refused()
        self.say("not pressed: Submit. Nothing was sent to Garmin")

    def finish(self):
        latest = self.open_update()
        if latest != self.u.version:
            raise Stop("--finish is for a version whose file is in: the listing has %s, not %s" % (latest, self.u.version))
        self.open(self.site.form(self.u.listing, "edit"), "#appDetailsForm", "Edit details")
        self.submit(self.write_notes())
        self.verify()

    def upload(self):
        u = self.u
        latest = self.open_update()
        if latest == u.version:  # an earlier run's
            self.open(self.site.form(u.listing, "edit"), "#appDetailsForm", "Edit details")
            if self.live_notes() == u.notes:
                self.say("already there: %s with this What's New. Nothing to do" % u.version)
                return
            raise Stop("%s is on the listing already, with another What's New: send ours with --finish" % u.version)
        if versions.parse_version(u.version) < versions.parse_version(latest):
            raise Stop("%s isn't newer than the listing's %s" % (u.version, latest))
        if self.app_page():
            raise Stop("a version is still in review (Version update pending): what a second upload does to it isn't "
                       "known. Wait for Garmin's e-mail")
        self.open_update()
        self.publish(self.attach())
        self.submit(self.write_notes())
        self.verify()

    def go(self, finish):
        try:
            (self.dry_run if self.dry else self.finish if finish else self.upload)()
        except Exception as e:
            self.shot("stopped")
            lines = [str(e) if isinstance(e, Stop) else "%s: %s" % (type(e).__name__, quiet(e))]
            if self.dry:
                lines.append("Nothing was sent to Garmin.")
            elif self.guard.details(self.u)[:2] in self.guard.sent:
                lines.append("What's New was sent: look at %s before running it again." % self.site.app(self.u.listing))
            elif self.guard.published(self.u):
                lines.append("The file was sent, so %s is probably on the listing with the previous What's New. Finish "
                             "it: tools/release/garmin-upload.py %s --finish" % (self.u.version, self.u.app))
            else:
                lines.append("Nothing was published.")
            raise Stop("%s %s: %s" % (self.u.name, self.u.version, "\n  ".join(lines)))
        finally:
            self.page.close()


def main(argv, site=None, home=HOME, root=release.ROOT, chrome_args=()):
    p = argparse.ArgumentParser(description="Uploads Sukrara's Garmin apps to the Connect IQ store (--help: the file's "
                                            "own text says what each step does).")
    p.add_argument("apps", nargs="+", metavar="app", help="aura, garmin-app, garmin-field")
    mode = p.add_mutually_exclusive_group()
    mode.add_argument("--dry-run", action="store_true", help="stops before Upload and publish and before Submit")
    mode.add_argument("--finish", action="store_true", help="only What's New, for a version whose file is in")
    a = p.parse_args(argv)
    site, done, would_stop = site or Site(), [], []
    try:
        uploads = [prepare(i, root) for i in dict.fromkeys(a.apps)]
        for u in uploads:
            print("%s %s: %s, What's New in %s" % (u.name, u.version, u.iq, " and ".join(LANGS[x] for x in u.notes)))
        run = new_run(private_dir(home, root))
        with Chrome(site, home, site.app(uploads[0].listing), chrome_args) as chrome:
            for u in uploads:
                print("\n%s %s%s" % (u.name, u.version, " (dry run)" if a.dry_run else ""), flush=True)
                up = Uploader(site, chrome, u, run, a.dry_run)
                up.go(a.finish)
                would_stop += ["%s: %s" % (u.name, x) for x in up.would_stop]
                done.append(u.name)
    except Stop as e:
        print("\nStopped: %s" % e, file=sys.stderr)
        print("Done: %s" % (", ".join(done) or "nothing"), file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("\nInterrupted. Done: %s" % (", ".join(done) or "nothing"), file=sys.stderr)
        return 1
    if would_stop:
        print("\nThe dry run found what would stop the upload:\n  - " + "\n  - ".join(would_stop), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
