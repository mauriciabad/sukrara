// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

plugins {
    alias(libs.plugins.android.application)
}

/** The app's own icon for a test of "the icon changed with an update": -PappIcon=ic_120_flat, then adb install -r. */
val appIcon: String = providers.gradleProperty("appIcon").getOrElse("ic_idle")

android {
    namespace = "dev.spike.auto"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.spike.auto"
        minSdk = 36
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["appIcon"] = "@drawable/$appIcon"
    }
    flavorDimensions += "declares"
    productFlavors {
        create("lab") { dimension = "declares" }
        // no automotive_app_desc and no car components: what any phone app is (src/plain/AndroidManifest.xml)
        create("plain") {
            dimension = "declares"
            applicationIdSuffix = ".plain"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Sukrara's rounded number font, read from the app instead of copied
    sourceSets["main"].assets.srcDir(rootDir.resolve("../../apps/android/core/graph/src/main/assets"))
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.androidx.car.app)
    implementation(libs.androidx.car.app.projected)
    implementation(libs.androidx.core.ktx)
    implementation(libs.media3.session)
}

/**
 * Experiment 1's icons: one per value and arrow, and for each a car service and a media service that wear it. An app
 * can't draw its icon while it runs, only choose among components that were in its manifest when it was installed.
 */
abstract class GlucoseIcons : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val font: RegularFileProperty

    @get:Input
    abstract val step: Property<Int>

    @get:OutputDirectory
    abstract val res: DirectoryProperty

    @get:OutputFile
    abstract val manifest: RegularFileProperty

    private enum class Turn(
        val label: String,
        val deg: Double,
    ) {
        UP("↑", -90.0),
        UP45("↗", -45.0),
        FLAT("→", 0.0),
        DOWN45("↘", 45.0),
        DOWN("↓", 90.0),
    }

    @TaskAction
    fun draw() {
        val root = res.get().asFile
        root.deleteRecursively()
        val drawable = File(root, "drawable").apply { mkdirs() }
        val nodpi = File(root, "drawable-nodpi").apply { mkdirs() }
        val values = File(root, "values").apply { mkdirs() }
        val face = Font.createFont(Font.TRUETYPE_FONT, font.get().asFile)
        val services = StringBuilder()

        fun png(
            name: String,
            paint: Graphics2D.() -> Unit,
        ) {
            val img = BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.paint()
            g.dispose()
            ImageIO.write(img, "png", File(nodpi, "$name.png"))
        }

        fun service(
            name: String,
            icon: String,
            label: String,
        ) {
            services.append(
                """
                |        <service android:name="dev.spike.auto.icon.car.$name" android:enabled="false" android:exported="true" android:icon="@drawable/$icon" android:label="$label">
                |            <intent-filter>
                |                <action android:name="androidx.car.app.CarAppService" />
                |                <category android:name="androidx.car.app.category.WEATHER" />
                |            </intent-filter>
                |        </service>
                |        <service android:name="dev.spike.auto.icon.media.$name" android:enabled="false" android:exported="true" android:icon="@drawable/$icon" android:label="$label">
                |            <intent-filter>
                |                <action android:name="androidx.media3.session.MediaLibraryService" />
                |                <action android:name="android.media.browse.MediaBrowserService" />
                |            </intent-filter>
                |        </service>
                |
                """.trimMargin(),
            )
        }

        for (light in listOf(false, true)) {
            for (t in Turn.entries) png("a_${t.name.lowercase()}${if (light) "_l" else ""}") { arrow(t.deg, ink(light)) }
        }
        png("n_old") { number("–", face, ink(false)) }
        icon(drawable, "ic_old", "8E9099", "n_old", null)
        service("OLD", "ic_old", "No reading")
        service("IDLE", "ic_idle", "Glucose")
        for (v in MIN..MAX step step.get()) {
            val light = v < 54
            png("n_$v") { number("$v", face, ink(light)) }
            // a value whose trend isn't known has no arrow
            icon(drawable, "ic_$v", colour(v), "n_$v", null)
            service("V${v}_NONE", "ic_$v", "$v")
            for (t in Turn.entries) {
                val name = "ic_${v}_${t.name.lowercase()}"
                icon(drawable, name, colour(v), "n_$v", "a_${t.name.lowercase()}${if (light) "_l" else ""}")
                service("V${v}_${t.name}", name, "$v ${t.label}")
            }
        }
        File(values, "icons.xml").writeText(
            """
            |<?xml version="1.0" encoding="utf-8"?>
            |<resources>
            |    <integer name="icon_min">$MIN</integer>
            |    <integer name="icon_max">$MAX</integer>
            |    <integer name="icon_step">${step.get()}</integer>
            |</resources>
            |
            """.trimMargin(),
        )
        manifest.get().asFile.apply { parentFile.mkdirs() }.writeText(
            """
            |<?xml version="1.0" encoding="utf-8"?>
            |<manifest xmlns:android="http://schemas.android.com/apk/res/android">
            |    <application>
            |${services.toString().trimEnd()}
            |    </application>
            |</manifest>
            |
            """.trimMargin(),
        )
    }

    private fun icon(
        dir: File,
        name: String,
        bg: String,
        number: String,
        arrow: String?,
    ) {
        val items = listOfNotNull(number, arrow).joinToString("") { "<item android:drawable=\"@drawable/$it\" />" }
        File(dir, "$name.xml").writeText(
            """
            |<?xml version="1.0" encoding="utf-8"?>
            |<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
            |    <background><color android:color="#$bg" /></background>
            |    <foreground><layer-list>$items</layer-list></foreground>
            |</adaptive-icon>
            |
            """.trimMargin(),
        )
    }

    /** Sukrara's range colours (CardStyle.kt, dark). */
    private fun colour(v: Int) =
        when {
            v < 54 -> "C2413B"
            v < 70 -> "F0524F"
            v <= 140 -> "3DD47A"
            v <= 180 -> "8CC63F"
            v <= 250 -> "F5A524"
            else -> "FF7A45"
        }

    private fun ink(light: Boolean) = if (light) Color.WHITE else Color(0x1C1C1E)

    /** As wide as the round mask allows, above the arrow. */
    private fun Graphics2D.number(
        text: String,
        face: Font,
        ink: Color,
    ) {
        val shape = face.deriveFont(200f).createGlyphVector(fontRenderContext, text).outline
        val b: Rectangle2D = shape.bounds2D
        val digits = face.deriveFont(200f).createGlyphVector(fontRenderContext, "0").outline.bounds2D
        val k = minOf(SIZE * 0.54 / b.width, SIZE * 0.28 / digits.height)
        val at = AffineTransform()
        at.translate(SIZE / 2.0, SIZE * 0.43)
        at.scale(k, k)
        at.translate(-b.centerX, -digits.centerY)
        color = ink
        fill(at.createTransformedShape(shape))
    }

    /** Sukrara's arrow (ValueGlyphs.kt), turned [deg]. */
    private fun Graphics2D.arrow(
        deg: Double,
        ink: Color,
    ) {
        val s = SIZE * 0.22
        val p = Path2D.Double()
        p.append(Rectangle2D.Double(-.42 * s, -.07 * s, .67 * s, .14 * s), false)
        val head = Path2D.Double()
        head.moveTo(.46 * s, 0.0)
        head.lineTo(.06 * s, .30 * s)
        head.lineTo(.16 * s, 0.0)
        head.lineTo(.06 * s, -.30 * s)
        head.closePath()
        val at = AffineTransform()
        at.translate(SIZE / 2.0, SIZE * 0.70)
        at.rotate(Math.toRadians(deg))
        color = ink
        fill(at.createTransformedShape(p))
        fill(at.createTransformedShape(head))
    }

    private companion object {
        /** 108 dp at xxhdpi. */
        const val SIZE = 324
        const val MIN = 40
        const val MAX = 400
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enable = false }
    onVariants(selector().withFlavor("declares" to "lab")) { variant ->
        val icons =
            tasks.register<GlucoseIcons>("${variant.name}GlucoseIcons") {
                font.set(rootDir.resolve("../../apps/android/core/graph/src/main/assets/fonts/GoogleSansFlexRounded-700.ttf"))
                // every 5 mg/dL; -PiconStep=1 makes the full set (361 values x 5 arrows)
                step.set(providers.gradleProperty("iconStep").map { it.toInt() }.orElse(5))
            }
        variant.sources.res?.addGeneratedSourceDirectory(icons, GlucoseIcons::res)
        variant.sources.manifests.addGeneratedManifestFile(icons, GlucoseIcons::manifest)
    }
}
