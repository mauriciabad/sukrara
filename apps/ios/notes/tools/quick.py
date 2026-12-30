#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""quick.sh's work: see there. Two of GitHub's Macs at most, one for tests and one for pictures, stay up and take questions one after another (tools/ci/iphone-quick/worker.py on the
branch ios-quick says how a question and its answer travel). This side asks, sees that enough Macs are up, waits, and fetches the answer.
State in quick/: asked.json (whose questions are open), refs.txt and macs.json (what GitHub last said, looked up once for everybody)."""
import contextlib, fcntl, json, os, re, shutil, signal, subprocess, sys, time, uuid

HOME = os.path.dirname(os.path.realpath(__file__))
PLACE = os.path.join(HOME, "quick")
REPO = "~/Projects/sukrara"
SLUG = "mauriciabad/sukrara"
WORKFLOW = "468743642"
WAVE = "ios-wave"  # all packages together: always first
NOTHING = "4b825dc642cb6eb9a060e54bf8d69288fbee4904"


def sh(*a, timeout=120, say=None):
    try:
        return subprocess.run(a, capture_output=True, text=True, timeout=timeout, cwd=REPO, input=say)
    except subprocess.TimeoutExpired:
        return subprocess.CompletedProcess(a, 124, "", "no answer in %d s" % timeout)


def sure(*a, **k):
    for n in range(4):
        r = sh(*a, **k)
        if r.returncode == 0:
            return r.stdout
        time.sleep(4 * (n + 1))
    stop(4, "%s: %s" % (" ".join(a[:3]), r.stderr.strip()[:300]))


def stop(code, words):
    print(words)
    sys.exit(code)


@contextlib.contextmanager
def kept(name, empty):
    """What the file holds, changed by one at a time."""
    path = os.path.join(PLACE, name)
    with open(path + ".lock", "w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        try:
            with open(path) as f:
                x = json.load(f)
        except (OSError, ValueError):
            x = empty
        yield x
        with open(path + ".new", "w") as f:
            json.dump(x, f, indent=1)
        os.replace(path + ".new", path)


def gh(*a, cost=1, timeout=120):
    """GitHub's API gives the owner's account 5,000 questions an hour for every session together: all of ours go through here, are counted,
    and stop until the hour is over once it says no. Everything else is asked of git, which isn't counted."""
    with kept("asked-github.json", {"times": [], "until": 0}) as x:
        now = time.time()
        if now < x["until"]:
            return subprocess.CompletedProcess(a, 1, "", "GitHub's hour is used up until " + time.strftime("%H:%M", time.localtime(x["until"])))
        x["times"] = [t for t in x["times"] if t > now - 3600] + [now] * cost
    r = sh("gh", *a, timeout=timeout)
    if r.returncode and re.search(r"rate limit|HTTP 403|HTTP 429", r.stderr + r.stdout):
        reset = sh("gh", "api", "rate_limit", "--jq", ".resources.core|select(.remaining<50)|.reset").stdout.strip()  # this one is free
        with kept("asked-github.json", {"times": [], "until": 0}) as x:
            x["until"] = int(reset) + 5 if reset.isdigit() else time.time() + 120
    return r


def lives(pid):
    try:
        os.kill(pid, 0)
        return True
    except OSError:
        return False


def refs():
    """The open questions, those a Mac is at, the answers; none older than 6 s, one look for everybody."""
    with kept("refs.json", {"at": 0, "refs": {}}) as x:
        if time.time() - x["at"] > 6:
            r = sh("git", "ls-remote", "origin", "refs/quick/*", "refs/heads/ios-*", timeout=60)
            if r.returncode == 0:
                x["at"], x["refs"] = time.time(), {n.replace("refs/quick/", ""): s for s, n in (l.split("\t") for l in r.stdout.splitlines())}
        return x["refs"]


def drop(names):
    if names:
        sh("git", "push", "-q", "origin", *[":refs/quick/" + n for n in names])


