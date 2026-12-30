# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Tests for windows-release.py's checks, signature and feed: python3 tools/release/test_windows_release.py (no build, no
network, no key: the signatures are RFC 8032's own)."""
import base64
import importlib.util
import os
import pathlib
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("windows_release", os.path.join(HERE, "windows-release.py"))
wr = importlib.util.module_from_spec(spec)
sys.modules["windows_release"] = wr
spec.loader.exec_module(wr)

SPARKLE = "{http://www.andymatuschak.org/xml-namespaces/sparkle}"


def wr_rmtree(folder):
    """Git leaves files nobody may write; Windows deletes none of those."""
    for d, _, names in os.walk(folder):
        for n in names:
            os.chmod(os.path.join(d, n), 0o600)
    shutil.rmtree(folder)


def program(machine=0x8664, version=(0, 2, 0), more=b""):
    """The least of a Windows program these checks read."""
    head = b"MZ" + b"\0" * 58 + struct.pack("<I", 64) + b"PE\0\0" + struct.pack("<H", machine)
    said = struct.pack("<IIII", 0xFEEF04BD, 0x10000, version[0] << 16 | version[1], version[2] << 16)
    return head + said + more


def a_build(**changed):
    files = {"Sukrara.exe": program(), "Sukrara.Restart.exe": program(), "Sukrara.dll": program(more=b"FeedUpdater\0"),
             "createdump.exe": program(), "es-ES/words.txt": b"words", wr.NOTICES: b"MIT"}
    files.update(changed)
    return {k: v for k, v in files.items() if v is not None}


