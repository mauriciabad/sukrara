#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""apps/ios/App/Licences/Licences.txt (Settings › About › Licenses): the licences of everything of others that is linked into the
iPhone app (#393). By hand, after a library changed (test_iphone_licences.py fails until then); it needs the internet:

    python3 tools/release/iphone-licences.py

NostrSDK comes as a finished binary: what is in it is the lock file of its own repository, without what only other systems need by its
name; a few may still be listed that the iPhone's binary doesn't hold. Every text is from the crate itself; who has none gets its licence's own."""
import concurrent.futures
import io
import json
import os
import re
import sys
import tarfile
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "apps/ios/App/Licences/Licences.txt")
TEXTS = os.path.join(ROOT, "tools/release/licences")
RESOLVED = os.path.join(ROOT, "apps/ios/Package.resolved")
# not in the iPhone's app: the Mac's updater, which the same package names
NOT_LINKED = {"sparkle"}
RUST = "https://raw.githubusercontent.com/nostrdevkit/nostr-sdk-ffi/%s/Cargo.lock"
RUST_TAG = "v0.45.0"  # the newest tag of the bindings; nostr-sdk-swift 0.45.2 is built from it
KOTLIN = [("Kotlin's standard library, kotlinx.coroutines, kotlinx.serialization and atomicfu",
           "https://github.com/JetBrains/kotlin", "Android's own parts of the app are compiled with them.",
           "Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors", "Apache-2.0")]
ELSEWHERE = re.compile(r"^(windows|winapi|wasm|web-sys|js-sys|gloo|jni|ndk|android|r-efi|linux|hermit|wasi|wit-)")
LINE = "\n\n----------------------------------------\n\n"
HEAD = """Sukrara
https://github.com/mauriciabad/sukrara
Copyright (C) 2026 Maurici Abad

GNU General Public License, version 3 or later: https://www.gnu.org/licenses/gpl-3.0.html
Sukrara comes with ABSOLUTELY NO WARRANTY. You may pass it on and change it under that licence; its source code is at the address above."""


def get(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "licences"}), timeout=60) as r:
        return r.read()


def packages(path=RESOLVED):
    """Name → (address, version or revision) of the Swift packages that are linked."""
    with open(path, encoding="utf-8") as f:
        pins = json.load(f)["pins"]
    return {p["identity"]: (p["location"], p["state"].get("version") or p["state"]["revision"])
            for p in pins if p["identity"] not in NOT_LINKED}


def crates(lock):
    """(name, version) of every crate that comes from crates.io."""
    out = []
    for block in lock.split("[[package]]")[1:]:
        found = {k: v for k, v in re.findall(r'^(name|version|source) = "(.*)"$', block, re.M)}
        if "crates.io-index" in found.get("source", "") and not ELSEWHERE.match(found["name"]):
            out.append((found["name"], found["version"]))
    return out


def crate(one):
    """(name, version, its licence as it says it, the texts it brings)."""
    name, version = one
    data = get("https://static.crates.io/crates/%s/%s-%s.crate" % (name, name, version))
    said, texts = "", []
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as tar:
        for m in tar.getmembers():
            path = m.name.split("/", 1)[-1]
            if not m.isfile() or m.size > 200_000:
                continue
            if path == "Cargo.toml":
                toml = tar.extractfile(m).read().decode("utf-8", "replace")
                found = re.search(r'^license = "(.*)"$', toml, re.M)
                said = found.group(1) if found else ""
            elif re.match(r"(?i)^(licen[sc]e|copying|copyright|notice|unlicense)[^/]*$", path):
                texts.append(tar.extractfile(m).read().decode("utf-8", "replace"))
    return name, version, said, texts


def split(text):
    """The copyright lines of a licence, and the rest of it on lines of one length each."""
    owners, body = [], []
    for part in re.split(r"\n\s*\n", text.replace("\r", "")):
        flat = re.sub(r"\s+", " ", part).strip()
        if not flat or re.fullmatch(r"(?i)[=\-#* ]*(the )?(mit license|mit licence|license|bsd 3-clause license|isc license)[ (mit)=\-#*:]*", flat):
            continue
        if re.match(r"(?i)^(copyright|\(c\)|©|portions copyright)", flat) and len(flat) < 600:
            owners.append(flat)
        else:
            body.append(flat)
    return owners, "\n\n".join(body)


def licence_text(name):
    with open(os.path.join(TEXTS, name + ".txt"), encoding="utf-8") as f:
        return f.read().rstrip()


def rust(found):
    """The crates by the text they are under: each text once, over it whose it is."""
    by_text, without = {}, []
    for name, version, said, texts in found:
        if not texts:
            without.append("%s %s (%s)" % (name, version, said or "no licence named"))
        for text in texts:
            owners, body = split(text)
            # Apache's text is one, whatever is written around it
            key = "apache" if "Apache License" in body and "Version 2.0" in body and len(body) > 5000 else re.sub(r"\W+", "", body).lower()
            entry = by_text.setdefault(key, [body if key != "apache" else licence_text("Apache-2.0"), {}])
            entry[1].setdefault("%s %s" % (name, version), []).extend(owners)
    out = []
    for body, whose in sorted(by_text.values(), key=lambda e: -len(e[1])):
        if not body:
            continue
        names = "\n".join(n + ("" if not o else ": " + "; ".join(dict.fromkeys(o))) for n, o in sorted(whose.items()))
        out.append(names + "\n\n" + body)
    if without:
        out.append("Without a text of their own, under the licence they name (Apache-2.0 is above):\n" + "\n".join(sorted(without))
                   + "\n\n" + licence_text("MIT"))
    return out


def main():
    parts = [HEAD]
    linked = packages()
    address, version = linked.pop("roundwhitedisckit")
    text = get(address.replace("github.com", "raw.githubusercontent.com") + "/%s/LICENSE" % version).decode()
    parts.append("RoundWhiteDiscKit %s\n%s\nReads the FreeStyle Libre 3's messages. Not made or endorsed by Abbott.\n\n%s"
                 % (version, address, text.strip()))
    for title, address, why, owner, licence in KOTLIN:
        parts.append("%s\n%s\n%s\n\n%s\n\n%s" % (title, address, why, owner, licence_text(licence)))
    address, version = linked.pop("nostr-sdk-swift")
    if linked:
        sys.exit("a library this script doesn't know: %s" % ", ".join(sorted(linked)))
    text = get(address.replace("github.com", "raw.githubusercontent.com") + "/%s/LICENSE" % version).decode()
    parts.append("rust-nostr, as nostr-sdk-swift %s\n%s\nSends and reads the encrypted messages between phones.\n\n%s"
                 % (version, address, text.strip()))
    lock = get(RUST % RUST_TAG).decode()
    with concurrent.futures.ThreadPoolExecutor(12) as pool:
        found = sorted(pool.map(crate, crates(lock)))
    parts.append("What is in rust-nostr's binary: %d libraries in Rust, from https://crates.io" % len(found))
    parts += rust(found)
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(LINE.join(parts) + "\n")
    print("%s: %d kB, %d crates" % (os.path.relpath(OUT, ROOT), os.path.getsize(OUT) // 1000, len(found)))


if __name__ == "__main__":
    main()