def macs(there):
    """Enough Macs up? Looked at once a minute by whoever comes first. The runs that are up."""
    with kept("macs.json", {"at": 0, "up": {}}) as x:
        if time.time() - x.get("tried", 0) < 60:
            return x["up"], x["at"]
        x["tried"] = time.time()
        r = gh("api", "repos/%s/actions/workflows/%s/runs?per_page=15" % (SLUG, WORKFLOW))
        try:
            runs = json.loads(r.stdout)["workflow_runs"]
        except (ValueError, KeyError):
            return x["up"], x["at"]
        ended = {str(w["id"]) for w in runs if w["status"] == "completed"}
        drop([n for n in there if n.startswith("log/") and n[4:] in ended])
        up = {str(w["id"]): w["display_title"].split()[-1].replace("1", "pictures") for w in runs if w["status"] != "completed"}
        for what in ("tests", "pictures"):  # one Mac each, never more
            if what not in up.values() and any(n.startswith("ask/") and n.endswith(what) for n in there):
                r = gh("workflow", "run", WORKFLOW, "-R", SLUG, "--ref", "ios-quick", "-f", "place=" + what)
                m = re.search(r"/runs/(\d+)", r.stdout + r.stderr)
                if m:
                    up[m.group(1)] = what
        x["at"], x["up"] = time.time(), up
        return up, x["at"]


def joined(commit, wave, seen={}):
    if (commit, wave) not in seen:
        if sh("git", "cat-file", "-e", wave).returncode:
            sh("git", "fetch", "-q", "origin", WAVE)
        seen[commit, wave] = sh("git", "merge-base", "--is-ancestor", commit, wave).returncode == 0
    return seen[commit, wave]


def near(commit):
    """The suites in the test files the branch changed."""
    base = sh("git", "merge-base", "origin/next", commit).stdout.strip()
    files = sh("git", "diff", "--name-only", "--diff-filter=d", base, commit, "--", "apps/ios/Tests", "apps/ios/Sensor/Tests").stdout.split()
    names = set()
    for f in files:
        if f.endswith(".swift"):
            text = sh("git", "show", "%s:%s" % (commit, f)).stdout
            if "@Test" in text or "XCTestCase" in text:
                names.update(re.findall(r"^\s*(?:@\w+(?:\([^)]*\))? )*(?:final )?(?:struct|class|enum|actor|extension) (\w+)", text, re.M))
    names = sorted(n for n in names if "Test" in n)
    return "(%s)/" % "|".join(names) if names else "none"


def cases(text):
    return {n.strip() for c in re.findall(r"\bcase ([\w,\s]+?)(?=\n\s*(?:case|\n|//|@))", text + "\n\n") for n in c.split(",")}


def known_pages(commit):
    """Every name `-page` opens, with the file it comes from: the cases of DebugPage, and what the packages add through the frame (Places)."""
    pages = {n: "App/Debug/DebugPage.swift" for n in cases(sh("git", "show", commit + ":apps/ios/App/Debug/DebugPage.swift").stdout.split("static var atLaunch")[0])}
    for f in sh("git", "ls-tree", "-r", "--name-only", commit, "apps/ios/App/Places/").stdout.split():
        text = "\n".join(x for x in sh("git", "show", commit + ":" + f).stdout.splitlines() if not x.strip().startswith("//"))
        names = re.findall(r'SettingsRow\(\s*"(\w+)"', text)
        names += re.findall(r'^\s*\[?"(\w+)" ?:', text.partition("func pictures")[2], re.M)
        pages.update({n: f for n in names})
    return pages


def right_pages(commit, pages):
    known = set(known_pages(commit)) | {"home", "build"}
    scenes = cases(sh("git", "show", commit + ":apps/ios/App/Debug/DebugScene.swift").stdout.split("var id")[0])
    for p in pages:
        parts = p.partition("?")[0].split(":")
        if len(parts) > 1 and set(parts[-1].split(",")) <= {"light", "dark", "es", "ax"}:
            parts.pop()
        if parts[-1] not in known:
            print("(is there a page %s? Found: %s)" % (parts[-1], " ".join(sorted(known))))
        if len(parts) > 1 and parts[0] not in scenes:
            print("(is there a scene %s? Found: %s)" % (parts[0], " ".join(sorted(scenes))))


