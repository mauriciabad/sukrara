# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes a release of Sukrara for Windows (docs/66-windows-distribution.md), in two steps on two computers:

    python tools/release/windows-release.py build --logic ZIP [--logic ZIP] [--out DIR]
                                                                   on Windows: builds, packs, checks; signs nothing
    python3 tools/release/windows-release.py sign DIR [--key-file FILE]    on the owner's Mac: signs, writes the feed
    python3 tools/release/windows-release.py key [--key-file FILE]         there: is this Mac's key the one the app has?
    python tools/release/windows-release.py build --dry-run        the first step from any tree, to try it: nothing in
                                                                   it can be released

    python tools/release/windows-release.py logic DIR              where the logic is built (GitHub): the folder says what it is

    python tools/release/windows-release.py package --logic ZIP [--logic ZIP]    on Windows: the Microsoft Store's version, one
                                                                   .msixupload for both processors, unsigned (STORE_WAITS)
    python tools/release/windows-release.py package --dry-run      the same from any tree, to try it

`build` refuses a tree that isn't its release commit (what tools/release/build-info.sh asks of the other apps), builds
Sukrara for x64 and arm64 as a release, looks at every file for what must not be in one (debug symbols, made-up data,
another processor's or version's programs), packs each with Velopack's vpk (pinned in apps/windows/.config, the same
version as the app's package) and looks at the packages again. It leaves in DIR (apps/windows/artifacts/release/<version>):
Sukrara-<version>-<arch>-Setup.exe (what people download), Sukrara-<version>-<arch>.nupkg (what the app updates from),
SHA256SUMS.txt and release.json (what the second step needs).

`sign` never runs where the key isn't: the key is made and kept on the owner's Mac (`generate_keys --account
sukrara-windows`, Sparkle's tool, as the Mac app's). It checks that DIR is what `build` left, signs each package with
Sparkle's sign_update, checks the signature with the very key the app has (UpdateKey.cs) and writes the items into
website/public/appcast-windows.xml, through the Mac feed's own code (appcast.py). It publishes nothing: the GitHub release
with these files comes first, then the feed is committed, so no item names a download that isn't there yet.

`--logic` is the other half of the app (docs/67): the folder `logic` with Android's Kotlin and its Java, built on GitHub from the
same commit, one a processor, as the zip GitHub made or unpacked. It says in build.json what it is, and only a release build
of a clean commit gets in. Without one for arm64 the x64 one goes there too: Windows runs it emulated. `logic` writes that
build.json and the others' licences into the folder that its build (`./gradlew kit -Prelease`) left. The kind is read from the
code that is in it, never told: a build with made-up servers or a made-up world in it is a test build, whatever anyone says.

Python 3.9 stdlib. Tests: python3 tools/release/test_windows_release.py
"""
import argparse
import base64
import email.utils
import hashlib
import http.client
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import time
import urllib.parse
import urllib.request
import zipfile

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
sys.path.insert(0, os.path.join(ROOT, "tools", "release"))
import appcast  # noqa: E402
import versions  # noqa: E402

WINDOWS = "apps/windows/"
SOURCES = WINDOWS + "src/"
KEY_SOURCE = SOURCES + "Sukrara/Updater/UpdateKey.cs"
IDS_SOURCE = SOURCES + "Sukrara.Core/Identifiers.cs"
PLACE_SOURCE = SOURCES + "Sukrara/Updater/VelopackPlace.cs"
PAGE_SOURCE = SOURCES + "Sukrara.App/Logic/LogicJson.cs"
LOGIC_PAGE = WINDOWS + "logic/src/main/kotlin/Messages.kt"
FEED = "website/public/appcast-windows.xml"
ACCOUNT = "sukrara-windows"  # the key's name in the Mac's keychain
MIN_WINDOWS = "10.0.17763"  # Sukrara.csproj's TargetPlatformMinVersion
MAIN_EXE = "Sukrara.exe"
ICON = "assets/brand/sukrara/windows/Sukrara.ico"
PROGRAMS = (MAIN_EXE, "Sukrara.Restart.exe")
# what vpk calls a processor, .NET, and a program's own header
ARCHS = {"x64": ("x64", 0x8664), "arm64": ("ARM64", 0xAA64)}
ANY_PROCESSOR = 0x14C  # a .NET library that isn't for one in particular says it is for a 32-bit PC


class Refused(Exception):
    """The release can't go on; says why and what to do."""


def read(root, path):
    with open(os.path.join(root, path), encoding="utf-8-sig") as f:
        return f.read()


def git(root, *args):
    p = subprocess.run(["git", "-C", root] + list(args), capture_output=True, text=True, encoding="utf-8")
    return p.returncode, p.stdout.rstrip()


def windows_app(root):
    """The registry's entry of the app."""
    return versions.by_id(versions.load_apps(read(root, versions.REGISTRY)))["windows"]


# MARK: may it be released

def release_problems(root, app):
    """Why this tree isn't the release commit's ([] when it is): as build-info.sh asks, and nothing changed at all."""
    if git(root, "rev-parse", "--git-dir")[0] != 0:
        return ["this isn't a git checkout"]
    if git(root, "rev-parse", "--is-shallow-repository")[1] != "false":
        return ["this clone is shallow"]
    out = []
    dirty = git(root, "status", "--porcelain")[1].splitlines()
    if dirty:
        out.append("the tree has changes: %s%s" % (", ".join(l[3:] for l in dirty[:3]), "…" if len(dirty) > 3 else ""))
    base = git(root, "log", "-1", "--format=%H", "--", app["version"])[1]
    if not base:
        return out + ["no commit changed %s" % app["version"]]
    version = read(root, app["version"]).strip()
    changelog = os.path.join(root, app["changelog"])
    if not os.path.exists(changelog) or not versions.changelog_entry(read(root, app["changelog"]), version):
        out.append("%s has no entry for %s: release.py writes both" % (app["changelog"], version))
    changed = git(root, "diff", "--name-only", base, "--", *versions.built_from(app))[1].splitlines()
    if changed:
        out.append("what it is built from differs from its release commit %s: %s" % (base[:8], ", ".join(changed[:3])))
    if not os.path.exists(os.path.join(root, "tools/check/strict")):
        out.append("tools/check/strict is missing (every registry file must exist before a release)")
    if public_key(root) is None:
        out.append("the app has no update key (%s): the owner makes it first" % KEY_SOURCE)
    return out


def constant(text, name):
    """A C# constant's value: `const string Folder = "Sukrara";`"""
    m = re.search(r"const string %s = (?:\"([^\"]*)\"|(\S+));" % name, text)
    if not m:
        raise Refused("no constant %s: the script and the app no longer fit" % name)
    return m.group(1) if m.group(1) is not None else m.group(2)


def package_id(root):
    """The name Velopack installs it under. Uninstalling deletes %LOCALAPPDATA%\\<id> whole, so it is never the folder with
    the person's readings, nor one around it or in it."""
    ids = read(root, IDS_SOURCE)
    pid = constant(read(root, PLACE_SOURCE), "PackageID")
    if pid.startswith("SukraraIDs."):
        pid = constant(ids, pid.split(".", 1)[1])
    data = constant(ids, "Folder")
    if not re.fullmatch(r"[A-Za-z0-9._-]+", pid) or pid.strip(".").lower() == data.lower():
        raise Refused("the package's id %r is where the readings are (%r): uninstalling would delete them" % (pid, data))
    return pid


def public_key(root):
    """The key in the app that will check its updates; None = it has none."""
    m = re.search(r"Public => (?:\"([A-Za-z0-9+/=]*)\"|null);", read(root, KEY_SOURCE))
    if not m:
        raise Refused("%s says no key and no null: the script and the app no longer fit" % KEY_SOURCE)
    if m.group(1) is None:
        return None
    key = base64.b64decode(m.group(1), validate=True)
    if len(key) != 32:
        raise Refused("%s: not an Ed25519 key" % KEY_SOURCE)
    return key


