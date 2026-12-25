// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** On the phone: allow the widget once, and see whether Android Auto will list this app in a real car. */
class MainActivity : Activity() {
    private lateinit var says: TextView
    private lateinit var button: Button
    private var asked: Intent? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val px = (16 * resources.displayMetrics.density).toInt()
        says = TextView(this).apply { textSize = 16f }
        button =
            Button(this).apply {
                text = "Allow Sukrara's widget in the car"
                setOnClickListener { place() }
            }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(says)
                addView(button)
                setOnApplyWindowInsetsListener { v, i ->
                    val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(b.left + px, b.top + px, b.right + px, b.bottom + px)
                    WindowInsets.CONSUMED
                }
            },
        )
    }

    override fun onStart() {
        super.onStart()
        show()
    }

    private fun place() {
        asked = SukraraWidget.place(this)?.also { startActivityForResult(it, ASK) }
        show()
    }

    @Deprecated("The platform's own way without a library")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        val intent = asked ?: return
        asked = null
        SukraraWidget.answered(this, intent, resultCode == RESULT_OK)
        show()
    }

    private fun show() {
        val placed = SukraraWidget.id(this) != null
        says.text =
            listOf(
                "Made for trying. Never published.",
                if (placed) "Sukrara's widget: allowed." else "Sukrara's widget: not allowed yet.",
                Record.of(this).says,
            ).joinToString("\n\n")
        button.isEnabled = !placed && SukraraWidget.provider(this) != null
    }

    private companion object {
        const val ASK = 1
    }
}

/**
 * Who installed this app, as Android keeps it. In a real car Android Auto lists an app with car templates only if Google Play installed it,
 * or if the system's installer did and named Google Play (read by others in 17.7 and 17.9; the head unit program on a computer skips it).
 */
data class Record(
    val initiating: String?,
    val installing: String?,
) {
    /** What Android Auto goes by. */
    private val source get() = if (initiating == INSTALLER) installing else initiating

    val accepted get() = source == PLAY

    val says
        get() =
            if (accepted) {
                "Android Auto should list this app in a car."
            } else {
                "Android Auto won't list this app in a car: it has to be installed as from Google Play (started by ${initiating ?: "nobody"}, installed by ${installing ?: "nobody"})."
            }

    companion object {
        const val PLAY = "com.android.vending"
        const val INSTALLER = "com.google.android.packageinstaller"

        fun of(context: Context): Record =
            context.packageManager.getInstallSourceInfo(context.packageName).let { Record(it.initiatingPackageName, it.installingPackageName) }
    }
}
