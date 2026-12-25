#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Tests of tools/windows/twins.py (python3 tools/windows/test_twins.py; CI's rules job)."""
import unittest

import twins

FEATURES = "# Catalog\n\n## Alerts\n\n## Nightscout as a source (both apps)\n"


def tree(mac, win):
    return [twins.MAC + f for f in mac] + [twins.WIN + f for f in win]


class Problems(unittest.TestCase):
    def test_every_mac_file_has_an_entry(self):
        files = tree(["A/One.swift", "A/Two.swift", "A/x.plist"], ["A/One.cs"])
        self.assertEqual(twins.problems(files, {"A/One.swift": "A/One.cs", "A/Two.swift": {"pending": "Alerts"}}, FEATURES), [])
        found = twins.problems(files, {"A/One.swift": "A/One.cs"}, FEATURES)
        self.assertEqual(len(found), 1)
        self.assertIn("A/Two.swift isn't in", found[0])

    def test_a_removed_mac_file_leaves_the_list(self):
        self.assertIn("no longer has", twins.problems([], {"A/One.swift": {"pending": "Alerts"}}, FEATURES)[0])

    def test_a_listed_twin_exists(self):
        found = twins.problems(tree(["A/One.swift"], []), {"A/One.swift": ["A/One.cs"]}, FEATURES)
        self.assertIn("A/One.cs doesn't exist", found[0])

    def test_what_is_missing_names_a_feature(self):
        files = tree(["A/One.swift"], ["A/One.cs"])
        for entry, wrong in (({"pending": "Nightscout as a source"}, None), ({"pending": "Foundation"}, None),
                             ({"pending": "Something"}, "isn't a section"), ({"none": "no"}, "say why"), ({}, "exactly one"),
                             ({"twin": "A/One.cs", "todo": "the mute", "feature": "Alerts"}, None),
                             ({"twin": "A/One.cs", "feature": "Alerts"}, "its path alone")):
            found = twins.problems(files, {"A/One.swift": entry}, FEATURES)
            self.assertEqual(bool(found), wrong is not None, (entry, found))
            if wrong:
                self.assertIn(wrong, " ".join(found))


class OneSided(unittest.TestCase):
    LISTED = {"A/One.swift": "A/One.cs", "A/Two.swift": {"pending": "Alerts"}, "A/Many.swift": ["A/B.cs", "A/C.cs"]}

    def sides(self, mac=(), win=()):
        return twins.one_sided(tree(mac, win), self.LISTED)

    def test_a_mac_change_needs_its_twin(self):
        mac, win = self.sides(mac=["A/One.swift"])
        self.assertEqual([m for m, _ in mac], [twins.MAC + "A/One.swift"])
        self.assertEqual(win, [])

    def test_both_sides_or_one_of_several_twins_is_enough(self):
        self.assertEqual(self.sides(mac=["A/One.swift", "A/Many.swift"], win=["A/One.cs", "A/C.cs"]), ([], []))

    def test_nothing_is_asked_while_there_is_no_twin(self):
        self.assertEqual(self.sides(mac=["A/Two.swift"]), ([], []))

    def test_a_windows_change_alone_is_told(self):
        self.assertEqual(self.sides(win=["A/One.cs"]), ([], [(twins.WIN + "A/One.cs", twins.MAC + "A/One.swift")]))


class Parity(unittest.TestCase):
    def test_it_counts_and_lists_by_feature(self):
        listed = {"A/One.swift": "A/One.cs", "A/Two.swift": {"pending": "Nightscout as a source"},
                  "A/Three.swift": {"twin": "A/Three.cs", "todo": "the mute", "feature": "Alerts"},
                  "A/Four.swift": {"none": "Sparkle, the Mac's updater"}}
        text = twins.parity(listed, FEATURES, {"A/One.swift": 50, "A/Two.swift": 30, "A/Three.swift": 20, "A/Four.swift": 9})
        self.assertIn("**50 %**", text)
        self.assertIn("| Nightscout as a source | 30 lines: Two |  |", text)
        self.assertIn("| Alerts |  | Three: the mute |", text)
        self.assertLess(text.index("| Alerts"), text.index("| Nightscout"))
        self.assertIn("- `A/Four.swift`: Sparkle", text)


if __name__ == "__main__":
    unittest.main()
