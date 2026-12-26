// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

/// Covering a picture by dragging boxes over it, without any drawing (as Android's `Boxes`): what a finger going down at a
/// point takes hold of, what moving it does and what letting go leaves. Every change can be undone, one by one. In the
/// picture's own pixels.
nonisolated struct CoverBoxes: Equatable, Sendable {
    /// What the finger has: a corner (its opposite stays), a whole box, or a new one growing from where it went down.
    private enum Hold: Equatable, Sendable {
        case corner(fixed: CGPoint)
        case whole(from: CGPoint, box: CGRect)
        case new(CGPoint)
    }

    let size: CGSize
    private(set) var all: [CGRect] = []
    /// The box with handles (the last touched).
    private(set) var chosen: Int?
    private var past: [[CGRect]] = []
    private var hold: Hold?

    init(size: CGSize) { self.size = size }

    var canUndo: Bool { !past.isEmpty }
    var isHeld: Bool { hold != nil }

    /// `reach`: how far from a corner a finger still takes it.
    mutating func down(_ at: CGPoint, reach: CGFloat) {
        if let chosen, let fixed = Self.corners(all[chosen]).first(where: { $0.at.distance(to: at) <= reach })?.fixed {
            hold = .corner(fixed: fixed)
        } else if let i = all.lastIndex(where: { $0.contains(at) }) {
            chosen = i
            hold = .whole(from: at, box: all[i])
        } else {
            chosen = nil
            hold = .new(inside(at))
        }
        past.append(all)
    }

    mutating func move(_ to: CGPoint) {
        let box: CGRect
        switch hold {
        case nil: return
        case .corner(let fixed): box = .between(fixed, inside(to))
        case .new(let start): box = .between(start, inside(to))
        case .whole(let from, let was):
            box = was.offsetBy(
                dx: min(max(to.x - from.x, -was.minX), size.width - was.maxX),
                dy: min(max(to.y - from.y, -was.minY), size.height - was.maxY))
        }
        if let chosen {
            all[chosen] = box
        } else {
            all.append(box)
            chosen = all.count - 1
        }
    }

    /// Letting go: a tap, or a box too small to see, leaves what was there.
    mutating func up(least: CGFloat) {
        defer { hold = nil }
        guard hold != nil, let before = past.last else { return }
        var isWhole = false
        if case .whole = hold { isWhole = true }
        if !isWhole, let box = chosen.map({ all[$0] }), box.width < least || box.height < least {
            all = before
            chosen = nil
            past.removeLast()
        } else if all == before {
            past.removeLast()
        }
    }

    mutating func undo() {
        guard let before = past.popLast() else { return }
        (all, chosen, hold) = (before, nil, nil)
    }

    mutating func deleteChosen() {
        guard let chosen else { return }
        past.append(all)
        all.remove(at: chosen)
        self.chosen = nil
    }

    static func corners(_ box: CGRect) -> [(at: CGPoint, fixed: CGPoint)] {
        let (a, b) = (box.origin, CGPoint(x: box.maxX, y: box.maxY))
        return [
            (a, b), (b, a), (CGPoint(x: b.x, y: a.y), CGPoint(x: a.x, y: b.y)),
            (CGPoint(x: a.x, y: b.y), CGPoint(x: b.x, y: a.y)),
        ]
    }

    private func inside(_ at: CGPoint) -> CGPoint {
        CGPoint(x: min(max(at.x, 0), size.width), y: min(max(at.y, 0), size.height))
    }
}

nonisolated extension CGPoint {
    fileprivate func distance(to other: CGPoint) -> CGFloat { hypot(x - other.x, y - other.y) }
}

nonisolated extension CGRect {
    fileprivate static func between(_ a: CGPoint, _ b: CGPoint) -> CGRect {
        CGRect(x: min(a.x, b.x), y: min(a.y, b.y), width: abs(a.x - b.x), height: abs(a.y - b.y))
    }
}

/// The pictures of a report: read small enough for an email, and written anew from their pixels, so that nothing a file says
/// beside the picture (the place, the camera) goes along.
nonisolated enum ReportPicture {
    /// A screenshot keeps every pixel, a photo is made smaller.
    private static let longest = 3000

    static func read(_ data: Data) -> CGImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: longest,
            // upright, as it is seen
            kCGImageSourceCreateThumbnailWithTransform: true,
        ]
        return CGImageSourceCreateWithData(data as CFData, nil)
            .flatMap { CGImageSourceCreateThumbnailAtIndex($0, 0, options as CFDictionary) }
    }

    /// `picture` with black where `boxes` are: what was under them isn't in it.
    static func covered(_ picture: CGImage, by boxes: [CGRect]) -> CGImage? {
        let (width, height) = (picture.width, picture.height)
        guard
            let page = CGContext(
                data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
        else { return nil }
        page.draw(picture, in: CGRect(x: 0, y: 0, width: width, height: height))
        page.setFillColor(CGColor(red: 0, green: 0, blue: 0, alpha: 1))
        for box in boxes {
            // Core Graphics counts from the bottom; whole pixels, so that no edge shows through
            page.fill(
                CGRect(x: box.minX, y: CGFloat(height) - box.maxY, width: box.width, height: box.height).integral)
        }
        return page.makeImage()
    }

    static func file(_ picture: CGImage) -> Data? {
        let data = NSMutableData()
        guard let out = CGImageDestinationCreateWithData(data, UTType.jpeg.identifier as CFString, 1, nil)
        else { return nil }
        CGImageDestinationAddImage(out, picture, [kCGImageDestinationLossyCompressionQuality: 0.85] as CFDictionary)
        return CGImageDestinationFinalize(out) ? data as Data : nil
    }
}
