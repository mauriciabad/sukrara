# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Our own drawings (contracts/*/looks/*.svg) as Android vector drawables (Python 3.9 stdlib only).

Reads the plain SVG our drawing scripts write: one <defs> of linear gradients in user space, then flat paths (fill,
stroke, their opacities, round caps and joins). Anything else stops with an error, so a drawing never loses a part
silently. The Mac draws the same SVG files as they are.
"""
import re
import xml.etree.ElementTree as ET

NS = "{http://www.w3.org/2000/svg}"
HEADER = ("Sukrara — https://github.com/mauriciabad/sukrara\n"
          "Copyright (C) 2026 Maurici Abad\n"
          "SPDX-License-Identifier: GPL-3.0-or-later")
KNOWN = {"d", "fill", "fill-opacity", "stroke", "stroke-width", "stroke-opacity", "stroke-linecap", "stroke-linejoin"}


def _argb(color, opacity):
    if not re.fullmatch(r"#[0-9A-Fa-f]{6}", color):
        raise ValueError("a colour that isn't #RRGGBB: %s" % color)
    return "#%02X%s" % (round(float(opacity) * 255), color[1:].upper())


def _gradient(g, attr, pad):
    out = ['%s<aapt:attr name="android:%s">' % (pad, attr),
           '%s  <gradient android:type="linear" android:startX="%s" android:startY="%s" android:endX="%s" android:endY="%s">'
           % (pad, g.get("x1"), g.get("y1"), g.get("x2"), g.get("y2"))]
    for s in g:
        out.append('%s    <item android:offset="%s" android:color="%s"/>'
                   % (pad, float(s.get("offset")), _argb(s.get("stop-color"), s.get("stop-opacity", 1))))
    return out + ["%s  </gradient>" % pad, "%s</aapt:attr>" % pad]


def drawable(svg, note, dp=56):
    """The text of [svg] as a vector drawable's text, [dp] wide; [note] says where it comes from."""
    root = ET.fromstring(svg)
    x, y, w, h = (float(v) for v in root.get("viewBox").split())
    if (x, y) != (0, 0):
        raise ValueError("a viewBox that doesn't start at 0 0")
    gradients = {g.get("id"): g for d in root.iter(NS + "defs") for g in d}
    for g in gradients.values():
        if g.tag != NS + "linearGradient" or g.get("gradientUnits") != "userSpaceOnUse":
            raise ValueError("only linear gradients in user space: %s" % g.get("id"))
    out = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- %s" % HEADER.replace("\n", "\n     "), "     %s -->" % note,
           '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"',
           '    android:width="%ddp" android:height="%ddp" android:viewportWidth="%g" android:viewportHeight="%g">'
           % (dp, round(dp * h / w), w, h)]
    for p in root:
        if p.tag == NS + "defs":
            continue
        if p.tag != NS + "path" or set(p.attrib) - KNOWN:
            raise ValueError("only plain paths: %s %s" % (p.tag, sorted(set(p.attrib) - KNOWN)))
        attrs, inner = ['android:pathData="%s"' % p.get("d")], []
        for what, color, alpha in (("fill", "fillColor", "fillAlpha"), ("stroke", "strokeColor", "strokeAlpha")):
            paint = p.get(what, "none")
            if paint == "none":
                continue
            ref = re.fullmatch(r"url\(#(.+)\)", paint)
            if ref:
                inner += _gradient(gradients[ref.group(1)], color, "    ")
            else:
                attrs.append('android:%s="%s"' % (color, _argb(paint, 1)))
            if p.get(what + "-opacity"):
                attrs.append('android:%s="%s"' % (alpha, p.get(what + "-opacity")))
        if p.get("stroke", "none") != "none":
            attrs.append('android:strokeWidth="%s"' % p.get("stroke-width", "1"))
            attrs += ['android:%s="%s"' % (a, p.get(s)) for a, s in
                      (("strokeLineCap", "stroke-linecap"), ("strokeLineJoin", "stroke-linejoin")) if p.get(s)]
        head = "  <path " + " ".join(attrs)
        out += [head + "/>"] if not inner else [head + ">"] + inner + ["  </path>"]
    return "\n".join(out + ["</vector>", ""])
