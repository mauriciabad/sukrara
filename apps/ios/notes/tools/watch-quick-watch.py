#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""quick-watch.py <page …| build | embedded | alone | graph> : the job `watch` of ios-quick.yml on the branch ios-watch-2 (tools/ci/ios-quick/watch.sh), one
run at a time: one Mac of GitHub's beside quick.py's two. Waits, then says the result; files in quick/ios-watch-2_watch/."""
import json, os, re, shutil, subprocess, sys, time, uuid
SLUG, BRANCH, WORKFLOW = "mauriciabad/sukrara", os.environ.get("WATCH_BRANCH", "ios-watch-2"), "ios-quick.yml"
TO = os.path.expanduser("~/sukrara-backups/ios-foundation/quick/%s_watch" % BRANCH)
def sh(*a): return subprocess.run(a, capture_output=True, text=True, timeout=300, cwd="~/Projects/sukrara")
commit = sh("git", "ls-remote", "origin", "refs/heads/" + BRANCH).stdout.split()[0]
if BRANCH == "ios-watch-2" and sh("git", "rev-parse", BRANCH).stdout.strip() != commit: sys.exit("push first")
me = uuid.uuid4().hex[:8]
r = sh("gh", "workflow", "run", WORKFLOW, "-R", SLUG, "--ref", BRANCH, "-f", "branch=" + BRANCH, "-f", "commit=" + commit, "-f", "what=watch", "-f", "id=" + me,
       "-f", "keep=true", "-f", "pages=" + " ".join(sys.argv[1:]))
if r.returncode: sys.exit("GitHub didn't start it: " + r.stderr[:400])
run, began = None, time.time()
while time.time() - began < 9000:
    time.sleep(15)
    if not run:
        for x in json.loads(sh("gh", "run", "list", "-R", SLUG, "--branch", BRANCH, "--event", "workflow_dispatch", "-L", "10", "--json", "databaseId,displayTitle").stdout or "[]"):
            if me in x["displayTitle"]: run = str(x["databaseId"])
        continue
    try: state = json.loads(sh("gh", "api", "repos/%s/actions/runs/%s" % (SLUG, run)).stdout)
    except ValueError: continue
    if state["status"] == "completed": break
else: sys.exit("no answer after 150 minutes, run %s" % run)
shutil.rmtree(TO, ignore_errors=True)
for n in range(4):
    if sh("gh", "run", "download", run, "-R", SLUG, "-n", "watch", "-D", TO).returncode == 0: break
    time.sleep(5)
result = os.path.join(TO, "result.txt")
print(open(result, errors="replace").read().strip() if os.path.exists(result) else "no result: https://github.com/%s/actions/runs/%s (%s)" % (SLUG, run, state["conclusion"]))
print("%s, %d min in all; %s" % (commit[:9], (time.time() - began) / 60, TO))
sys.exit(0 if state["conclusion"] == "success" else 1)
