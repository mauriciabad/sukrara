#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""worker.py: a Mac that stays up and answers questions about the iPhone app, one after another, with everything still compiled from the
one before. .github/workflows/iphone-quick.yml starts it; quick.sh (outside the repository) asks. Nothing of it touches a branch.

A question is refs/quick/ask/<time>-<id>-<what>, a commit without files whose message holds JSON {branch, commit, what: tests|pictures,
filter, pages, kotlin}. The Mac that takes it moves it to refs/quick/at/<run>-<id>-<what> in one step, so two never take the same; when
that one disappears the question was withdrawn and the work stops. The answer is refs/quick/answer/<id>-<what>, its message the words,
with the pictures and logs in the run's artifact <id>-<what>. Whoever asked deletes it.
The app's pictures are taken while the next question is already compiling."""
import base64
import json
import os
import re
import shutil
import signal
import subprocess
import sys
import threading
import time

HERE = os.path.dirname(os.path.realpath(__file__))
TOP = os.path.realpath(os.path.join(HERE, "../../.."))  # the checkout of the branch ios-quick
APP = os.environ["GITHUB_WORKSPACE"] + "/app"  # the checkout that is looked at
RUN = os.environ["GITHUB_RUN_ID"]
TEMP = os.environ["RUNNER_TEMP"]
NOTHING = "4b825dc642cb6eb9a060e54bf8d69288fbee4904"  # git's empty tree
IDLE, OLD = 12 * 60, 150 * 60
pushing = threading.Lock()
# GitHub's key, for git here alone: the branch's own build scripts never see it, nor does it stand in an address that an error could tell
SECRET = {k: os.environ.pop(k) for k in ("GH_TOKEN", "ACTIONS_RUNTIME_TOKEN", "ACTIONS_RESULTS_URL")}
SIGNED = {"GIT_CONFIG_COUNT": "1", "GIT_CONFIG_KEY_0": "http.https://github.com/.extraheader", "GIT_CONFIG_VALUE_0":
          "AUTHORIZATION: basic " + base64.b64encode(b"x-access-token:" + SECRET["GH_TOKEN"].encode()).decode()}


def run(args, timeout, say=None, env=None, cwd=None):
    """A program that can't keep us: when its time is over everything it started ends too (git's own helpers would hold the pipe for ever)."""
    p = subprocess.Popen(args, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, start_new_session=True,
                         env={**os.environ, **(env or {})}, cwd=cwd)
    try:
        out, err = p.communicate(say, timeout=timeout)
        return subprocess.CompletedProcess(args, p.returncode, out, err)
    except subprocess.TimeoutExpired:
        os.killpg(p.pid, signal.SIGKILL)
        return subprocess.CompletedProcess(args, 124, "", f"no answer in {timeout} s")


def git(*args, at=APP, check=True, say=None):
    for n in range(4):
        if args[0] in ("fetch", "checkout"):  # what a git that was ended left; only one thread fetches or checks out
            for lock in ("shallow.lock", "index.lock"):
                if os.path.exists(f"{at}/.git/{lock}"):
                    os.remove(f"{at}/.git/{lock}")
        r = run(["git", "-C", at, *args], 90, say=say, env=SIGNED)
        if r.returncode == 0 or not check:
            return r
        time.sleep(3 * (n + 1))
    raise RuntimeError(f"git {args[0]}: {r.stderr[:300]}")


def refs(which):
    r = git("ls-remote", "origin", which, check=False)
    return None if r.returncode else [x.split("\t")[::-1] for x in r.stdout.splitlines()]


doing = {}  # question → since when


def tell():
    """Every 45 s what this Mac is at, with the end of the log, to refs/quick/log/<run>: GitHub shows a run's log only when it has ended."""
    while True:
        lines = [time.strftime("%H:%M:%S UTC, ") + os.environ.get("TAKES", "") + (": idle" if not doing else "")]
        for q, since in list(doing.items()):
            lines.append(f"{q.what} of {q.facts['branch']} {q.facts['commit'][:9]}, {time.time() - since:.0f} s")
            for name in ("log.txt", "tests.txt", "shots.txt"):
                try:
                    with open(os.path.join(q.out, name), errors="replace") as f:
                        lines += [f"  {name}: {x.strip()[:160]}" for x in f.readlines()[-3:] if x.strip()]
                except OSError:
                    pass
        said = git("commit-tree", NOTHING, say="🤖 " + "\n".join(lines), check=False).stdout.strip()
        if said:
            with pushing:
                git("push", "-q", "-f", "origin", f"{said}:refs/quick/log/{RUN}", check=False)
        time.sleep(45)