# MARK: what must not be in a release

def debug_types(root):
    """The types the sources declare only inside #if DEBUG: made-up people, pumps, trials. Read from the code, so a new
    one is looked for too."""
    inside, outside = set(), set()
    declares = re.compile(r"^(?:\w+ )*(?:class|record|struct|interface|enum) (?:struct |class )?(\w+)")
    for folder, _, files in os.walk(os.path.join(root, SOURCES)):
        for name in files:
            if not name.endswith(".cs") or "Sukrara.Snap" in folder:
                continue
            stack = []
            for line in read(folder, name).splitlines():
                word = line.strip()
                if word.startswith("#if"):
                    stack.append(word == "#if DEBUG")
                elif word.startswith(("#else", "#elif")) and stack:
                    stack[-1] = False
                elif word.startswith("#endif") and stack:
                    stack.pop()
                m = declares.match(line)
                if m:
                    (inside if any(stack) else outside).add(m.group(1))
    return inside - outside


def machine(data):
    """The processor a program or library is for; None = it is neither."""
    if len(data) < 64 or data[:2] != b"MZ":
        return None
    at = struct.unpack_from("<I", data, 60)[0]
    return struct.unpack_from("<H", data, at + 4)[0] if data[at:at + 4] == b"PE\0\0" else None


def file_version(data):
    """The version Windows shows of a program, "0.2.0"; None = it says none."""
    at = data.find(struct.pack("<I", 0xFEEF04BD))
    if at < 0:
        return None
    high, low = struct.unpack_from("<II", data, at + 8)
    return "%d.%d.%d" % (high >> 16, high & 0xFFFF, low >> 16)


def icon_picture(root):
    """Sukrara's icon at its largest, as it stands in every program that has it (assets/brand/…/Sukrara.ico, tools/brand/windows_icon.py)."""
    with open(os.path.join(root, ICON), "rb") as f:
        data = f.read()
    count = struct.unpack_from("<H", data, 4)[0]
    size, at = max(struct.unpack_from("<II", data, 6 + 16 * i + 8) for i in range(count))
    return data[at:at + size]


def file_problems(files, arch, version, debug, logic_arch=None, programs=PROGRAMS, icon=b""):
    """What is wrong in a build's files ({path in it: bytes}). `logic_arch`: the processor of what is in logic/. `icon`: what
    `icon_picture` says."""
    out = []
    if programs == PROGRAMS:  # the website's version: nothing of the package's
        out += ["%s is the package's" % n for n in sorted(files) if "Widget" in n]
    for name in programs:
        if name not in files:
            out.append("%s is missing" % name)
        elif file_version(files[name]) != version:
            out.append("%s is version %s, not %s" % (name, file_version(files[name]), version))
        if icon not in files.get(name, icon):
            out.append("%s has Windows' general icon, not Sukrara's" % name)
    if NOTICES not in files:
        out.append("%s is missing: others' licences" % NOTICES)
    for name, data in sorted(files.items()):
        if name.lower().endswith(".pdb"):
            out.append("%s: debug symbols" % name)
        # only what runs: descriptions (.winmd) and texts (.mui) are for every processor
        m = machine(data) if name.lower().endswith((".exe", ".dll")) else None
        want = ARCHS[logic_arch if logic_arch and name.startswith(LOGIC) else arch][1]
        if m is not None and m != want and not (m == ANY_PROCESSOR and name.lower().endswith(".dll")):
            out.append("%s is for another processor (0x%x)" % (name, m))
        if os.path.basename(name).startswith("Sukrara") and m is not None:
            # a type's name stands in the library as it is, with a zero behind it
            found = sorted(t for t in debug if t.encode() + b"\0" in data)
            if found:
                out.append("%s has made-up data in it: %s" % (name, ", ".join(found)))
    return out


def folder_files(folder):
    out = {}
    for d, _, names in os.walk(folder):
        for n in names:
            path = os.path.join(d, n)
            with open(path, "rb") as f:
                out[os.path.relpath(path, folder).replace(os.sep, "/")] = f.read()
    return out


def package_problems(path, built, pid, version, arch):
    """What is wrong in a package: it has to say what it is, and hold the build that was looked at, byte for byte."""
    out = []
    inside = "lib/app/"
    # vpk's own: the updater, what starts the app from its folder, and what the package says of itself
    added = {"Squirrel.exe", "sq.version", MAIN_EXE[:-4] + "_ExecutionStub.exe"}
    left_out = re.compile(r"(^|/)createdump\.exe$")
    with zipfile.ZipFile(path) as z:
        try:
            spec = z.read(pid + ".nuspec").decode("utf-8")
        except KeyError:
            return ["it has no %s.nuspec" % pid]
        for name, want in (("id", pid), ("version", version), ("machineArchitecture", arch), ("mainExe", MAIN_EXE)):
            m = re.search(r"<%s>([^<]*)</%s>" % (name, name), spec)
            if not m or m.group(1) != want:
                out.append("it says %s = %s, not %s" % (name, m.group(1) if m else "nothing", want))
        have = {n[len(inside):]: z.read(n) for n in z.namelist() if n.startswith(inside) and not n.endswith("/")}
    for name in sorted(set(built) - set(have)):
        if not left_out.search(name):
            out.append("%s isn't in it" % name)
    for name in sorted(set(have) - set(built) - added):
        out.append("%s is in it and wasn't built" % name)
    out += ["%s isn't the one that was built" % n for n in sorted(set(have) & set(built)) if have[n] != built[n]]
    out += ["the updater is missing"] if "Squirrel.exe" not in have else []
    return out


# MARK: the logic

LOGIC = "logic/"
# what the app starts (LogicCommand), and what its makers' makers ask to be passed on
LOGIC_NEEDS = ("bin/java.exe", "lib/logic.jar", "THIRD-PARTY-NOTICES.txt")


def logic_of(path, work):
    """The logic at `path`, a folder or a zip of it, as a folder, with what it says of itself and the zip's SHA-256 (None for a
    folder): the release session compares that with GitHub's own record of the run that built it."""
    said_by = None
    if os.path.isfile(path):
        said_by = sha256(path)
        with zipfile.ZipFile(path) as z:
            z.extractall(work)
        path = work
    # GitHub's zip has the folder's content, or the folder
    if not os.path.exists(os.path.join(path, "build.json")) and os.path.isdir(os.path.join(path, "logic")):
        path = os.path.join(path, "logic")
    try:
        said = json.loads(read(path, "build.json"))
    except (OSError, ValueError):
        raise Refused("%s doesn't say what it is: no build.json that can be read" % path)
    return path, said, said_by


# The Java that a release may carry, by its major version: from here on. 21.0.13.1 cures CVE-2026-114938 ("java4shell": what someone
# sends can run code on the PC). Raise it with every cure that concerns what the logic does (it decodes what servers send).
JAVA_LEAST = {21: (21, 0, 13, 1), 25: (25, 0, 5, 1)}

# The JDK whose Java goes into the app, fetched from its makers by GitHub's machine (`fetch-jdk`): Microsoft's build of OpenJDK. The
# machine's own is Temurin 21.0.13.1+2 of 2026-11-20, which still trusts emSign Root CA - G1 (DISTRUSTED), and whose makers haven't said what
# happened to their servers on 2026-12-24. Microsoft released its 21.0.13.1 twice, the second time only for that list of authorities
# ("21.0.13.1-1", 2026-11-27): https://learn.microsoft.com/java/openjdk/release-notes#november-2026-cpu-re-spin. actions/setup-java knows
# Microsoft's only up to 21.0.11, so a new one is written here by hand: apps/windows/RELEASE.md > The Java that ships.
JDK = {
    "url": "https://aka.ms/download-jdk/microsoft-jdk-21.0.13.1-1-windows-x64.zip",
    # as https://learn.microsoft.com/java/openjdk/download says it (its .sha256sum.txt), read on 2026-12-25; the zip's signature is of
    # "Microsoft Java Engineering", B602 4333 84B8 9913 0292 4D82 3553 1D31 5B21 C189
    "sha256": "206e1fff36e6651cf3317901f185b66e755b4a4cbac916260b3595444deb5452",
}

