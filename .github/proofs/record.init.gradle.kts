// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// draws the review pictures of modules whose screenshots are goldens otherwise: -I this file
allprojects { tasks.withType<Test>().configureEach { systemProperty("roborazzi.test.record", "true") } }
