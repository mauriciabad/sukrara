// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.DexFile
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.io.File
import java.util.zip.ZipFile

/** Which Android Auto this is: an update changes its class names. */
fun buildOf(apk: String) = File(apk).run { "${length()}-${lastModified()}" }

/**
 * Finds the classes that hold Android Auto's switches, in this app and not inside Android Auto: Android Auto's class
 * names change with every update, a text in one of them doesn't. The class that says [TEXT] is the parent of the
 * switches' classes; the module checks their shape again before it uses them ([Flags]).
 */
object Finder {
    const val TEXT = "Invalid Phenotype flag value for flag"

    /** More relatives than this: it isn't what we think it is. */
    private const val MANY = 60

    class Found(
        val classes: List<String>,
        val note: String,
    )

    fun find(apk: File): Found =
        ZipFile(apk).use { zip ->
            val names =
                zip
                    .entries()
                    .asSequence()
                    .map { it.name }
                    .filter { it.matches(Regex("classes\\d*\\.dex")) }
                    .toList()
            // one at a time: each is up to 10 MB
            find(names.asSequence().map { DexBackedDexFile(Opcodes.getDefault(), zip.getInputStream(zip.getEntry(it)).readBytes()) })
        }

    fun find(files: Sequence<DexFile>): Found {
        val parents = HashMap<String, String>()
        val saying = ArrayList<String>()
        for (dex in files) {
            val worth = dex !is DexBackedDexFile || dex.stringReferences.any { it.string.startsWith(TEXT) }
            for (c in dex.classes) {
                c.superclass?.let { parents[c.type] = it }
                if (worth && c.methods.any { m -> m.implementation?.instructions?.any(::says) == true }) saying += c.type
            }
        }
        if (saying.size != 1) return Found(emptyList(), "${saying.size} classes say \"$TEXT\", expected one")
        // up to the last parent that is Android Auto's own, then every relative below it
        var top = saying[0]
        while (parents[top] in parents) top = parents.getValue(top)

        fun below(type: String): Boolean {
            var t: String? = type
            while (t != null && t != top) t = parents[t]
            return t == top
        }
        val family = parents.keys.filter(::below).sortedBy { if (it == saying[0]) "" else it }
        if (family.size > MANY) return Found(emptyList(), "${family.size} relatives of ${name(saying[0])}: too many")
        return Found(family.map(::name), "${name(saying[0])} and ${family.size - 1} relatives")
    }

    private fun says(i: Any) = ((i as? ReferenceInstruction)?.reference as? StringReference)?.string?.startsWith(TEXT) == true

    /** `Lab/c;` → `ab.c` */
    private fun name(type: String) = type.removePrefix("L").removeSuffix(";").replace('/', '.')
}