def main():
    a = sys.argv[1:]
    if not a or a[0] in ("-h", "--help"):
        stop(2, "".join(x[2:] for x in open(os.path.join(HOME, "quick.sh")).readlines()[1:9]))
    branch, filt, pages = a[0], (a[1] if len(a) > 1 else "near") or "near", a[2:]
    os.makedirs(PLACE, exist_ok=True)
    there = sure("git", "ls-remote", "origin", "refs/heads/" + branch).split()
    if not there:
        stop(2, "origin has no branch %s: push first" % branch)
    fixed = os.environ.get("COMMIT")  # this one, whatever is pushed meanwhile (wave.py: the newest that compiled)
    commit, mine = fixed or there[0], sh("git", "rev-parse", "-q", "--verify", "refs/heads/" + branch).stdout.strip()
    if mine and mine != commit and branch != WAVE:  # JOIN's copy may be ahead of what it has pushed
        stop(2, "%s here is %s, on origin %s: push (or pull) first" % (branch, mine[:9], commit[:9]))
    if sh("git", "cat-file", "-e", commit).returncode:
        sure("git", "fetch", "-q", "origin", branch)
    if [p for p in pages if p != "build"]:
        right_pages(commit, pages)
        pages = [p for p in pages if p != "build"]
    kotlin, jobs, said = bool(os.environ.get("KOTLIN")), {}, []
    if filt != "-":
        if filt == "near":
            filt = near(commit)
            said.append("tests: " + filt)
        engine = kotlin
        for f in sh("git", "ls-tree", "-r", "--name-only", commit, "apps/ios/Tests/PhoneSharingTests").stdout.split():
            suites = " ".join(re.findall(r"(?:struct|class|enum) (\w+)", sh("git", "show", commit + ":" + f).stdout)) + " PhoneSharingTests"
            engine |= filt not in ("none", "all") and bool(re.search(filt.replace("/", ""), suites))
        jobs["tests"] = {"filter": filt, "kotlin": engine}
    if pages:
        jobs["pictures"] = {"pages": " ".join(pages), "kotlin": kotlin}
    if not jobs:
        stop(2, "nothing asked: no tests (-) and no page")
    while branch == WAVE and "pictures" in jobs and os.path.exists(os.path.join(PLACE, "PICTURES-STOP")):
        time.sleep(20)  # PAGES takes the pictures on this Mac: nothing is asked of GitHub until the file is gone

    key = branch + (":" + os.environ["LANE"] if os.environ.get("LANE") else "")  # wave.py asks for tests and for pictures apart
    me, to = uuid.uuid4().hex[:8], os.path.join(PLACE, re.sub(r"[/:]", "_", key))
    with kept("asked.json", {}) as asked:  # this call takes the place of an older one of the branch
        old = asked.get(key, {}).get("id")
        asked[key] = {"id": me, "pid": os.getpid()}
    if old:
        drop([n for n in refs() if old in n])
    shutil.rmtree(to, ignore_errors=True)
    os.makedirs(to)
    began, failed = time.time(), False
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(5))  # its agent gave up: the Mac is free for the others
    try:
        for what, j in jobs.items():
            ask(branch, commit, me, what, j)
        while jobs:
            time.sleep(6)
            with kept("asked.json", {}) as asked:
                if asked.get(key, {}).get("id") != me:
                    stop(3, "replaced by a newer call for " + branch)
                gone = [b for b, x in asked.items() if not lives(x["pid"])]
                left = [asked.pop(b)["id"] for b in gone]
            now = refs()
            drop([n for n in now if any(i in n for i in left)])
            up, seen = macs(now)
            if branch != WAVE and now.get("refs/heads/" + WAVE) and not any(n.startswith(("at/", "answer/")) and me in n for n in now) and joined(commit, now["refs/heads/" + WAVE]):
                stop(3, "%s is in %s now, which is looked at instead: packages/<P>-compile.txt, <P>-tests.txt, <P>-pictures.txt" % (branch, WAVE))
            head = now.get("refs/heads/" + branch, commit)
            if head != commit and not fixed and not any(n.startswith(("at/", "answer/")) and me in n for n in now):
                commit = head  # pushed again before a Mac took it: the newer one is looked at, in the same place in the line
                said.append("(pushed again while it waited: %s is what was looked at)" % commit[:9])
                for what, j in jobs.items():
                    drop([n for n in now if n.startswith("ask/") and n.endswith(me + "-" + what)])
                    ask(branch, commit, me, what, j)
                continue
            for what in list(jobs):
                j, name = jobs[what], me + "-" + what
                if "answer/" + name in now:
                    good, words = answer(name, what, to)
                    del jobs[what]
                    failed |= not good
                    if what == "tests" and "FAIL doesn't compile" in words and jobs:
                        print("(no pictures: it wouldn't compile either)")
                        drop([n for n in now if me in n and not n.startswith("answer/")])
                        jobs.clear()
                        break
                    continue
                mac = [n for n in now if n.startswith("at/") and n.endswith(name)]
                lost = mac and seen > j["asked"] and mac[0].split("/")[1].split("-")[0] not in up
                if lost or (not mac and not any(n.endswith(name) for n in now) and time.time() - j["asked"] > 40):
                    if j.setdefault("again", 0) == 4:
                        print("%s: GitHub's Mac went away five times" % what.upper())
                        del jobs[what]
                        failed = True
                        continue
                    drop(mac)
                    ask(branch, commit, me, what, j)
                    j["again"] += 1
            if time.time() - began > 5400:
                stop(4, "no answer after 90 minutes")
    finally:
        with kept("asked.json", {}) as asked:
            if asked.get(key, {}).get("id") == me:
                del asked[key]
        if jobs:
            with kept("refs.json", {"at": 0, "refs": {}}) as x:
                x["at"] = 0
            drop([n for n in refs() if me in n])
    print("\n".join(said + ["%s %s, %.0f min in all; logs and pictures in %s" % (branch, commit[:9], (time.time() - began) / 60, to)]))
    sys.exit(1 if failed else 0)


