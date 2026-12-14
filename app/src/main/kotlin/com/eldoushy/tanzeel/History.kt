package com.eldoushy.tanzeel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** سطر واحد في سجل التحميلات. */
data class DlEntry(
    val title: String,
    val size: Long,
    val quality: String,
    val at: Long,
    val uri: String,
    /** video | audio */
    val kind: String,
    /** المجلد اللي الملف اتحفظ فيه، زي Movies/تنزيل */
    val dir: String,
    /** صيغة الملف، زي mp4 أو mp3 */
    val ext: String = "",
    /** اللينك الأصلي اللي اتنزّل منه */
    val url: String = ""
)

/**
 * سجل آخر التحميلات، محفوظ جوه مساحة التطبيق (مفيش إنترنت ولا صلاحيات زيادة).
 * بنحفظ العنوان والحجم والجودة والوقت والرابط اللي النظام بيديه للملف.
 */
object History {
    private const val NAME = "downloads.json"
    private const val MAX = 300

    private fun file(ctx: Context) = File(ctx.filesDir, NAME)

    fun load(ctx: Context): List<DlEntry> {
        return try {
            val f = file(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            val out = ArrayList<DlEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    DlEntry(
                        o.optString("title"),
                        o.optLong("size"),
                        o.optString("quality"),
                        o.optLong("at"),
                        o.optString("uri"),
                        o.optString("kind", "video"),
                        o.optString("dir"),
                        o.optString("ext"),
                        o.optString("url")
                    )
                )
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun add(ctx: Context, e: DlEntry) {
        try {
            val list = ArrayList(load(ctx))
            list.add(0, e)
            val arr = JSONArray()
            for (x in list.take(MAX)) {
                arr.put(
                    JSONObject()
                        .put("title", x.title)
                        .put("size", x.size)
                        .put("quality", x.quality)
                        .put("at", x.at)
                        .put("uri", x.uri)
                        .put("kind", x.kind)
                        .put("dir", x.dir)
                        .put("ext", x.ext)
                        .put("url", x.url)
                )
            }
            file(ctx).writeText(arr.toString())
        } catch (t: Throwable) { }
    }

    /** تحديث لينك سطر واحد بعد ما نلاقي الملف بلينك جديد. */
    fun setUri(ctx: Context, at: Long, title: String, uri: String) {
        try {
            save(ctx, load(ctx).map { if (it.at == at && it.title == title) it.copy(uri = uri) else it })
        } catch (t: Throwable) { }
    }

    fun remove(ctx: Context, at: Long, title: String) {
        save(ctx, load(ctx).filterNot { it.at == at && it.title == title })
    }

    private fun save(ctx: Context, list: List<DlEntry>) {
        try {
            val arr = JSONArray()
            for (x in list) {
                arr.put(
                    JSONObject()
                        .put("title", x.title)
                        .put("size", x.size)
                        .put("quality", x.quality)
                        .put("at", x.at)
                        .put("uri", x.uri)
                        .put("kind", x.kind)
                        .put("dir", x.dir)
                        .put("ext", x.ext)
                        .put("url", x.url)
                )
            }
            file(ctx).writeText(arr.toString())
        } catch (t: Throwable) { }
    }

    fun clear(ctx: Context) {
        try { file(ctx).delete() } catch (t: Throwable) { }
    }
}
