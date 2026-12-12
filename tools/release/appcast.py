# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Writes one release into Sparkle's appcast (website/public/appcast.xml, https://sukrara.mauri.app/appcast.xml; #91).

    python3 tools/release/appcast.py --version 0.14.0 --build 14000 \\
        --signature <sign_update -p of the dmg> --length <bytes of the dmg> [--min-os 15.0] [--feed website/public/appcast.xml]

The item: the version (sparkle:version = CFBundleVersion, shortVersionString), the minimum macOS (no channel: every
release is a normal GitHub release, every install takes it), the GitHub release's dmg as the enclosure with its
EdDSA signature and length, the Mac's CHANGELOG entry of the version (apps/macos/CHANGELOG.md) as the notes Sparkle
shows, and the GitHub release (tag mac-v<version>, contracts/apps/apps.json) as the full notes. Re-running for the same version replaces its item; items stay newest first. Python 3.9 stdlib.
"""
import argparse
import email.utils
import html
import os
import re
import sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
REPO = "https://github.com/mauriciabad/sukrara"
TAG = "mac-v"  # the Mac's tag prefix in contracts/apps/apps.json (test_release.py keeps them equal)
MAC_DIR = "apps/macos"  # where the Mac's CHANGELOG is: its relative links start there


def inline(text, version=None):
    """CHANGELOG markdown inline → HTML: escapes, links (a relative one to the file at the release's tag, as on its
    GitHub release), <https://…>, **bold**, *italic*, `code`, #123 as the issue's link (not inside a link already)."""
    out = html.escape(text, quote=False)
    anchors = []

    def anchor(href, label):
        anchors.append('<a href="%s">%s</a>' % (href, label))
        return "\x00%d\x00" % (len(anchors) - 1)

    def link(m):
        label, href = m.group(1), m.group(2)
        if not re.match(r"https?://|mailto:", href):
            base = "%s/blob/%s%s" % (REPO, TAG, version) if version else REPO + "/blob/main"
            path, frag = (href.split("#", 1) + [""])[:2]
            href = "%s/%s%s" % (base, os.path.normpath(os.path.join(MAC_DIR, path)), "#" + frag if frag else "")
        return anchor(href, label)
    codes = []

    def code(m):
        codes.append("<code>%s</code>" % m.group(1))
        return "\x01%d\x01" % (len(codes) - 1)
    out = re.sub(r"`([^`]+)`", code, out)  # nothing inside code is Markdown
    out = re.sub(r"\[([^\]]+)\]\(([^)\s]+)\)", link, out)
    out = re.sub(r"&lt;(https://[^\s&]+)&gt;", lambda m: anchor(m.group(1), m.group(1)), out)
    out = re.sub(r"\*\*\*(.+?)\*\*\*", r"<b><i>\1</i></b>", out)
    out = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", out)
    out = re.sub(r"(?<![\w*])\*(?!\s)(.+?)(?<!\s)\*(?![\w*])", r"<i>\1</i>", out)
    out = re.sub(r"(?<![\w/&])#(\d+)\b", lambda m: anchor("%s/issues/%s" % (REPO, m.group(1)), "#" + m.group(1)), out)
    out = re.sub(r"\x01(\d+)\x01", lambda m: codes[int(m.group(1))], out)
    # a link's label keeps its own bold / italic / code
    for _ in range(2):
        out = re.sub(r"\x00(\d+)\x00", lambda m: anchors[int(m.group(1))], out)
    return out


LIST_ITEM = re.compile(r"^( *)[-*+] (.*)$")


def blocks(lines):
    """The entry's Markdown lines as blocks: ("p", [lines]), ("h", text) and ("ul", [item]); an item is a list of
    blocks. Lists nest by indentation; a line indented under an item continues it (a new paragraph of it after a blank
    line), an unindented one ends every list."""
    root, stack, blank = [], [], False  # stack: (the item's marker indent, its blocks)

    def para(target, text):
        if not blank and target and target[-1][0] == "p":
            target[-1][1].append(text)
        else:
            target.append(("p", [text]))
    for line in lines:
        if not line.strip():
            blank = True
            continue
        indent = len(line) - len(line.lstrip(" "))
        m = LIST_ITEM.match(line)
        if m:
            while stack and stack[-1][0] >= indent:
                stack.pop()
            target = stack[-1][1] if stack else root
            if not (target and target[-1][0] == "ul"):
                target.append(("ul", []))
            item = [("p", [m.group(2).strip()])]
            target[-1][1].append(item)
            stack.append((indent, item))
        elif indent == 0 and re.match(r"#{1,6} ", line):
            del stack[:]
            root.append(("h", line.lstrip("#").strip()))
        else:
            while stack and indent < stack[-1][0] + 2:
                stack.pop()
            para(stack[-1][1] if stack else root, line.strip())
        blank = False
    return root