class Checks(unittest.TestCase):
    def problems(self, files, arch="x64"):
        return wr.file_problems(files, arch, "0.2.0", {"FixtureModel"})

    def test_a_good_build_has_none(self):
        self.assertEqual(self.problems(a_build()), [])
        # a .NET library for no processor in particular
        self.assertEqual(self.problems(a_build(**{"Lib.dll": program(0x14C)})), [])
        # with the icon it should have, where anybody sees one
        a_build_of = a_build(**{"Sukrara.exe": program(more=b"icon"), "Sukrara.Restart.exe": program()})
        self.assertEqual(wr.file_problems(a_build_of, "x64", "0.2.0", set(), icon=b"icon"),
                         ["Sukrara.Restart.exe has Windows' general icon, not Sukrara's"])
        self.assertTrue(wr.icon_picture(wr.ROOT).startswith(b"\x89PNG"))
        # and what isn't a program
        self.assertEqual(self.problems(a_build(**{"A.winmd": program(0x14C), "es-ES/A.dll.mui": program(0x14C)})), [])

    def test_what_must_not_be_released_is_named(self):
        self.assertEqual(self.problems(a_build(**{"libSkiaSharp.pdb": b"x"})), ["libSkiaSharp.pdb: debug symbols"])
        self.assertEqual(self.problems(a_build(**{"Sukrara.App.dll": program(more=b"\0FixtureModel\0")})),
                         ["Sukrara.App.dll has made-up data in it: FixtureModel"])
        self.assertEqual(self.problems(a_build(**{"libSkiaSharp.dll": program(0xAA64)})),
                         ["libSkiaSharp.dll is for another processor (0xaa64)"])
        self.assertEqual(len(self.problems(a_build(), arch="arm64")), 4)
        self.assertEqual(self.problems(a_build(**{"Sukrara.exe": program(version=(0, 1, 0))})),
                         ["Sukrara.exe is version 0.1.0, not 0.2.0"])
        self.assertEqual(self.problems(a_build(**{"Sukrara.Restart.exe": None})), ["Sukrara.Restart.exe is missing"])

    def test_the_websites_version_has_no_widgets(self):
        extra = {"Sukrara.Widget.exe": program()}
        self.assertEqual(self.problems(a_build(**extra)), ["Sukrara.Widget.exe is the package's"])
        store = lambda files: wr.file_problems(files, "x64", "0.2.0", {"FixtureModel"}, programs=wr.STORE_PROGRAMS)
        self.assertEqual(store(a_build(**extra)), [])
        self.assertEqual(store(a_build()), ["Sukrara.Widget.exe is missing"])

    def test_a_package_says_what_it_is(self):
        manifest = wr.read(wr.ROOT, wr.MANIFEST)
        family = wr.constant(wr.read(wr.ROOT, wr.IDS_SOURCE), "PackageFamily")
        problems = lambda text, arch="arm64": wr.manifest_problems(text, "0.2.0", arch, family)
        # the repository's own only gets its version and processor from the build
        self.assertEqual([p.split(" = ")[0] for p in problems(manifest)], ["it says Version", "it says ProcessorArchitecture"])
        said = manifest.replace('Version="0.0.0.0"', 'Version="1.2.0.0" ProcessorArchitecture="arm64"')
        self.assertEqual(problems(said), [])
        self.assertEqual(problems(said, "x64"), ["it says ProcessorArchitecture = arm64, not x64"])
        self.assertEqual(len(problems(said.replace("CN=2", "CN=3"))), 1)  # somebody else's, to Windows
        # the build put the project's own Windows in, or the Store may close a Sukrara that watches
        self.assertEqual(len(problems(said.replace("10.0.26100.0", "10.0.17763.0"))), 1)
        self.assertEqual(len(problems(said.replace(">defer<", ">allow<"))), 1)
        self.assertEqual(len(problems("")), 5)

    def test_the_stores_version_is_one_ahead(self):
        # it takes none that begins with 0, and they stay in order when ours becomes 1
        self.assertEqual([wr.store_version(v) for v in ("0.1.0", "0.12.3", "1.0.0")], ["1.1.0.0", "1.12.3.0", "2.0.0.0"])

    def test_what_is_uploaded_has_both_processors(self):
        with tempfile.TemporaryDirectory() as out:
            packages = [os.path.join(out, "Sukrara-0.2.0-%s.msix" % a) for a in wr.ARCHS]
            for path in packages:
                wr.write(path, "x")
            wr.one_upload(packages, os.path.join(out, "all.msixupload"))
            with zipfile.ZipFile(os.path.join(out, "all.msixupload")) as z:
                self.assertEqual(z.namelist(), ["Sukrara-0.2.0-x64.msix", "Sukrara-0.2.0-arm64.msix"])

    def test_the_debug_types_come_from_the_sources(self):
        types = wr.debug_types(wr.ROOT)
        self.assertTrue({"FixtureModel", "SyntheticPump"} <= types, types)
        # the release has these
        self.assertFalse({"LaunchPlan", "AppServices", "FeedUpdater"} & types)

    def test_the_package_id_is_never_the_readings_folder(self):
        self.assertEqual(wr.package_id(wr.ROOT), "app.mauri.sukrara")
        with tempfile.TemporaryDirectory() as root:
            for path, text in (
                (wr.IDS_SOURCE, 'const string AppID = "app.mauri.sukrara"; const string Folder = "Sukrara";'),
                (wr.PLACE_SOURCE, 'const string PackageID = "sukrara";'),
            ):
                os.makedirs(os.path.dirname(os.path.join(root, path)), exist_ok=True)
                wr.write(os.path.join(root, path), text)
            with self.assertRaises(wr.Refused):
                wr.package_id(root)

    def test_vpk_and_the_library_are_one_version(self):
        wr.same_vpk(wr.ROOT)

    def test_a_key_in_the_app_is_a_key(self):
        key = wr.public_key(wr.ROOT)
        self.assertTrue(key is None or len(key) == 32)


