package com.eldoushy.tanzeel

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * لغة الواجهة: عربي أو إنجليزي.
 * الاختيار بيتحفظ في الإعدادات، وكل شاشة وخدمة بتقرا النصوص من الموارد بلغة المستخدم،
 * فمفيش نص عربي بيفضل ظاهر لما يختار إنجليزي.
 */
object Lang {
    const val AR = "ar"
    const val EN = "en"
    private const val SP = "tanzeel"
    private const val KEY = "language"

    fun current(ctx: Context): String {
        val v = ctx.applicationContext
            .getSharedPreferences(SP, Context.MODE_PRIVATE)
            .getString(KEY, AR)
        return if (v == EN) EN else AR
    }

    fun set(ctx: Context, code: String) {
        ctx.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
            .edit().putString(KEY, if (code == EN) EN else AR).apply()
    }

    fun localeOf(code: String): Locale = if (code == EN) Locale.ENGLISH else Locale("ar")

    /** سياق بلغة المستخدم، للخدمات والإشعارات والرسايل اللي بره الشاشة. */
    fun ctx(base: Context): Context = wrap(base)

    fun wrap(base: Context): Context {
        val loc = localeOf(current(base))
        Locale.setDefault(loc)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(loc)
        cfg.setLayoutDirection(loc)
        return try {
            base.createConfigurationContext(cfg)
        } catch (t: Throwable) {
            base
        }
    }

    fun isRtl(ctx: Context): Boolean = current(ctx) == AR
}
