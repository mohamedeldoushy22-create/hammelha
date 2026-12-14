package com.eldoushy.tanzeel

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * ألوان «حمّلها»: أزرق ليلي وأزرق سماوي، مش الأخضر البيج بتاع التطبيقات التانية.
 * فيه نسختين: غامقة وفاتحة، والتبديل من الإعدادات.
 */
object T {
    var BG = 0xFF0A1420.toInt()
    var SURFACE = 0xFF12202F.toInt()
    var SURFACE2 = 0xFF1A2C3E.toInt()
    var ACCENT = 0xFF4FC3F7.toInt()
    var ACCENT_DARK = 0xFF12324A.toInt()
    var LINE = 0xFF22384B.toInt()
    var TEXT = 0xFFE8F1F8.toInt()
    var MUTED = 0xFF8FA6B8.toInt()
    var ERR = 0xFFE06C5A.toInt()
    var OK = 0xFF57C99B.toInt()
    var WARN = 0xFFE3B36A.toInt()
    var isDark = true

    var GREEN = ACCENT
    var BEIGE = BG
    var CREAM = SURFACE
    var INK = TEXT

    fun apply(dark: Boolean) {
        isDark = dark
        if (dark) {
            BG = 0xFF0A1420.toInt()
            SURFACE = 0xFF12202F.toInt()
            SURFACE2 = 0xFF1A2C3E.toInt()
            ACCENT = 0xFF4FC3F7.toInt()
            ACCENT_DARK = 0xFF12324A.toInt()
            LINE = 0xFF22384B.toInt()
            TEXT = 0xFFE8F1F8.toInt()
            MUTED = 0xFF8FA6B8.toInt()
        } else {
            BG = 0xFFF1F7FC.toInt()
            SURFACE = 0xFFFFFFFF.toInt()
            SURFACE2 = 0xFFE6F0F8.toInt()
            ACCENT = 0xFF1E88C7.toInt()
            ACCENT_DARK = 0xFFCFE6F5.toInt()
            LINE = 0xFFD2E2EF.toInt()
            TEXT = 0xFF0F1D2A.toInt()
            MUTED = 0xFF5B7386.toInt()
        }
        GREEN = ACCENT
        BEIGE = BG
        CREAM = SURFACE
        INK = TEXT
    }

    private var regTf: Typeface? = null
    private var boldTf: Typeface? = null

    fun regular(c: Context): Typeface {
        regTf?.let { return it }
        // الخط الأساسي Baloo Bhaijaan 2، و Cairo احتياطي لو الملف مش موجود
        val f: Typeface = try {
            Typeface.createFromAsset(c.assets, "fonts/BalooBhaijaan2-Medium.ttf")
        } catch (e: Exception) {
            try {
                Typeface.createFromAsset(c.assets, "fonts/Cairo-Regular.ttf")
            } catch (e2: Exception) {
                Typeface.DEFAULT
            }
        }
        regTf = f
        return f
    }

    private var ruqaaTf: Typeface? = null

    /** خط النسخ المزخرف لسطر الذكر وحده، وبالعادي لو الملف مش موجود. */
    fun ruqaa(c: Context): Typeface {
        ruqaaTf?.let { return it }
        val f: Typeface = try {
            Typeface.createFromAsset(c.assets, "fonts/ArefRuqaa-Regular.ttf")
        } catch (e: Exception) {
            regular(c)
        }
        ruqaaTf = f
        return f
    }

    fun bold(c: Context): Typeface {
        boldTf?.let { return it }
        val f: Typeface = try {
            Typeface.createFromAsset(c.assets, "fonts/BalooBhaijaan2-Bold.ttf")
        } catch (e: Exception) {
            try {
                Typeface.createFromAsset(c.assets, "fonts/Cairo-Bold.ttf")
            } catch (e2: Exception) {
                Typeface.DEFAULT_BOLD
            }
        }
        boldTf = f
        return f
    }
}

fun Context.dp(v: Number): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

fun Context.roundBg(fill: Int, radiusDp: Number, strokeDp: Number = 0, strokeColor: Int = 0): GradientDrawable {
    val g = GradientDrawable()
    g.shape = GradientDrawable.RECTANGLE
    g.cornerRadius = dp(radiusDp).toFloat()
    g.setColor(fill)
    if (strokeDp.toFloat() > 0f) g.setStroke(dp(strokeDp), strokeColor)
    return g
}

fun Context.txt(text: String, size: Number, color: Int = T.TEXT, bold: Boolean = false, align: Int = Gravity.RIGHT): TextView {
    val t = TextView(this)
    t.text = text
    t.textSize = size.toFloat()
    t.setTextColor(color)
    t.typeface = if (bold) T.bold(this) else T.regular(this)
    t.gravity = align or Gravity.CENTER_VERTICAL
    t.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    t.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    t.setHorizontallyScrolling(false)
    t.setLineSpacing(dp(3).toFloat(), 1f)
    return t
}