class Logic(unittest.TestCase):
    """The other half of the app: only a release build of the same commit gets in."""
    COMMIT = "ab" * 20

    def setUp(self):
        self.home = tempfile.mkdtemp()
        self.addCleanup(wr_rmtree, self.home)
        self.addCleanup(setattr, wr, "JDKS", wr.JDKS)
        wr.JDKS = {"seen": "the tests'"}

    def folder(self, name="one", without=(), **said):
        what = {"commit": self.COMMIT, "clean": True, "kind": "release", "processor": "x64", "page": 1, "java": "25.0.5.1", "jdk": "seen",
                "distrusted": []}
        files = {"build.json": wr.json.dumps(dict(what, **said)), "bin/java.exe": "", "lib/logic.jar": "",
                 "legal/java.base/LICENSE": "GPL", "THIRD-PARTY-NOTICES.txt": "MIT"}
        for path, text in files.items():
            if path not in without:
                full = os.path.join(self.home, name, path)
                os.makedirs(os.path.dirname(full), exist_ok=True)
                wr.write(full, text)
        return os.path.join(self.home, name)

    def take(self, *paths, dry_run=False):
        return wr.logics(paths, os.path.join(self.home, "work"), self.COMMIT, 1, dry_run)

    def problems(self, **said):
        folder = self.folder(**said)
        return wr.logic_problems(wr.folder_files(folder), wr.logic_of(folder, "")[1], self.COMMIT, 1)

    def test_a_release_build_of_this_commit_gets_in(self):
        self.assertEqual(self.problems(), [])
        both = self.take(self.folder())
        # Windows on ARM runs the x64 one
        self.assertEqual({a: b[1]["processor"] for a, b in both.items()}, {"x64": "x64", "arm64": "x64"})
        both = self.take(self.folder(), self.folder("two", processor="arm64"))
        self.assertEqual(both["arm64"][1]["processor"], "arm64")

    def test_anything_else_is_refused_and_named(self):
        for said, word in (({"kind": "test"}, "a test build"), ({"clean": False}, "with changes"),
                           ({"commit": "cd" * 20}, "built from cdcdcdcd"), ({"page": 2}, "version 2 of docs/67"),
                           ({"processor": "x86"}, "x86"), ({"java": "21.0.13"}, "21.0.13.1 or later"),
                           ({"java": "28.0.1"}, "nobody has looked"), ({"java": None}, "which Java"), ({"jdk": "another"}, "nobody has looked at the JDK"),
                           ({"jdk": None}, "nobody has looked at the JDK"), ({"without": ("legal/java.base/LICENSE",)}, "Java's licences"),
                           ({"without": ("lib/logic.jar",)}, "no lib/logic.jar")):
            shutil.rmtree(os.path.join(self.home, "one"), ignore_errors=True)
            found = self.problems(**said)
            self.assertEqual(len(found), 1, said)
            self.assertIn(word, found[0])
            with self.assertRaises(wr.Refused):
                self.take(os.path.join(self.home, "one"))
        # none at all, one that says nothing, and one only for ARM
        for paths in ([], [self.home], [self.folder("arm", processor="arm64")]):
            with self.assertRaises(wr.Refused):
                self.take(*paths)
        self.assertEqual(self.take(dry_run=True), {})

    def test_the_zip_github_made(self):
        self.folder("in/logic")
        zipped = shutil.make_archive(os.path.join(self.home, "logic-windows-x64"), "zip", os.path.join(self.home, "in"))
        folder, said, sha = self.take(zipped)["x64"]
        self.assertTrue(os.path.exists(os.path.join(folder, "bin", "java.exe")))
        self.assertEqual((said["java"], sha), ("25.0.5.1", wr.sha256(zipped)))

    def built(self, *ours, **jars):
        """What `./gradlew kit` leaves, with these files of ours in its jar, in a checkout of its own."""
        root, folder = os.path.join(self.home, "repo"), os.path.join(self.home, "repo", "apps", "windows", "logic", "build", "logic")
        for path, data in {"bin/java.exe": program(0x8664), "release": b'JAVA_VERSION="25.0.5.1"\n', "legal/java.base/LICENSE": b"GPL"}.items():
            os.makedirs(os.path.dirname(os.path.join(folder, path)), exist_ok=True)
            with open(os.path.join(folder, path), "wb") as f:
                f.write(data)
        os.makedirs(os.path.join(folder, "lib"))
        for name, inside in dict({"logic": ["app/mauri/sukrara/desktop/%s.class" % n for n in ours]}, **jars).items():
            with zipfile.ZipFile(os.path.join(folder, "lib", name.replace("_", "-") + ".jar"), "w") as z:
                for n in inside:
                    z.writestr(n, "the words of " + name)
        source = os.path.join(root, wr.LOGIC_PAGE)
        os.makedirs(os.path.dirname(source))
        wr.write(source, "const val VERSION = 1\n")
        wr.write(os.path.join(root, ".gitignore"), "build/\n")
        for args in (["init", "-q"], ["add", "-A"], ["-c", "user.name=T", "-c", "user.email=t@example.com", "-c", "core.hooksPath=", "commit", "-q", "-m", "one"]):
            subprocess.run(["git", "-C", root] + args, check=True, capture_output=True)
        return root, folder

    def test_a_build_says_itself_what_it_is(self):
        root, folder = self.built("MainKt", "ReleaseServersKt", okio_1=["okio/A.class"], room_1=["META-INF/androidx/room/LICENSE.txt"])
        said = wr.describe_logic(root, folder)
        commit = wr.git(root, "rev-parse", "HEAD")[1]
        self.assertEqual(said, {"kind": "release", "commit": commit, "clean": True, "page": 1, "processor": "x64", "java": "25.0.5.1", "jdk": None,
                                "distrusted": None})
        # the JDK it was made with: its checksum changes with any file of it
        jdk = os.path.join(self.home, "jdk")
        os.makedirs(os.path.join(jdk, "bin"))
        wr.write(os.path.join(jdk, "bin", "java.exe"), "1")
        wr.write(os.path.join(root, "apps", "windows", "logic", "build", "jdk-home.txt"), jdk + "\n")
        said = wr.describe_logic(root, folder)
        self.assertRegex(said["jdk"], "^[0-9a-f]{64}$")
        # whom its Java trusts: a list that has none of the names every such list has says nothing
        self.assertIn("it doesn't say whom its Java trusts", wr.logic_problems(wr.folder_files(folder), said, commit, 1))
        cacerts = os.path.join(folder, "lib", "security", "cacerts")
        os.makedirs(os.path.dirname(cacerts))
        for names, trusts in ((b"x", None), (b"ISRG Root X1 emSign Root CA - G1", ["emSign Root CA - G1"]), (b"..ISRG Root X1..", [])):
            with open(cacerts, "wb") as f:
                f.write(names)
            said = wr.describe_logic(root, folder)
            self.assertEqual(said["distrusted"], trusts)
            self.assertEqual(any("emSign" in p for p in wr.logic_problems(wr.folder_files(folder), said, commit, 1)), bool(trusts))
        wr.write(os.path.join(jdk, "bin", "java.exe"), "2")
        self.assertNotEqual(wr.describe_logic(root, folder)["jdk"], said["jdk"])
        wr.write(os.path.join(jdk, "bin", "java.exe"), "1")
        self.assertEqual(wr.describe_logic(root, folder), said)
        wr.JDKS = {said["jdk"]: "this test's"}
        self.assertEqual(wr.logic_problems(wr.folder_files(folder), wr.logic_of(folder, "")[1], commit, 1), [])
        notices = wr.read(folder, wr.NOTICES)
        self.assertIn("Copyright Square, Inc.", notices)
        self.assertIn("the words of room", notices)
        self.assertNotIn("logic.jar", notices)
        # a log of the build is no change of its sources; a file nobody committed is
        wr.write(os.path.join(root, "apps", "windows", "logic", "compile.log"), "")
        self.assertTrue(wr.describe_logic(root, folder)["clean"])
        wr.write(os.path.join(root, "apps", "windows", "logic", "New.kt"), "")
        self.assertFalse(wr.describe_logic(root, folder)["clean"])

    def test_the_jdk_that_ships_is_the_one_its_makers_published(self):
        there, out = os.path.join(self.home, "there.zip"), os.path.join(self.home, "jdk.zip")
        wr.write(there, "a JDK")
        jdk = {"url": pathlib.Path(there).as_uri(), "sha256": wr.sha256(there)}
        wr.fetch_jdk(out, jdk)
        self.assertEqual(wr.read("", out), "a JDK")
        waited = []
        wr.write(there, "<html>try later</html>")
        with self.assertRaisesRegex(wr.Refused, "another checksum(.|\n)*no zip, an error page(.|\n)*22 bytes(.|\n)*<html>try later"):
            wr.fetch_jdk(out, jdk, waited.append)
        self.assertEqual(waited, list(wr.JDK_AGAIN))
        self.assertFalse(os.path.exists(out))
        with zipfile.ZipFile(there, "w") as z:
            z.writestr("bin/java.exe", "somebody else's")
        with self.assertRaisesRegex(wr.Refused, "A WHOLE ZIP, BUT ANOTHER ONE"):
            wr.fetch_jdk(out, jdk, waited.append)
        self.assertFalse(os.path.exists(out))
        os.remove(there)
        with self.assertRaisesRegex(wr.Refused, "no file: "):
            wr.fetch_jdk(out, jdk, waited.append)
        # it comes right at the third try
        waited.clear()
        wr.write(there, "<html>try later</html>")
        wr.fetch_jdk(out, jdk, lambda s: (waited.append(s), len(waited) == 2 and wr.write(there, "a JDK")))
        self.assertEqual((wr.read("", out), waited), ("a JDK", list(wr.JDK_AGAIN[:2])))
        self.assertTrue(wr.JDK["url"].startswith("https://") and re.fullmatch("[0-9a-f]{64}", wr.JDK["sha256"]))

    def test_a_name_that_only_sounds_made_up_is_the_logics_own(self):
        root, folder = self.built("MainKt", "ReleaseServersKt", "ToldKt")  # what a person told of whose history it is
        self.assertEqual(wr.describe_logic(root, folder)["kind"], "release")

    def test_made_up_things_make_a_test_build(self):
        root, folder = self.built("MainKt", "TestServers", "TestWorld$World")
        self.assertEqual(wr.describe_logic(root, folder)["kind"], "test")

    def test_neither_one_nor_the_other_is_refused(self):
        for ours in (("MainKt", "ReleaseServersKt", "ToldTime$clock$1"), ("MainKt",)):
            root, folder = self.built(*ours)
            with self.assertRaises(wr.Refused):
                wr.describe_logic(root, folder)
            wr_rmtree(root)

    def test_a_jar_without_a_word_of_its_licence_stops_it(self):
        root, folder = self.built("ReleaseServersKt", stranger_2=["a/B.class"])
        with self.assertRaisesRegex(wr.Refused, "stranger-2.jar"):
            wr.describe_logic(root, folder)

    def test_its_programs_are_of_its_own_processor(self):
        files = a_build(**{"logic/bin/java.exe": program(0x8664), "Sukrara.exe": program(0xAA64),
                           "Sukrara.Restart.exe": program(0xAA64), "Sukrara.dll": program(0xAA64),
                           "createdump.exe": program(0xAA64)})
        self.assertEqual(wr.file_problems(files, "arm64", "0.2.0", set(), "x64"), [])
        self.assertEqual(wr.file_problems(files, "arm64", "0.2.0", set()),
                         ["logic/bin/java.exe is for another processor (0x8664)"])


