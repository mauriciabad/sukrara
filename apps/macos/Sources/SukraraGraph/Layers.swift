// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics

// MARK: - One even layer (Layers.kt on Android)

/// A translucent element drawn as several overlapping pieces comes out darker where they overlap. These draw such an
/// element as one layer instead: its pieces opaque inside, the whole faded at once, so it reads as one even tint.
extension CGContext {
    /// `body` drawn opaque inside one transparency layer faded by `alpha` (0–1); `room` = what it can reach (a
    /// layer the size of the whole card made every scroll step of the panel slow). At full strength, just `body`.
    func oneLayer(alpha: CGFloat, in room: CGRect? = nil, _ body: () -> Void) {
        guard alpha < 0.999 else { return body() }
        saveGState()
        setAlpha(alpha)
        if let room {
            beginTransparencyLayer(in: room, auxiliaryInfo: nil)
        } else {
            beginTransparencyLayer(auxiliaryInfo: nil)
        }
        body()
        endTransparencyLayer()
        restoreGState()
    }

    /// `body` over what is under it in the same group, replacing it: what it covers is erased first, then `body` is
    /// drawn as `oneLayer` at `alpha`. Where two faded pieces meet, the later one shows alone instead of the two
    /// adding up. Call it only inside a group (a transparency layer of its own), or the erase cuts into the card.
    func replacing(alpha: CGFloat, in room: CGRect? = nil, _ body: () -> Void) {
        saveGState()
        setBlendMode(.destinationOut)
        if let room {
            beginTransparencyLayer(in: room, auxiliaryInfo: nil)
        } else {
            beginTransparencyLayer(auxiliaryInfo: nil)
        }
        body()
        endTransparencyLayer()
        restoreGState()
        oneLayer(alpha: alpha, in: room, body)
    }

    /// `body` in a transparency layer of its own at full strength: the group `replacing` erases within.
    func group(in room: CGRect? = nil, _ body: () -> Void) {
        if let room {
            beginTransparencyLayer(in: room, auxiliaryInfo: nil)
        } else {
            beginTransparencyLayer(auxiliaryInfo: nil)
        }
        body()
        endTransparencyLayer()
    }
}
