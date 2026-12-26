// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** On the phone: what stands on each place, whose readings, the widget's permission, and whether Android Auto will list this app in a real car. */
class MainActivity : Activity() {
    private lateinit var page: LinearLayout
    private lateinit var pictures: Pictures
    private var asked: Intent? = null
    private val changed: () -> Unit = ::show

    /** The page is built anew only when Sukrara's answer is another one: else each reading would scroll it back. */
    private var trouble: String? = null
    private val answered: () -> Unit = { if (Readings.trouble != trouble) show() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Choices.init(this)
        pictures = Pictures(this)
        val px = dp(16)
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(
            ScrollView(this).apply {
                addView(page)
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
        Choices.listen(changed)
        Readings.listen(answered)
        show()
    }

    override fun onStop() {
        Choices.forget(changed)
        Readings.forget(answered)
        super.onStop()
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

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun show() {
        trouble = Readings.trouble
        page.removeAllViews()
        says("Made for trying. Never published.\n\n${Record.of(this).says}")
        for (place in Place.entries) {
            says(if (place == Place.CENTRE) "Beside the map" else "Behind the wheel, instead of the map", title = true)
            page.addView(HorizontalScrollView(this).apply { addView(choices(place)) })
        }
        says("Readings", title = true)
        says(
            when {
                !Choices.real -> "Made up. The car says \"demo\" beside them."
                Readings.trouble != null -> "Sukrara's, but it doesn't answer. In Sukrara: Settings › Apps on this phone › xDrip+ server.\n${Readings.trouble}"
                else -> "Sukrara's own."
            },
        )
        button(if (Choices.real) "Use made-up readings" else "Use Sukrara's readings") { Choices.real = !Choices.real }
        val placed = SukraraWidget.id(this) != null
        says(if (placed) "Sukrara's widget: allowed." else "Sukrara's widget: not allowed yet.")
        if (!placed && SukraraWidget.provider(this) != null) button("Allow Sukrara's widget in the car") { place() }
    }

    private fun choices(place: Place) =
        LinearLayout(this).apply {
            for (choice in place.shows) {
                addView(
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(6), dp(6), dp(6), dp(6))
                        if (Choices.show(place) == choice) {
                            background =
                                GradientDrawable().apply {
                                    setStroke(dp(3), Color.rgb(0x17, 0xA3, 0x4A))
                                    cornerRadius = dp(10).toFloat()
                                }
                        }
                        contentDescription = choice.says
                        addView(ImageView(context).apply { setImageBitmap(picture(place, choice)) })
                        addView(TextView(context).apply { text = choice.says })
                        setOnClickListener { Choices.choose(place, choice) }
                    },
                )
            }
        }

    private fun picture(
        place: Place,
        choice: Show,
    ): Bitmap {
        val (w, h) = if (place == Place.CENTRE) 1170 to 984 else 805 to 480
        val whole = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val now = System.currentTimeMillis()
        val cv = Canvas(whole)
        when {
            choice.look != null -> pictures.glucose(cv, w, h, null, place, choice.look, resources.configuration.isNightModeActive, now / 1000)
            choice == Show.LETTERS -> pictures.letter(cv, w, h, null, now)
            else -> cv.drawColor(Color.GRAY)
        }
        val high = dp(110)
        return Bitmap.createScaledBitmap(whole, high * w / h, high, true)
    }

    private fun says(
        words: String,
        title: Boolean = false,
    ) = page.addView(
        TextView(this).apply {
            text = words
            textSize = if (title) 20f else 15f
            setPadding(0, dp(if (title) 20 else 8), 0, dp(4))
        },
    )

    private fun button(
        words: String,
        press: () -> Unit,
    ) = page.addView(
        Button(this).apply {
            text = words
            setOnClickListener { _: View -> press() }
        },
    )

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