class Licences(unittest.TestCase):
    def setUp(self):
        self.home = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.home)

    def package(self, name, spec="", **files):
        folder = os.path.join(self.home, *name.split("/"))
        os.makedirs(folder)
        for path, text in dict({"p.nuspec": spec}, **{k.replace("_", "."): v for k, v in files.items()}).items():
            with open(os.path.join(folder, path), "wb") as f:
                f.write(text.encode("cp1252"))
        return folder

    def assets(self, **runtime):
        """A build's list: name = whether something of it ships."""
        names = {"a/1.0", "b/2.0", "tool/3.0"}
        ships = {"a/1.0": {"runtime": {"lib/a.dll": {}}}, "b/2.0": {"native": {"b.dll": {}}},
                 "tool/3.0": {"runtime": {"lib/_._": {}}}}
        return {"packageFolders": {self.home: {}}, "libraries": {n: {"path": n} for n in names},
                "targets": {"net10.0": {}, "net10.0/win-x64": {n: dict(ships[n], type="package") for n in names}}}

    def test_what_ships_brings_its_licence(self):
        self.package("a/1.0", LICENSE="Do as you like. \u00a9 A", NOTICE_txt="And say so.")
        self.package("b/2.0", '<license type="expression">MIT</license><copyright>\u00a9 B</copyright>')
        found = wr.shipped_packages(self.assets(), "win-x64")
        self.assertEqual(set(found), {"a/1.0", "b/2.0"})
        text = wr.notices(found)
        # our own licence's permission stands before the others' texts
        self.assertIn("Additional permission under GNU GPL version 3 section 7", text.split("It ships with")[0])
        self.assertNotIn("\n>", text.split("It ships with")[0])
        for part in ("a 1.0", "Do as you like. \u00a9 A", "And say so.", "b 2.0", "\u00a9 B", "Permission is hereby granted"):
            self.assertIn(part, text)
        self.assertNotIn("tool", text)

    def test_one_without_a_word_stops_the_release(self):
        self.package("a/1.0", '<license type="expression">Unheard-Of-1.0</license>')
        with self.assertRaises(wr.Refused) as no:
            wr.notices(wr.shipped_packages(self.assets(), "win-x64"))
        self.assertIn("a/1.0, b/2.0", str(no.exception))
        self.assertEqual(wr.file_problems(a_build(**{wr.NOTICES: None}), "x64", "0.2.0", set()),
                         ["THIRD-PARTY-NOTICES.txt is missing: others' licences"])