# The very JDKs a release may be made with, by `tree_sha256` of their whole folder: what it is, where it came from. A new one is written
# here once someone has compared it with what its makers published (`jdk <folder>` says its checksum).
JDKS = {
    "c2c4656922a0b3519db0c8f9ee61d23590891bc21ea0d4f07aea04262e3c3f53": "Microsoft's 21.0.13.1-1 for Windows x64, the zip of JDK",
}

# Authorities that no Java in the app may trust any more: whoever has a key of theirs can pass for LibreLinkUp or CareLink.
DISTRUSTED = {
    "emSign Root CA - G1": "eMudhra's, keys of whose came out in October 2026 (Mozilla's NSS 3.134, 2026-11-18)",
}


# the pauses between the tries (s): the makers' servers hand out an error page at times
JDK_AGAIN = (5, 15, 40, 90)


def fetch_jdk(out, jdk=None, sleep=time.sleep):
    """Leaves JDK's zip at `out`. Anything else is refused and not kept, however often it is asked for: `what_came` says what it was,
    for an error page is nothing to worry about, and a whole zip that is another one is."""
    jdk = jdk or JDK
    came = []
    for pause in (0,) + JDK_AGAIN:
        if pause:
            print("%s; again in %d s" % (came[-1], pause), flush=True)
            sleep(pause)
        try:
            with urllib.request.urlopen(jdk["url"], timeout=120) as answer:
                with open(out, "wb") as f:
                    shutil.copyfileobj(answer, f)
                if sha256(out) == jdk["sha256"]:
                    print("%s, %d MB, as its makers published it" % (jdk["url"], os.path.getsize(out) >> 20))
                    return
                came.append(what_came(out, answer))
        except (OSError, http.client.HTTPException) as e:  # no answer, or one cut short; urllib's own errors are OSErrors
            came.append("no file: %s" % e)
        if os.path.exists(out):
            os.remove(out)
    raise Refused("%s isn't the one it was: another checksum, or none, %d times\n  %s" % (jdk["url"], len(came), "\n  ".join(came)))


def what_came(path, answer):
    """What was fetched in place of the file that was asked for."""
    size, told = os.path.getsize(path), answer.headers.get("Content-Length")
    with open(path, "rb") as f:
        first = f.read(60)
    if told and told.isdigit() and int(told) != size:
        kind = "CUT SHORT, of %s bytes" % told
    elif first[:4] == b"PK\x03\x04" and zipfile.is_zipfile(path):
        kind = "A WHOLE ZIP, BUT ANOTHER ONE: compare it with what its makers publish before anything else"
    else:
        kind = "no zip, an error page by the look of it"
    return "%s: %d bytes, HTTP %s, %s, from %s, checksum %s, begins with %r" % (
        kind, size, getattr(answer, "status", None), answer.headers.get("Content-Type"), answer.geturl().split("?")[0], sha256(path), first)


def distrusted(folder):
    """Those of DISTRUSTED that the Java in `folder` still trusts; None = its list says nothing we can read."""
    path = os.path.join(folder, "lib", "security", "cacerts")
    if not os.path.exists(path):
        return None
    with open(path, "rb") as f:
        them = f.read()
    # the names stand in it as they are; that one of every such list is found says that this is still so
    return [n for n in DISTRUSTED if n.encode() in them] if b"ISRG Root X1" in them else None


def tree_sha256(folder):
    """One checksum of a folder: of every file in it, by its path."""
    files = sorted((os.path.relpath(os.path.join(d, n), folder).replace(os.sep, "/"), os.path.join(d, n))
                   for d, _, names in os.walk(folder) for n in names)
    return hashlib.sha256("".join("%s  %s\n" % (sha256(path), name) for name, path in files).encode()).hexdigest()


def java_problem(said):
    """Why a release can't carry the Java `said` names, "21.0.13.1"; None = it can."""
    if not re.fullmatch(r"\d+(\.\d+)*", said or ""):
        return "it doesn't say which Java it has"
    version = tuple(int(n) for n in said.split("."))
    least = JAVA_LEAST.get(version[0])
    if least is None:
        return "nobody has looked yet from which version on Java %d is safe (JAVA_LEAST)" % version[0]
    return None if version >= least else "its Java %s has known holes: %s or later" % (said, ".".join(map(str, least)))


def logic_problems(files, said, commit, page):
    """Why this logic ([] = it may) can't go into a release of `commit`, whose app speaks version `page` of docs/67."""
    out = []
    if said.get("kind") != "release":
        out.append("it is a %s build: only a release build has no made-up readings in it" % said.get("kind"))
    if said.get("clean") is not True:
        out.append("it was built from a tree with changes")
    if said.get("commit") != commit:
        out.append("it was built from %s, the app from %s" % (str(said.get("commit"))[:8], commit[:8]))
    if said.get("page") != page:
        out.append("it speaks version %s of docs/67, the app %s" % (said.get("page"), page))
    if said.get("processor") not in ARCHS:
        out.append("it says no processor that is known: %s" % said.get("processor"))
    out += [p for p in [java_problem(said.get("java"))] if p]
    trusts = said.get("distrusted")
    if trusts is None:
        out.append("it doesn't say whom its Java trusts")
    out += ["its Java still trusts %s: %s" % (n, DISTRUSTED.get(n, "nobody may")) for n in trusts or []]
    if said.get("jdk") not in JDKS:
        out.append("nobody has looked at the JDK it was made with (%s): JDKS says which may go into a release" % said.get("jdk"))
    out += ["it has no %s" % n for n in LOGIC_NEEDS if n not in files]
    if not any(n.startswith("legal/") for n in files):
        out.append("it has no legal/: Java's licences")
    return out


OUR_JARS = ("logic.jar", "jrt-fs.jar")  # and Java's own, whose licences are in legal/
LOGIC_MAIN = "app/mauri/sukrara/desktop/"
JAR_NOTICE = re.compile(r"^(META-INF/(.+/)?(LICEN[SC]E|NOTICE|AL2\.0)|.+/NOTICE)(\.(txt|md))?$")
# the jars that bring no licence of their own: what their makers say on Maven Central and in their repositories
JARS = (
    (r"kotlin-stdlib|kotlinx-|atomicfu-|annotations-|skiko-|jbr-api-", "Copyright JetBrains s.r.o. and contributors", "Apache-2.0"),
    (r"okhttp-|okio-", "Copyright Square, Inc.", "Apache-2.0"),
    (r"nostr-sdk-jvm", "Copyright (c) 2022-2023 Yuki Kishimoto\nCopyright (c) 2023-2025 Rust Nostr Developers", "MIT"),
    (r"slf4j-api-", "Copyright (c) 2004-2017 QOS.ch", "MIT"),
)


def jar_notice(path):
    """What a jar's makers ask to be passed on; None = nobody has looked at it yet."""
    name, texts = os.path.basename(path), []
    with zipfile.ZipFile(path) as jar:
        for inside in sorted(n for n in jar.namelist() if JAR_NOTICE.match(n)):
            texts.append(jar.read(inside).decode("utf-8", "replace").strip())
    for jars, who, licence in JARS:
        if re.match(jars, name):
            texts += [who, licence_text(ROOT, "tools", "release", "licences", licence + ".txt")]
    return "\n\n".join(texts) or None


