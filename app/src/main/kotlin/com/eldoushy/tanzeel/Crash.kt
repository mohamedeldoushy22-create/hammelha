package com.eldoushy.tanzeel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * سجل تشغيل بسيط على مساحة التطبيق الداخلية (مفيش أي إنترنت).
 * بيكتب كل خطوة في التشغيل، ولو حصل انهيار بيسجّل السبب، عشان نقدر نصلّح بسرعة.
 */
object StartupLog {
    private const val NAME = "startup.log"

    fun append(ctx: Context, line: String) {
        try {
            val f = File(ctx.filesDir, NAME)
            if (f.exists() && f.length() > 300_000) f.delete()
            f.appendText(stamp() + "  " + line + "\n")
        } catch (t: Throwable) {
            // مفيش حاجة نعملها لو الكتابة نفسها فشلت
        }
    }

    fun read(ctx: Context): String = try {
        val f = File(ctx.filesDir, NAME)
        if (f.exists()) f.readText() else ctx.getString(R.string.log_empty)
    } catch (t: Throwable) {
        ctx.getString(R.string.log_read_failed, t.javaClass.name)
    }

    fun clear(ctx: Context) {
        try {
            File(ctx.filesDir, NAME).delete()
        } catch (t: Throwable) { }
    }

    private fun stamp(): String =
        SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
}

/** نسخ ومشاركة نص من غير أي مكتبة برة. */
object Share {
    fun copy(ctx: Context, label: String, text: String) {
        try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (t: Throwable) { }
    }

    fun send(ctx: Context, subject: String, text: String) {
        try {
            val i = Intent(Intent.ACTION_SEND)
            i.type = "text/plain"
            i.putExtra(Intent.EXTRA_SUBJECT, subject)
            i.putExtra(Intent.EXTRA_TEXT, text)
            ctx.startActivity(Intent.createChooser(i, ctx.getString(R.string.notif_share_chooser)))
        } catch (t: Throwable) { }
    }
}
