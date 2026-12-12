// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.minimed

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * Logs every notification of a Medtronic app as one JSON line (logcat tag `MMSPIKE` and `files/log.jsonl`):
 * the notification's fields and extras, every view of its custom RemoteViews (id name, text, visibility, and for an
 * image the name of the app drawable it shows, found by comparing alpha masks), and a parsed summary (value, unit,
 * trend, active insulin, auto mode, status message). Pictures (large icon, the rendered custom view) go to
 * `files/img/<hash>.png`. Read-only: it never acts on a notification. [AlsoAccept] adds one more package (the fake).
 */
class MiniMedListener : NotificationListenerService() {
    private var vocabulary: MiniMedVocabulary? = null

    /** MiniMed's words, reloaded when the app updates (its version changes). */
    private fun vocab(pkg: String): MiniMedVocabulary {
        @Suppress("DEPRECATION")
        val version = packageManager.getPackageInfo(pkg, 0).longVersionCode
        vocabulary?.takeIf { it.pkg == pkg && it.versionCode == version }?.let { return it }
        return MiniMedVocabulary.load(this, pkg).also { vocabulary = it }
    }
    private val maskBits = HashMap<String, Map<String, BooleanArray>>()

    override fun onListenerConnected() {
        log(JSONObject().put("event", "connected").put("t", System.currentTimeMillis()))
        activeNotifications?.forEach { handle(it, "active") }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn, "posted")

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (!AlsoAccept.accepts(this, sbn.packageName)) return
        log(
            JSONObject().put("event", "removed").put("t", System.currentTimeMillis())
                .put("pkg", sbn.packageName).put("id", sbn.id).put("tag", sbn.tag),
        )
    }

    private fun handle(sbn: StatusBarNotification, why: String) {
        if (!AlsoAccept.accepts(this, sbn.packageName)) return
        val n = sbn.notification
        val rec = JSONObject()
            .put("event", why).put("t", System.currentTimeMillis())
            .put("pkg", sbn.packageName).put("id", sbn.id).put("tag", sbn.tag)
            .put("postTime", sbn.postTime).put("when", n.`when`)
            .put("channel", n.channelId).put("category", n.category).put("flags", n.flags)
            .put("ongoing", sbn.isOngoing)
        rec.put("extras", extras(n.extras))
        // Parse before the logging below draws the layout: drawing a vector arrow at the view's size goes through the
        // drawable's shared render cache and moves a few edge pixels of the parser's 48 px mask, so the exact match
        // refused the arrow (found with tools/minimed-fake's vector arrows).
        try {
            val v = vocab(sbn.packageName)
            val root = n.bigContentView?.apply(this, FrameLayout(this))
            rec.put("parsed", MiniMedParser.parse(root, n.extras.getCharSequence("android.title")?.toString(),
                n.extras.getCharSequence("android.text")?.toString(), v).toString())
        } catch (e: Exception) {
            rec.put("parsed", "error $e")
        }
        n.getLargeIcon()?.let { rec.put("largeIcon", savedIcon(it)) }
        n.smallIcon?.let { rec.put("smallIconRes", if (it.type == Icon.TYPE_RESOURCE) it.resId else -1) }
        val views = JSONObject()
        val summary = JSONObject()
        listOf("content" to n.contentView, "big" to n.bigContentView, "headsUp" to n.headsUpContentView)
            .forEach { (name, rv) -> rv?.let { views.put(name, inflate(it, sbn.packageName, summary)) } }
        rec.put("views", views)
        n.extras.getCharSequence("android.title")?.toString()?.let { title ->
            VALUE.find(title)?.let {
                summary.put("titleValue", it.groupValues[1]).put("titleUnit", it.groupValues[2])
            }
        }
        n.extras.getCharSequence("android.text")?.toString()?.let { text ->
            IOB.find(text)?.let { summary.put("textIob", it.groupValues[1]) }
        }
        rec.put("summary", summary)
        log(rec)
    }

    private fun extras(b: Bundle): JSONObject {
        val o = JSONObject()
        for (k in b.keySet()) {
            @Suppress("DEPRECATION")
            val v = b.get(k)
            o.put(
                k,
                when (v) {
                    null -> JSONObject.NULL
                    is CharSequence, is Number, is Boolean -> v.toString()
                    is Icon -> "Icon(type=${v.type})"
                    is Bitmap -> "Bitmap(${v.width}x${v.height})"
                    is Array<*> -> v.joinToString(" | ") { it.toString() }
                    else -> v.javaClass.simpleName
                },
            )
        }
        return o
    }

    private fun inflate(rv: RemoteViews, pkg: String, summary: JSONObject): JSONObject {
        val out = JSONObject()
        try {
            val root = rv.apply(this, FrameLayout(this))
            val list = JSONArray()
            walk(root, pkg, list, summary, true)
            out.put("views", list)
            out.put("render", savedRender(root))
        } catch (e: Exception) {
            out.put("error", e.toString())
        }
        return out
    }

    private fun walk(v: View, pkg: String, list: JSONArray, summary: JSONObject, parentShown: Boolean) {
        val shown = parentShown && v.visibility == View.VISIBLE
        val name = if (v.id != View.NO_ID) {
            try {
                v.resources.getResourceEntryName(v.id)
            } catch (e: Resources.NotFoundException) {
                "0x" + Integer.toHexString(v.id)
            }
        } else {
            null
        }
        val o = JSONObject().put("class", v.javaClass.simpleName).put("vis", VIS[v.visibility]).put("shown", shown)
        name?.let { o.put("id", it) }
        v.contentDescription?.let { o.put("desc", it.toString()) }
        when (v) {
            is TextView -> o.put("text", v.text?.toString())
            is ImageView -> v.drawable?.let { d -> o.put("drawable", identify(d, v.resources, pkg)) }
        }
        if (name != null) list.put(o)
        if (name != null && shown) {
            when (name) {
                "sg_value" -> summary.put("value", (v as TextView).text?.toString())
                "sg_trend" -> summary.put("trend", o.optJSONObject("drawable")?.optString("name") ?: "none")
                "message_active_insulin_value" -> summary.put("iob", (v as TextView).text?.toString())
                "message" -> summary.put("message", (v as TextView).text?.toString())
                "auto_mode_shield" -> summary.put("autoMode", o.optJSONObject("drawable")?.optString("name"))
                "plgm_state" -> summary.put("plgm", o.optJSONObject("drawable")?.optString("name"))
                "message_icon" -> summary.put("messageIcon", o.optJSONObject("drawable")?.optString("name"))
                "updating" -> summary.put("updating", true)
                "reconnecting_to_pump" -> summary.put("reconnecting", true)
            }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), pkg, list, summary, shown)
    }

    /** Names the app drawable [d] shows: the one whose alpha mask matches best (tint doesn't change the mask). */
    private fun identify(d: Drawable, res: Resources, pkg: String): JSONObject {
        val bits = mask(d)
        val all = maskBits.getOrPut(pkg) { appMasks(res, pkg) }
        var best: String? = null
        var bestDist = Int.MAX_VALUE
        for ((name, m) in all) {
            var dist = 0
            for (i in m.indices) if (m[i] != bits[i]) dist++
            if (dist < bestDist) {
                bestDist = dist
                best = name
            }
        }
        return JSONObject().put("name", best).put("dist", bestDist).put("class", d.javaClass.simpleName)
    }

    private fun appMasks(res: Resources, pkg: String): Map<String, BooleanArray> {
        val probe = res.getIdentifier("sg_rate_1_arrow_up_black", "drawable", pkg)
        val base = if (probe != 0) probe and 0xffff0000.toInt() else 0x7f080000
        val out = HashMap<String, BooleanArray>()
        var misses = 0
        var i = 0
        while (misses < 64 && i < 0x2000) {
            val id = base + i++
            val name = try {
                res.getResourceEntryName(id)
            } catch (e: Resources.NotFoundException) {
                misses++
                continue
            }
            misses = 0
            if (!WANTED.any { name.startsWith(it) }) continue
            try {
                @Suppress("DEPRECATION")
                res.getDrawable(id, null)?.let { out[name] = mask(it) }
            } catch (e: Exception) {
                // not drawable as a picture (selectors over missing states…): skip
            }
        }
        Log.i(TAG, "masks for $pkg: ${out.size} drawables")
        return out
    }

    private fun mask(d: Drawable): BooleanArray {
        val bmp = Bitmap.createBitmap(M, M, Bitmap.Config.ARGB_8888)
        val copy = d.constantState?.newDrawable()?.mutate() ?: d
        copy.setBounds(0, 0, M, M)
        copy.draw(Canvas(bmp))
        val px = IntArray(M * M)
        bmp.getPixels(px, 0, M, 0, 0, M, M)
        return BooleanArray(M * M) { Color.alpha(px[it]) > 127 }
    }

    private fun savedIcon(icon: Icon): JSONObject {
        val d = icon.loadDrawable(this) ?: return JSONObject().put("error", "no drawable")
        val w = d.intrinsicWidth.coerceAtLeast(1)
        val h = d.intrinsicHeight.coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(bmp))
        return JSONObject().put("size", "${w}x$h").put("file", save(bmp))
    }

    private fun savedRender(root: View): String {
        val w = 1080
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val h = root.measuredHeight.coerceAtLeast(1)
        root.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(40, 40, 48))
        root.draw(c)
        return save(bmp)
    }

    private fun save(bmp: Bitmap): String {
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val hash = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }.take(12)
        val dir = File(filesDir, "img").apply { mkdirs() }
        val f = File(dir, "$hash.png")
        if (!f.exists()) f.writeBytes(bytes)
        return f.name
    }

    private fun log(o: JSONObject) {
        val line = o.toString()
        Log.i(TAG, line)
        File(filesDir, "log.jsonl").appendText(line + "\n")
    }

    private companion object {
        const val TAG = "MMSPIKE"
        const val M = 48
        val VALUE = Regex("""(\d+(?:[.,]\d+)?)\s*(mg/dL|mmol/L)""")
        val IOB = Regex("""(\d+(?:[.,]\d+)?)\s*U""")
        val VIS = mapOf(View.VISIBLE to "visible", View.INVISIBLE to "invisible", View.GONE to "gone")
        val WANTED = listOf("sg_rate_", "pump_auto_mode", "plgm_", "sensor_", "ic_", "pump_", "alert", "alarm", "notif")
    }
}
