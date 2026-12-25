// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package android.content.res

import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

class LocaleList(private val all: List<Locale>) {
    operator fun get(i: Int): Locale = all[i]

    fun size() = all.size
}

class Configuration(var locales: LocaleList, var fontScale: Float = 1f) {
    constructor(o: Configuration) : this(o.locales, o.fontScale)

    fun setLocale(l: Locale) {
        locales = LocaleList(listOf(l))
    }
}

class AssetManager(val dir: File)

/** Android's own strings.xml files read by the ids of the generated R ([app.mauri.sukrara.desktop.Names]). */
class Resources(private val res: List<File>, private val assetsDir: File, lang: Locale) {
    val assets = AssetManager(assetsDir)
    private val locale = lang
    val configuration = Configuration(LocaleList(listOf(lang)))
    private val one = HashMap<String, String>()
    private val many = HashMap<String, Map<String, String>>()

    init {
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        for (values in listOf("values", "values-es").take(if (lang.language == "es") 2 else 1)) for (dir in res) read(builder.parse(File(dir, "$values/strings.xml")).documentElement)
    }

    private fun text(s: String) =
        s.trim().replace(Regex("\\s*\\n\\s*"), " ").removeSurrounding("\"").replace("\\'", "'").replace("\\n", "\n").replace("\\\"", "\"").replace("\\@", "@")
            .replace(Regex("\\\\u([0-9a-fA-F]{4})")) { it.groupValues[1].toInt(16).toChar().toString() }

    private fun read(root: Element) {
        for (e in root.elements()) {
            when (e.tagName) {
                "string" -> one[e.getAttribute("name")] = text(e.textContent)
                "plurals" -> many[e.getAttribute("name")] = e.elements().associate { it.getAttribute("quantity") to text(it.textContent) }
            }
        }
    }

    private fun Element.elements() = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun name(id: Int) = app.mauri.sukrara.desktop.Names.of[id]

    /** The same words in another language. */
    fun of(l: Locale) = Resources(res, assetsDir, l)

    class NotFoundException(name: String) : RuntimeException(name)

    fun getIdentifier(name: String, type: String, pkg: String) = app.mauri.sukrara.desktop.Names.of.indexOf(name).coerceAtLeast(0)

    fun getString(id: Int): String = one.getValue(name(id))

    fun getString(id: Int, vararg a: Any?): String = String.format(locale, getString(id), *a)

    /** English and Spanish: one, or other (Spanish `many` is for millions). */
    fun getQuantityString(id: Int, n: Int, vararg a: Any?): String =
        many.getValue(name(id)).let { String.format(locale, (if (n == 1) it["one"] else null) ?: it.getValue("other"), *a) }

    fun getQuantityText(id: Int, n: Int): CharSequence = getQuantityString(id, n)

    fun getQuantityString(id: Int, n: Int): String = many.getValue(name(id)).let { (if (n == 1) it["one"] else null) ?: it.getValue("other") }
}