/** بلوك كلام بياخد عرض الكارت كله، عشان ما يتقصش من أي ناحية. */
private fun Context.paragraph(t: TextView): TextView {
    t.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    return t
}

fun Context.h2(text: String): TextView = paragraph(txt(text, 18, T.TEXT, true))
fun Context.body(text: String): TextView = paragraph(txt(text, 14, T.TEXT, false))
fun Context.muted(text: String): TextView = paragraph(txt(text, 12, T.MUTED, false))

fun Context.card(): LinearLayout {
    val l = LinearLayout(this)
    l.orientation = LinearLayout.VERTICAL
    l.background = roundBg(T.SURFACE, 20, 1, T.LINE)
    l.setPadding(dp(16), dp(14), dp(16), dp(14))
    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.bottomMargin = dp(12)
    l.layoutParams = lp
    l.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    return l
}

fun Context.row(): LinearLayout {
    val l = LinearLayout(this)
    l.orientation = LinearLayout.HORIZONTAL
    l.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    l.gravity = Gravity.CENTER_VERTICAL
    l.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    return l
}

/** زر على شكل حبة: TextView عشان مفيش أي حدود أو ظل من ستايل النظام. */
fun Context.bigButton(label: String, primary: Boolean = true, height: Number = 54, onClick: () -> Unit): TextView {
    val t = TextView(this)
    t.text = label
    t.textSize = 15f
    t.typeface = T.bold(this)
    t.gravity = Gravity.CENTER
    t.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    t.maxLines = 1
    t.ellipsize = android.text.TextUtils.TruncateAt.END
    t.setTextColor(if (primary) (if (T.isDark) T.BG else 0xFFFFFFFF.toInt()) else T.TEXT)
    t.background = if (primary) roundBg(T.ACCENT, 18) else roundBg(T.SURFACE2, 18, 1.5f, T.LINE)
    t.elevation = 0f
    t.isClickable = true
    t.isFocusable = true
    t.setPadding(dp(16), 0, dp(16), 0)
    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(height))
    lp.bottomMargin = dp(10)
    t.layoutParams = lp
    t.setOnClickListener { onClick() }
    return t
}

/** زر صغير للشريط العلوي. */
fun Context.smallButton(label: String, filled: Boolean = false, onClick: () -> Unit): TextView {
    val t = TextView(this)
    t.text = label
    t.textSize = 13f
    t.typeface = T.bold(this)
    t.gravity = Gravity.CENTER
    t.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    t.maxLines = 1
    t.ellipsize = android.text.TextUtils.TruncateAt.END
    t.maxWidth = dp(140)
    t.setTextColor(if (filled) (if (T.isDark) T.BG else 0xFFFFFFFF.toInt()) else T.TEXT)
    t.background = if (filled) roundBg(T.ACCENT, 16) else roundBg(T.SURFACE2, 16, 1f, T.LINE)
    t.elevation = 0f
    t.isClickable = true
    t.setPadding(dp(14), dp(8), dp(14), dp(8))
    t.setOnClickListener { onClick() }
    return t
}

fun Context.field(hint: String, secret: Boolean = false): EditText {
    val e = EditText(this)
    e.hint = hint
    e.textSize = 15f
    e.typeface = T.regular(this)
    e.setTextColor(T.TEXT)
    e.setHintTextColor(T.MUTED)
    e.background = roundBg(T.SURFACE2, 14, 1.5f, T.LINE)
    e.setPadding(dp(14), dp(12), dp(14), dp(12))
    e.isSingleLine = true
    e.inputType = if (secret)
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    else
        InputType.TYPE_CLASS_TEXT
    e.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    e.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.bottomMargin = dp(10)
    e.layoutParams = lp
    return e
}

fun Context.scrollColumn(): Pair<android.widget.ScrollView, LinearLayout> {
    val sc = android.widget.ScrollView(this)
    sc.setBackgroundColor(T.BG)
    sc.isFillViewport = true
    val col = LinearLayout(this)
    col.orientation = LinearLayout.VERTICAL
    col.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    col.setPadding(dp(16), dp(16), dp(16), dp(24))
    sc.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return Pair(sc, col)
}

fun Context.pill(text: String, color: Int): TextView {
    val t = txt(text, 11, T.BG, true, Gravity.CENTER)
    t.background = roundBg(color, 30)
    t.setPadding(dp(10), dp(4), dp(10), dp(4))
    return t
}

// ------------------------------------------------------------------ عناصر شاشة الإعدادات