def logic_kind(jar):
    """"release" or "test", by the code in it."""
    with zipfile.ZipFile(jar) as z:
        ours = [n[len(LOGIC_MAIN):] for n in z.namelist() if n.startswith(LOGIC_MAIN)]
    # TestServers.kt and TestWorld.kt: their classes, and the clock that is told the time
    made_up = sorted(n for n in {re.split(r"[.$]", n)[0] for n in ours} if re.match(r"Test|MadeUp|ToldTime$", n))
    real = "ReleaseServersKt.class" in ours
    if real and made_up:
        raise Refused("the logic has the real servers and made-up things beside them: %s" % ", ".join(made_up))
    if not real and not made_up:
        raise Refused("the logic has neither the real servers nor a test build's: the script and its code no longer fit")
    return "release" if real else "test"


def describe_logic(root, folder):
    """The folder a build of the logic left says what it is (build.json), and has others' licences."""
    lib = os.path.join(folder, "lib")
    jars = [n for n in sorted(os.listdir(lib), key=str.lower) if n.endswith(".jar") and n not in OUR_JARS]
    texts = {n: jar_notice(os.path.join(lib, n)) for n in jars}
    silent = [n for n, t in texts.items() if not t]
    if silent:
        raise Refused("no licence found for: %s" % ", ".join(silent))
    same = {}
    for name in jars:
        same.setdefault(texts[name], []).append(name)
    line = "=" * 100
    out = ["The logic of Sukrara for Windows ships with these parts made by others, and with Java, whose own licences are in legal/.",
           "This is what their makers ask to be passed on.", ""]
    for text, names in same.items():
        out += [line] + names + [line, "", text, ""]
    write(os.path.join(folder, NOTICES), "\n".join(out).replace("\r\n", "\n") + "\n")

    # what a build leaves beside the sources isn't a change of them
    changed = [l for l in git(root, "status", "--porcelain", "--", "apps", "contracts")[1].splitlines() if not l.endswith(".log")]
    java = os.path.join(folder, "bin", "java.exe")
    with open(java if os.path.exists(java) else os.path.join(folder, "bin", "java"), "rb") as f:
        processor = {m: a for a, (_, m) in ARCHS.items()}.get(machine(f.read()))
    page = re.search(r"const val VERSION = (\d+)\n", read(root, LOGIC_PAGE))
    version = re.search(r'JAVA_VERSION="([^"]+)"', read(folder, "release"))
    # Gradle leaves beside the folder which JDK it took its Java from
    home = os.path.join(os.path.dirname(os.path.abspath(folder)), "jdk-home.txt")
    said = {"kind": logic_kind(os.path.join(lib, "logic.jar")), "commit": git(root, "rev-parse", "HEAD")[1], "clean": not changed,
            "page": int(page.group(1)) if page else None, "processor": processor, "java": version.group(1) if version else None,
            "jdk": tree_sha256(read("", home).strip()) if os.path.exists(home) else None, "distrusted": distrusted(folder)}
    write(os.path.join(folder, "build.json"), json.dumps(said, indent=2) + "\n")
    return said


def page_version(root):
    m = re.search(r"const int Version = (\d+);", read(root, PAGE_SOURCE))
    if not m:
        raise Refused("no version of docs/67 in %s: the script and the app no longer fit" % PAGE_SOURCE)
    return int(m.group(1))


def logics(paths, work, commit, page, dry_run):
    """{processor of the app: (folder, what it says, its zip's SHA-256)}; arm64 without its own gets the x64 one."""
    found = {}
    for i, path in enumerate(paths):
        folder, said, zipped = logic_of(path, os.path.join(work, str(i)))
        problems = logic_problems(folder_files(folder), said, commit, page)
        for p in problems:
            print("the logic at %s: %s" % (path, p), flush=True)
        if problems and not dry_run:
            raise Refused("the logic at %s can't be released" % path)
        if said.get("processor") in found:
            raise Refused("two logics for %s" % said["processor"])
        found[said.get("processor")] = (folder, said, zipped)
    if "x64" not in found:
        if dry_run and not paths:
            print("no logic: this build can't read glucose or alert, and a release would be refused", flush=True)
            return {}
        raise Refused("no logic for x64: without one the app can't read glucose or alert (--logic)")
    if "arm64" not in found:
        print("arm64 gets the x64 logic, which Windows runs emulated there", flush=True)
    return {arch: found.get(arch, found["x64"]) for arch in ARCHS}


# MARK: the licences of what ships

NOTICES = "THIRD-PARTY-NOTICES.txt"
NOTICE_FILE = re.compile(r"(?i)^(licen[sc]e|notice|third-party-notices)(\.(txt|md))?$")


def shipped_packages(assets, runtime):
    """The packages a build took something from that ships ({name: folder}), by NuGet's own list of that build."""
    homes = list(assets["packageFolders"])
    target = next((t for t in assets["targets"] if t.endswith("/" + runtime)), None)
    if target is None:
        raise Refused("the build has no list of its packages for %s" % runtime)
    out = {}
    for name, what in assets["targets"][target].items():
        files = [f for part in ("runtime", "native", "runtimeTargets") for f in what.get(part, {})]
        if what.get("type") == "package" and any(not f.endswith("_._") for f in files):
            path = assets["libraries"][name]["path"]
            out[name] = next((os.path.join(h, path) for h in homes if os.path.isdir(os.path.join(h, path))), None)
    return out


def licence_text(*path):
    """Others' texts are in whatever they were written in."""
    with open(os.path.join(*path), "rb") as f:
        data = f.read()
    try:
        return data.decode("utf-8-sig").strip()
    except UnicodeDecodeError:
        return data.decode("cp1252", "replace").strip()


def package_notice(name, folder):
    """What a package asks to be passed on with it: its own files, or the text of the licence it names with its copyright.
    None = it says nothing, and nobody may ship it before someone has looked."""
    if folder is None:
        return None
    own = [n for n in sorted(os.listdir(folder)) if NOTICE_FILE.match(n)]
    if own:
        return "\n\n".join(licence_text(folder, n) for n in own)
    spec = next((licence_text(folder, n) for n in os.listdir(folder) if n.endswith(".nuspec")), "")
    said = re.search(r"<license type=\"expression\">([^<]+)</license>", spec)
    text = os.path.join(os.path.dirname(os.path.abspath(__file__)), "licences", said.group(1) + ".txt") if said else ""
    if not os.path.exists(text):
        return None
    who = [m.group(1) for m in (re.search(r"<%s>([^<]+)</" % t, spec) for t in ("copyright", "authors")) if m]
    return "\n\n".join(who[:1] + [licence_text(text)])


EXCEPTION = "apps/windows/LICENSE-EXCEPTION.md"


def permission():
    """The words LICENSE-EXCEPTION.md adds to our own licence, as plain text."""
    text = licence_text(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))), *EXCEPTION.split("/"))
    words = [line[1:].strip() for line in text.splitlines() if line.startswith(">")]
    if not any("section 7" in w for w in words):
        raise Refused("%s has no words of a permission" % EXCEPTION)
    return "\n".join(words)


def notices(packages):
    """The file that ships with the app: every part that isn't ours, and what its makers ask. A part without a word of its
    licence stops the release."""
    texts = {name: package_notice(name, folder) for name, folder in packages.items()}
    silent = sorted(n for n, t in texts.items() if not t)
    if silent:
        raise Refused("no licence found for: %s" % ", ".join(silent))
    line = "=" * 100
    out = ["Sukrara for Windows is free software under the GNU GPL 3.0 or later: https://github.com/mauriciabad/sukrara", "",
           permission(), "",
           "It ships with parts made by others. This is what their makers ask to be passed on.", ""]
    for name in sorted(texts, key=str.lower):
        out += [line, name.replace("/", " "), line, "", texts[name], ""]
    return "\n".join(out).replace("\r\n", "\n") + "\n"


