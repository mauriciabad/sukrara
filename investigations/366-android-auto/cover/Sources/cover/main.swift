// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation

@testable import SukraraGraph

// cover <folder>: every cover the sheets use as <folder>/<art>-<look>-<scene>.png, and measured.json (sizes in % of the
// cover's side).
let dir = CommandLine.arguments[1]
let px = 960  // the 320 dp Android keeps of a session's picture, on a phone with 3 px per dp
var measured: [Measured] = []

func shot(_ art: Art, _ look: Look, _ scene: Scene = .meal, words: CardWords = .en, suffix: String = "") {
    let g = Canvas.make(px, px)
    g.scaleBy(x: CGFloat(px) / 100, y: CGFloat(px) / 100)
    var m = Cover.draw(g, art, look, scene, words: words)
    m.file = "\(art.rawValue)-\(look.id)-\(scene.name)\(suffix)"
    Canvas.save(g, "\(dir)/\(m.file).png")
    measured.append(m)
}

for art in Art.allCases {
    let g = Canvas.make(px, px)
    g.scaleBy(x: CGFloat(px) / 100, y: CGFloat(px) / 100)
    art.draw(g)
    Canvas.save(g, "\(dir)/\(art.rawValue).png")
}
let arts = Art.allCases
// the options
let options: [Look] = [
    Look(style: .big, chart: .mini, metrics: 1), Look(style: .bigTop, chart: .mini, metrics: 2),
    Look(style: .full, chart: .mini, metrics: 2), Look(style: .full, chart: .mini, metrics: 1),
    Look(style: .full, chart: .mini, metrics: 2, labels: true),
    Look(style: .full, chart: .graph, metrics: 2, labels: true, hours: 12),
    Look(style: .band, chart: .mini, metrics: 1), Look(style: .corner, chart: .none, metrics: 0),
]
for look in options {
    for art in arts { shot(art, look) }
}
// what else was tried (the sheets' last row)
for look in [
    Look(style: .card, chart: .graph, metrics: 2, labels: true, hours: 12),
    Look(style: .full, chart: .graph, metrics: 1), Look(style: .full, chart: .graph, metrics: 2, labels: true, hours: 3),
    Look(style: .band, chart: .mini, metrics: 2), Look(style: .band, chart: .mini, metrics: 1, labels: true),
    Look(style: .band, chart: .graph, metrics: 1), Look(style: .corner, chart: .mini, metrics: 1),
    Look(style: .corner, chart: .graph, metrics: 0), Look(style: .big, chart: .mini, metrics: 2),
] { shot(.busy, look) }
// the settings page's pictures
for look in [
    Look(style: .big, chart: .mini, metrics: 0),
    Look(style: .full, chart: .graph, metrics: 1, labels: true, hours: 12),
] { shot(.face, look) }
// every state
for s in Scene.states {
    shot(.dark, options[0], s)
    shot(.dark, options[1], s)
    shot(.face, options[2], s)
    shot(.face, options[5], s)
    shot(.face, options[6], s)
    shot(.face, options[7], s)
}
shot(.dark, options[0], .gone, words: .es, suffix: "-es")
let enc = JSONEncoder()
enc.outputFormatting = [.prettyPrinted, .sortedKeys]
try enc.encode(measured).write(to: URL(fileURLWithPath: "\(dir)/measured.json"))
print("\(measured.count) covers")
