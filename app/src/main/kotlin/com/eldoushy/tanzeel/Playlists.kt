package com.eldoushy.tanzeel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** ملف جوه قائمة تشغيل: العنوان والرابط ووقت التنزيل. */
data class PlItem(val title: String, val uri: String, val at: Long)

/** قائمة تشغيل باسم ومجموعة ملفات، محفوظة جوه مساحة التطبيق زي السجل. */
data class Playlist(val name: String, val items: List<PlItem>)

object Playlists {
    private const val NAME = "playlists.json"

    private fun file(ctx: Context) = File(ctx.filesDir, NAME)

    fun load(ctx: Context): MutableList<Playlist> {
        val out = ArrayList<Playlist>()
        try {
            val f = file(ctx)
            if (!f.exists()) return out
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val items = ArrayList<PlItem>()
                val ia = o.optJSONArray("items") ?: JSONArray()
                for (j in 0 until ia.length()) {
                    val io = ia.getJSONObject(j)
                    items.add(PlItem(io.optString("title"), io.optString("uri"), io.optLong("at")))
                }
                out.add(Playlist(o.optString("name"), items))
            }
        } catch (t: Throwable) { }
        return out
    }

    fun save(ctx: Context, list: List<Playlist>) {
        try {
            val arr = JSONArray()
            for (p in list) {
                val items = JSONArray()
                for (x in p.items) {
                    items.put(JSONObject().put("title", x.title).put("uri", x.uri).put("at", x.at))
                }
                arr.put(JSONObject().put("name", p.name).put("items", items))
            }
            file(ctx).writeText(arr.toString())
        } catch (t: Throwable) { }
    }

    /** بيرجع false لو الاسم فاضي أو موجود قبل كده. */
    fun create(ctx: Context, name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty()) return false
        val list = load(ctx)
        if (list.any { it.name.equals(n, ignoreCase = true) }) return false
        list.add(Playlist(n, emptyList()))
        save(ctx, list)
        return true
    }

    fun addItem(ctx: Context, name: String, item: PlItem): Boolean {
        val list = load(ctx)
        val i = list.indexOfFirst { it.name == name }
        if (i < 0) return false
        val p = list[i]
        if (p.items.any { it.uri == item.uri }) return false
        list[i] = Playlist(p.name, p.items + item)
        save(ctx, list)
        return true
    }

    fun removeItem(ctx: Context, name: String, uri: String) {
        val list = load(ctx)
        val i = list.indexOfFirst { it.name == name }
        if (i < 0) return
        list[i] = Playlist(list[i].name, list[i].items.filterNot { it.uri == uri })
        save(ctx, list)
    }

    fun delete(ctx: Context, name: String) {
        save(ctx, load(ctx).filterNot { it.name == name })
    }
}
