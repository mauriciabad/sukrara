// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.secure.SecretBox
import app.mauri.sukrara.core.data.secure.SecretFormat
import app.mauri.sukrara.core.data.secure.SecretOpenException
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The secrets' keys on a desktop: one AES key per alias in [dir], itself sealed by [lock] (Windows: DPAPI, which only this
 * Windows account opens). The format is the Android box's.
 */
class DesktopSecretBox(private val dir: File, private val lock: KeyLock) : SecretBox {
    @Synchronized
    override fun seal(alias: String, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(SecretFormat.TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(alias) ?: newKey(alias))
        cipher.updateAAD(aad)
        return cipher.iv + cipher.doFinal(plaintext)
    }

    @Synchronized
    override fun open(alias: String, sealed: ByteArray, aad: ByteArray): ByteArray {
        if (sealed.size <= SecretFormat.IV_BYTES) throw SecretOpenException(transient = false, "too short")
        val key = key(alias) ?: throw SecretOpenException(transient = false, "no key $alias")
        try {
            val cipher = Cipher.getInstance(SecretFormat.TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(SecretFormat.TAG_BITS, sealed, 0, SecretFormat.IV_BYTES))
            cipher.updateAAD(aad)
            return cipher.doFinal(sealed, SecretFormat.IV_BYTES, sealed.size - SecretFormat.IV_BYTES)
        } catch (e: AEADBadTagException) {
            throw SecretOpenException(transient = false, "authentication failed", e)
        }
    }

    private fun file(alias: String) = File(dir, "$alias.key")

    private fun key(alias: String) =
        try {
            file(alias).takeIf { it.exists() }?.let { SecretKeySpec(lock.open(it.readBytes()), "AES") }
        } catch (e: IOException) {
            throw SecretOpenException(transient = true, "key not loadable", e)
        }

    private fun newKey(alias: String): SecretKeySpec {
        val raw = ByteArray(32).also(SecureRandom()::nextBytes)
        dir.mkdirs()
        val next = File(dir, "$alias.new").also { it.writeBytes(lock.seal(raw)) }
        Files.move(next.toPath(), file(alias).toPath(), ATOMIC_MOVE)
        return SecretKeySpec(raw, "AES")
    }
}

/** What seals the keys' own files. */
interface KeyLock {
    fun seal(b: ByteArray): ByteArray

    fun open(b: ByteArray): ByteArray

    /** No lock: a development machine without DPAPI. */
    object None : KeyLock {
        override fun seal(b: ByteArray) = b

        override fun open(b: ByteArray) = b
    }

    /** Windows' own, for this Windows account (`CryptProtectData`). */
    object Dpapi : KeyLock {
        @Structure.FieldOrder("size", "data")
        open class Blob(@JvmField var size: Int = 0, @JvmField var data: Pointer? = null) : Structure() {
            constructor(b: ByteArray) : this(b.size, Memory(b.size.toLong()).also { it.write(0, b, 0, b.size) })
        }

        @Suppress("ktlint", "FunctionName")
        private interface Crypt32 : Library {
            fun CryptProtectData(i: Blob, d: WString?, e: Blob?, r: Pointer?, p: Pointer?, flags: Int, o: Blob): Boolean

            fun CryptUnprotectData(i: Blob, d: Pointer?, e: Blob?, r: Pointer?, p: Pointer?, flags: Int, o: Blob): Boolean
        }

        @Suppress("ktlint", "FunctionName")
        private interface Kernel32 : Library {
            fun LocalFree(p: Pointer?): Pointer?
        }

        private val crypt by lazy { Native.load("crypt32", Crypt32::class.java) }
        private val kernel by lazy { Native.load("kernel32", Kernel32::class.java) }
        private const val NO_UI = 1

        private fun taken(out: Blob, ok: Boolean): ByteArray {
            if (!ok) throw IOException("DPAPI refused")
            return out.data!!.getByteArray(0, out.size).also { kernel.LocalFree(out.data) }
        }

        override fun seal(b: ByteArray) = Blob().let { taken(it, crypt.CryptProtectData(Blob(b), null, null, null, null, NO_UI, it)) }

        override fun open(b: ByteArray) = Blob().let { taken(it, crypt.CryptUnprotectData(Blob(b), null, null, null, null, NO_UI, it)) }
    }
}