def write_notices(build, publish, runtime):
    """Into the app's folder, from the lists the build itself left."""
    with open(os.path.join(build, "obj", "Sukrara", "project.assets.json"), encoding="utf-8") as f:
        assets = json.load(f)
    packages = shipped_packages(assets, runtime)
    # .NET itself ships too: the app brings its own
    with open(os.path.join(publish, "Sukrara.runtimeconfig.json"), encoding="utf-8") as f:
        for part in json.load(f)["runtimeOptions"]["includedFrameworks"]:
            name = "%s.Runtime.%s/%s" % (part["name"], runtime, part["version"])
            packages[name] = next((p for p in (os.path.join(h, *name.lower().split("/"))
                                               for h in assets["packageFolders"]) if os.path.isdir(p)), None)
    write(os.path.join(publish, NOTICES), notices(packages))


# MARK: build

def run(args, cwd, env=None):
    print("$ " + " ".join(os.path.basename(a) if i == 0 else a for i, a in enumerate(args)), flush=True)
    if subprocess.run(args, cwd=cwd, env=env).returncode != 0:
        raise Refused("%s failed" % os.path.basename(args[0]))


def dotnet():
    """The .NET that has an SDK: a PC can have one more that only runs programs."""
    name = "dotnet" + (".exe" if os.name == "nt" else "")
    homes = [os.environ.get("DOTNET_ROOT"), os.path.dirname(shutil.which("dotnet") or ""),
             os.path.join(os.path.expanduser("~"), ".dotnet")]
    for home in homes:
        if home and os.path.isdir(os.path.join(home, "sdk")):
            return os.path.join(home, name)
    raise Refused("no .NET SDK (apps/windows/global.json says which; docs/DEVELOPMENT.md)")


def same_vpk(root):
    """vpk makes what the app's library reads: the two are one version."""
    tool = json.loads(read(root, WINDOWS + ".config/dotnet-tools.json"))["tools"]["vpk"]["version"]
    package = re.search(r'Include="Velopack" Version="([^"]+)"', read(root, WINDOWS + "Directory.Packages.props"))
    if not package or package.group(1) != tool:
        raise Refused("vpk is %s and the app's Velopack %s: they go together" % (tool, package and package.group(1)))


def build(root, out, dry_run, logic=()):
    if os.name != "nt":
        raise Refused("the build runs on Windows only (WinUI); `sign` is the step for the Mac")
    app, version = windows_app(root), read(root, WINDOWS + "VERSION").strip()
    versions.parse_version(version)
    problems = release_problems(root, app)
    for p in problems:
        print("%s: %s" % ("a release would be refused" if dry_run else "refusing", p), flush=True)
    if problems and not dry_run:
        raise Refused("a release is built from its release commit, with nothing changed")
    pid = package_id(root)
    same_vpk(root)
    debug = debug_types(root)
    if not debug:
        raise Refused("found no debug type in the sources: the search is broken, or there are none left")
    out = os.path.abspath(out or os.path.join(root, WINDOWS, "artifacts", "release", version))
    if os.path.isdir(out) and os.listdir(out):
        raise Refused("%s isn't empty: a release made again starts from nothing (delete it)" % out)
    windows, net = os.path.join(root, WINDOWS), dotnet()
    env = dict(os.environ, DOTNET_ROOT=os.path.dirname(os.path.realpath(net)), DOTNET_NOLOGO="1",
               DOTNET_CLI_TELEMETRY_OPTOUT="1", DOTNET_ROLL_FORWARD="Major")
    run([net, "tool", "restore"], windows, env)
    commit, icon = git(root, "rev-parse", "HEAD")[1], icon_picture(root)
    halves = logics(logic, os.path.join(out, "work", "logic"), commit, page_version(root), dry_run)
    files = []
    for arch, (platform, _) in ARCHS.items():
        work = os.path.join(out, "work", arch)
        publish = os.path.join(work, "app")
        # a development build never says it is a release (AppBuild)
        says = [] if dry_run else ["-p:SukraraBuild=release"]
        run([net, "publish", "src/Sukrara/Sukrara.csproj", "-c", "Release", "-v", "q", "-p:Platform=" + platform,
             "-p:ArtifactsPath=" + os.path.join(work, "build"), "-o", publish] + says, windows, env)
        write_notices(os.path.join(work, "build"), publish, "win-" + arch)
        half = halves.get(arch)
        if half:
            shutil.copytree(half[0], os.path.join(publish, LOGIC))
        built = folder_files(publish)
        stop("the %s build" % arch, file_problems(built, arch, version, debug, half and half[1].get("processor"), icon=icon))
        packed = os.path.join(work, "packed")
        # Sukrara has no code of Velopack's in Main, which vpk looks for: Velopack runs a version with a hook's argument, and
        # LaunchPlan.FromInstaller and InstallHooks answer it, tested. No desktop icon: the Start menu is enough.
        run([net, "vpk", "--yes", "--skip-updates", "pack", "--skipVeloAppCheck", "--packId", pid, "--packVersion", version,
             "--packDir", publish, "--outputDir", packed, "--runtime", "win-" + arch, "--channel", "win-" + arch,
             "--icon", os.path.join(root, ICON), "--mainExe", MAIN_EXE, "--packTitle", "Sukrara", "--packAuthors", "Maurici Abad", "--aumid",
             constant(read(root, IDS_SOURCE), "AppID"), "--shortcuts", "StartMenuRoot", "--noPortable", "--delta", "None"],
            windows, env)
        package = one(packed, "-full.nupkg")
        with open(one(packed, "-Setup.exe"), "rb") as f:
            stop("the %s installer" % arch, [] if icon in f.read() else ["it has Windows' general icon, not Sukrara's"])
        stop("the %s package" % arch, package_problems(package, built, pid, version, arch))
        for kind, source in (("nupkg", package), ("Setup.exe", one(packed, "-Setup.exe"))):
            name = "Sukrara-%s-%s%s" % (version, arch, ".nupkg" if kind == "nupkg" else "-Setup.exe")
            shutil.move(source, os.path.join(out, name))
            files.append({"name": name, "kind": kind, "arch": arch, "size": os.path.getsize(os.path.join(out, name)),
                          "sha256": sha256(os.path.join(out, name))})
        print("%s: %d files, %.0f MB, checked" % (arch, len(built), sum(map(len, built.values())) / 1e6), flush=True)
    shutil.rmtree(os.path.join(out, "work"))
    write(os.path.join(out, "SHA256SUMS.txt"), "".join("%s  %s\n" % (f["sha256"], f["name"]) for f in files))
    release = {"version": version, "commit": commit, "dryRun": dry_run, "files": files,
               "logic": {arch: dict(said, sha256=zipped) for arch, (_, said, zipped) in halves.items()}}
    write(os.path.join(out, "release.json"), json.dumps(release, indent=2) + "\n")
    if dry_run:
        # the feed as `sign` would write it, with no signature: the app refuses it
        feed = os.path.join(out, "appcast-windows.xml")
        write_items(root, feed, release, {f["name"]: "A" * 86 + "==" for f in files})
        print("a dry run: nothing of it is signed, and nothing can be released from it")
    else:
        print("next, the owner's step, on the Mac with the key: python3 tools/release/windows-release.py sign %s" % out)
    for f in files:
        print("%s  %.1f MB" % (os.path.join(out, f["name"]), f["size"] / 1e6))


def stop(what, problems):
    if problems:
        raise Refused("%s can't be released:\n  %s" % (what, "\n  ".join(problems)))


def one(folder, end):
    found = [n for n in os.listdir(folder) if n.endswith(end)]
    if len(found) != 1:
        raise Refused("vpk left %d files *%s" % (len(found), end))
    return os.path.join(folder, found[0])


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for piece in iter(lambda: f.read(1 << 20), b""):
            h.update(piece)
    return h.hexdigest()


def write(path, text):
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


