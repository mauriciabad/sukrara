// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A made-up APK with two dex files, in the shape other projects describe: no file of Android Auto is read here. */
class FinderTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `the class with the text comes first, then its relatives in every dex`() {
        val found =
            Finder.find(
                apk(
                    listOf(type("ab.root", OBJECT), type("ab.flag", "ab.root", Finder.TEXT + " "), type("ab.other", OBJECT, "GH.Something")),
                    listOf(type("cd.yesno", "ab.flag"), type("cd.number", "ab.root"), type("cd.stranger", "ab.other")),
                ),
            )
        assertEquals(listOf("ab.flag", "ab.root", "cd.number", "cd.yesno"), found.classes)
        assertEquals("ab.flag and 3 relatives", found.note)
    }

    @Test fun `nothing is guessed when no class or two classes say it`() {
        assertEquals(emptyList<String>(), Finder.find(apk(listOf(type("ab.flag", OBJECT, "something else")))).classes)
        val two = Finder.find(apk(listOf(type("ab.one", OBJECT, Finder.TEXT)), listOf(type("ab.two", OBJECT, Finder.TEXT))))
        assertEquals(emptyList<String>(), two.classes)
        assertEquals("2 classes say \"${Finder.TEXT}\", expected one", two.note)
    }

    @Test fun `a family that is too large is not the one`() {
        val many = (1..70).map { type("ab.c$it", "ab.flag") }
        assertEquals(emptyList<String>(), Finder.find(apk(many + type("ab.flag", OBJECT, Finder.TEXT))).classes)
    }

    private fun type(
        name: String,
        parent: String,
        text: String? = null,
    ): ImmutableClassDef {
        val self = "L${name.replace('.', '/')};"
        val code =
            listOfNotNull(
                text?.let { ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(it)) },
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
        val method =
            ImmutableMethod(self, "a", emptyList(), "V", AccessFlags.PUBLIC.value, null, null, ImmutableMethodImplementation(2, code, null, null))
        return ImmutableClassDef(self, AccessFlags.PUBLIC.value, "L${parent.replace('.', '/')};", null, null, null, null, listOf(method))
    }

    private fun apk(vararg dexes: List<ImmutableClassDef>): File =
        folder.newFile().also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                dexes.forEachIndexed { i, classes ->
                    val pool = DexPool(Opcodes.getDefault())
                    classes.forEach(pool::internClass)
                    val data = MemoryDataStore().also(pool::writeTo)
                    zip.putNextEntry(ZipEntry(if (i == 0) "classes.dex" else "classes${i + 1}.dex"))
                    zip.write(data.data, 0, data.size)
                    zip.closeEntry()
                }
            }
        }

    private companion object {
        const val OBJECT = "java.lang.Object"
    }
}
