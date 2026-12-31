// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import app.mauri.sukrara.core.model.minimed.MiniMedAlertWords
import app.mauri.sukrara.core.model.minimed.MiniMedAlerts
import app.mauri.sukrara.core.model.minimed.MiniMedMessageKind
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Base64
import java.util.Locale

/**
 * MiniMed's words and pictures as the installed app carries them (docs/49 "A reader for every language, unit and
 * update"): the status layout's view ids ([ids], 0 = missing), the words for the reader ([words]), the 12 arrow masks
 * ([masks]), the languages it is translated to ([translated]) and those of each sensor message ([messageLangs]: its
 * normalised words → the language tags that say it so, "" = the app's default). [layout] = it still has the status
 * layout by name.
 */
class LoadedVocabulary(
    val pkg: String,
    val versionCode: Long,
    val ids: Map<String, Int>,
    val words: MiniMedVocabulary,
    val masks: Map<String, BooleanArray>,
    val translated: List<String>,
    val layout: Boolean,
    val messageLangs: Map<String, List<String>> = emptyMap(),
) {
    fun id(name: String): Int = ids[name] ?: 0

    /**
     * The language MiniMed shows [message] in (a BCP 47 tag), so TalkBack reads its quoted words in it: the languages whose
     * words it is (the phone's own first when several say it alike), else (a message with a number in it) the phone's
     * language when MiniMed carries it; MiniMed's default is English. [phone] = the phone's languages, in order.
     */
    fun language(
        message: String,
        phone: List<Locale>,
    ): String {
        val said = messageLangs[MiniMedVocabulary.norm(message)]
        val carried = said ?: (listOf("") + translated)
        for (l in phone) {
            carried.firstOrNull { it.isNotEmpty() && Locale.forLanguageTag(it).language == l.language }?.let { return it }
        }
        return said?.firstOrNull()?.ifEmpty { null } ?: DEFAULT_LANGUAGE
    }

    companion object {
        /** MiniMed's default resources' language. */
        const val DEFAULT_LANGUAGE = "en"
    }
}

/**
 * Loads [LoadedVocabulary] from the installed app (`createPackageContext`: MiniMed never runs) and caches it per
 * package and `longVersionCode` in `cacheDir/minimed/` (a new version loads again). Nothing here is a table of
 * MiniMed's texts: every word comes from the app, in every language it carries.
 */
