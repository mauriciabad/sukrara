// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import javax.imageio.ImageIO

/**
 * A module's screenshot goldens: its golden tests draw every picture into `build/goldens` on each test run, and
 * `goldens/<name>.txt` (next to the module's build file) keeps its [GoldenFingerprint]. The pictures the website shows
 * are the only ones in git (`website/src/assets/android/<name>.webp`, lossless, refreshed by [RecordGoldens]).
 */
abstract class GoldensTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val pictures: DirectoryProperty

    @get:Internal
    abstract val fingerprints: DirectoryProperty

    /** The website's copies: the ones named like this module's goldens are its own. */
    @get:Internal
    abstract val website: DirectoryProperty

    /** `--tests` narrowed the test run: a golden without a picture is one that didn't run, not one that's gone. */
    @get:Input
    abstract val filtered: Property<Boolean>

    @get:Input
    abstract val module: Property<String>

    protected fun drawn(): Map<String, File> = files(pictures.get().asFile, ".png")

    protected fun recorded(): Map<String, GoldenFingerprint> =
        fingerprints.get().asFile.listFiles { f -> f.name.endsWith(".txt") }.orEmpty()
            .associate { it.name.removeSuffix(".txt") to GoldenFingerprint.parse(it.readText()) }

    protected fun websiteCopies(names: Set<String>): Map<String, File> =
        files(website.get().asFile, ".webp").filterKeys { it in names }

    private fun files(
        dir: File,
        suffix: String,
    ): Map<String, File> =
        dir.listFiles { f -> f.name.endsWith(suffix) }.orEmpty().associateBy { it.name.removeSuffix(suffix) }.toSortedMap()
}

/** `verifyGoldens` (in `check`): every picture the tests drew matches its golden. */
@DisableCachingByDefault(because = "reads pictures and writes a report; cheap next to the tests that draw them")
abstract class VerifyGoldens : GoldensTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val fingerprintFiles get() = fingerprints.asFileTree

    @get:OutputDirectory
    abstract val report: DirectoryProperty

    @TaskAction
    fun verify() {
        val want = recorded()
        val drawn = drawn()
        val out = report.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val problems = mutableListOf<String>()
        var byCells = 0
        for ((name, file) in drawn) {
            val golden = want[name]
            if (golden == null) {
                problems += "$name: new, not recorded yet"
                file.copyTo(File(out, "$name.png"), overwrite = true)
                continue
            }
            val image = ImageIO.read(file)
            val exact = golden.machine == GoldenFingerprint.MACHINE
            if (exact && golden.hash == GoldenFingerprint.hash(image)) continue
            val changed = GoldenFingerprint.changed(golden.cells, GoldenFingerprint.cells(image))
            if (changed?.isEmpty() == true && !exact) {
                byCells++
                continue
            }
            problems += when {
                changed == null -> "$name: ${image.width}x${image.height}, the golden is ${golden.cells.width}x${golden.cells.height}"
                changed.isEmpty() -> "$name: pixels changed, too few or too faint to move a cell (look at the full reference)"
                else -> "$name: ${changed.size} cells of ${GoldenFingerprint.CELL} px changed"
            }
            file.copyTo(File(out, "$name.png"), overwrite = true)
            ImageIO.write(GoldenFingerprint.picture(golden.cells), "png", File(out, "$name-reference.png"))
            if (!changed.isNullOrEmpty()) ImageIO.write(GoldenFingerprint.diff(image, changed), "png", File(out, "$name-diff.png"))
        }
        if (!filtered.get()) (want.keys - drawn.keys).forEach { problems += "$it: recorded, but no test draws it" }
        if (byCells > 0) {
            logger.lifecycle(
                "${module.get()}: $byCells goldens recorded on another machine than this ${GoldenFingerprint.MACHINE}: " +
                    "compared by their ${GoldenFingerprint.CELL} px cells, not pixel by pixel",
            )
        }
        if (problems.isEmpty()) return
        throw GradleException(
            buildString {
                appendLine("${module.get()}: ${problems.size} screenshot goldens differ from goldens/:")
                problems.forEach { appendLine("  - $it") }
                appendLine("Pictures in ${out.path}: <name>.png as drawn now, <name>-reference.png as its cells keep it,")
                appendLine("<name>-diff.png with the changed cells in red. On CI: this run's `goldens-report` artifact.")
                appendLine("Full-size references: the `goldens` artifact of the Goldens run named in `git log -1 -- goldens`.")
                appendLine("A change you meant: gh workflow run goldens.yml --ref <branch> (docs/DEVELOPMENT.md \"Screenshot goldens\").")
            },
        )
    }
}

/** `recordGoldens`: goldens/ from the pictures the tests drew, and the website's copies of them refreshed. */
@DisableCachingByDefault(because = "writes the source tree")
abstract class RecordGoldens : GoldensTask() {
    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun record() {
        val dir = fingerprints.get().asFile
        val old = recorded()
        val drawn = drawn()
        var changed = 0
        val redrawn = mutableSetOf<String>()
        for ((name, file) in drawn) {
            val now = GoldenFingerprint.of(ImageIO.read(file))
            val was = old[name]
            // a golden this machine draws the same, as far as the cells see, keeps another machine's exact hash; CI's
            // own hash always replaces it
            val same = was != null && GoldenFingerprint.changed(was.cells, now.cells)?.isEmpty() == true
            val keep = was != null && same && was.machine != now.machine && now.machine != GoldenFingerprint.CI
            if (was != null && (was.hash == now.hash || keep)) continue
            dir.mkdirs()
            File(dir, "$name.txt").writeText(now.text())
            changed++
            if (!same) redrawn += name
        }
        // a whole run drops the goldens no test draws any more; a narrowed one keeps those it didn't run
        val dropped = if (filtered.get()) emptySet() else old.keys - drawn.keys
        dropped.forEach { File(dir, "$it.txt").delete() }
        // the website's copy only when its golden shows something else: a byte-different copy of the same picture is
        // history for nothing
        val copies = websiteCopies(redrawn)
        copies.forEach { (name, copy) -> webp(drawn.getValue(name), copy) }
        logger.lifecycle(
            "${module.get()}: ${drawn.size} goldens drawn on ${GoldenFingerprint.MACHINE}, $changed recorded, " +
                "${dropped.size} dropped, ${copies.size} website pictures refreshed",
        )
    }

    /** Lossless WebP, as tools/img/webp.py writes the website's pictures (cwebp: `brew install webp`, apt `webp`). */
    private fun webp(
        png: File,
        out: File,
    ) {
        val cwebp = listOf("/opt/homebrew/bin/cwebp", "/usr/local/bin/cwebp", "/usr/bin/cwebp").firstOrNull { File(it).canExecute() }
            ?: throw GradleException("recordGoldens: no cwebp to refresh ${out.name} (brew install webp / apt-get install webp)")
        val p = ProcessBuilder(cwebp, "-quiet", "-lossless", "-z", "9", png.path, "-o", out.path).redirectErrorStream(true).start()
        val said = p.inputStream.bufferedReader().readText()
        if (p.waitFor() != 0) throw GradleException("recordGoldens: cwebp failed on ${png.name}: $said")
    }
}