def ask(branch, commit, me, what, j):
    facts = {"branch": branch, "commit": commit, "what": what, **{k: v for k, v in j.items() if k in ("filter", "pages", "kotlin")}}
    question = sure("git", "commit-tree", NOTHING, say="🤖 " + json.dumps(facts)).strip()
    sure("git", "push", "-q", "origin", "%s:refs/quick/ask/%d-%s-%s" % (question, j.setdefault("since", 1 if branch == WAVE else time.time()), me, what))
    j["asked"] = time.time()


def answer(name, what, to):
    ref = "refs/quick/answer/" + name
    sure("git", "fetch", "-q", "--no-write-fetch-head", "origin", ref + ":refs/quick/" + name)
    text = sure("git", "log", "-1", "--format=%B", "refs/quick/" + name)
    sh("git", "update-ref", "-d", "refs/quick/" + name)
    facts, folder = json.loads(text[text.index("{"):]), os.path.join(to, what)
    for n in range(70):  # the pictures and logs are an artifact, which only the API gives: until the hour is over if it must be
        shutil.rmtree(folder, ignore_errors=True)
        r = gh("run", "download", facts["run"], "-R", SLUG, "-n", name, "-D", folder, cost=3, timeout=300)
        if r.returncode == 0 or n > 3 and "used up" not in r.stderr:
            break
        time.sleep(60 if "used up" in r.stderr else 5)
    drop(["answer/" + name])
    words = re.sub(r"^(\S+\.png)", folder + r"/\1", facts["words"].strip(), flags=re.M)
    print("%s: %s%s" % (what.upper(), words, "" if r.returncode == 0 else "\n(its files didn't come: %s)" % r.stderr.strip()[:200]))
    return words.startswith("PASS"), words


if __name__ == "__main__":
    main()