class Packages(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.folder)

    def package(self, files, version="0.2.0", arch="x64", updater=True):
        path = os.path.join(self.folder, "a.nupkg")
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("app.mauri.sukrara.nuspec", "<id>app.mauri.sukrara</id><version>%s</version><machineArchitecture>%s"
                       "</machineArchitecture><mainExe>Sukrara.exe</mainExe>" % (version, arch))
            for n, data in files.items():
                z.writestr("lib/app/" + n, data)
            if updater:
                z.writestr("lib/app/Squirrel.exe", b"x")
        return path

    def problems(self, path, built):
        return wr.package_problems(path, built, "app.mauri.sukrara", "0.2.0", "x64")

    def test_it_holds_what_was_built(self):
        built = a_build()
        packed = {k: v for k, v in built.items() if k != "createdump.exe"}  # vpk leaves it out
        self.assertEqual(self.problems(self.package(packed), built), [])
        self.assertEqual(self.problems(self.package(dict(packed, **{"es-ES/words.txt": b"other"})), built),
                         ["es-ES/words.txt isn't the one that was built"])
        self.assertEqual(self.problems(self.package(dict(packed, extra=b"x")), built),
                         ["extra is in it and wasn't built"])
        del packed["Sukrara.dll"]
        self.assertEqual(self.problems(self.package(packed, updater=False), built),
                         ["Sukrara.dll isn't in it", "the updater is missing"])

    def test_it_says_what_it_is(self):
        built = a_build(**{"createdump.exe": None})
        self.assertEqual(self.problems(self.package(built, version="0.1.0", arch="arm64"), built),
                         ["it says version = 0.1.0, not 0.2.0", "it says machineArchitecture = arm64, not x64"])


