// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

plugins {
    id("org.jetbrains.kotlin.multiplatform") version libs.versions.kotlin.get() apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
