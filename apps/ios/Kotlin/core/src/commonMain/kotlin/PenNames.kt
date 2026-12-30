// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package app.mauri.sukrara.pen

import kotlin.reflect.KClass

// What the JVM's Kotlin has by itself; the files of Android's `:pen` find these instead, package by package.

internal val Any.javaClass: KClass<*> get() = this::class
