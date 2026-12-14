package com.eldoushy.tanzeel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** تنزيل متوقّف مؤقتاً، محفوظ عشان يكمّل بعد ما التطبيق يتقفل ويتفتح. */
data class TaskRec(
    val id: String,
    val url: String,
    val title: String,
    val quality: String,
    val formatId: String,
    val needsAudio: Boolean,
    val audioOnly: Boolean,
    val ext: String,
    val audioFormat: String,
    val saveTo: String,
    val cookies: String,
    val ua: String,
    val state: String,
    val createdAt: Long,
    /** وقت التنفيذ لو التنزيل مجدول */
    val fireAt: Long = 0L,
    /** ينزّل على الواي فاي بس */
    val wifiOnly: Boolean = false,
    /** جزء محدد من الفيديو، زي 00:01:30-00:02:45 */
    val section: String = ""
)

/**
 * التنزيلات الموقوفة. الملف الجزئي نفسه محفوظ في cache/dl/<id>،
 * فالمحرك بيكمّل من نفس النقطة بدل ما يبدأ من الأول.
 */
object Tasks {
    private const val NAME = "tasks.json"

    private fun file(ctx: Context) = File(ctx.filesDir, NAME)

    fun load(ctx: Context): List<TaskRec> {
        return try {
            val f = file(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            val out = ArrayList<TaskRec>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    TaskRec(
                        id = o.optString("id"),
                        url = o.optString("url"),
                        title = o.optString("title"),
                        quality = o.optString("quality"),
                        formatId = o.optString("formatId", "best"),
                        needsAudio = o.optBoolean("needsAudio"),
                        audioOnly = o.optBoolean("audioOnly"),
                        ext = o.optString("ext", "mp4"),
                        audioFormat = o.optString("audioFormat", "mp3"),
                        saveTo = o.optString("saveTo", "movies"),
                        cookies = o.optString("cookies"),
                        ua = o.optString("ua"),
                        state = o.optString("state", "paused"),
                        createdAt = o.optLong("createdAt"),
                        fireAt = o.optLong("fireAt"),
                        wifiOnly = o.optBoolean("wifiOnly"),
                        section = o.optString("section")
                    )
                )
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun save(ctx: Context, list: List<TaskRec>) {
        try {
            val arr = JSONArray()
            for (x in list) {
                arr.put(
                    JSONObject()
                        .put("id", x.id)
                        .put("url", x.url)
                        .put("title", x.title)
                        .put("quality", x.quality)
                        .put("formatId", x.formatId)
                        .put("needsAudio", x.needsAudio)
                        .put("audioOnly", x.audioOnly)
                        .put("ext", x.ext)
                        .put("audioFormat", x.audioFormat)
                        .put("saveTo", x.saveTo)
                        .put("cookies", x.cookies)
                        .put("ua", x.ua)
                        .put("state", x.state)
                        .put("createdAt", x.createdAt)
                        .put("fireAt", x.fireAt)
                        .put("wifiOnly", x.wifiOnly)
                        .put("section", x.section)
                )
            }
            file(ctx).writeText(arr.toString())
        } catch (t: Throwable) { }
    }

    fun add(ctx: Context, t: TaskRec) = save(ctx, load(ctx).filter { it.id != t.id } + t)

    fun remove(ctx: Context, id: String) = save(ctx, load(ctx).filter { it.id != id })

    fun paused(ctx: Context): List<TaskRec> = load(ctx).filter { it.state == "paused" }

    fun scheduled(ctx: Context): List<TaskRec> = load(ctx).filter { it.state == "scheduled" }

    fun find(ctx: Context, id: String): TaskRec? = load(ctx).firstOrNull { it.id == id }

    fun dirOf(ctx: Context, id: String): File = File(File(ctx.cacheDir, "dl"), id)

    fun deletePartial(ctx: Context, id: String) {
        try { dirOf(ctx, id).deleteRecursively() } catch (t: Throwable) { }
    }
}

/** اسم المجلد لكل موقع. */
object Sites {
    fun folderOf(url: String): String {
        val h = try { android.net.Uri.parse(url).host ?: "" } catch (e: Exception) { "" }
        val host = h.removePrefix("www.").lowercase()
        return when {
            host.isEmpty() -> "مواقع تانية"
            host.contains("facebook") || host.contains("fb.watch") -> "فيسبوك"
            host.contains("instagram") -> "إنستجرام"
            host.contains("youtube") || host.contains("youtu.be") -> "يوتيوب"
            host.contains("tiktok") -> "تيك توك"
            host.contains("twitter") || host == "x.com" -> "تويتر"
            host.contains("whatsapp") -> "واتساب"
            else -> host.substringBefore(".")
        }
    }
}

/** جدولة تنزيل في وقت معيّن بالمنبّه بتاع النظام. */
object Schedule {
    fun alarmIntent(ctx: android.content.Context, src: android.content.Intent): android.app.PendingIntent {
        // بنحافظ على نفس الخدمة والـ action اللي جايين من اللي طلب المنبّه
        val i = android.content.Intent(src)
        val code = (i.getStringExtra(DownloadService.EXTRA_TASK_ID) ?: i.component?.className ?: "").hashCode()
        return if (android.os.Build.VERSION.SDK_INT >= 26)
            android.app.PendingIntent.getForegroundService(
                ctx, code, i,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
        else
            android.app.PendingIntent.getService(
                ctx, code, i,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
    }

    fun setAt(ctx: android.content.Context, at: Long, i: android.content.Intent) {
        val am = ctx.getSystemService(android.app.AlarmManager::class.java) ?: return
        val pi = alarmIntent(ctx, i)
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (t: Throwable) {
            try { am.set(android.app.AlarmManager.RTC_WAKEUP, at, pi) } catch (x: Throwable) { }
        }
    }

    fun cancel(ctx: android.content.Context, i: android.content.Intent) {
        try {
            ctx.getSystemService(android.app.AlarmManager::class.java)?.cancel(alarmIntent(ctx, i))
        } catch (t: Throwable) { }
    }
}

/** صفحة أو حساب بيتتابع، والهدف إشعار بس. */
data class Watched(
    val url: String,
    val title: String,
    val ids: String,
    val at: Long
)

object WatchStore {
    private const val NAME = "watched.json"

    private fun file(ctx: android.content.Context) = java.io.File(ctx.filesDir, NAME)

    fun load(ctx: android.content.Context): List<Watched> = try {
        val f = file(ctx)
        if (!f.exists()) emptyList() else {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Watched(o.optString("url"), o.optString("title"), o.optString("ids"), o.optLong("at"))
            }
        }
    } catch (t: Throwable) {
        emptyList()
    }

    private fun save(ctx: android.content.Context, list: List<Watched>) {
        try {
            val arr = JSONArray()
            for (x in list) {
                arr.put(JSONObject().put("url", x.url).put("title", x.title).put("ids", x.ids).put("at", x.at))
            }
            file(ctx).writeText(arr.toString())
        } catch (t: Throwable) { }
    }

    fun add(ctx: android.content.Context, w: Watched) =
        save(ctx, listOf(w) + load(ctx).filter { it.url != w.url })

    fun remove(ctx: android.content.Context, url: String) =
        save(ctx, load(ctx).filter { it.url != url })
}
