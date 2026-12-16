#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Removes the Actions caches nothing will restore again (checks.yml's `caches` job; .github/actions/gradle makes them).

Every run of an Android job restores the newest cache of its kind, so of `android-downloads-…` and of each
job's `android-build-<job>-…` a branch needs only its newest. A deleted branch's caches, of any kind, can't be read by
anyone. One read in the last 10 minutes stays until the next run: a job may be downloading it.

    tools/ci/caches.py [--dry-run]      reads GITHUB_REPOSITORY; needs a token with actions: write
Tests: python3 tools/ci/test_caches.py (CI's rules job).
"""
import json
import os
import re
import subprocess
import sys
from datetime import datetime, timedelta, timezone

KIND = re.compile(r"android-(?:downloads|build-[a-z]+)-")
IN_USE = timedelta(minutes=10)


def when(text):
    """GitHub's time, whatever its fraction's length (7 digits; older Pythons read 3 or 6)."""
    return datetime.strptime(text[:19], "%Y-%m-%dT%H:%M:%S").replace(tzinfo=timezone.utc)


def superseded(caches, branches, now):
    """The caches to remove: not the newest of their kind on their branch, or of a branch that is gone."""
    out, seen = [], set()
    for c in sorted(caches, key=lambda c: c["created_at"], reverse=True):
        ref, kind = c["ref"], KIND.match(c["key"])
        gone = ref.startswith("refs/heads/") and ref[len("refs/heads/"):] not in branches
        older = bool(kind) and (ref, kind.group()) in seen
        if kind:
            seen.add((ref, kind.group()))
        if (gone or older) and now - when(c["last_accessed_at"]) > IN_USE:
            out.append(c)
    return out


def gh(*args):
    return subprocess.run(["gh", "api"] + list(args), capture_output=True, text=True, check=True).stdout


def rows(path, jq):
    return [json.loads(line) for line in gh("--paginate", path, "--jq", jq).splitlines() if line]


def main():
    repo = "repos/" + os.environ["GITHUB_REPOSITORY"]
    caches = rows(repo + "/actions/caches?per_page=100", ".actions_caches[]")
    # after the caches: a branch pushed in between is listed, its cache isn't yet
    branches = set(rows(repo + "/branches?per_page=100", ".[].name | tojson"))
    if not branches:
        sys.exit("no branches listed: nothing removed")
    out = superseded(caches, branches, datetime.now(timezone.utc))
    for c in out:
        print("remove %5d MB  %s  %s" % (c["size_in_bytes"] // 10**6, c["ref"], c["key"]))
        if "--dry-run" not in sys.argv[1:]:
            # another run's `caches` job may have removed it first
            subprocess.run(["gh", "api", "-X", "DELETE", "%s/actions/caches/%d" % (repo, c["id"])],
                           capture_output=True, check=False)
    left = sum(c["size_in_bytes"] for c in caches) - sum(c["size_in_bytes"] for c in out)
    print("%d of %d caches removed, %.1f GB in use" % (len(out), len(caches), left / 1e9))


if __name__ == "__main__":
    main()
