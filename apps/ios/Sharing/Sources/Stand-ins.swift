// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// The two types the seam takes from App/Model/Logic.swift, for the tests here, where the rest of the app isn't.
nonisolated enum Refusal: Error, Equatable, Sendable { case notStored, notAllowed, offline, used, otherCode }

typealias Answer = Result<Void, Refusal>
