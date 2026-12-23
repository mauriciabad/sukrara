# /// script
# requires-python = ">=3.10"
# dependencies = ["playwright==1.66.1"]
# ///
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""garmin-upload.py against a local stand-in of Garmin's developer site, in headless Google Chrome with a throwaway
profile: uv run tools/release/test_garmin_upload.py (CI's garmin-upload job). Nothing leaves this computer.

The stand-in copies what the script relies on from the store's own public page code (its update / edit pages' chunk and
texts, read 2026-12-16): the ids, the button texts, the order of the requests (validate, then version, both on *Upload
and publish*; the listing's details on *Submit*), the footer that is rebuilt on every keystroke. What the real site does
behind those requests can only be seen there.
"""
import contextlib
import hashlib
import http.server
import importlib.util
import io
import json
import os
import re
import shutil
import sqlite3
import stat
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import urllib.parse

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("garmin_upload", os.path.join(HERE, "garmin-upload.py"))
gu = importlib.util.module_from_spec(spec)
sys.modules["garmin_upload"] = gu
spec.loader.exec_module(gu)
release, versions = gu.release, gu.versions

PAGE = r"""<!DOCTYPE html><meta charset="utf-8"><title>Stand-in</title><body><div id="root">Loading...</div><script>
const S = __STATE__, API = '/api/ciq-developerservices/', root = document.getElementById('root');
const el = (html) => { const d = document.createElement('div'); d.innerHTML = html; return d.firstElementChild; };
let step = S.page === 'update' ? 0 : 1, lang = 'en', file = null, version = '', busy = false, error = '';
const notes = {en: S.notes.en, es: S.notes.es}, desc = {en: 'About', es: 'Acerca'};
function footer(text, enabled, click) {  // a new button each time, as the real form
  document.getElementById('footer')?.remove();
  const f = el(`<div id="footer"><p>By submitting this app, you agree…</p><button>Cancel</button>
    <div data-tid="upload_continue_btn"><button id="submit-button" ${enabled ? '' : 'disabled'}>${text}</button></div></div>`);
  f.querySelector('#submit-button').onclick = click; root.append(f);
}
function step1() {
  root.innerHTML = `<h1>Update app ${S.title}</h1><div class="Alert_error">${error}</div>
    <input id="fileInput" type="file" accept=".iq" hidden><button>Choose file</button>
    <label for="app-version">App Version (Maximum 20 Characters)</label><input id="app-version" maxlength="20">
    <small>(Latest app version: ${S.latest})</small>`;
  const v = document.getElementById('app-version'), f = document.getElementById('fileInput');
  const draw = () => footer(S.button1, !!(file && version && !busy), upload);
  v.oninput = () => { version = v.value; draw(); }; f.onchange = () => { file = f.files[0]; draw(); };
  draw();
}
async function upload() {
  busy = true; document.getElementById('app-version').disabled = true; footer(S.button1, false, null);
  const body = new FormData(); body.append('appBinaryFile', file);
  let r = await fetch(`${API}iqFiles/validate?isNewAppVersion=true&appVersion=${version}&appId=${S.wrongApp || S.id}`,
                      {method: 'POST', body}).catch(() => null);
  if (r && r.ok) r = await fetch(`${API}developers/${S.dev}/apps/${S.id}/version?locale=en_US&juniorAppUpdate=false`,
      {method: 'POST', headers: {'content-type': 'application/json'},
       body: JSON.stringify({tempFileId: 't', appVersion: version})}).catch(() => null);
  if (!r || !r.ok) { busy = false; error = r ? (await r.json()).error : 'Network'; file = null; version = ''; step1(); return; }
  step = 1; step2(true);
}
function step2(uploaded) {
  root.innerHTML = `<h1>Edit App Details</h1>` + (uploaded ? `<div class="Alert_x"><h2 data-tid="upload_success_alert">App File</h2>
    <p>Manifest AppID: ${S.manifest}<br>Status: Verified<br>${S.signature}<br>Version: ${version}<br>App Type: x<br></p></div>` : '') +
    `<div id="appDetailsForm"><select id="lang-select"><option value="">Select a Language</option>` +
    S.langs.concat(['fr']).map(l => `<option value="${l}" ${S.langs.includes(l) ? 'disabled' : ''}>${l}</option>`).join('') +
    `</select><button class="pill" data-l="en">English</button><button class="pill" data-l="es">Español</button>
    <button>Remove Language</button><div id="form"></div><input id="email" value="a@example.com">
    <input type="checkbox" id="migration" checked><img src="data:,"></div>`;
  for (const b of root.querySelectorAll('.pill')) b.onclick = () => { lang = b.dataset.l; form(); };
  form(); footer(S.button2, true, submit);
}
function form() {
  const f = document.getElementById('form');
  f.innerHTML = `<input id="app-title-${lang}" value="${S.titles[lang]}"><textarea id="app-desc-${lang}" maxlength="4000">${desc[lang]}</textarea>
    <textarea id="app-whats-new-${lang}" maxlength="4000"></textarea>`;
  const t = document.getElementById('app-whats-new-' + lang); t.value = notes[lang];
  t.oninput = () => { notes[lang] = t.value; footer(S.button2, true, submit);
    if (S.mangle) document.getElementById('email').value = 'changed'; };
}
async function submit() {
  footer(S.button2, false, null);
  const r = await fetch(`${API}developers/${S.dev}/apps/${S.id}`, {method: S.submitMethod, body: JSON.stringify({notes, desc})}).catch(() => null);
  if (r && r.ok) location.href = `/en-US/apps/${S.id}`;
  else root.prepend(el('<div class="Alert_error">We found one or more errors on the submission form.</div>'));
}
setTimeout(() => {
  if (S.page === 'dashboard') root.innerHTML = '<h1>Dashboard</h1>';
  else if (S.page === 'app') root.innerHTML = `<h1>${S.title}</h1>${S.pending ? 'Version update pending' : ''}
    ${S.manage ? '<button aria-label="Upload New Version">Upload New Version</button><button>Remove App</button>' : ''}`;
  else if (step === 0) step1(); else step2(false);
  if (S.onLoad && S.page === 'update') fetch(S.onLoad[1], {method: S.onLoad[0]}).catch(() => null);
  if (S.cookies) setTimeout(() => {  // TrustArc's, over everything, a moment after the page
    const n = el(`<div class="truste_overlay" style="position:fixed;inset:0;background:#888">
      <div class="truste_box_overlay" style="width:300px;height:200px"><button>ACCEPT ALL</button><button>DECLINE ALL</button></div></div>`);
    for (const b of n.querySelectorAll('button')) b.onclick = () => fetch('/script-chose', {method: 'POST'});
    document.body.append(n); setTimeout(() => { n.remove(); fetch('/answered'); }, 1200); }, 300);
  if (S.notice) { const n = el('<div style="position:fixed;inset:0"><button>Get Started</button><button>Not Now</button></div>');
    root.append(n); setTimeout(() => n.remove(), 600); }
}, 50);
</script>"""


class StandIn:
    """Garmin's developer site on 127.0.0.1 and its sign-in on `localhost` (another site, as sso.garmin.com is)."""

    def __init__(self, listings):
        self.listings = listings  # {id: {title, titles, latest, notes, manifest, pending}}
        self.developer = gu.Site.developer
        self.signed_in, self.signs_in = True, True
        self.session = "s1"  # the cookie that counts as signed in (signed_in: everyone is)
        self.keeps = True  # whether the sign-in also counts in the script's Chrome
        self.check = False  # a security check instead of an answer
        self.persons_turn, self.dashboard, self.sign_in_with_port = False, threading.Event(), 0
        self.user = self.developer
        self.cookies = False  # the cookie window, until "the person" answers it
        self.change = {}  # what the page differs in from Garmin's today
        self.reject = None
        self.requests = []  # every request that isn't a GET
        self.bytes = 0
        outer = self

        class Handler(http.server.BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, *a):
                pass

            def reply(self, code, body="", kind="text/html", **headers):
                data = body.encode()
                self.send_response(code)
                self.send_header("Content-Type", kind)
                self.send_header("Content-Length", str(len(data)))
                for k, v in headers.items():
                    self.send_header(k, v)
                self.end_headers()
                self.wfile.write(data)

            def do_GET(self):
                outer.get(self)

            def body(self):
                n = int(self.headers.get("Content-Length") or 0)
                got = b""
                while len(got) < n:
                    got += self.rfile.read(min(1 << 20, n - len(got)))
                return got

            def change(self):
                outer.mutate(self, self.body())
            do_POST = do_PUT = do_DELETE = change

        self.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.port = self.server.server_address[1]
        self.base = "http://127.0.0.1:%d" % self.port
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def close(self):
        self.server.shutdown()
        self.server.server_close()

    def get(self, h):
        path = urllib.parse.urlsplit(h.path).path
        if h.headers.get("Host", "").startswith("localhost"):  # the sign-in, only ever for the person's own Chrome
            if not self.persons_turn:
                self.sign_in_with_port += 1
            back = "<script>setTimeout(() => location.href='%s/api/auth/login?ticket=SECRET', 500)</script>" % self.base
            return h.reply(200, "<h1>Sign in</h1>" + (back if self.signs_in else ""))
        if path == "/api/auth/login":  # a cookie without a date: it ends with the browser, unless Chrome keeps it
            return h.reply(307, Location="/en-US/developer/dashboard", **{"Set-Cookie": "session=%s; Path=/; HttpOnly"
                                                                          % self.session})
        signed_in = self.signed_in or (self.keeps or self.persons_turn) and \
            "session=" + self.session in h.headers.get("Cookie", "")
        if path == "/api/ciq-developerservices/developers":
            if self.check:
                return h.reply(403, "<title>Just a moment...</title>")
            if not signed_in:
                return h.reply(403, '{"error": "Forbidden"}', "application/json")
            return h.reply(200, json.dumps({"userId": self.user, "developer": {}}), "application/json")
        if not path.startswith("/en-US/"):
            return h.reply(404)
        if not signed_in and "/developer/" in path:
            time.sleep(1.5)  # as measured on the real one: the tab shows the dashboard's address meanwhile
            return h.reply(307, Location="http://localhost:%d/portal/sso" % self.port)
        if path.endswith("/dashboard"):
            self.dashboard.set()
        m = re.fullmatch(r"/en-US/developer/([^/]+)/apps/([^/]+)/(update|edit)", path)
        a = re.fullmatch(r"/en-US/apps/([^/]+)", path)
        listing = self.listings.get(m.group(2) if m else a.group(1) if a else None)
        page = m.group(3) if m else "app" if a else "dashboard"
        state = dict(page=page, id=m.group(2) if m else a.group(1) if a else "", dev=self.developer, langs=["en", "es"],
                     manage=signed_in, cookies=self.cookies, button1="Upload and publish", button2="Submit", submitMethod="PUT", signature="Signature: Verified",
                     **(listing or {"notes": {"en": "", "es": ""}}))
        state.update(self.change)
        h.reply(200, PAGE.replace("__STATE__", json.dumps(state)))

    def mutate(self, h, body):
        u = urllib.parse.urlsplit(h.path)
        self.requests.append("%s %s" % (h.command, u.path))
        api = "/api/ciq-developerservices/"
        if u.path == api + "iqFiles/validate":
            self.bytes = max(self.bytes, len(body))
            if self.reject:
                return h.reply(400, json.dumps({"error": self.reject}), "application/json")
            return h.reply(200, "{}", "application/json")
        m = re.fullmatch(api + r"developers/([^/]+)/apps/([^/]+)(/version)?", u.path)
        if not m:
            return h.reply(200, "{}")
        listing = self.listings[m.group(2)]
        if m.group(3):
            listing["latest"] = json.loads(body)["appVersion"]
        elif "fail_submit" in self.__dict__:
            return h.reply(500, "{}")
        else:
            listing["notes"], listing["pending"] = json.loads(body)["notes"], True
        h.reply(200, "{}", "application/json")


def fake_iq(path, app_id, version, key, filler=0):
    """A package as garmin-upload.py reads it: a manifest and the public key (bsdtar writes the 7-zip)."""
    d = tempfile.mkdtemp()
    try:
        with open(os.path.join(d, "manifest.xml"), "w") as f:
            f.write('<iq:manifest version="3"><iq:application entry="A" id="%s" type="watchface" version="%s"/></iq:manifest>'
                    % (app_id.replace("-", ""), version))
        with open(os.path.join(d, "dev_key.pub"), "wb") as f:
            f.write(key)
        with open(os.path.join(d, "a.prg"), "wb") as f:
            f.write(os.urandom(filler))
        os.makedirs(os.path.dirname(path), exist_ok=True)
        subprocess.run(["bsdtar", "--format", "7zip", "-cf", path, "-C", d, "manifest.xml", "dev_key.pub", "a.prg"],
                       check=True, capture_output=True)
    finally:
        shutil.rmtree(d)


def public_key():
    private = subprocess.run(["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048", "-outform",
                              "DER"], capture_output=True, check=True).stdout
    return subprocess.run(["openssl", "pkey", "-inform", "DER", "-pubout", "-outform", "DER"], input=private,
                          capture_output=True, check=True).stdout


KEY = public_key()


class Base(unittest.TestCase):
    """A made-up checkout: the real registries, listings' titles and manifests, the version 1.2.0 everywhere."""
    VERSION = "1.2.0"

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.root, self.home = os.path.join(self.tmp, "repo"), os.path.join(self.tmp, "home")
        for rel in (versions.REGISTRY, release.GARMIN_REGISTRY):
            self.write(rel, gu.read(release.ROOT, rel))
        self.write("tools/release/garmin-key.sha256", hashlib.sha256(KEY).hexdigest() + "\n")
        registry = gu.read(release.ROOT, release.GARMIN_REGISTRY)
        self.entries = {a["app"]: a for a in json.loads(registry)["apps"]}
        self.ids = {"aura": "aura", "garmin-app": "app", "garmin-field": "field"}
        listings = {}
        for app, e in self.entries.items():
            self.write("apps/garmin/%s/manifest.xml" % app, '<iq:manifest version="3"><iq:application id="x" version="%s"/>'
                       % self.VERSION)
            self.write("apps/garmin/%s/CHANGELOG.md" % app,
                       "# x\n\n## 1.2.0 — 2026-12-20\n\n- **Pump**: shows\n  [it](docs/x.md).\n\n## 1.1.0 — 2026-12-01\n\n- Old\n")
            self.write("apps/garmin/%s/store/whats-new/es/1002000.txt" % app, "- Bomba: la muestra.\n")
            listing = gu.read(release.ROOT, "apps/garmin/%s/store/listing.json" % app)
            self.write("apps/garmin/%s/store/listing.json" % app, listing)
            fake_iq(self.iq(app), e["id"], self.VERSION, KEY)
            titles = json.loads(listing)["title"]
            listings[e["store"]] = {"title": titles["en"], "titles": titles, "latest": "1.1.0", "manifest": e["id"],
                                    "notes": {"en": "- Old", "es": "- Viejo"}, "pending": False}
        self.listings = listings

    def iq(self, app):
        return os.path.join(self.root, "apps/garmin/bin/dist/%s-%s.iq" % (release.GARMIN_FILES[app], self.VERSION))

    def write(self, rel, text):
        path = os.path.join(self.root, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            f.write(text)


class PrepareTest(Base):
    """Before a browser opens."""

    def refuses(self, why, app="aura"):
        with self.assertRaises(gu.Stop) as e:
            gu.prepare(app, self.root)
        self.assertIn(why, str(e.exception))

    def test_the_three_listings(self):
        for app, entry in self.ids.items():
            u = gu.prepare(app, self.root)
            self.assertEqual((u.listing, u.version), (self.entries[entry]["store"], "1.2.0"))
            self.assertEqual(u.notes, {"en": "- Pump: shows it.", "es": "- Bomba: la muestra."})

    def test_any_other_app(self):
        for app in ("android", "mac", "face-sdk", "app", "other", self.entries["aura"]["store"]):
            self.refuses("isn't one of Sukrara's Connect IQ listings (aura, garmin-app, garmin-field)", app)

    def test_a_missing_or_wrong_file(self):
        iq, entry = self.iq("aura"), self.entries["aura"]
        fake_iq(iq, self.entries["field"]["id"], "1.2.0", KEY)
        self.refuses("has app id " + self.entries["field"]["id"].replace("-", ""))
        os.unlink(iq)
        fake_iq(iq, entry["beta"], "1.2.0", KEY)
        self.refuses("has app id")
        os.unlink(iq)
        fake_iq(iq, entry["id"], "1.1.0", KEY)
        self.refuses("has app version 1.1.0, not 1.2.0")
        os.unlink(iq)
        fake_iq(iq, entry["id"], "1.2.0", public_key())
        self.refuses("isn't signed with the store key")
        with open(iq, "wb") as f:
            f.write(b"not a package")
        self.refuses("isn't a Connect IQ package")
        os.unlink(iq)
        self.refuses("no " + iq)

    def test_whats_new(self):
        es = "apps/garmin/aura/store/whats-new/es/1002000.txt"
        for text, why in [("", "is empty"), ("x" * 4001, "4001 characters"), ("a < b", "has < or >"), ("\U0001F389", "has an emoji")]:
            self.write(es, text)
            self.refuses("What's New (es) " + why if "4001" not in why else "has 4001 characters")
        os.unlink(os.path.join(self.root, es))
        self.refuses("no " + es)
        self.write("apps/garmin/aura/CHANGELOG.md", "# x\n")
        self.refuses("no CHANGELOG entry for 1.2.0")

    def test_private_dir(self):
        with self.assertRaises(gu.Stop):
            gu.private_dir(os.path.join(self.root, "profile"), self.root)
        os.symlink(self.root, os.path.join(self.tmp, "link"))
        with self.assertRaises(gu.Stop):
            gu.private_dir(os.path.join(self.tmp, "link", "profile"), self.root)
        os.makedirs(self.home, mode=0o755)
        self.assertEqual(stat.S_IMODE(os.stat(gu.private_dir(self.home, self.root)).st_mode), 0o700)

    def test_runs_kept(self):
        os.makedirs(os.path.join(self.home, "runs"))
        for i in range(14):
            os.mkdir(os.path.join(self.home, "runs", "20200101-%02d" % i))
        gu.new_run(self.home)
        self.assertEqual(len(os.listdir(os.path.join(self.home, "runs"))), gu.RUNS_KEPT)

    def test_guard(self):
        site, u = gu.Site(), gu.prepare("aura", self.root)
        other = gu.prepare("garmin-app", self.root)
        g = gu.Guard(site)
        url = site.base + gu.API
        details = url + "developers/%s/apps/%s" % (site.developer, u.listing)
        self.assertTrue(g.allows("GET", details))
        for method, what in [("PUT", details), ("DELETE", details), ("POST", details + "/version"),
                             ("DELETE", site.base + "/api/anything"), ("POST", url + "iqFiles/validate")]:
            self.assertFalse(g.allows(method, what), what)
        g.allowed = [g.details(u)]
        self.assertTrue(g.allows("PUT", details))
        for method, what in [("DELETE", details), ("PUT", details.replace(u.listing, other.listing)),
                             ("PUT", details + "/screenshots/1"), ("POST", details + "/version")]:
            self.assertFalse(g.allows(method, what), what)
        g.allowed = [g.validate(u)]
        ask = url + "iqFiles/validate?isNewAppVersion=true&appVersion=%s&appId=%s"
        self.assertTrue(g.allows("POST", ask % ("1.2.0", u.listing)))
        self.assertFalse(g.allows("POST", ask % ("1.2.0", other.listing)))
        self.assertFalse(g.allows("POST", ask % ("1.3.0", u.listing)))

    def test_no_address_secrets(self):
        self.assertEqual(gu.quiet("failed at https://x/login?ticket=SECRET\nmore"), "failed at https://x/login?…")

    def test_same_playwright(self):
        pins = [re.search(r'"playwright==[^"]+"', gu.read(HERE, f)).group(0) for f in ("garmin-upload.py", os.path.basename(__file__))]
        self.assertEqual(pins[0], pins[1])


class BrowserTest(Base):
    """Against the stand-in."""

    def setUp(self):
        super().setUp()
        self.garmin = StandIn(self.listings)
        self.addCleanup(self.garmin.close)
        self.launches, self.quits, self.patience = [], True, 90
        real = gu.Chrome.launch

        def launch(chrome, url, *more):
            """Every Chrome started; the person in front of theirs signs in (the stand-in's page does) and quits it."""
            persons = not any("remote-debugging" in a for a in more)
            self.launches.append("person" if persons else "script")
            self.garmin.persons_turn = persons
            self.garmin.dashboard.clear()
            real(chrome, url, *more)
            if persons:
                self.assertNotIn("remote-debugging", " ".join(chrome.proc.args))
                proc = chrome.proc

                def person():
                    if self.garmin.signs_in:
                        self.garmin.dashboard.wait(20)
                    if self.garmin.signs_in and self.garmin.keeps:
                        self.saved()
                    time.sleep(1)
                    proc.terminate()
                if self.quits:
                    threading.Thread(target=person, daemon=True).start()
        gu.Chrome.launch = launch
        self.addCleanup(setattr, gu.Chrome, "launch", real)

    def saved(self):
        """Waits for Chrome's own save of its cookies (every 30 s): Cmd+Q saves them, the signal that ends it here
        doesn't."""
        cookies, end = os.path.join(self.home, "chrome", "Default", "Cookies"), time.time() + 60
        while time.time() < end:
            with contextlib.suppress(sqlite3.Error), contextlib.closing(
                    sqlite3.connect("file:%s?mode=ro" % cookies, uri=True)) as db:
                if db.execute("select 1 from cookies where name = 'session'").fetchall():
                    return
            time.sleep(0.5)

    def run_it(self, *argv):
        site = gu.Site(base=self.garmin.base, sign_in_s=self.patience, page_s=4, upload_s=20, submit_s=6, settle_s=0.15,
                       cookies_s=0.8)
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            code = gu.main(list(argv), site=site, home=self.home, root=self.root, chrome_args=["--headless=new"])
        self.out = out.getvalue()
        self.assertNotIn("SECRET", self.out)
        self.assertEqual(self.garmin.sign_in_with_port, 0, "the script's Chrome went to the sign-in")
        return code

    def listing(self, app="aura"):
        return self.listings[self.entries[app]["store"]]

    def path(self, app="aura", more=""):
        return "/api/ciq-developerservices/developers/%s/apps/%s%s" % (gu.Site.developer, self.entries[app]["store"], more)

    def shots(self):
        return [f for _, _, files in os.walk(os.path.join(self.home, "runs")) for f in files]

    def stops(self, why, *argv, sent=()):
        self.assertEqual(self.run_it(*(argv or ("aura",))), 1, self.out if hasattr(self, "out") else "")
        self.assertIn(why, self.out)
        self.assertEqual(self.garmin.requests, list(sent), self.out)
        self.assertTrue(any("stopped" in f for f in self.shots()), self.out)

    def test_upload_of_all_three(self):
        self.garmin.signed_in = False  # signs in on the way
        os.unlink(self.iq("app"))
        fake_iq(self.iq("app"), self.entries["app"]["id"], "1.2.0", KEY, filler=24_000_000)  # the watch app's size
        self.assertEqual(self.run_it("aura", "garmin-app", "garmin-field"), 0, self.out)
        validate = "POST /api/ciq-developerservices/iqFiles/validate"
        self.assertEqual(self.garmin.requests, [r for a in ("aura", "app", "field") for r in (
            validate, "POST " + self.path(a, "/version"), "PUT " + self.path(a))])
        self.assertGreater(self.garmin.bytes, 24_000_000)  # it arrived whole
        for a in ("aura", "app", "field"):
            self.assertEqual((self.listing(a)["latest"], self.listing(a)["notes"]),
                             ("1.2.0", {"en": "- Pump: shows it.", "es": "- Bomba: la muestra."}))
        self.assertIn("done: Sukrara Aura 1.2.0 is on the listing, Version update pending", self.out)
        self.assertEqual(stat.S_IMODE(os.stat(os.path.join(self.home, "chrome")).st_mode), 0o700)
        # again: nothing to do, nothing sent
        self.garmin.requests.clear()
        self.assertEqual(self.run_it("aura"), 0, self.out)
        self.assertIn("already there: 1.2.0", self.out)
        self.assertEqual(self.garmin.requests, [])

    def test_dry_run_sends_nothing(self):
        self.assertEqual(self.run_it("aura", "garmin-field", "--dry-run"), 0, self.out)
        self.assertEqual(self.garmin.requests, [])
        self.assertEqual(self.listing()["latest"], "1.1.0")
        self.assertIn("not pressed: Upload and publish", self.out)
        self.assertIn("not pressed: Submit", self.out)
        self.assertEqual(len([f for f in self.shots() if "step" in f]), 6)

    def test_dry_run_goes_on_past_an_old_version(self):
        self.listing().update(latest="1.2.0", pending=True)
        self.assertEqual(self.run_it("aura", "--dry-run"), 1)
        self.assertIn("WOULD STOP: 1.2.0 isn't newer than the listing's 1.2.0", self.out)
        self.assertIn("WOULD STOP: a version is still in review", self.out)
        self.assertIn("not pressed: Submit", self.out)
        self.assertEqual(self.garmin.requests, [])

    def test_a_version_that_isnt_newer(self):
        self.listing()["latest"] = "1.3.0"
        self.stops("1.2.0 isn't newer than the listing's 1.3.0")
        self.listing()["latest"] = "1.2.0"
        self.stops("send ours with --finish")

    def test_a_version_in_review(self):
        self.listing()["pending"] = True
        self.stops("still in review")

    def test_a_page_that_changed(self):
        for change, why in [({"button1": "Upload"}, "the form's button says 'Upload', not 'Upload and publish'"),
                            ({"title": "Another app"}, "the form is for 'Update app Another app'"),
                            ({"latest": "soon"}, "doesn't say the listing's latest version"),
                            ({"page": "dashboard"}, "step 1 (App Version)")]:
            with self.subTest(change):
                self.garmin.change = change
                self.stops(why)
                self.assertIn("Nothing was published.", self.out)

    def test_step_2_that_changed(self):
        sent = ["POST /api/ciq-developerservices/iqFiles/validate", "POST " + self.path(more="/version")]
        for change, why in [({"button2": "Save"}, "the form's button says 'Save', not 'Submit'"),
                            ({"langs": ["en", "es", "fr"]}, "the listing has the languages"),
                            ({"mangle": True}, "something besides What's New changed on the form"),
                            ({"signature": "Signature check failed."}, "doesn't say 'Signature: Verified'")]:
            with self.subTest(change):
                self.listing()["latest"] = "1.1.0"
                self.garmin.requests.clear()
                self.garmin.change = change
                self.stops(why, sent=sent)
                self.assertIn("garmin-upload.py aura --finish", self.out)
        # what it says then works
        self.garmin.change = {}
        self.garmin.requests.clear()
        self.assertEqual(self.run_it("aura", "--finish"), 0, self.out)
        self.assertEqual(self.garmin.requests, ["PUT " + self.path()])

    def test_finish_only_for_the_version_there(self):
        self.stops("--finish is for a version whose file is in: the listing has 1.1.0", "aura", "--finish")

    def test_garmin_refuses_the_file(self):
        self.garmin.reject = "Signature check has failed."
        self.stops("Garmin refused the file: Signature check has failed.",
                   sent=["POST /api/ciq-developerservices/iqFiles/validate"])
        self.assertIn("Nothing was published.", self.out)

    def test_garmin_refuses_the_submission(self):
        self.garmin.fail_submit = True
        self.listing()["latest"] = "1.2.0"
        self.stops("We found one or more errors", "aura", "--finish", sent=["PUT " + self.path()])
        self.assertIn("What's New was sent: look at", self.out)

    def test_a_request_for_another_listing_never_leaves(self):
        self.garmin.change = {"wrongApp": self.entries["field"]["store"]}
        self.stops("refused, it never reached Garmin")
        self.garmin.change = {"onLoad": ["DELETE", self.path("field")]}
        self.stops("DELETE " + self.path("field"))
        self.garmin.change = {"submitMethod": "DELETE"}
        self.listing()["latest"] = "1.2.0"
        self.stops("refused, it never reached Garmin", "aura", "--finish")

    def test_a_notice_is_the_persons(self):
        self.garmin.change = {"notice": True}
        self.assertEqual(self.run_it("aura", "--dry-run"), 0, self.out)
        self.assertIn("ANSWER GARMIN'S NOTICE, in the Chrome window", self.out)

    def test_the_cookie_window_is_the_persons(self):
        self.garmin.cookies = True
        self.assertEqual(self.run_it("aura"), 0, self.out)
        self.assertIn("ANSWER GARMIN'S COOKIE WINDOW, in the Chrome window", self.out)
        self.assertNotIn("POST /script-chose", self.garmin.requests)

    def test_signs_in_without_the_port_then_stays_signed_in(self):
        self.garmin.signed_in = False
        self.assertEqual(self.run_it("aura", "--dry-run"), 0, self.out)
        self.assertIn("SIGN IN TO GARMIN", self.out)
        self.assertEqual(self.launches, ["script", "person", "script"])
        self.launches.clear()  # the next run finds the sign-in
        self.assertEqual(self.run_it("aura", "--dry-run"), 0, self.out)
        self.assertNotIn("SIGN IN TO GARMIN", self.out)
        self.assertEqual(self.launches, ["script"])

    def test_garmin_doesnt_keep_the_sign_in_for_the_script(self):
        self.garmin.signed_in = self.garmin.keeps = False
        self.assertEqual(self.run_it("aura"), 1)
        self.assertIn("Garmin doesn't keep it for a browser a script is connected to", self.out)
        self.assertEqual((self.launches, self.garmin.requests), (["script", "person", "script"], []))

    def test_a_security_check_stops_it(self):
        self.garmin.check = True
        self.assertEqual(self.run_it("aura"), 1)
        self.assertIn("with a security check", self.out)
        self.assertEqual((self.launches, self.garmin.requests), (["script"], []))

    def test_another_account(self):
        self.garmin.user = "11111111-2222-3333-4444-555555555555"
        self.assertEqual(self.run_it("aura"), 1)
        self.assertIn("WRONG GARMIN ACCOUNT", self.out)
        self.assertIn("not signed in: the account in the window doesn't own", self.out)
        self.assertNotIn("SIGN IN TO GARMIN", self.out)
        self.assertEqual(self.garmin.requests, [])

    def test_the_public_view_is_not_signed_in(self):
        def signs_out(up, finish):  # after the sign-in was seen, before the app's page
            self.garmin.signed_in = False
            return go(up, finish)
        go = gu.Uploader.go
        gu.Uploader.go = signs_out
        self.addCleanup(setattr, gu.Uploader, "go", go)
        self.stops("the app's page: not signed in to Garmin", "aura", "--dry-run")
        self.assertNotIn("not there after", self.out)

    def test_nobody_signs_in(self):
        self.garmin.signed_in = self.garmin.signs_in = False
        self.patience = 6
        for self.quits, why in ((True, "nobody is signed in"), (False, "that Chrome was still open after")):
            with self.subTest(why):
                self.assertEqual(self.run_it("aura"), 1)
                self.assertIn("SIGN IN TO GARMIN", self.out)
                self.assertIn(why, self.out)
                self.assertEqual((self.garmin.requests, self.shots()), ([], []))  # a sign-in page is never pictured


if __name__ == "__main__":
    unittest.main()