fun Context.sectionHeader(text: String): TextView {
    val t = txt(text, 12, T.MUTED, true)
    t.setPadding(dp(6), dp(14), dp(6), dp(6))
    return t
}

/** صف إعداد مضغوط: أيقونة، عنوان، قيمة، وسهم. */
fun Context.settingRow(icon: String, label: String, value: String, onClick: (() -> Unit)? = null): LinearLayout {
    val r = LinearLayout(this)
    r.orientation = LinearLayout.HORIZONTAL
    r.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    r.gravity = Gravity.CENTER_VERTICAL
    r.minimumHeight = dp(56)
    r.setPadding(dp(6), dp(8), dp(6), dp(8))
    r.background = if (onClick != null) roundBg(T.SURFACE2, 12) else null

    val ic = txt(icon, 18, T.ACCENT, false, Gravity.CENTER)
    ic.layoutParams = LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT)
    r.addView(ic)

    val lab = txt(label, 15, T.TEXT, true)
    lab.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    r.addView(lab)

    val valTxt = txt(value, 13, T.MUTED, false, Gravity.LEFT)
    valTxt.maxLines = 1
    valTxt.ellipsize = android.text.TextUtils.TruncateAt.END
    valTxt.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    r.addView(valTxt)

    if (onClick != null) {
        val arrow = txt("‹", 20, T.MUTED, false, Gravity.CENTER)
        arrow.setPadding(dp(8), 0, 0, 0)
        r.addView(arrow)
        r.isClickable = true
        r.setOnClickListener { onClick() }
    }
    return r
}

/** صف فيه سويتش حقيقي. */
fun Context.switchRow(icon: String, label: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
    val r = LinearLayout(this)
    r.orientation = LinearLayout.HORIZONTAL
    r.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    r.gravity = Gravity.CENTER_VERTICAL
    r.minimumHeight = dp(56)
    r.setPadding(dp(6), dp(6), dp(6), dp(6))

    val ic = txt(icon, 18, T.ACCENT, false, Gravity.CENTER)
    ic.layoutParams = LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT)
    r.addView(ic)

    val lab = txt(label, 15, T.TEXT, true)
    lab.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    r.addView(lab)

    val sw = android.widget.Switch(this)
    sw.isChecked = checked
    sw.buttonTintList = android.content.res.ColorStateList.valueOf(T.ACCENT)
    sw.setOnCheckedChangeListener { _, v -> onChange(v) }
    r.addView(sw)
    return r
}

/** شريحة (chip) للاختيار السريع. */
fun Context.chip(label: String, selected: Boolean, onClick: () -> Unit): TextView {
    val t = txt(label, 13, if (selected) (if (T.isDark) T.BG else 0xFFFFFFFF.toInt()) else T.TEXT, true, Gravity.CENTER)
    t.background = if (selected) roundBg(T.ACCENT, 18) else roundBg(T.SURFACE2, 18, 1f, T.LINE)
    t.isClickable = true
    t.setPadding(dp(10), dp(9), dp(10), dp(9))
    t.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    t.setOnClickListener { onClick() }
    return t
}

/**
 * كارت جودة: الاسم والحجم في سطر، وتفاصيل صغيرة وتحذير في سطر تحته.
 * المختار بيتعبّى ويتحدد بإطار من الأكسنت.
 */
fun Context.pickCard(main: String, size: String, detail: String, warn: String, selected: Boolean, onClick: () -> Unit): LinearLayout {
    val v = LinearLayout(this)
    v.orientation = LinearLayout.VERTICAL
    v.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    v.background = if (selected) roundBg(T.ACCENT_DARK, 18, 1.5f, T.ACCENT)
    else roundBg(T.SURFACE, 18, 1, T.LINE)
    v.setPadding(dp(14), dp(10), dp(14), dp(10))
    v.isClickable = true
    v.setOnClickListener { onClick() }
    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.bottomMargin = dp(8)
    v.layoutParams = lp

    val l1 = LinearLayout(this)
    l1.orientation = LinearLayout.HORIZONTAL
    l1.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    l1.gravity = Gravity.CENTER_VERTICAL
    val nm = txt(main, 14.5, T.TEXT, true)
    nm.maxLines = 1
    nm.ellipsize = android.text.TextUtils.TruncateAt.END
    nm.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    l1.addView(nm)
    val sz = txt(size, 12.5, T.ACCENT, true, Gravity.LEFT)
    sz.maxLines = 1
    sz.setSingleLine(true)
    val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    slp.marginStart = dp(8)
    sz.layoutParams = slp
    l1.addView(sz)
    v.addView(l1)

    if (detail.isNotEmpty() || warn.isNotEmpty()) {
        val l2 = LinearLayout(this)
        l2.orientation = LinearLayout.HORIZONTAL
        l2.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        l2.gravity = Gravity.CENTER_VERTICAL
        l2.setPadding(0, dp(3), 0, 0)
        val dt = txt(detail, 11, T.MUTED, false, Gravity.RIGHT)
        dt.maxLines = 1
        dt.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        l2.addView(dt)
        if (warn.isNotEmpty()) {
            val wn = txt(warn, 10, T.WARN, false, Gravity.LEFT)
            wn.maxLines = 1
            val wlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            wlp.marginStart = dp(8)
            wn.layoutParams = wlp
            l2.addView(wn)
        }
        v.addView(l2)
    }
    return v
}