class Signature(unittest.TestCase):
    # RFC 8032 §7.1, tests 1 to 3: key, message, signature
    VECTORS = [
        ("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a", "",
         "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46b"
         "d25bf5f0595bbe24655141438e7a100b"),
        ("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c", "72",
         "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c"
         "387b2eaeb4302aeeb00d291612bb0c00"),
        ("fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025", "af82",
         "6291d657deec24024827e69c3abe01a30ce548a284743a445e3680d7db5ac3ac18ff9b538d16f290ae67f760984dc659"
         "4a7c15e9716ed28dc027beceea1ec40a"),
    ]

    def test_it_is_the_check_the_app_does(self):
        for key, message, signature in self.VECTORS:
            key, message, signature = map(bytes.fromhex, (key, message, signature))
            self.assertTrue(wr.signed(key, message, signature))
            self.assertFalse(wr.signed(key, message + b"x", signature))
            self.assertFalse(wr.signed(key, message, signature[:-1] + bytes([signature[-1] ^ 1])))
            self.assertFalse(wr.signed(bytes(32), message, signature))
        self.assertFalse(wr.signed(bytes.fromhex(self.VECTORS[0][0]), b"", bytes.fromhex(self.VECTORS[1][2])))


class Feed(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.folder)
        self.feed = os.path.join(self.folder, "appcast-windows.xml")

    def release(self, version):
        return {"version": version, "files": [
            {"name": "Sukrara-%s-%s%s" % (version, arch, end), "kind": kind, "arch": arch, "size": 5}
            for arch in ("x64", "arm64") for kind, end in (("nupkg", ".nupkg"), ("Setup.exe", "-Setup.exe"))]}

    def add(self, version, signature="S" * 86 + "=="):
        r = self.release(version)
        wr.write_items(wr.ROOT, self.feed, r, {f["name"]: signature for f in r["files"]}, date="now")
        return [i for i in ET.parse(self.feed).getroot().iter("item")]

    def test_an_item_per_processor_newest_first(self):
        self.add("0.1.0")
        items = self.add("0.2.0")
        self.assertEqual([i.find("title").text for i in items],
                         ["Sukrara 0.2.0 (x64)", "Sukrara 0.2.0 (arm64)", "Sukrara 0.1.0 (x64)", "Sukrara 0.1.0 (arm64)"])
        file = items[0].find("enclosure").attrib
        self.assertEqual(file["url"], "https://github.com/mauriciabad/sukrara/releases/download/windows-v0.2.0/"
                                      "Sukrara-0.2.0-x64.nupkg")
        self.assertEqual((file[SPARKLE + "os"], file["length"]), ("windows-x64", "5"))
        self.assertEqual(items[0].find(SPARKLE + "minimumSystemVersion").text, "10.0.17763")

    def test_a_version_that_matters_says_so(self):
        self.add("0.1.0")
        self.add("0.2.0")
        for _ in range(2):  # again: once is enough
            wr.matters(self.feed, "0.2.0")
        items = [i for i in ET.parse(self.feed).getroot().iter("item")]
        self.assertEqual([len(i.findall(SPARKLE + "criticalUpdate")) for i in items], [1, 1, 0, 0])
        with self.assertRaisesRegex(wr.Refused, "no 0.3.0"):
            wr.matters(self.feed, "0.3.0")

    def test_a_release_made_again_takes_its_own_place(self):
        self.add("0.1.0")
        self.add("0.2.0")
        items = self.add("0.2.0", signature="T" * 86 + "==")
        self.assertEqual(len(items), 4)
        self.assertTrue(items[0].find("enclosure").get(SPARKLE + "edSignature").startswith("T"))

    def test_the_notes_are_the_macs_code_with_windows_links(self):
        notes = wr.notes_of(wr.windows_app(wr.ROOT), "## 0.2.0 — 2026-12-24\n\n- **New**: see [how](PORTING.md).\n", "0.2.0")
        self.assertIn("<li><b>New</b>", notes)
        # appcast.py joins paths as the computer does; `sign`, which writes the real feed, runs on the Mac
        self.assertIn("/blob/windows-v0.2.0/apps/windows/PORTING.md", notes.replace("\\", "/"))
        # and the Mac's stay the Mac's
        self.assertEqual((wr.appcast.TAG, wr.appcast.MAC_DIR), ("mac-v", "apps/macos"))