class MiniMedVocabularyLoader(
    private val context: Context,
) {
    @Volatile private var memory: LoadedVocabulary? = null

    private val dir get() = File(context.cacheDir, "minimed")

    /** [pkg]'s vocabulary at [versionCode]: from memory, the cache, or MiniMed's resources. */
    fun load(
        pkg: String,
        versionCode: Long,
    ): LoadedVocabulary {
        memory?.takeIf { it.pkg == pkg && it.versionCode == versionCode }?.let { return it }
        val file = File(dir, "$pkg-$versionCode.json")
        val cached = runCatching { fromCache(JSON.decodeFromString(Cached.serializer(), file.readText())) }.getOrNull()
        // a cache written before the alert layout's views were looked up loads MiniMed's words again (no alert words
        // in it: its decoding fails above)
        val v =
            cached?.takeIf { it.pkg == pkg && it.versionCode == versionCode && it.ids.keys.containsAll(ALL_VIEWS) }
                ?: fresh(pkg, versionCode).also { save(it, file) }
        memory = v
        return v
    }

    private fun fresh(
        pkg: String,
        versionCode: Long,
    ): LoadedVocabulary {
        val pctx = context.createPackageContext(pkg, 0)
        val res = pctx.resources

        fun rid(
            name: String,
            type: String,
        ) = res.getIdentifier(name, type, pkg)
        val ids = ALL_VIEWS.associateWith { rid(it, "id") }
        val mg = HashSet<String>()
        val mmol = HashSet<String>()
        val high = HashMap<String, Int>()
        val low = HashMap<String, Int>()
        val messages = HashMap<String, MiniMedMessageKind>()
        val messageLangs = HashMap<String, MutableList<String>>()
        val translated = ArrayList<String>()
        val alertTexts = ArrayList<Map<String, String>>()
        val updatingDefault = rid("BC_STATUS_UPDATING", "string").takeIf { it != 0 }?.let { res.getString(it) }
        for (tag in listOf("") + pctx.assets.locales.filter { it.isNotEmpty() }) {
            val lr = localised(pctx, res, tag)

            fun str(name: String) = rid(name, "string").takeIf { it != 0 }?.let { runCatching { lr.getString(it) }.getOrNull() }
            val mgU = str("BC_UNITS_MG_PER_DL") ?: continue
            val mmolU = str("BC_UNITS_MMOL_PER_L") ?: continue
            mg += MiniMedVocabulary.norm(mgU)
            mmol += MiniMedVocabulary.norm(mmolU)
            if (tag.isNotEmpty() && str("BC_STATUS_UPDATING") != updatingDefault) translated += tag
            for ((into, names) in listOf(high to HIGH, low to LOW)) {
                for ((name, limit) in names) {
                    val unit = if (name.contains("MMOL")) mmolU else mgU
                    str(name)?.let { into[MiniMedVocabulary.norm(it)] = limit }
                    str(name + "_NU")?.let { into[MiniMedVocabulary.norm(it)] = limit }
                    str(name + "_NO_LINE_BREAK")?.let { f ->
                        runCatching { String.format(f, unit) }.getOrNull()?.let { into[MiniMedVocabulary.norm(it)] = limit }
                    }
                }
            }
            alertTexts +=
                MiniMedAlerts.NAMES.keys
                    .mapNotNull { name -> str(name)?.let { name to it } }
                    .toMap()
            for ((name, kind) in MESSAGES) {
                str(name)?.let {
                    val n = MiniMedVocabulary.norm(it)
                    messages[n] = kind
                    messageLangs.getOrPut(n, ::ArrayList) += tag
                }
            }
        }
        val masks = HashMap<String, BooleanArray>()
        for (name in MiniMedVocabulary.ARROWS.keys) {
            val id = rid(name, "drawable")
            if (id != 0) runCatching { masks[name] = mask(res.getDrawable(id, null)) }
        }
        val words =
            MiniMedVocabulary(
                mgdl = mg,
                mmol = mmol,
                high = high,
                low = low,
                arrows = MiniMedVocabulary.ARROWS.filterKeys { it in masks },
                messages = messages,
                alerts = MiniMedAlerts.words(alertTexts),
            )
        return LoadedVocabulary(pkg, versionCode, ids, words, masks, translated, rid(LAYOUT, "layout") != 0, messageLangs)
    }

    private fun save(
        v: LoadedVocabulary,
        file: File,
    ) {
        runCatching {
            dir.mkdirs()
            // one version at a time: an update's old words go
            dir.listFiles()?.forEach { it.delete() }
            file.writeText(JSON.encodeToString(Cached.serializer(), toCache(v)))
        }
    }

    @Serializable
    private data class Cached(
        val pkg: String,
        val versionCode: Long,
        val ids: Map<String, Int>,
        val mgdl: Set<String>,
        val mmol: Set<String>,
        val high: Map<String, Int>,
        val low: Map<String, Int>,
        val messages: Map<String, String>,
        val masks: Map<String, String>,
        val translated: List<String>,
        val layout: Boolean,
        // no default: a cache written before it loads MiniMed's words again
        val messageLangs: Map<String, List<String>>,
        val alertTitles: Map<String, String>,
        val alertFormats: Map<String, String>,
    )

    private fun toCache(v: LoadedVocabulary) =
        Cached(
            v.pkg,
            v.versionCode,
            v.ids,
            v.words.mgdl,
            v.words.mmol,
            v.words.high,
            v.words.low,
            v.words.messages.mapValues { it.value.id },
            v.masks.mapValues { (_, m) -> Base64.getEncoder().encodeToString(ByteArray(m.size) { if (m[it]) 1 else 0 }) },
            v.translated,
            v.layout,
            v.messageLangs,
            v.words.alerts.titles,
            v.words.alerts.formats,
        )

    private fun fromCache(c: Cached): LoadedVocabulary {
        val masks = c.masks.mapValues { (_, s) -> Base64.getDecoder().decode(s).let { b -> BooleanArray(b.size) { b[it] != 0.toByte() } } }
        return LoadedVocabulary(
            c.pkg,
            c.versionCode,
            c.ids,
            MiniMedVocabulary(
                c.mgdl,
                c.mmol,
                c.high,
                c.low,
                MiniMedVocabulary.ARROWS.filterKeys { it in masks },
                c.messages.mapNotNull { (k, v) -> MiniMedMessageKind.of(v)?.let { k to it } }.toMap(),
                MiniMedAlertWords(c.alertTitles, c.alertFormats),
            ),
            masks,
            c.translated,
            c.layout,
            c.messageLangs,
        )
    }

    companion object {
        /** MiniMed's status layout. */
        const val LAYOUT = "system_status_notification"

        /** The view ids looked up: the status layout's and the alert layout's (#288). */
        val ALL_VIEWS: List<String> = MiniMedVocabulary.VIEWS + MiniMedAlerts.VIEWS

        // phrase resource → the limit it stands for, in mg/dL (MiniMed shows 40–400 mg/dL, 2.2–22.2 mmol/L)
        private val HIGH = mapOf("BC_STATUS_ABOVE_400_MG_DL" to 400, "BC_STATUS_ABOVE_22_2_MMOL_L" to 400)
        private val LOW =
            mapOf(
                "BC_STATUS_BELOW_40_MG_DL" to 40,
                "BC_STATUS_BELOW_50_MG_DL" to 50,
                "BC_STATUS_BELOW_2_2_MMOL_L" to 40,
                "BC_STATUS_BELOW_2_8_MMOL_L" to 50,
            )

        /**
         * MiniMed's sensor / pump messages by resource name → their kind (MiniMed Mobile 3.4.0's string names, docs/49;
         * the fake has `BC_STATUS_WARM_UP` and `BC_STATUS_NO_SENSOR_SIGNAL`). A name the app lacks is skipped; a message
         * of no known kind (or one with a number in it: *Warm-up 1 h 20 min*) still reads as MiniMed's own words.
         */
        val MESSAGES: Map<String, MiniMedMessageKind> =
            mapOf(
                "BC_STATUS_WARM_UP" to MiniMedMessageKind.WarmUp,
                "BC_STATUS_WAITING_WARM_UP" to MiniMedMessageKind.WarmUp,
                "BC_STATUS_SENSOR_STARTING" to MiniMedMessageKind.WarmUp,
                "BC_STATUS_NO_SENSOR_SIGNAL" to MiniMedMessageKind.NoSignal,
                "BC_STATUS_SEARCHING_FOR_SENSOR_SIGNAL" to MiniMedMessageKind.NoSignal,
                "BC_STATUS_CALIBRATION_REQIRED" to MiniMedMessageKind.Calibration,
                "BC_STATUS_ENTER_BG_NOW" to MiniMedMessageKind.Calibration,
                "BC_STATUS_LOAD_RESERVOIR" to MiniMedMessageKind.Suspended,
                "BC_STATUS_LOAD_RESERVOIR_AHCL" to MiniMedMessageKind.Suspended,
                "BC_STATUS_DELIVERY_SUSPEND" to MiniMedMessageKind.Suspended,
                "BC_STATUS_SUSPENDED_BEFORE_LOW" to MiniMedMessageKind.Suspended,
                "BC_STATUS_SUSPENDED_ON_LOW" to MiniMedMessageKind.Suspended,
            )

        private val JSON = Json { ignoreUnknownKeys = true }

        /** [pctx]'s resources in the language [tag] ("" = the app's default). */
        fun localised(
            pctx: Context,
            res: Resources,
            tag: String,
        ): Resources {
            val conf = Configuration(res.configuration)
            conf.setLocale(if (tag.isEmpty()) Locale.ROOT else Locale.forLanguageTag(tag))
            return pctx.createConfigurationContext(conf).resources
        }

        /** The arrow masks' size: every picture is compared at this size, never at the view's (docs/49 rule 4). */
        const val M = 48

        /** [d]'s shape at [M] × [M] (alpha > 127), drawn from a copy so the view's own drawable is never drawn first. */
        fun mask(d: Drawable): BooleanArray {
            val bmp = Bitmap.createBitmap(M, M, Bitmap.Config.ARGB_8888)
            val copy = d.constantState?.newDrawable()?.mutate() ?: d
            copy.setBounds(0, 0, M, M)
            copy.draw(Canvas(bmp))
            val px = IntArray(M * M)
            bmp.getPixels(px, 0, M, 0, 0, M, M)
            bmp.recycle()
            return BooleanArray(M * M) { Color.alpha(px[it]) > 127 }
        }
    }
}