/**
 * صف جودة: علامة الاختيار والاسم والحجم في سطر، وتحتهم التفاصيل والتحذير.
 * الحجم عنده مكانه الخاص فمش بيتقص أبداً، والتفاصيل هي اللي بتتقص من النص.
 */
fun Context.pickRow(mark: String, main: String, detail: String, size: String, selected: Boolean, warn: String = "", onClick: () -> Unit): LinearLayout {
    val v = LinearLayout(this)
    v.orientation = LinearLayout.VERTICAL
    v.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    v.minimumHeight = dp(56)
    v.setPadding(dp(8), dp(8), dp(8), dp(8))
    v.background = if (selected) roundBg(T.ACCENT_DARK, 12) else null
    v.isClickable = true
    v.setOnClickListener { onClick() }

    val l1 = LinearLayout(this)
    l1.orientation = LinearLayout.HORIZONTAL
    l1.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    l1.gravity = Gravity.CENTER_VERTICAL
    val mk = txt(mark, 16, T.ACCENT, true, Gravity.CENTER)
    mk.layoutParams = LinearLayout.LayoutParams(dp(20), ViewGroup.LayoutParams.WRAP_CONTENT)
    l1.addView(mk)
    val nm = txt(main, 15, T.TEXT, true)
    nm.maxLines = 1
    nm.ellipsize = android.text.TextUtils.TruncateAt.END
    nm.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    l1.addView(nm)
    val sz = txt(size, 12, T.ACCENT, true, Gravity.LEFT)
    sz.maxLines = 1
    sz.setSingleLine(true)
    val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    slp.marginStart = dp(8)
    sz.layoutParams = slp
    l1.addView(sz)
    v.addView(l1)

    if (detail.isNotEmpty() || warn.isNotEmpty()) {
        val l2 = LinearLayout(this)
        l2.orientation = LinearLayout.HORIZONTAL
        l2.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        l2.gravity = Gravity.CENTER_VERTICAL
        l2.setPadding(dp(20), dp(2), 0, 0)
        val dt = txt(detail, 11, T.MUTED, false, Gravity.LEFT)
        dt.maxLines = 1
        dt.ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        dt.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        l2.addView(dt)
        if (warn.isNotEmpty()) {
            val wn = txt(warn, 10, T.WARN, false, Gravity.LEFT)
            wn.maxLines = 1
            val wlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            wlp.marginStart = dp(8)
            wn.layoutParams = wlp
            l2.addView(wn)
        }
        v.addView(l2)
    }
    return v
}

/**
 * ورقة اختيار من تحت: عنوان وصفوف، والمختار بلون الأكسنت وعلامة صح.
 * بنيناها بنفسنا لأن setItems بياخد لون النص من الثيم، فبيطلع غامق على غامق.
 */
fun Context.sheetList(title: String, options: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
    val dlg = android.app.Dialog(this)
    val c = LinearLayout(this)
    c.orientation = LinearLayout.VERTICAL
    c.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    c.background = roundBg(T.SURFACE, 22, 1, T.LINE)
    c.setPadding(dp(14), dp(14), dp(14), dp(16))
    val h = txt(title, 15, T.TEXT, true)
    h.setPadding(dp(6), 0, dp(6), dp(6))
    c.addView(h)
    for ((i, opt) in options.withIndex()) {
        if (i > 0) c.addView(dividerRow())
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(6), dp(12), dp(6), dp(12))
        row.isClickable = true
        val mk = txt(if (opt.second) "✓" else "", 14, T.ACCENT, true, Gravity.CENTER)
        mk.layoutParams = LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT)
        row.addView(mk)
        val lab = txt(opt.first, 15, if (opt.second) T.ACCENT else T.TEXT, opt.second)
        lab.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(lab)
        row.setOnClickListener { dlg.dismiss(); onPick(i) }
        c.addView(row)
    }
    dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
    dlg.setContentView(c)
    dlg.window?.apply {
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        setGravity(Gravity.BOTTOM)
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    dlg.show()
}

fun Context.dividerRow(): View {
    val v = View(this)
    v.setBackgroundColor(T.LINE)
    v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    return v
}
