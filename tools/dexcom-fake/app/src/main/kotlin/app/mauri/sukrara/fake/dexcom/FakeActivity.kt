// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.fake.dexcom

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

/** What *Open the Dexcom app* in Sukrara lands on. It does nothing. */
class FakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(
            TextView(this).apply {
                text = "Dexcom fake"
                textSize = 24f
                gravity = Gravity.CENTER
            },
        )
    }
}
