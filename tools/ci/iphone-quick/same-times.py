#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""same-times.py: every file of the checkout gets a time that comes from what is in it, so that compiled code kept from another run knows
which files are the same (a checkout's files are all from now, and everything would be compiled again). The build engine is told not to
look at which disk they are on either."""
import os
import subprocess

EPOCH = 1_600_000_000  # long before what was compiled
for line in subprocess.run(["git", "ls-files", "-s", "-z"], capture_output=True, text=True, check=True).stdout.split("\0"):
    if line:
        facts, path = line.split("\t", 1)
        t = EPOCH + int(facts.split()[1][:7], 16) % 100_000_000
        os.utime(path, (t, t), follow_symlinks=False)
for domain in ("com.apple.dt.XCBuild", "org.swift.swift-build"):
    subprocess.run(["defaults", "write", domain, "IgnoreFileSystemDeviceInodeChanges", "-bool", "YES"], check=True)
