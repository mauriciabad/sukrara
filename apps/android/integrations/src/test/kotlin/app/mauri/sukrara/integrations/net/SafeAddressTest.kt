// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where an upload's token may go: https and a plain host, never somewhere an address only pretends to be. */
class SafeAddressTest {
    @Test
    fun `https with a plain host, a port and a path`() {
        listOf(
            "https://api.libreview.io",
            "https://api-eu.libreview.io/",
            "https://api.libreview.io:8443/lsl/api/measurements?a=1&b=%20",
        ).forEach { assertEquals(it, SafeAddress.of(it)) }
        assertEquals("https://api.libreview.io", SafeAddress.of("  https://api.libreview.io\n"))
    }

    @Test
    fun `nothing without encryption, nothing with a user, nothing that hides its host`() {
        listOf(
            "",
            "api.libreview.io",
            "http://api.libreview.io",
            "ftp://api.libreview.io",
            "https://",
            "https://somebody@evil.example",
            "https://somebody:secret@evil.example/",
            "https://api.libreview.io@evil.example",
            "https://api.libreview.io\\@evil.example",
            "https://api.libreview.io/\\evil.example",
            "https://api.libreview.io/a b",
            "https://api.libreview.io/a\nHost: evil.example",
            "https://api.libreview.io:port",
            "https://api.libreview.io#@evil.example",
        ).forEach { assertNull(it, SafeAddress.of(it, loopback = true)) }
    }

    @Test
    fun `this device's own server only where it is allowed`() {
        assertNull(SafeAddress.of("http://127.0.0.1:8766/lv"))
        assertEquals("http://127.0.0.1:8766/lv", SafeAddress.of("http://127.0.0.1:8766/lv", loopback = true))
        assertEquals("http://localhost:8766", SafeAddress.of("http://localhost:8766", loopback = true))
        assertNull(SafeAddress.of("http://127.0.0.1.evil.example/", loopback = true))
        assertNull(SafeAddress.of("http://192.168.1.5/", loopback = true))
    }
}