def render(bs, version, in_item=False):
    out = []
    for i, (kind, body) in enumerate(bs):
        if kind == "h":
            out.append("<h3>%s</h3>" % inline(body, version))
        elif kind == "ul":
            out.append("<ul>%s</ul>" % "".join("<li>%s</li>" % render(it, version, True) for it in body))
        elif in_item and i == 0:
            out.append(inline(" ".join(body), version))  # an item's first paragraph is its own text
        else:
            out.append("<p>%s</p>" % inline(" ".join(body), version))
    return ("" if in_item else "\n").join(out)


def notes(changelog, version):
    """The changelog's section `## <version> …` as HTML (paragraphs, headings, nested bullet lists), or None."""
    lines, inside = [], False
    for line in changelog.splitlines():
        if line.startswith("## "):
            if inside:
                break
            inside = re.match(r"## %s(\s|$)" % re.escape(version), line) is not None
            continue
        if inside:
            lines.append(line)
    if not inside and not lines:
        return None
    return render(blocks(lines), version) or None


def item(a, notes_html, date):
    tag = TAG + a.version
    lines = [
        "    <item>",
        "      <title>Sukrara %s</title>" % a.version,
        "      <pubDate>%s</pubDate>" % date,
        "      <sparkle:version>%s</sparkle:version>" % a.build,
        "      <sparkle:shortVersionString>%s</sparkle:shortVersionString>" % a.version,
        "      <sparkle:minimumSystemVersion>%s</sparkle:minimumSystemVersion>" % a.min_os,
    ]
    lines.append("      <sparkle:fullReleaseNotesLink>%s/releases/tag/%s</sparkle:fullReleaseNotesLink>" % (REPO, tag))
    if notes_html:
        lines.append("      <description><![CDATA[%s]]></description>" % notes_html.replace("]]>", "]]&gt;"))
    lines += [
        '      <enclosure url="%s/releases/download/%s/Sukrara-%s.dmg" length="%d" type="application/octet-stream"'
        % (REPO, tag, a.version, a.length),
        '        sparkle:edSignature="%s"/>' % a.signature,
        "    </item>",
    ]
    return "\n".join(lines) + "\n"


def main(argv):
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("--version", required=True)
    p.add_argument("--build", required=True)
    p.add_argument("--signature", required=True)
    p.add_argument("--length", type=int, required=True)
    p.add_argument("--min-os", default="15.0")
    p.add_argument("--feed", default=os.path.join(ROOT, "website/public/appcast.xml"))
    p.add_argument("--changelog", default=os.path.join(ROOT, "apps/macos/CHANGELOG.md"))
    p.add_argument("--date", help="RFC 2822 date (default: now)")
    a = p.parse_args(argv)
    if not re.fullmatch(r"\d+\.\d+\.\d+", a.version) or not re.fullmatch(r"\d+", a.build):
        sys.exit("appcast.py: version x.y.z and a numeric build, got %s (%s)" % (a.version, a.build))
    if not re.fullmatch(r"[A-Za-z0-9+/]{86}==", a.signature) or a.length <= 0:
        sys.exit("appcast.py: --signature must be sign_update's base64 EdDSA signature and --length the dmg's size")
    with open(a.feed, encoding="utf-8") as f:
        feed = f.read()
    try:
        with open(a.changelog, encoding="utf-8") as f:
            notes_html = notes(f.read(), a.version)
    except OSError:
        notes_html = None
    # the same version's item goes (a release made again), the new one goes first
    feed = re.sub(r"    <item>\n      <title>Sukrara %s</title>\n.*?    </item>\n" % re.escape(a.version), "", feed,
                  flags=re.S)
    anchor = "  </channel>"
    first = feed.find("    <item>")
    at = first if first >= 0 else feed.find(anchor)
    if at < 0:
        sys.exit("appcast.py: %s has no <channel>" % a.feed)
    date = a.date or email.utils.formatdate(usegmt=True)
    feed = feed[:at] + item(a, notes_html, date) + feed[at:]
    with open(a.feed, "w", encoding="utf-8") as f:
        f.write(feed)
    print("%s: Sukrara %s (%s%s)" % (os.path.relpath(a.feed, ROOT), a.version, a.build,
                                        ", notes from its CHANGELOG entry" if notes_html else ", no CHANGELOG entry"))


if __name__ == "__main__":
    main(sys.argv[1:])
