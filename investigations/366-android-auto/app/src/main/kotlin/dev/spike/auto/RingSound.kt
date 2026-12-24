// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.util.Log

/**
 * The sound of the lab's channels, as Sukrara's own provider gives its alert sounds: it logs who opens it, and when
 * (#372: does Android ask for the sound of a notification it mutes?).
 */
class RingSound : ContentProvider() {
    override fun onCreate() = true

    override fun openAssetFile(
        uri: Uri,
        mode: String,
    ): AssetFileDescriptor? {
        Log.i(TAG, "sound asked: $uri by $callingPackage")
        val ctx = context ?: return null
        return Ring.sound(ctx)?.let { ctx.contentResolver.openAssetFileDescriptor(it, "r") }
    }

    override fun getType(uri: Uri) = "audio/ogg"

    override fun canonicalize(url: Uri) = url

    override fun uncanonicalize(url: Uri) = url

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        args: Array<out String>?,
        sort: String?,
    ) = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        args: Array<out String>?,
    ) = 0

    override fun delete(
        uri: Uri,
        selection: String?,
        args: Array<out String>?,
    ) = 0

    companion object {
        fun uri(channel: String): Uri = Uri.parse("content://dev.spike.auto.ringsound/$channel")
    }
}