class Question:
    def __init__(self, ref, sha):
        self.ref, self.sha, (self.asked, self.id, self.what) = ref, sha, ref.rsplit("/", 1)[1].split("-")
        self.at = f"refs/quick/at/{RUN}-{self.id}-{self.what}"
        self.out = os.path.join(TEMP, f"{self.id}-{self.what}")
        self.process, self.withdrawn, self.done = None, False, False

    def take(self):
        ref = self.ref
        if git("fetch", "-q", "--depth", "1", "origin", ref, check=False).returncode:
            return False  # another Mac has it
        with pushing:
            r = git("push", "-q", "--atomic", f"--force-with-lease={ref}:{self.sha}", "origin", f":{ref}", f"{self.sha}:{self.at}", check=False)
        if r.returncode:
            print("not taken:", ref, r.stderr.strip()[:300], flush=True)
            return False
        words = git("log", "-1", "--format=%B", self.sha).stdout
        self.facts = json.loads(words[words.index("{"):])
        doing[self] = time.time()
        threading.Thread(target=self.watch, daemon=True).start()
        return True

    def watch(self):
        while not self.done:
            time.sleep(10)
            if refs(self.at) == [] and not self.done:
                self.withdrawn = True
                if self.process and self.process.poll() is None:
                    os.killpg(self.process.pid, signal.SIGTERM)
                return

    def run(self, script, *args, **env):
        """Whether it went well; its words are in result.txt."""
        if self.withdrawn:
            return False
        self.process = subprocess.Popen([os.path.join(HERE, script), self.out, *args], cwd=APP, env={**os.environ, **env}, start_new_session=True)
        try:
            return self.process.wait(timeout=20 * 60) == 0
        except subprocess.TimeoutExpired:
            os.killpg(self.process.pid, signal.SIGKILL)
            with open(self.out + "/result.txt", "a") as f:
                f.write("FAIL stopped after 20 minutes; how far it came is in the log\n")
            return False

    def answer(self):
        self.done = True
        doing.pop(self, None)
        if not self.withdrawn:
            try:
                with open(self.out + "/result.txt", errors="replace") as f:
                    words = f.read()
            except OSError:
                words = "FAIL without a word; look at the log of run " + RUN
            files = [os.path.join(d, n) for d, _, ns in os.walk(self.out) for n in ns]
            if files:
                u = run(["node", TEMP + "/up/up.mjs", f"{self.id}-{self.what}", self.out, *files], 240, env=SECRET)
                if u.returncode:
                    words += "\n(its files weren't kept: %s)" % u.stderr[-300:]
            answer = git("commit-tree", NOTHING, say="🤖 " + json.dumps({"run": RUN, "words": words[:20000], "commit": self.facts["commit"]})).stdout.strip()
            with pushing:
                git("push", "-q", "origin", f"{answer}:refs/quick/answer/{self.id}-{self.what}", check=False)
        with pushing:
            git("push", "-q", "origin", ":" + self.at, check=False)
        shutil.rmtree(self.out, ignore_errors=True)
        print(time.strftime("%H:%M:%S"), self.id, self.what, "withdrawn" if self.withdrawn else "answered", flush=True)


def shoot(q):
    q.run("pictures.sh", "shoot", PAGES=q.facts["pages"])
    q.answer()


def work(q, shooting):
    """The thread that still takes pictures afterwards, if there is one."""
    os.makedirs(q.out)
    print(time.strftime("%H:%M:%S"), q.id, json.dumps(q.facts), f"waited {time.time() - int(q.asked):.0f} s", flush=True)
    f = q.facts
    git("fetch", "-q", "--depth", "1", "origin", f["commit"])
    git("checkout", "-q", "-f", "--detach", f["commit"])
    git("clean", "-fdq")
    subprocess.run([sys.executable, HERE + "/same-times.py"], cwd=APP, check=True)
    kotlin = "1" if f.get("kotlin") else ""
    if f["what"] == "tests":
        q.run("tests.sh", FILTER=f["filter"], KOTLIN=kotlin)
    else:
        if shooting:
            shooting.join()  # the app it takes pictures of is copied, but there is one simulator
        if q.run("pictures.sh", "build", PAGES=f["pages"], KOTLIN=kotlin) and f["pages"] != "build":
            thread = threading.Thread(target=shoot, args=(q,))
            thread.start()
            return thread
    q.answer()
    return shooting


def newer(started):
    """What this program was is replaced by what the branch ios-quick has now."""
    if git("fetch", "-q", "--depth", "1", "origin", "ios-quick", at=TOP, check=False).returncode:
        return
    if git("diff", "--quiet", "HEAD", "FETCH_HEAD", "--", "tools/ci/iphone-quick", at=TOP, check=False).returncode == 1:
        git("checkout", "-q", "-f", "--detach", "FETCH_HEAD", at=TOP)
        print("newer scripts", flush=True)
        os.environ.update(SECRET)
        os.execv(sys.executable, [sys.executable, __file__, str(started)])


def main():
    started = float(sys.argv[1]) if len(sys.argv) > 1 else time.time()
    if not os.path.isdir(APP):
        subprocess.run(["git", "init", "-q", APP], check=True)
        git("remote", "add", "origin", "https://github.com/" + os.environ["GITHUB_REPOSITORY"])
    git("config", "user.name", "ios-quick")
    git("config", "user.email", "ios-quick@localhost")
    last, looked, shooting, seen = time.time(), time.time(), None, {}
    mine = os.environ.get("TAKES", "tests")
    threading.Thread(target=tell, daemon=True).start()
    while True:
        if time.time() - looked > 60 and not (shooting and shooting.is_alive()):
            newer(started)
            looked = time.time()
        asks = [Question(ref, sha) for ref, sha in sorted(refs("refs/quick/ask/*") or [])]
        for q in asks:
            seen.setdefault(q.id + q.what, time.time())
        # its own kind first; the other kind when nobody has come for it: it may have to compile everything, but it stands idle
        for q in [q for q in asks if q.what in mine] + [q for q in asks if q.what not in mine and time.time() - seen[q.id + q.what] > 25]:
            if q.take():
                try:
                    shooting = work(q, shooting)
                except Exception as e:  # the next question isn't to blame
                    print("!!", repr(e), flush=True)
                    os.makedirs(q.out, exist_ok=True)
                    with open(q.out + "/result.txt", "a") as f:
                        f.write(f"FAIL the Mac couldn't do it: {e!r}\n")
                    q.answer()
                last = time.time()
                break
        else:
            if time.time() - last > IDLE and not (shooting and shooting.is_alive()):
                return print("nobody asks: this Mac is free for others")
            time.sleep(4)
        if time.time() - started > OLD:
            if shooting:
                shooting.join()
            return print("old enough: a fresh one takes the next question")


try:
    main()
finally:
    git("push", "-q", "origin", f":refs/quick/log/{RUN}", check=False)
