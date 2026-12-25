// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucosePoint
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.management.ManagementFactory
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What a song's cover promises in every state, look and shape ([GlucoseCover]): nothing that matters where the car crops
 * it or writes over it, no digit cut, a number that is read on any cover and after the older card's veil, and never an old
 * value that looks current.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GlucoseCoverTest {
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    private val words by lazy { Scenes.words() }
    private val moments by lazy { CoverScenes.moments(words) }

    private fun moment(name: String) = moments.first { it.name == name }

    private class Drawn(
        val moment: CoverScenes.Moment,
        val options: CoverOptions,
        val shape: CoverShape,
        val picture: Bitmap,
        val layout: CardLayout,
    ) {
        override fun toString() = "${moment.name} $shape ${options.look} ${options.metrics}${if (options.labels) " labels" else ""}"

        val number: RectF get() = checkNotNull(layout.first("value.number")?.box) { "$this has no number" }

        private val px by lazy { pixels(picture) }

        fun at(
            x: Int,
            y: Int,
        ) = px[y.coerceIn(0, picture.height - 1) * picture.width + x.coerceIn(0, picture.width - 1)]
    }

    private fun draw(
        moment: CoverScenes.Moment,
        options: CoverOptions,
        shape: CoverShape,
        art: Bitmap? = null,
        width: Int = W,
    ): Drawn {
        val bmp = Bitmap.createBitmap(width, shape.height(width), Bitmap.Config.ARGB_8888)
        val laid =
            GlucoseCover.draw(
                Canvas(bmp),
                bmp.width.toFloat(),
                bmp.height.toFloat(),
                art,
                moment.model,
                moment.config,
                options,
                shape,
                CardSurface.MUSIC_COVER,
            )
        return Drawn(moment, options, shape, bmp, laid)
    }

    private val everyOption =
        CoverLook.entries.flatMap { look ->
            (0..look.metrics).flatMap { n ->
                listOf(false, true).map { CoverOptions(look, n, it) }.filter { !it.labels || look == CoverLook.MINI }
            }
        }

    /** Every state in every look, number of metrics and shape. */
    private fun everything(
        art: Bitmap? = null,
        check: (Drawn) -> List<String>,
    ) {
        val problems = ArrayList<String>()
        for (m in moments) {
            for (o in everyOption) {
                for (s in CoverShape.entries) {
                    val drawn = draw(m, o, s, art)
                    problems += check(drawn).map { "$drawn: $it" }
                    drawn.picture.recycle()
                }
            }
        }
        assertTrue("${problems.size} problems:\n" + problems.take(40).joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun everythingStaysWhereTheCarShowsIt() =
        everything { c ->
            val w = c.picture.width
            val h = c.picture.height
            val s = c.shape
            val safe = RectF(s.left * w - 1, s.top * h - 1, s.right * w + 1, s.bottom * h + 1)
            c.layout.elements.mapNotNull { e ->
                e.box?.takeIf { !safe.contains(it) }?.let { "${e.name} ${it.toShortString()} leaves ${safe.toShortString()}" }
            }
        }

    @Test
    fun thePiecesNeverMeet() =
        everything { c ->
            val pieces =
                c.layout.elements
                    .filter { e -> e.box != null && e.name in PIECES }
                    .map { it.name to checkNotNull(it.box) }
            pieces.flatMapIndexed { i, (a, x) ->
                pieces.drop(i + 1).mapNotNull { (b, y) ->
                    val over = RectF(x)
                    if (over.intersect(y) && over.width() > 1 && over.height() > 1) "$a $x meets $b $y" else null
                }
            }
        }

    /** The value is the card's own text, whole, and large: every digit of it stands inside its box, never at its size's cost. */
    @Test
    fun aCurrentNumberIsWholeAndLarge() {
        val want =
            mapOf("very-high" to "288", "mmol" to "10.4", "lo" to "LO", "hi" to "HI", "three-digits-double" to "118", "very-low" to "48")
        everything { c ->
            if (!c.moment.current) return@everything emptyList()
            val number = c.layout.first("value.number") ?: return@everything listOf("no number")
            val box = checkNotNull(number.box)
            val side = c.picture.width * if (c.shape == CoverShape.CROPPED) 0.54f else 1f
            val least =
                when {
                    c.options.look == CoverLook.NUMBER -> 0.33f
                    c.shape != CoverShape.WHOLE -> 0.26f
                    c.options.look == CoverLook.HALF || c.options.look == CoverLook.CORNER -> 0.17f
                    else -> 0.26f
                }
            listOfNotNull(
                want[c.moment.name]?.takeIf { it != number.info }?.let { "says ${number.info}, want $it" },
                "is ${box.height() / side} of the side tall, want $least".takeIf { box.height() < least * side },
            )
        }
    }

    /** The number's ink fills its box from edge to edge: nothing of its first or last digit is missing. */
    @Test
    fun noDigitIsCut() {
        for (name in listOf("very-high", "mmol", "lo", "hi", "three-digits-double")) {
            for (look in CoverLook.entries) {
                for (shape in CoverShape.entries) {
                    val c = draw(moment(name), CoverOptions(look, look.metrics), shape)
                    val box = c.number
                    val ink = ink(c)
                    val columns = (0 until c.picture.width).filter { x -> rows(box).any { y -> close(c.at(x, y), ink, 40) } }
                    val inside = columns.filter { it >= box.left - 2 && it <= box.right + 2 }
                    assertTrue("$c: starts at ${inside.first()}, box $box", inside.first() <= box.left + 4)
                    assertTrue("$c: ends at ${inside.last()}, box $box", inside.last() >= box.right - 5)
                    val written =
                        (0 until c.picture.height).filter { y ->
                            y >= box.top - 5 && y <= box.bottom + 5 &&
                                (box.left.toInt() until box.right.toInt()).count { x -> close(c.at(x, y), ink, 40) } > 1
                        }
                    // its box is its ink's height: nothing that is laid out by it can touch a digit
                    assertTrue("$c: rows ${written.first()} to ${written.last()}, box $box", written.first() >= box.top - 2)
                    assertTrue("$c: rows ${written.first()} to ${written.last()}, box $box", written.last() <= box.bottom + 2)
                }
            }
        }
    }

    private fun rows(box: RectF) = (box.top.roundToInt() until box.bottom.roundToInt() step 2)

    /** What a current number is written in: its range's colour, the lighter one where the car may veil it. */
    private fun ink(c: Drawn): Int {
        val palette = if (c.shape == CoverShape.WHOLE) GraphPalette.DARK else CoverFace.VEILED
        return palette.at(Bands(), checkNotNull(c.moment.model.latest).sgv)
    }

    private fun close(
        a: Int,
        b: Int,
        by: Int = 6,
    ) = listOf(Color.red(a) - Color.red(b), Color.green(a) - Color.green(b), Color.blue(a) - Color.blue(b)).all { it in -by..by }

    /** The lightest pixel right over the number, where nothing is written: what it stands on. */
    private fun ground(c: Drawn): Int {
        val box = c.number
        val u = c.picture.width / 100f
        val px =
            (box.left.toInt() until box.right.toInt() step 3).flatMap { x ->
                ((box.top - 1.6f * u).toInt()..(box.top - 0.6f * u).toInt()).map { y -> c.at(x, y) }
            }
        return px.maxBy { ColorUtils.calculateLuminance(it) }
    }

    /** The older card's veil, as measured on it: 27.7 % of the picture over a flat grey (bench, 24 December 2026). */
    private fun veiled(c: Int): Int {
        fun v(x: Int) = (0.277 * x + 53.2).roundToInt()
        return Color.rgb(v(Color.red(c)), v(Color.green(c)), v(Color.blue(c)))
    }

    /**
     * On the lightest cover there is and on one with a moon behind the number: every range's colour keeps 3:1 on a whole
     * cover, and 2.1:1 after the veil, which leaves white itself no more than 2.9:1 and a lighter red no red to see.
     */
    @Test
    fun theNumberIsReadOnAnyCover() {
        val current = moments.filter { it.current }
        for (art in listOf(CoverScenes.WHITE, CoverScenes.night(), CoverScenes.busy(), null)) {
            for (m in current) {
                for (look in CoverLook.entries) {
                    for (shape in CoverShape.entries) {
                        val c = draw(m, CoverOptions(look, look.metrics), shape, art, width = 400)
                        val box = c.number
                        val ink = ink(c)
                        val written =
                            (box.left.toInt() until box.right.toInt()).sumOf { x ->
                                rows(box).count { y -> close(c.at(x, y), ink) }
                            }
                        assertTrue("$c: $written px in its colour", written > box.width() * box.height() / 2 * 0.15f)
                        if (shape == CoverShape.WHOLE) {
                            val ratio = PillContrast.ratio(ink, ground(c))
                            assertTrue("$c: $ratio:1", ratio >= 3.0)
                        } else {
                            val ratio = PillContrast.ratio(veiled(ink), veiled(ground(c)))
                            assertTrue("$c: $ratio:1 after the veil", ratio >= 2.1)
                        }
                    }
                }
            }
        }
    }

    /**
     * Under the veil a low is read at least as well as a value in range, very low stays the deeper red of the two, and no
     * range passes for one on another side: 10 in L*a*b* is the least distance that the app's own reds have to its orange there.
     */
    @Test
    fun theVeilLeavesTheRangesTheirMeaning() {
        val v = CoverFace.VEILED

        fun read(c: Int) = PillContrast.ratio(veiled(c), veiled(Color.BLACK))
        for (ok in listOf(v.tight, v.target)) assertTrue("${read(v.veryLow)}:1, in range ${read(ok)}:1", read(v.veryLow) >= read(ok))
        assertTrue("very low ${read(v.veryLow)}:1, low ${read(v.low)}:1", read(v.low) > read(v.veryLow))

        fun lab(c: Int) = DoubleArray(3).also { ColorUtils.colorToLAB(veiled(c), it) }
        val sides = listOf(listOf(v.veryLow, v.low), listOf(v.tight, v.target), listOf(v.high, v.veryHigh, v.extremelyHigh))
        for ((i, side) in sides.withIndex()) {
            for (a in side) {
                for (b in sides.drop(i + 1).flatten()) {
                    val apart = ColorUtils.distanceEuclidean(lab(a), lab(b))
                    assertTrue("${Integer.toHexString(a)} and ${Integer.toHexString(b)} are $apart apart", apart >= 10)
                }
            }
        }
    }

    @Test
    fun anOldValueNeverLooksCurrent() {
        val pal = GraphPalette.DARK
        val ranges =
            listOf(pal, CoverFace.VEILED).flatMap {
                listOf(it.veryLow, it.low, it.tight, it.target, it.high, it.veryHigh, it.extremelyHigh)
            }
        val tallest = HashMap<Pair<CoverLook, CoverShape>, Float>()
        everything { c ->
            if (c.moment.current) return@everything emptyList()
            val value = c.layout.elements.filter { it.name.startsWith("value.") }
            val problems = ArrayList<String>()
            for (e in value) {
                val box = e.box ?: continue
                for (x in box.left.toInt() until box.right.toInt() step 2) {
                    for (y in box.top.toInt() until box.bottom.toInt() step 2) {
                        val p = c.at(x, y)
                        if (ranges.any { close(p, it, 3) }) return@everything listOf("${e.name} has a range's colour at $x, $y")
                    }
                }
            }
            c.layout
                .all("value.trend")
                .filter { it.info != "ring" }
                .forEach { problems += "an arrow: ${it.info}" }
            c.layout
                .all("mini.dot")
                .filter { it.info != "hollow" }
                .forEach { problems += "a full dot on the mini graph" }
            val number = c.layout.first("value.number")
            if (c.moment.name == "old") {
                if (number?.info?.endsWith(" struck") != true) problems += "not struck: ${number?.info}"
                val most =
                    tallest.getOrPut(c.options.look to c.shape) {
                        draw(moment("in-range"), CoverOptions(c.options.look), c.shape).number.height()
                    }
                if ((number?.box?.height() ?: 0f) >= most) problems += "as large as a current one"
            } else if (number != null) {
                problems += "shows ${number.info}"
            }
            problems
        }
        for (m in moments) {
            val accent = GlucoseCover.accent(m.model, m.config)
            val sgv = m.model.latest?.sgv
            if (m.current) assertEquals(m.name, pal.at(Bands(), checkNotNull(sgv)), accent) else assertNull(m.name, accent)
        }
    }

    /** A cover the car kept says so itself: the reading's clock time is on it at every age, once. */
    @Test
    fun theReadingsTimeIsAlwaysThere() =
        everything { c ->
            val latest = c.moment.model.latest
            val times =
                c.layout.elements
                    .filter { it.name == "time.text" && it.box == null }
                    .map { it.info }
            // no reading yet; a sensor that warms up says when it is ready, one that ended that it did
            if (latest == null || c.moment.name == "warm-up" || c.moment.name == "sensor-ended") return@everything emptyList()
            val want = Freshness.timeText(latest.t, Scenes.NOW)
            if (times == listOf(want)) emptyList() else listOf("says $times, want $want")
        }

    /** The metrics are the card's own, the main one first, never more than asked for or than the look holds. */
    @Test
    fun theMetricsAreTheCards() =
        everything { c ->
            val style = GlucoseCover.style(c.moment.config, c.options)
            val card = GlucoseCard.slotItems(c.moment.model, style, c.options.metrics)
            // the tall graph keeps its width
            val most = if (c.shape == CoverShape.TALL && c.options.look == CoverLook.GRAPH) 1 else 2
            val want = card.take(most).map { Slots.describe(it, false, null) }.toSet()
            val got =
                c.layout
                    .all("slot")
                    .map { it.info.removeSuffix(" [main]") }
                    .toSet()
            // and each is drawn: something shines in its place
            val dark =
                c.layout.all("slot").filter { e ->
                    val box = checkNotNull(e.box)
                    val lit =
                        (box.left.toInt() until box.right.toInt() step 2).sumOf { x ->
                            (box.top.toInt() until box.bottom.toInt() step 2).count { y ->
                                c.at(x, y).let { maxOf(Color.red(it), Color.green(it), Color.blue(it)) } > 0x48
                            }
                        }
                    lit < box.width() * box.height() / 4 * 0.1f
                }
            listOfNotNull("shows $got, the card $want".takeIf { got != want }) + dark.map { "nothing drawn for ${it.info}" }
        }

    /** Whatever the music app sends: none, a single point, a long strip, a see-through one, one it already threw away. */
    @Test
    fun anyCoverWorks() {
        val clear = CoverScenes.plain(Color.TRANSPARENT)
        val gone = CoverScenes.plain(Color.RED).apply { recycle() }
        val m = moment("in-range")
        val arts =
            mapOf(
                "none" to null,
                "1 x 1" to CoverScenes.plain(Color.YELLOW, 1, 1),
                "wide" to CoverScenes.plain(Color.CYAN, 1200, 90),
                "tall" to CoverScenes.plain(Color.CYAN, 40, 900),
                "huge" to CoverScenes.plain(Color.WHITE, 3000, 3000),
                "clear" to clear,
                "recycled" to gone,
            )
        for ((name, art) in arts) {
            for (shape in CoverShape.entries) {
                for (look in CoverLook.entries) {
                    val out = GlucoseCover.image(art, m.model, m.config, CoverOptions(look), shape, 200)
                    assertEquals("$name $shape", 200, out.width)
                    assertEquals("$name $shape", shape.height(200), out.height)
                    for (x in 0 until 200 step 9) {
                        for (y in 0 until out.height step 9) assertEquals("$name $shape $look", 255, Color.alpha(out.getPixel(x, y)))
                    }
                }
            }
        }
        // a cover without one, a clear one and one that is gone are the same picture; the given one never changes
        val none = pixels(GlucoseCover.image(null, m.model, m.config, width = 200))
        for (a in listOf(clear, gone)) assertArrayEquals(none, pixels(GlucoseCover.image(a, m.model, m.config, width = 200)))
        assertEquals(Color.TRANSPARENT, clear.getPixel(150, 150))
    }

    /** The look keeps as much of the song's cover as it says: the upper half, most of it, or its lower part under the veil. */
    @Test
    fun theSongsCoverStillShows() {
        fun shows(
            look: CoverLook,
            shape: CoverShape,
            x: Float,
            y: Float,
        ): Boolean {
            val b = draw(moment("in-range"), CoverOptions(look, 2), shape, CoverScenes.plain(Color.CYAN)).picture
            return b.getPixel((x * b.width).toInt(), (y * b.height).toInt()) == Color.CYAN
        }
        assertTrue(shows(CoverLook.HALF, CoverShape.WHOLE, 0.5f, 0.3f))
        assertTrue(shows(CoverLook.CORNER, CoverShape.WHOLE, 0.5f, 0.5f))
        assertTrue(shows(CoverLook.CORNER, CoverShape.WHOLE, 0.95f, 0.9f))
        for (look in CoverLook.entries) {
            assertTrue("$look", shows(look, CoverShape.TALL, 0.5f, 0.9f))
            assertTrue("$look", shows(look, CoverShape.CROPPED, 0.5f, 0.95f))
        }
    }

    /** Several at once give the same picture as one: nothing is shared between them. */
    @Test
    fun itIsSafeOnAnyThread() {
        val m = moment("in-range")
        val art = CoverScenes.busy(300)

        fun one() = pixels(GlucoseCover.image(art, m.model, m.config, width = 200))
        val want = one()
        val pool = Executors.newFixedThreadPool(4)
        try {
            for (f in pool.invokeAll(List(12) { Callable { one() } })) assertArrayEquals(want, f.get())
        } finally {
            pool.shutdownNow()
        }
    }

    /**
     * A full-size cover over a month of readings, one a minute, as each new reading and song asks for one: far under what
     * anyone waits for, on any machine, and little left behind for the garbage collector.
     */
    @Test
    fun aCoverCostsLittle() {
        val month =
            List(31 * 1440) { i -> GlucosePoint(Scenes.NOW - (31 * 1440 - i) * 60L, (130 + 70 * sin(i / 180.0)).toInt(), 0.4) }
        val art = CoverScenes.busy(1000)
        val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        for (look in listOf(CoverLook.MINI, CoverLook.GRAPH)) {
            for (shape in listOf(CoverShape.WHOLE, CoverShape.TALL)) {
                val times = ArrayList<Long>()
                var allocated = 0L
                repeat(40) { i ->
                    val m = CoverScenes.model(month, words)
                    val a0 = bean.currentThreadAllocatedBytes
                    val t0 = System.nanoTime()
                    GlucoseCover.image(art, m, GraphConfig(), CoverOptions(look), shape).recycle()
                    if (i >= 20) {
                        times += System.nanoTime() - t0
                        allocated += bean.currentThreadAllocatedBytes - a0
                    }
                }
                val ms = times.sorted()[times.size / 2] / 1e6
                val kb = allocated / times.size / 1024
                println("cover $look $shape: median %.1f ms, $kb KB allocated".format(Locale.US, ms))
                assertTrue("$look $shape takes $ms ms", ms < 400)
                assertTrue("$look $shape allocates $kb KB", kb < 8 * 1024)
            }
        }
    }

    /** A stored look comes back; anything else is the default. */
    @Test
    fun looksByKey() {
        for (l in CoverLook.entries) assertEquals(l, CoverLook.of(l.key))
        assertEquals(CoverLook.MINI, CoverLook.of(null))
        assertEquals(CoverLook.MINI, CoverLook.of("other"))
    }

    private companion object {
        const val W = 300

        fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

        /** What may not stand on one another. */
        val PIECES =
            setOf("value.number", "value.trend", "value.time", "value.none", "value.warmup", "value.ended", "slot", "mini", "chart")
    }
}