# MARK: the Microsoft Store's package

MANIFEST = WINDOWS + "package/Package.appxmanifest"
STORE_PROGRAMS = PROGRAMS + ("Sukrara.Widget.exe",)
# Written for a package (docs/66 › The package), and not seen yet in an installed one as it is now. Until somebody has, none may reach
# anyone: it might alert nobody and look as if it did. One goes from here once it was seen working, with where and when in docs/66 ›
# What the release script still waits for.
STORE_WAITS = (
    "alerts: the sound of one from an installed package, and its buttons and its x pressed by hand",
    "Start with Windows turned off in the Task Manager: the switch says so and opens that page",
)
LEAST_WINDOWS = 26100  # Windows 11 24H2: from there on the Store waits for a running app that asks for it (UpdateWhileInUse)


def store_version(version):
    """The package's version of Sukrara's: the Store takes none that begins with 0 and keeps the fourth number for itself, so
    0.1.0 is 1.1.0.0 there and 1.0.0 will be 2.0.0.0 (Package.targets, MicrosoftStore.Ours)."""
    major, minor, patch = (int(n) for n in version.split("."))
    return "%d.%d.%d.0" % (major + 1, minor, patch)


def family_name(name, publisher):
    """What Windows calls a package of this name and publisher."""
    bits = "".join("{:08b}".format(b) for b in hashlib.sha256(publisher.encode("utf-16-le")).digest()[:8]) + "0"
    return "%s_%s" % (name, "".join("0123456789abcdefghjkmnpqrstvwxyz"[int(bits[i:i + 5], 2)] for i in range(0, 65, 5)))


def manifest_problems(manifest, version, arch, family):
    """What is wrong in what the package says of itself (its AppxManifest.xml, as text), once the build has filled it in.
    `family`: the name the app's own code knows it by."""
    out = []
    identity = re.search(r"<Identity ([^>]*)>", manifest)
    says = dict(re.findall(r'(\w+)="([^"]*)"', identity.group(1))) if identity else {}
    named = family_name(says.get("Name", ""), says.get("Publisher", ""))
    if named != family:
        out.append("it is %s to Windows, and the app takes itself for %s" % (named, family))
    for name, want in (("Version", store_version(version)), ("ProcessorArchitecture", arch)):
        if says.get(name) != want:
            out.append("it says %s = %s, not %s" % (name, says.get(name), want))
    if not re.search(r"<uap17:UpdateWhileInUse>defer</uap17:UpdateWhileInUse>", manifest):
        out.append("the Store would close it for an update: no UpdateWhileInUse = defer")
    least = re.search(r'<TargetDeviceFamily [^>]*MinVersion="10\.0\.(\d+)\.', manifest)
    if not least or int(least.group(1)) < LEAST_WINDOWS:
        out.append("it installs on a Windows that closes it for an update: MinVersion under 10.0.%d" % LEAST_WINDOWS)
    return out


def tool(assets, package, name):
    """A program of a build package, as NuGet has it here."""
    where = next((v["path"] for k, v in assets["libraries"].items() if k.lower().startswith(package + "/")), None)
    for home in assets["packageFolders"] if where else ():
        for folder, _, names in os.walk(os.path.join(home, where, "bin")):
            if name in names and os.path.basename(folder) == "x64":
                return os.path.join(folder, name)
    raise Refused("no %s in %s: the build brings it" % (name, package))


def package(root, out, dry_run, logic=()):
    """The Store's version, once a processor: built with its manifest and the widgets' program, then packed again with the
    logic and the others' licences; both in one file to upload. Installs, registers and signs nothing: the Store signs what the
    owner uploads."""
    if os.name != "nt":
        raise Refused("the package is made on Windows only")
    app, version = windows_app(root), read(root, WINDOWS + "VERSION").strip()
    problems = release_problems(root, app) + ["waits for %s" % w for w in STORE_WAITS]
    for p in problems:
        print("%s: %s" % ("a release would be refused" if dry_run else "refusing", p), flush=True)
    if problems and not dry_run:
        raise Refused("the Store's version can't be released yet")
    out = os.path.abspath(out or os.path.join(root, WINDOWS, "artifacts", "store", version))
    if os.path.isdir(out) and os.listdir(out):
        raise Refused("%s isn't empty (delete it)" % out)
    windows, net = os.path.join(root, WINDOWS), dotnet()
    env = dict(os.environ, DOTNET_ROOT=os.path.dirname(os.path.realpath(net)), DOTNET_NOLOGO="1",
               DOTNET_CLI_TELEMETRY_OPTOUT="1")
    halves = logics(logic, os.path.join(out, "work", "logic"), git(root, "rev-parse", "HEAD")[1], page_version(root), dry_run)
    family, packages = constant(read(root, IDS_SOURCE), "PackageFamily"), []
    for arch, (platform, _) in ARCHS.items():
        work = os.path.join(out, "work", arch)
        made, layout = os.path.join(work, "build"), os.path.join(work, "app")
        says = [] if dry_run else ["-p:SukraraBuild=release"]
        run([net, "build", "src/Sukrara/Sukrara.csproj", "-c", "Release", "-v", "q", "-p:Platform=" + platform,
             "-p:ArtifactsPath=" + made, "-p:SukraraPackaged=true"] + says, windows, env)
        packed = [os.path.join(d, n) for d, _, ns in os.walk(os.path.join(made, "package")) for n in ns if n.endswith(".msix")]
        if len(packed) != 1:
            raise Refused("the build left %d packages" % len(packed))
        unpack(packed[0], layout)
        write_notices(made, layout, "win-" + arch)
        half = halves.get(arch)
        if half:
            shutil.copytree(half[0], os.path.join(layout, LOGIC))
        built = folder_files(layout)
        bad = file_problems(built, arch, version, debug_types(root), half and half[1].get("processor"), STORE_PROGRAMS,
                            icon_picture(root))
        stop("the %s package" % arch, bad + manifest_problems(built["AppxManifest.xml"].decode("utf-8-sig"), version, arch, family))
        with open(os.path.join(made, "obj", "Sukrara", "project.assets.json"), encoding="utf-8") as f:
            makeappx = tool(json.load(f), "microsoft.windows.sdk.buildtools", "makeappx.exe")
        # it reads the manifest as Windows does, and refuses one that Windows wouldn't take
        done = os.path.join(out, "Sukrara-%s-%s.msix" % (version, arch))
        packages.append(done)
        p = subprocess.run([makeappx, "pack", "/o", "/d", layout, "/p", done], capture_output=True, text=True, errors="replace")
        if p.returncode != 0:
            raise Refused("makeappx: %s" % " ".join(l for l in p.stdout.splitlines() if "rror" in l))
        print("%s: %d files, %.0f MB, unsigned" % (done, len(built), os.path.getsize(done) / 1e6), flush=True)
        shutil.rmtree(work)
    shutil.rmtree(os.path.join(out, "work"), ignore_errors=True)
    upload = os.path.join(out, "Sukrara-%s.msixupload" % version)
    one_upload(packages, upload)
    print("%s: what is uploaded, %.0f MB" % (upload, os.path.getsize(upload) / 1e6), flush=True)


def one_upload(packages, upload):
    """The file Partner Center asks for: a zip with the package of each processor. They are compressed already."""
    with zipfile.ZipFile(upload, "w", zipfile.ZIP_STORED) as z:
        for path in packages:
            z.write(path, os.path.basename(path))


def unpack(path, folder):
    """A package's files as they are installed, without what packing adds."""
    with zipfile.ZipFile(path) as z:
        for name in z.namelist():
            to = urllib.parse.unquote(name)
            if to in ("AppxBlockMap.xml", "AppxSignature.p7x", "[Content_Types].xml") or to.endswith("/"):
                continue
            where = os.path.join(folder, *to.split("/"))
            os.makedirs(os.path.dirname(where), exist_ok=True)
            with open(where, "wb") as f:
                f.write(z.read(name))


