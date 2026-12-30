# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The iPhone app passes on the licences of what it links (#393)."""
import importlib.util
import os
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("iphone_licences", os.path.join(HERE, "iphone-licences.py"))
licences = importlib.util.module_from_spec(spec)
spec.loader.exec_module(licences)


class IphoneLicences(unittest.TestCase):
    def test_every_linked_library_is_named_in_its_version(self):
        with open(licences.OUT, encoding="utf-8") as f:
            text = f.read()
        for name, (address, version) in licences.packages().items():
            self.assertIn(address, text, name)
            self.assertIn(version, text, "%s changed: run tools/release/iphone-licences.py" % name)

    def test_a_licence_is_its_owners_and_one_text(self):
        owners, body = licences.split("MIT License\n\nCopyright (c) 2020 Ana\nand others\n\nPermission is\nhereby granted\n")
        self.assertEqual((owners, body), (["Copyright (c) 2020 Ana and others"], "Permission is hereby granted"))

    def test_crates_are_those_of_crates_io(self):
        lock = ('version = 4\n\n[[package]]\nname = "own"\nversion = "1.0.0"\n\n[[package]]\nname = "aes"\nversion = "0.8.4"\n'
                'source = "registry+https://github.com/rust-lang/crates.io-index"\n')
        self.assertEqual(licences.crates(lock), [("aes", "0.8.4")])


if __name__ == "__main__":
    unittest.main()
