// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalForeignApi::class)

package app.mauri.sukrara.core.testing

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile

/** The folder's path comes from the environment (the `sukrara.contracts` plugin sets it on the test tasks). */
private val root: String
    get() = NSProcessInfo.processInfo.environment["SUKRARA_CONTRACTS"] as? String ?: error("SUKRARA_CONTRACTS is not set")

actual fun contractText(path: String): String =
    NSString.stringWithContentsOfFile("$root/$path", NSUTF8StringEncoding, null) ?: error("contract file contracts/$path does not exist")

actual fun contractNames(dir: String): List<String> =
    NSFileManager.defaultManager
        .contentsOfDirectoryAtPath("$root/$dir", null)
        .orEmpty()
        .map { it as String }
        .sorted()
