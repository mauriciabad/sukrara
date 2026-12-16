#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Tests of tools/ci/caches.py (which Actions caches are superseded). No network."""
import os
import sys
import unittest
from datetime import datetime, timezone

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import caches  # noqa: E402

NOW = datetime(2026, 12, 16, 12, 0, tzinfo=timezone.utc)


def cache(key, created, ref="refs/heads/next", read="2026-12-16T11:00:00.1234567Z"):
    return {"key": key, "ref": ref, "created_at": "2026-12-16T%s:00.1234567Z" % created, "last_accessed_at": read}


class Superseded(unittest.TestCase):
    def keys(self, *cs):
        return [c["key"] for c in caches.superseded(list(cs), {"next", "main", "topic/x"}, NOW)]

    def test_only_the_newest_of_each_kind_and_branch_stays(self):
        self.assertEqual(self.keys(cache("android-build-lint-a", "08:00"), cache("android-build-lint-b", "09:00"),
                                   cache("android-build-test-a", "08:00"), cache("android-downloads-a", "08:00"),
                                   cache("android-build-lint-a", "07:00", "refs/heads/main"),
                                   cache("android-build-lint-c", "07:00", "refs/heads/topic/x")),
                         ["android-build-lint-a"])

    def test_one_just_read_stays(self):
        self.assertEqual(self.keys(cache("android-downloads-a", "08:00", read="2026-12-16T11:55:00Z"),
                                   cache("android-downloads-b", "09:00")), [])

    def test_other_caches_stay_until_their_branch_is_gone(self):
        self.assertEqual(self.keys(cache("garmin-devices-1", "08:00"), cache("garmin-devices-2", "09:00"),
                                   cache("garmin-devices-3", "08:00", "refs/heads/gone"),
                                   cache("android-build-lint-a", "08:00", "refs/heads/gone"),
                                   cache("garmin-devices-4", "08:00", "refs/pull/1/merge")),
                         ["garmin-devices-3", "android-build-lint-a"])


if __name__ == "__main__":
    unittest.main()
