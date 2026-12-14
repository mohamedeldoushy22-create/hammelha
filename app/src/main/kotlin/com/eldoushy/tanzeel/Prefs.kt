package com.eldoushy.tanzeel

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("tanzeel", Context.MODE_PRIVATE)

    var audioFormat: String
        get() = sp.getString("audioFormat", "mp3") ?: "mp3"
        set(v) { sp.edit().putString("audioFormat", v).apply() }

    /** آخر تاب اتفتح في قايمة الجودات: 0 فيديو، 1 صوت */
    var formatTab: Int
        get() = sp.getInt("formatTab", 0)
        set(v) { sp.edit().putInt("formatTab", v).apply() }

    var lastPick: String
        get() = sp.getString("lastPick", "") ?: ""
        set(v) { sp.edit().putString("lastPick", v).apply() }

    var theme: String
        get() = sp.getString("theme", "system") ?: "system"
        set(v) { sp.edit().putString("theme", v).apply() }

    /** best | 1080 | 720 | small */
    var defaultQuality: String
        get() = sp.getString("quality", "best") ?: "best"
        set(v) { sp.edit().putString("quality", v).apply() }

    /** movies | downloads */
    var saveTo: String
        get() = sp.getString("saveTo", "movies") ?: "movies"
        set(v) { sp.edit().putString("saveTo", v).apply() }

    /** قفل التطبيق بالبصمة أو قفل الموبايل */
    var lockEnabled: Boolean
        get() = sp.getBoolean("lockEnabled", false)
        set(v) { sp.edit().putBoolean("lockEnabled", v).apply() }

    /** المهلة بالثواني اللي بعدها التطبيق يقفل تاني وهو في الخلفية. صفر = فوراً. */
    var lockTimeout: Int
        get() = sp.getInt("lockTimeout", 0)
        set(v) { sp.edit().putInt("lockTimeout", v).apply() }

    /** آخر ذكر اتعرض، عشان ما يتكررش ورا نفسه */
    var lastDhikr: Int
        get() = sp.getInt("lastDhikr", -1)
        set(v) { sp.edit().putInt("lastDhikr", v).apply() }

    /** ar أو en */
    var language: String
        get() = sp.getString("language", Lang.AR) ?: Lang.AR
        set(v) { sp.edit().putString("language", v).apply() }

    /** مجلد لكل موقع جوه مكان الحفظ */
    var foldersPerSite: Boolean
        get() = sp.getBoolean("foldersPerSite", true)
        set(v) { sp.edit().putBoolean("foldersPerSite", v).apply() }

    var maxConcurrent: Int
        get() = sp.getInt("concurrent", 1)
        set(v) { sp.edit().putInt("concurrent", v).apply() }

    var wifiOnly: Boolean
        get() = sp.getBoolean("wifiOnly", false)
        set(v) { sp.edit().putBoolean("wifiOnly", v).apply() }

    var useCookies: Boolean
        get() = sp.getBoolean("useCookies", true)
        set(v) { sp.edit().putBoolean("useCookies", v).apply() }

    var notifyProgress: Boolean
        get() = sp.getBoolean("notifyProgress", true)
        set(v) { sp.edit().putBoolean("notifyProgress", v).apply() }

    var notifyDone: Boolean
        get() = sp.getBoolean("notifyDone", true)
        set(v) { sp.edit().putBoolean("notifyDone", v).apply() }

    /** منع الإعلانات جوه المتصفح */
    var adBlock: Boolean
        get() = sp.getBoolean("adBlock", true)
        set(v) { sp.edit().putBoolean("adBlock", v).apply() }

    /** عرض لينك الكليبورد أول ما التطبيق يتفتح */
    var clipWatch: Boolean
        get() = sp.getBoolean("clipWatch", true)
        set(v) { sp.edit().putBoolean("clipWatch", v).apply() }

    /** آخر لينك اتقترح من الكليبورد، عشان ما نكررش نفس الاقتراح */
    var lastClipOffer: String
        get() = sp.getString("lastClipOffer", "") ?: ""
        set(v) { sp.edit().putString("lastClipOffer", v).apply() }

    /** اتطلب من المستخدم يفعّل الأذونات مرة على الأقل */
    var permAsked: Boolean
        get() = sp.getBoolean("permAsked", false)
        set(v) { sp.edit().putBoolean("permAsked", v).apply() }

    /** آخر المواقع اللي اتفتحت في المتصفح، الأحدث الأول */
    fun recentSites(): List<String> {
        val raw = sp.getString("recentSites", "") ?: ""
        return raw.split("\n").filter { it.isNotBlank() }
    }

    fun removeRecentSite(host: String) {
        val list = ArrayList(recentSites())
        if (list.remove(host)) sp.edit().putString("recentSites", list.joinToString("\n")).apply()
    }

    fun clearRecentSites() {
        sp.edit().remove("recentSites").apply()
    }

    fun addRecentSite(host: String) {
        if (host.isBlank()) return
        val list = ArrayList(recentSites())
        list.remove(host)
        list.add(0, host)
        sp.edit().putString("recentSites", list.take(8).joinToString("\n")).apply()
    }

    var lastEngineUpdate: String
        get() = sp.getString("engineUpdate", "") ?: ""
        set(v) { sp.edit().putString("engineUpdate", v).apply() }

    /** المسار اللي بيتقال للمستخدم في الإعدادات. */
    fun savePathText(ctx: Context): String =
        if (saveTo == "downloads") Lang.ctx(ctx).getString(R.string.save_path_downloads)
        else Lang.ctx(ctx).getString(R.string.save_path_movies)
}
