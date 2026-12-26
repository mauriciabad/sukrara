// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A disk with no room left, for the files under one folder: no file or folder is made, replaced or added to, as on a full
/// one, and everything is still read. (Tests don't fill a real disk.)
public enum DiskFull {
    public static func refuse(_ folder: URL) throws { try set(folder, writable: false) }
    public static func allow(_ folder: URL) throws { try set(folder, writable: true) }

    private static func set(_ folder: URL, writable: Bool) throws {
        let fm = FileManager.default
        let inside = fm.enumerator(atPath: folder.path)?.allObjects.compactMap { $0 as? String } ?? []
        for path in [folder.path] + inside.map({ folder.path + "/" + $0 }) {
            var dir: ObjCBool = false
            guard fm.fileExists(atPath: path, isDirectory: &dir) else { continue }
            let mode = (dir.boolValue ? 0o500 : 0o400) | (writable ? 0o200 : 0)
            try fm.setAttributes([.posixPermissions: mode], ofItemAtPath: path)
        }
    }
}