class Refusals(unittest.TestCase):
    """A repository of its own: what stops a release."""

    def setUp(self):
        self.root = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.root, ignore_errors=True)
        self.put(wr.KEY_SOURCE, 'public static string? Public => "%s";' % base64.b64encode(bytes(32)).decode())
        self.put("tools/check/strict", "")
        self.put("apps/windows/src/App.cs", "1")
        self.git("init", "-q")
        self.version("0.1.0")

    def version(self, version):
        """What release.py's version step writes, in one commit."""
        self.put("apps/windows/VERSION", version)
        self.put("apps/windows/CHANGELOG.md", "# Changes\n\n## %s — 2026-12-24\n\n- **New**\n" % version)
        self.commit(version)

    def put(self, path, text):
        full = os.path.join(self.root, path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        wr.write(full, text)

    def git(self, *args):
        subprocess.run(["git", "-C", self.root, "-c", "user.name=t", "-c", "user.email=t@example.test", "-c",
                        "commit.gpgsign=false", "-c", "core.hooksPath="] + list(args), check=True, capture_output=True)

    def commit(self, message):
        self.git("add", "-A")
        self.git("commit", "-q", "-m", message)

    def problems(self):
        return " / ".join(wr.release_problems(self.root, wr.windows_app(wr.ROOT)))

    def test_the_release_commit_may_be_built(self):
        self.assertEqual(self.problems(), "")
        # another app moved on since: this one is still what it was
        self.put("apps/android/feature/home/a.kt", "2")
        self.commit("android")
        self.assertEqual(self.problems(), "")
        # but the alert rules of Android are its own rules
        self.put("apps/android/core/alerts/a.kt", "2")
        self.commit("android's rules")
        self.assertIn("differs from its release commit", self.problems())

    def test_a_version_that_nobody_released_is_not_a_release(self):
        """The branch that brings the app, and every commit until its first release."""
        self.put("apps/windows/VERSION", "0.2.0")
        self.commit("by hand")
        self.assertIn("no entry for 0.2.0", self.problems())

    def test_github_is_told_whether_to_build(self):
        said = os.path.join(self.root, "..", os.path.basename(self.root) + "-output")
        self.addCleanup(lambda: os.path.exists(said) and os.remove(said))
        self.put(wr.versions.REGISTRY, wr.read(wr.ROOT, wr.versions.REGISTRY))
        self.commit("the registry")
        os.environ["GITHUB_OUTPUT"] = said
        self.addCleanup(os.environ.pop, "GITHUB_OUTPUT", None)
        self.assertTrue(wr.ready(self.root))
        self.put("apps/windows/src/App.cs", "2")
        self.commit("later")
        self.assertFalse(wr.ready(self.root))
        self.assertEqual(wr.read("", said), "release=true\nrelease=false\n")

    def test_a_dirty_tree_is_refused(self):
        self.put("docs/a.md", "x")
        self.put("apps/windows/src/App.cs", "2")
        self.assertIn("the tree has changes: apps/windows/src/App.cs, docs/", self.problems())

    def test_a_change_after_the_release_commit_is_refused(self):
        self.put("apps/windows/src/App.cs", "2")
        self.commit("later")
        self.assertIn("differs from its release commit", self.problems())

    def test_without_a_key_nothing_is_released(self):
        self.put(wr.KEY_SOURCE, "public static string? Public => null;")
        self.version("0.2.0")
        self.assertIn("no update key", self.problems())

    def head(self):
        return wr.git(self.root, "rev-parse", "HEAD")[1]

    def test_only_files_of_this_history_are_signed(self):
        """A fork's pull request has a run of its own, and files that look like ours."""
        mine = self.head()
        wr.built_here(self.root, {"commit": mine, "version": "0.1.0"})
        with self.assertRaisesRegex(wr.Refused, "say 0.2.0"):
            wr.built_here(self.root, {"commit": mine, "version": "0.2.0"})
        self.put("apps/windows/src/App.cs", "2")
        self.commit("a fork's")
        forks = self.head()
        self.git("reset", "--hard", mine)
        for other in (forks, "ab" * 20, "HEAD"):
            with self.assertRaisesRegex(wr.Refused, "isn't in this checkout's history"):
                wr.built_here(self.root, {"commit": other, "version": "0.1.0"})

    def test_a_feed_has_the_files_only_with_their_own_signatures(self):
        """RFC 8032's keys and messages: test 2 signs one byte, test 3 two."""
        cases = [("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c", b"\x72",
                  "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00")]
        key, data, signature = cases[0]
        self.put(wr.KEY_SOURCE, 'public static string? Public => "%s";' % base64.b64encode(bytes.fromhex(key)).decode())
        good = base64.b64encode(bytes.fromhex(signature)).decode()
        folder = os.path.join(self.root, "out")
        os.makedirs(folder)
        files = [{"name": "a-x64.nupkg", "kind": "nupkg"}, {"name": "a-x64-Setup.exe", "kind": "Setup.exe"}]
        wr.write(os.path.join(folder, "release.json"), wr.json.dumps({"version": "0.1.0", "files": files}))
        item = ('<item>\n <title>Sukrara 0.1.0 (x64)</title>\n <enclosure url="https://x/a-x64.nupkg" length="%d" type="t"\n'
                ' sparkle:os="windows-x64" sparkle:edSignature="%s"/>\n </item>\n')

        def has(feed, content=data):
            with open(os.path.join(folder, "a-x64.nupkg"), "wb") as f:
                f.write(content)
            self.put("feed.xml", feed)
            return wr.feed_has(self.root, folder, "feed.xml")
        self.assertTrue(has(item % (1, good)))
        self.assertFalse(has(item % (1, good), b"\x73"))  # built anew, of the same size
        self.assertFalse(has(item % (2, good)))
        self.assertFalse(has(item % (1, "A" * 86 + "==")))
        self.assertFalse(has(""))
        self.assertFalse(has((item % (1, good)).replace("0.1.0", "0.1.1")))

    def sign(self, release, key_file=None):
        folder = os.path.join(self.root, "out")
        os.makedirs(folder, exist_ok=True)
        wr.write(os.path.join(folder, "a.nupkg"), "a")
        wr.write(os.path.join(folder, "release.json"), wr.json.dumps(release))
        with self.assertRaises(wr.Refused) as said:
            wr.sign(self.root, folder, key_file, "feed.xml")
        self.assertFalse(os.path.exists(os.path.join(self.root, "feed.xml")))
        return str(said.exception)

    def test_only_the_owners_mac_signs(self):
        good = {"version": "0.1.0", "commit": self.head(), "dryRun": False, "files": [
            {"name": "a.nupkg", "kind": "nupkg", "arch": "x64", "size": 1,
             "sha256": wr.hashlib.sha256(b"a").hexdigest()}]}
        self.assertIn("the owner's step, on the Mac that has the key", self.sign(good))
        self.assertIn("inside the repository", self.sign(good, os.path.join(self.root, "key")))
        self.assertIn("dry run", self.sign(dict(good, dryRun=True)))
        good["files"][0]["sha256"] = "0" * 64
        self.assertIn("isn't the file that was built", self.sign(good))


if __name__ == "__main__":
    unittest.main()