# MARK: sign

def signed(key, data, signature):
    """Whether `signature` is `key`'s of `data` (Ed25519, RFC 8032 §6): the check the app does, with the app's key, so a
    package signed with another one is found here and not by everyone's updater. Public values only."""
    p, q = 2 ** 255 - 19, 2 ** 252 + 27742317777372353535851937790883648493
    d = -121665 * pow(121666, p - 2, p) % p

    def add(a, b):
        e = (a[1] - a[0]) * (b[1] - b[0]) % p
        f = (a[1] + a[0]) * (b[1] + b[0]) % p
        g, h = 2 * a[3] * b[3] * d % p, 2 * a[2] * b[2] % p
        e, f, g, h = f - e, h - g, h + g, f + e
        return (e * f % p, g * h % p, f * g % p, e * h % p)

    def times(n, a):
        o = (0, 1, 1, 0)
        while n:
            if n & 1:
                o = add(o, a)
            a, n = add(a, a), n >> 1
        return o

    def point(raw):
        y = int.from_bytes(raw, "little")
        sign, y = y >> 255, y & ((1 << 255) - 1)
        if y >= p:
            return None
        x2 = (y * y - 1) * pow(d * y * y + 1, p - 2, p) % p
        x = pow(x2, (p + 3) // 8, p)
        if (x * x - x2) % p:
            x = x * pow(2, (p - 1) // 4, p) % p
        if (x * x - x2) % p or (x == 0 and sign):
            return None
        x = p - x if x & 1 != sign else x
        return (x, y, 1, x * y % p)

    if len(key) != 32 or len(signature) != 64:
        return False
    a, r, s = point(key), point(signature[:32]), int.from_bytes(signature[32:], "little")
    if a is None or r is None or s >= q:
        return False
    h = int.from_bytes(hashlib.sha512(signature[:32] + key + data).digest(), "little") % q
    base = point((4 * pow(5, p - 2, p) % p).to_bytes(32, "little"))
    left, right = times(s, base), add(r, times(h, a))
    return (left[0] * right[2] - right[0] * left[2]) % p == 0 and (left[1] * right[2] - right[1] * left[2]) % p == 0


def signer(root, key_file):
    """What signs a file with the app's update key and hands back the signature, checked with the key that is in the app:
    another key's, or none, is refused before anything is published."""
    key = public_key(root)
    if key is None:
        raise Refused("the app has no update key (%s)" % KEY_SOURCE)
    if key_file and os.path.realpath(key_file).startswith(os.path.realpath(root) + os.sep):
        raise Refused("the key is inside the repository: it is kept outside, and never committed")
    tool = os.path.join(root, "apps/macos/.build/artifacts/sparkle/Sparkle/bin/sign_update")
    if not os.path.exists(tool):
        raise Refused("no sign_update here (%s). Signing is the owner's step, on the Mac that has the key; there, `swift build` "
                      "in apps/macos once brings Sparkle's tools" % tool)
    whose = ["--ed-key-file", key_file] if key_file else ["--account", ACCOUNT]

    def one_file(path):
        p = subprocess.run([tool] + whose + ["-p", path], capture_output=True, text=True)
        signature = p.stdout.strip()
        if p.returncode != 0:
            # with a key file nothing of what the tool prints goes on: it has read the key
            raise Refused("sign_update failed with that key file" if key_file else
                          "sign_update failed: is the key %s in the keychain? %s" % (ACCOUNT, p.stderr.strip()))
        with open(path, "rb") as data:
            if not signed(key, data.read(), base64.b64decode(signature)):
                raise Refused("%s was signed with another key than the app's (%s)" % (os.path.basename(path), KEY_SOURCE))
        return signature
    return one_file


def ready(root):
    """Whether this commit is a release's, as a step's output `release` for GitHub (GITHUB_OUTPUT): its job runs also over
    commits that aren't, such as the ones after a release whose run was red, and builds nothing for those."""
    problems = release_problems(root, windows_app(root))
    for p in problems:
        print("not a release: %s" % p)
    if os.environ.get("GITHUB_OUTPUT"):
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as f:
            f.write("release=%s\n" % ("false" if problems else "true"))
    return not problems


def check_key(root, key_file):
    """Signs a file made for it: a release whose updates no Sukrara would take never starts."""
    sign_one = signer(root, key_file)
    with tempfile.TemporaryDirectory() as home:
        path = os.path.join(home, "a file to sign")
        write(path, "Sukrara")
        sign_one(path)
    print("this Mac's update key is the one Sukrara for Windows has")


def built_here(root, release):
    """Refuses files that this checkout's history didn't make: a fork's pull request has a run of its own on GitHub, whose files
    look the same. The commit that made them must be in this history, and be the version's there."""
    commit, version = release["commit"], release["version"]
    if not re.fullmatch(r"[0-9a-f]{40}", commit) or git(root, "merge-base", "--is-ancestor", commit, "HEAD")[0] != 0:
        raise Refused("the files were built from %s, which isn't in this checkout's history" % commit[:8])
    if git(root, "show", "%s:%sVERSION" % (commit, WINDOWS))[1].strip() != version:
        raise Refused("the files say %s, and their commit %s doesn't" % (version, commit[:8]))


def feed_has(root, folder, feed):
    """Whether the feed names these very files of the version, each with a signature of the app's key: then nothing is signed
    again. One built anew has another content under the same name, often of the same size."""
    release, key = json.loads(read(folder, "release.json")), public_key(root)
    path = os.path.join(root, feed)
    text = read(root, feed) if os.path.exists(path) else ""
    items = {}
    for item in re.findall(r"<item>\s*<title>Sukrara %s \(\w+\)</title>(.*?)</item>" % re.escape(release["version"]), text, re.S):
        e = re.search(r'<enclosure url="([^"]+)" length="(\d+)"[^>]*?sparkle:edSignature="([^"]+)"', item, re.S)
        if e:
            items[e.group(1).rsplit("/", 1)[-1]] = (int(e.group(2)), e.group(3))
    wanted = [f["name"] for f in release["files"] if f["kind"] == "nupkg"]
    if key is None or sorted(items) != sorted(wanted):
        return False
    for name in wanted:
        length, signature = items[name]
        with open(os.path.join(folder, name), "rb") as f:
            data = f.read()
        if len(data) != length or not signed(key, data, base64.b64decode(signature)):
            return False
    return True


def sign(root, folder, key_file, feed):
    release = json.loads(read(folder, "release.json"))
    if release["dryRun"]:
        raise Refused("%s is a dry run's: it may be any tree's build" % folder)
    for f in release["files"]:
        path = os.path.join(folder, f["name"])
        if not os.path.exists(path) or sha256(path) != f["sha256"]:
            raise Refused("%s isn't the file that was built" % f["name"])
    built_here(root, release)
    sign_one = signer(root, key_file)
    # people compare an installer's checksum; only what the app installs by itself is signed
    signatures = {f["name"]: sign_one(os.path.join(folder, f["name"])) for f in release["files"] if f["kind"] == "nupkg"}
    write_items(root, os.path.join(root, feed), release, signatures)
    print("%s has %s. Next: the GitHub release %s with every file of %s, then commit the feed." % (
        feed, release["version"], windows_app(root)["tag"] + release["version"], folder))


HEAD = """<?xml version="1.0" encoding="utf-8"?>
<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
<!-- The update feed of Sukrara for Windows, GitHub version: https://sukrara.mauri.app/appcast-windows.xml. Written by
     tools/release/windows-release.py; commit it once the GitHub release is published, so no item names a download that isn't
     there yet. An item per version and processor. Never edit an item's signature or length by hand. -->
<rss version="2.0" xmlns:sparkle="http://www.andymatuschak.org/xml-namespaces/sparkle">
  <channel>
    <title>Sukrara for Windows</title>
    <link>https://sukrara.mauri.app/windows/</link>
    <description>Updates of Sukrara for Windows (the GitHub version).</description>
    <language>en</language>
  </channel>
</rss>
"""


def feed_item(app, version, file, signature, notes, date):
    """One item, as appcast.py's, with the processor it is for."""
    release = "%s/releases/tag/%s%s" % (appcast.REPO, app["tag"], version)
    lines = [
        "    <item>",
        "      <title>Sukrara %s (%s)</title>" % (version, file["arch"]),
        "      <pubDate>%s</pubDate>" % date,
        "      <sparkle:version>%d</sparkle:version>" % versions.version_code(version),
        "      <sparkle:shortVersionString>%s</sparkle:shortVersionString>" % version,
        "      <sparkle:minimumSystemVersion>%s</sparkle:minimumSystemVersion>" % MIN_WINDOWS,
        "      <sparkle:fullReleaseNotesLink>%s</sparkle:fullReleaseNotesLink>" % release,
    ]
    if notes:
        lines.append("      <description><![CDATA[%s]]></description>" % notes.replace("]]>", "]]&gt;"))
    lines += [
        '      <enclosure url="%s/releases/download/%s%s/%s" length="%d" type="application/octet-stream"' % (
            appcast.REPO, app["tag"], version, file["name"], file["size"]),
        '        sparkle:os="windows-%s" sparkle:edSignature="%s"/>' % (file["arch"], signature),
        "    </item>",
    ]
    return "\n".join(lines) + "\n"


def notes_of(app, changelog, version):
    """The changelog entry as HTML by appcast.py, which writes the Mac's: its tag and folder are module constants, so they
    are the Windows app's while it runs (docs/66 proposes arguments)."""
    was = appcast.TAG, appcast.MAC_DIR
    appcast.TAG, appcast.MAC_DIR = app["tag"], os.path.dirname(app["changelog"])
    try:
        return appcast.notes(changelog, version)
    finally:
        appcast.TAG, appcast.MAC_DIR = was


def write_items(root, feed, release, signatures, date=None):
    """The version's items into the feed, newest first; the same version's go (a release made again)."""
    app, version = windows_app(root), release["version"]
    changelog = os.path.join(root, app["changelog"])
    notes = notes_of(app, read(root, app["changelog"]), version) if os.path.exists(changelog) else None
    date = date or email.utils.formatdate(usegmt=True)
    text = read(os.path.dirname(feed), os.path.basename(feed)) if os.path.exists(feed) else HEAD
    text = re.sub(r"    <item>\n      <title>Sukrara %s \(\w+\)</title>\n.*?    </item>\n" % re.escape(version), "", text,
                  flags=re.S)
    items = "".join(
        feed_item(app, version, f, signatures[f["name"]], notes, date) for f in release["files"] if f["kind"] == "nupkg")
    at = text.find("    <item>")
    at = at if at >= 0 else text.find("  </channel>")
    if at < 0:
        raise Refused("%s has no <channel>" % feed)
    write(feed, text[:at] + items + text[at:])


def matters(feed, version):
    """Marks `version`'s items in the feed: it cures something that keeps the ones before from alerting, and Windows says so on every PC
    that has one of them (docs/66 "An update that matters"). Not signed, nor is anything else in the feed: it installs nothing."""
    text = read(os.path.dirname(feed), os.path.basename(feed))
    mark = "      <sparkle:criticalUpdate/>\n"
    items = re.findall(r"    <item>\n      <title>Sukrara %s \(\w+\)</title>\n.*?    </item>\n" % re.escape(version), text, re.S)
    if not items:
        raise Refused("%s has no %s" % (feed, version))
    for item in items:
        if mark not in item:
            text = text.replace(item, item.replace("      <enclosure", mark + "      <enclosure", 1))
    write(feed, text)
    print("%s matters now, in %d items" % (version, len(items)))


def main(argv):
    p = argparse.ArgumentParser(description="Makes a release of Sukrara for Windows; publishes nothing.")
    steps = p.add_subparsers(dest="step", required=True)
    b = steps.add_parser("build", help="on Windows: build, pack and check")
    b.add_argument("--out", help="an empty folder (default: apps/windows/artifacts/release/<version>)")
    b.add_argument("--logic", action="append", default=[], metavar="ZIP",
                   help="the other half of the app (docs/67), built on GitHub from the same commit; once a processor")
    b.add_argument("--dry-run", action="store_true", help="from any tree, to try it; nothing in it can be released")
    m = steps.add_parser("package", help="on Windows: the Microsoft Store's version, unsigned")
    m.add_argument("--out", help="an empty folder (default: apps/windows/artifacts/store/<version>)")
    m.add_argument("--logic", action="append", default=[], metavar="ZIP", help="as for `build`")
    m.add_argument("--dry-run", action="store_true", help="from any tree, to look at it; nothing in it can be released")
    g = steps.add_parser("logic", help="where the logic is built: its folder says what it is, with others' licences")
    g.add_argument("folder", help="what `./gradlew kit` left: apps/windows/logic/build/logic")
    g.add_argument("--root", default=ROOT, help="the checkout it was built from (default: this one)")
    s = steps.add_parser("sign", help="on the Mac with the key: sign and write the feed")
    s.add_argument("folder", help="what `build` left")
    s.add_argument("--key-file", help="Sparkle's private key file, outside the repository (default: the keychain)")
    s.add_argument("--feed", default=FEED)
    i = steps.add_parser("signed", help="does the feed have these very files, signed with the app's key? (exit 1: it doesn't)")
    i.add_argument("folder", help="what `build` left")
    i.add_argument("--feed", default=FEED)
    c = steps.add_parser("matters", help="this version cures something that keeps the ones before from alerting: Windows tells everybody")
    c.add_argument("version")
    c.add_argument("--feed", default=FEED)
    steps.add_parser("ready", help="on GitHub: is this commit a release's? The step's output `release` says it")
    f = steps.add_parser("fetch-jdk", help="fetches the JDK whose Java ships (JDK)")
    f.add_argument("out", help="where its zip goes")
    j = steps.add_parser("jdk", help="a JDK's checksum, for JDKS")
    j.add_argument("folder", help="the JDK's own: the one with bin and release in it")
    k = steps.add_parser("key", help="on that Mac: is its update key the one the app has?")
    k.add_argument("--key-file", help="as for `sign`")
    a = p.parse_args(argv)
    try:
        if a.step == "build":
            build(ROOT, a.out, a.dry_run, a.logic)
        elif a.step == "package":
            package(ROOT, a.out, a.dry_run, a.logic)
        elif a.step == "logic":
            said = describe_logic(os.path.abspath(a.root), a.folder)
            print(json.dumps(said))
            for name in said["distrusted"] or []:
                raise Refused("its Java still trusts %s: %s" % (name, DISTRUSTED[name]))
            # what is tested on GitHub is what ships
            if os.environ.get("GITHUB_ACTIONS") and said["jdk"] not in JDKS:
                raise Refused("it was made with another JDK than the one that ships (%s)" % said["jdk"])
        elif a.step == "fetch-jdk":
            fetch_jdk(a.out)
        elif a.step == "jdk":
            print(tree_sha256(a.folder))
        elif a.step == "matters":
            matters(a.feed, a.version)
        elif a.step == "ready":
            print("this commit is a release's" if ready(ROOT) else "nothing to build here")
        elif a.step == "signed":
            sys.exit(0 if feed_has(ROOT, a.folder, a.feed) else 1)
        elif a.step == "key":
            check_key(ROOT, a.key_file)
        else:
            sign(ROOT, a.folder, a.key_file, a.feed)
    except (Refused, ValueError) as e:
        sys.exit("windows-release.py: %s" % e)


if __name__ == "__main__":
    main(sys.argv[1:])
