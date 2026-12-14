package com.eldoushy.tanzeel

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.yausername.youtubedl_android.mapper.VideoInfo
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * الشاشة الرئيسية لـ«حمّلها»: الرئيسية، فحص اللينك واختيار الجودة،
 * المتصفح، سجل التحميلات، والإعدادات. وكل الخدمات موصولة بيها.
 */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    /** سطر مستني موافقة صلاحية قراءة المعرض عشان نجرّبه تاني */
    private var pendingRetry: DlEntry? = null
    /** جودة تحميل القايمة الكاملة: best / 1080 / 720 / small */
    private var bulkQuality = "best"
    /** سطور فشل فتحها فعلاً في الجلسة دي، عشان الخط الأحمر ما يظهرش من فحص مش مؤكد */
    private val missingKeys = HashSet<String>()
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout

    // حالة الفحص والتنزيل
    private var info: VideoInfo? = null
    private var picks: List<Engine.Pick> = emptyList()
    private var selected: Engine.Pick? = null
    private var mode = 0
    private var link = ""
    private var status = ""
    private var busy = false
    private var engineVersion = "—"
    private var section = ""
    private var scheduledAt = 0L

    // المتصفح
    private var browserMode = false
    private var webView: WebView? = null
    private var addressField: android.widget.EditText? = null
    /** كلام البحث اللي اتكتب في الشريط، عشان يفضل زي ما هو لحد ما يسيب صفحة النتايج. */
    private var searchQuery: String? = null
    private var hostLine: TextView? = null
    private var progressBar: ProgressBar? = null
    private var homeOverlay: View? = null
    private var errorOverlay: View? = null
    private var blockOverlay: View? = null
    /** اتحجب في التحميل الحالي: مفيش تسجيل في السجل. */
    private var blockHit = false
    /** الصفحة فشلت في التحميل: برضه مفيش تسجيل. */
    private var loadFailed = false
    private var errorText: TextView? = null
    private var dlButton: TextView? = null
    private var backBtn: TextView? = null
    private var fwdBtn: TextView? = null
    private var pageUrl = ""
    private var lastUrl = ""
    private var clipHint = ""

    // كارت التنزيل الشغال
    private var activeBar: ProgressBar? = null
    private var activeText: TextView? = null
    private var lockOverlay: View? = null

    /** الشاشة اللي المستخدم واقف عليها دلوقتي، عشان زرار الرجوع يعرف يرجّعه فين. */
    private var screenName = "home"

    /** آخر مرة دوس رجوع على الرئيسية، للتأكيد مرتين. */
    private var lastBackAt = 0L

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashHandler()
        try {
            StartupLog.append(this, "start: " + Build.MANUFACTURER + " " + Build.MODEL)
            prefs = Prefs(this)
            T.apply(resolveDark())
            root = FrameLayout(this)
            root.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            root.setBackgroundColor(T.BG)
            setContentView(root)
            applySystemBars()

            DownloadService.progressListener = { p, eta, line ->
                post {
                    val pct = String.format(Locale.US, "%.0f", p)
                    status = getString(R.string.status_downloading, pct)
                    val bar = activeBar
                    val label = activeText
                    if (bar != null && label != null) {
                        bar.isIndeterminate = false
                        bar.progress = p.toInt()
                        val act = DownloadService.active
                        label.text = getString(R.string.status_downloading, pct) +
                            (if (act != null && act.speed.isNotEmpty()) "  " + act.speed else "")
                    } else if (!browserMode) {
                        render()
                    }
                }
            }
            DownloadService.doneListener = { name, ok ->
                post {
                    busy = false
                    status = if (ok) getString(R.string.status_done, name) else getString(R.string.status_failed, name)
                    if (!browserMode) render()
                }
            }
            DownloadService.stateListener = {
                post { if (!browserMode) render() }
            }

            askNotifications()
            render()
            handleIntent(intent)
            engineVersion = Engine.versionName(this)
            applyLockIfNeeded()
        } catch (t: Throwable) {
            try { showCrash(t) } catch (x: Throwable) { }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        applyLockIfNeeded()
    }

    override fun onDestroy() {
        super.onDestroy()
        DownloadService.progressListener = null
        DownloadService.doneListener = null
        DownloadService.stateListener = null
        Lock.cancel()
    }

    // ------------------------------------------------------------------ القفل

    private fun applyLockIfNeeded() {
        if (!prefs.lockEnabled || !Lock.deviceSecure(this)) {
            hideLock()
            return
        }
        if (Lock.shouldLock(this, prefs)) showLock() else hideLock()
    }

    private fun showLock() {
        if (lockOverlay != null) return
        val wrap = FrameLayout(this)
        wrap.setBackgroundColor(T.BG)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        col.setPadding(dp(28), dp(28), dp(28), dp(28))
        col.addView(txt("🔒", 40, T.ACCENT, false, Gravity.CENTER))
        val t1 = txt(getString(R.string.lock_screen_title), 19, T.TEXT, true, Gravity.CENTER)
        t1.setPadding(0, dp(12), 0, dp(6))
        col.addView(t1)
        col.addView(txt(getString(R.string.lock_screen_body), 13, T.MUTED, false, Gravity.CENTER))
        val b = bigButton(getString(R.string.lock_unlock)) { askUnlock() }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(50))
        lp.topMargin = dp(18)
        b.layoutParams = lp
        col.addView(b)
        val clp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        clp.gravity = Gravity.CENTER
        wrap.addView(col, clp)
        root.addView(wrap, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        lockOverlay = wrap
        askUnlock()
    }

    private fun hideLock() {
        lockOverlay?.let { root.removeView(it) }
        lockOverlay = null
    }

    private fun askUnlock() {
        Lock.authenticate(this) { ok ->
            if (ok) {
                hideLock()
                render()
            } else {
                toast(getString(R.string.lock_failed))
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (Lock.onActivityResult(requestCode, resultCode)) {
            if (resultCode != RESULT_OK) toast(getString(R.string.lock_failed))
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    // ------------------------------------------------------------------ أساسيات

    private fun applySystemBars() {
        window.statusBarColor = T.BG
        window.navigationBarColor = T.BG
        if (Build.VERSION.SDK_INT >= 23) {
            var flags = window.decorView.systemUiVisibility
            flags = if (T.isDark) (flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv())
            else (flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
            window.decorView.systemUiVisibility = flags
        }
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        if (i.action == Intent.ACTION_SEND && i.type == "text/plain") {
            val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val url = Regex("https?://[^\\s]+").find(text)?.value ?: return
            link = url
            probe()
            return
        }
        val watched = i.getStringExtra("watchUrl")
        if (!watched.isNullOrEmpty()) {
            link = watched
            probe()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 11) return
        val e = pendingRetry ?: return
        pendingRetry = null
        val u = resolveFileUri(e)
        if (u == null) toast(getString(R.string.file_missing_still)) else playUri(u, e)
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            try { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9) } catch (e: Throwable) { }
        }
    }

    private fun post(work: () -> Unit) { ui.post { work() } }

    private fun toast(m: String) =
        android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_LONG).show()

    private fun setScreen(v: View) {
        root.removeAllViews()
        root.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (lockOverlay != null && lockOverlay?.parent == null) {
            // القفل بيفضل فوق أي شاشة
            lockOverlay = null
            showLock()
        }
    }

    private fun resolveDark(): Boolean = when (prefs.theme) {
        "light" -> false
        "dark" -> true
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    private fun isOnWifi(): Boolean {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (e: Exception) {
            true
        }
    }

    private fun header(title: String, sub: String): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = roundBg(T.SURFACE, 24, 1, T.LINE)
        c.setPadding(dp(20), dp(18), dp(20), dp(18))
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(14)
        c.layoutParams = lp
        val brand = brandView()
        if (brand != null) c.addView(brand) else c.addView(txt(title, 26, T.TEXT, true))
        c.addView(txt(sub, 13, T.MUTED))
        return c
    }

    /**
     * الشعار زي ما هو في صورة محمد: الدايرة والاسم بالخط الأبيض، على نفس الأخضر الغامق.
     * بنستخدم الصورة نفسها مش رسم تقريبي، ومصغّرة على ارتفاع أقصى 52dp.
     */
    /** صورة الشعار من الأصول، مصغّرة على الارتفاع المطلوب. */
    private fun brandBitmap(maxH: Int): android.graphics.Bitmap? {
        return try {
            val probe = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            assets.open("brand/brand.png").use { android.graphics.BitmapFactory.decodeStream(it, null, probe) }
            var sample = 1
            val want = dp(maxH)
            while (probe.outHeight / (sample * 2) >= want) sample *= 2
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            assets.open("brand/brand.png").use {
                android.graphics.BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun brandView(): View? {
        val bmp = brandBitmap(52) ?: return null
        return try {
            val iv = ImageView(this)
            iv.setImageBitmap(bmp)
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            iv.adjustViewBounds = true
            iv.maxHeight = dp(52)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(8)
            iv.layoutParams = lp
            iv
        } catch (e: Exception) {
            null
        }
    }

    private fun h3(t: String): TextView = txt(t, 15, T.TEXT, true)

    private fun row2(l: String, v: String): LinearLayout {
        val r = row()
        r.addView(txt(l, 12, T.MUTED))
        val t = txt(v, 13, T.TEXT, true)
        t.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
        t.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        r.addView(t)
        r.setPadding(0, dp(3), 0, dp(3))
        return r
    }

    // ------------------------------------------------------------------ الرئيسية

    private fun render() {
        browserMode = false
        screenName = "home"
        activeBar = null
        activeText = null
        val pair = scrollColumn()
        val col = pair.second

        val inf0 = info
        if (inf0 == null) {
            brandBand(col)
            homeHero(col)
            activeCard(col)
            pausedCard(col)
            clipboardOffer(col)
            homeNav(col)
            dhikrLine(col)
        } else {
            col.addView(header(getString(R.string.app_name), getString(R.string.app_tagline)))
            activeCard(col)
            pausedCard(col)
            probeScreen(col, inf0)
        }
        setScreen(pair.first)
    }

    private fun homeHero(col: LinearLayout) {
        val hero = LinearLayout(this)
        hero.orientation = LinearLayout.VERTICAL
        hero.gravity = Gravity.CENTER_HORIZONTAL
        hero.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        hero.setPadding(0, dp(10), 0, dp(6))

        val wdp = resources.displayMetrics.widthPixels / resources.displayMetrics.density
        val circleDp = (wdp * 0.40f).coerceIn(116f, 164f)
        val size = dp(circleDp)
        val circle = FrameLayout(this)
        circle.background = roundBg(T.ACCENT, 100)
        circle.elevation = dp(8).toFloat()
        circle.isClickable = true
        circle.setOnClickListener { pickFromClipboard() }
        val icon = ImageView(this)
        icon.setImageResource(R.drawable.ic_paste)
        icon.setColorFilter(if (T.isDark) T.BG else 0xFFFFFFFF.toInt())
        circle.addView(icon, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))
        hero.addView(circle, LinearLayout.LayoutParams(size, size))

        val lbl = txt(getString(R.string.home_paste), 20, T.TEXT, true, Gravity.CENTER)
        lbl.setPadding(0, dp(14), 0, dp(2))
        hero.addView(lbl)
        val hint = txt(if (clipHint.isNotEmpty()) clipHint else getString(R.string.home_paste_hint), 12, T.MUTED, false, Gravity.CENTER)
        hint.setPadding(dp(24), 0, dp(24), 0)
        hero.addView(hint)
        val alt = txt(getString(R.string.home_paste_alt), 13, T.ACCENT, true, Gravity.CENTER)
        alt.setPadding(0, dp(10), 0, 0)
        alt.isClickable = true
        alt.setOnClickListener { manualLinkDialog() }
        hero.addView(alt)
        col.addView(hero)

        if (status.isNotEmpty()) {
            val st = txt(status, 13, T.MUTED, false, Gravity.CENTER)
            st.setPadding(dp(16), dp(6), dp(16), dp(4))
            col.addView(st)
        }
        if (busy) {
            val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            pb.isIndeterminate = true
            col.addView(pb)
        }
    }

    /** شريط الشعار في أول الرئيسية: صورته زي ما هي على الأخضر، وجنبها زرار الإعدادات. */
    private fun brandBand(col: LinearLayout) {
        val band = LinearLayout(this)
        band.orientation = LinearLayout.HORIZONTAL
        band.gravity = Gravity.CENTER_VERTICAL
        band.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        band.setBackgroundColor(0xFF0A2A1D.toInt())
        band.setPadding(dp(16), dp(10), dp(16), dp(10))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(14)
        band.layoutParams = lp

        val bmp = brandBitmap(dp(44))
        if (bmp != null) {
            val iv = ImageView(this)
            iv.setImageBitmap(bmp)
            iv.adjustViewBounds = true
            iv.maxHeight = dp(44)
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            band.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            band.addView(txt(getString(R.string.app_name), 20, 0xFFFFFFFF.toInt(), true))
        }
        val spacer = View(this)
        band.addView(spacer, LinearLayout.LayoutParams(0, dp(1), 1f))
        val gear = ImageView(this)
        gear.setImageResource(R.drawable.ic_gear)
        gear.setColorFilter(0xFF9DBFAF.toInt())
        gear.isClickable = true
        gear.setOnClickListener { showSettings() }
        band.addView(gear, LinearLayout.LayoutParams(dp(22), dp(22)))
        col.addView(band)
    }

    /**
     * سطر ذكر أو حديث في آخر الرئيسية: نص واحد بخط النسخ المزخرف، وتحته مصدره.
     * سطرين كتير عليه، والباقي بيتقص بنقط، عشان الشبكة ما تتزقش لتحت.
     */
    private var dhikrRefreshed = false

    private fun dhikrLine(col: LinearLayout) {
        if (!dhikrRefreshed) {
            dhikrRefreshed = true
            Dhikr.refresh(this) { ui.post { if (screenName == "home") render() } }
        }
        val item = Dhikr.pick(this, prefs)
        val c = card()
        c.setPadding(dp(14), dp(12), dp(14), dp(10))
        val line = row()
        line.gravity = Gravity.CENTER
        line.addView(ornament())
        val t = TextView(this)
        t.text = item.text
        t.textSize = 16f
        t.typeface = T.ruqaa(this)
        t.setTextColor(T.TEXT)
        t.gravity = Gravity.CENTER
        t.maxLines = 2
        t.ellipsize = android.text.TextUtils.TruncateAt.END
        t.layoutDirection = View.LAYOUT_DIRECTION_RTL
        t.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        t.setLineSpacing(dp(4).toFloat(), 1f)
        // عرض النص محدود عشان المعيّنين يفضلوا جنبه مش على حرف الكارت
        t.maxWidth = resources.displayMetrics.widthPixels - dp(72)
        t.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        line.addView(t)
        line.addView(ornament())
        c.addView(line)
        val src = txt(item.source, 10.5, T.MUTED, false, Gravity.CENTER)
        src.setPadding(0, dp(6), 0, 0)
        c.addView(src)
        col.addView(c)
    }

    /** فاصلة صغيرة: معيّن رفيع بلون الأكسنت، مفيش رموز ممكن تطلع مربع فاضي. */
    private fun ornament(): View {
        val v = View(this)
        v.setBackgroundColor(T.ACCENT)
        v.rotation = 45f
        val lp = LinearLayout.LayoutParams(dp(5), dp(5))
        lp.marginStart = dp(8)
        lp.marginEnd = dp(8)
        v.layoutParams = lp
        return v
    }

    /** اختصارات الرئيسية: ست خانات، اتنين في كل سطر، من غير فتحة. */
    private fun homeNav(col: LinearLayout) {
        val tiles = listOf(
            Triple(R.drawable.ic_keyboard, getString(R.string.home_manual), { manualLinkDialog() }),
            Triple(R.drawable.ic_globe, getString(R.string.home_browser), {
                showBrowser(if (lastUrl.isNotEmpty()) lastUrl else null)
            }),
            Triple(R.drawable.ic_history, getString(R.string.home_history), { showHistory() }),
            Triple(R.drawable.ic_queue, getString(R.string.home_queue), { showQueue() }),
            Triple(R.drawable.ic_bulk, getString(R.string.home_bulk), { bulkDialog() }),
            Triple(R.drawable.ic_trim, getString(R.string.home_trim), { trimDialog() })
        )
        var i = 0
        while (i < tiles.size) {
            val r = row()
            r.setPadding(0, 0, 0, dp(10))
            for (slot in 0..1) {
                val idx = i + slot
                if (idx >= tiles.size) break
                val (icon, label, action) = tiles[idx]
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                lp.marginEnd = if (slot == 0) dp(10) else 0
                r.addView(tile(icon, label, action), lp)
            }
            col.addView(r)
            i += 2
        }
    }

    // ------------------------------------------------------------------ الطابور والقايمة والقص

    /** قايمة الانتظار: اللي شغال، وبعده اللي مستني، مع ترتيب وإلغاء. */
    private fun showQueue() {
        browserMode = false
        screenName = "queue"
        val pair = scrollColumn()
        val col = pair.second
        val top = row()
        top.setPadding(0, 0, 0, dp(8))
        top.addView(smallButton(getString(R.string.common_back)) { render() })
        val title = txt(getString(R.string.queue_title), 22, T.TEXT, true, Gravity.LEFT)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        top.addView(title)
        top.addView(smallButton(getString(R.string.queue_refresh)) { showQueue() })
        col.addView(top)

        val items = DownloadService.snapshot()
        if (items.isEmpty()) {
            val c = card()
            c.addView(muted(getString(R.string.queue_empty)))
            col.addView(c)
        } else {
            for (q in items) {
                val c = card()
                val head = txt(q.title.ifEmpty { getString(R.string.notif_app) }, 14, T.TEXT, true)
                head.maxLines = 2
                head.ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                c.addView(head)
                val bits = ArrayList<String>()
                bits.add(if (q.running) getString(R.string.queue_running) else getString(R.string.queue_waiting))
                if (q.section.isNotEmpty()) bits.add(getString(R.string.queue_trimmed, q.section))
                c.addView(muted(bits.joinToString(" • ")))
                val acts = row()
                acts.setPadding(0, dp(8), 0, 0)
                if (q.running) {
                    acts.addView(smallButton(getString(R.string.notif_pause), true) {
                        try {
                            startService(
                                Intent(this, DownloadService::class.java)
                                    .setAction(DownloadService.ACTION_PAUSE)
                                    .putExtra(DownloadService.EXTRA_TASK_ID, q.id)
                            )
                        } catch (t: Throwable) { }
                        ui.postDelayed({ if (screenName == "queue") showQueue() }, 500)
                    })
                } else {
                    acts.addView(smallButton(getString(R.string.queue_up)) {
                        if (DownloadService.moveQueued(q.id, true)) showQueue()
                    })
                    acts.addView(gap())
                    acts.addView(smallButton(getString(R.string.queue_down)) {
                        if (DownloadService.moveQueued(q.id, false)) showQueue()
                    })
                    acts.addView(gap())
                    acts.addView(smallButton(getString(R.string.queue_cancel)) {
                        if (DownloadService.cancelQueued(q.id)) {
                            toast(getString(R.string.queue_cancelled))
                            showQueue()
                        }
                    })
                }
                c.addView(acts)
                col.addView(c)
            }
        }
        setScreen(pair.first)
    }

    private fun bulkQualityName(): String = getString(
        when (bulkQuality) {
            "1080" -> R.string.quality_1080
            "720" -> R.string.quality_720
            "small" -> R.string.quality_small
            else -> R.string.quality_best
        }
    )

    private fun bulkFormat(): String = when (bulkQuality) {
        "1080" -> "best[height<=1080]/best"
        "720" -> "best[height<=720]/best"
        "small" -> "worst"
        else -> "best"
    }

    /** تحميل قائمة كاملة: لينك القايمة، جودة واحدة، وكل الفيديوهات تدخل الطابور. */
    private fun bulkDialog() {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setPadding(dp(18), dp(16), dp(18), dp(8))
        c.addView(h3(getString(R.string.bulk_title)))
        c.addView(muted(getString(R.string.bulk_hint)))
        val f = field(getString(R.string.bulk_link))
        if (link.isNotEmpty()) f.setText(link)
        c.addView(f)
        val q = txt(getString(R.string.bulk_quality, bulkQualityName()), 12, T.MUTED, false, Gravity.RIGHT)
        q.setPadding(0, dp(4), 0, dp(6))
        c.addView(q)
        c.addView(smallButton(getString(R.string.bulk_pick_quality)) {
            val opts = listOf(
                getString(R.string.quality_best) to (bulkQuality == "best"),
                getString(R.string.quality_1080) to (bulkQuality == "1080"),
                getString(R.string.quality_720) to (bulkQuality == "720"),
                getString(R.string.quality_small) to (bulkQuality == "small")
            )
            sheetList(getString(R.string.bulk_pick_quality), opts) { i ->
                bulkQuality = listOf("best", "1080", "720", "small")[i]
                bulkDialog()
            }
        })
        val dlg = android.app.AlertDialog.Builder(this).setView(c).create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.setButton(android.app.AlertDialog.BUTTON_POSITIVE, getString(R.string.bulk_go)) { d, _ ->
            val url = f.text.toString().trim()
            d.dismiss()
            if (!url.startsWith("http")) {
                toast(getString(R.string.browser_bad_link))
            } else {
                scanPage(url)
            }
        }
        dlg.setButton(android.app.AlertDialog.BUTTON_NEGATIVE, getString(R.string.common_cancel)) { d, _ -> d.dismiss() }
        dlg.show()
    }

    private fun scanPage(url: String) {
        toast(getString(R.string.page_scanning))
        Thread {
            val found = Engine.listPage(
                this, url,
                if (prefs.useCookies) CookieManager.getInstance().getCookie(url) ?: "" else "", ""
            )
            post {
                if (found.isEmpty()) toast(getString(R.string.page_empty)) else pageDialog(found)
            }
        }.start()
    }

    /** قص المقطع: لينك ووقت البداية والنهاية، وينزل الجزء ده بس. */
    private fun trimDialog() {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setPadding(dp(18), dp(16), dp(18), dp(8))
        c.addView(h3(getString(R.string.trim_title)))
        c.addView(muted(getString(R.string.trim_hint)))
        val f = field(getString(R.string.bulk_link))
        if (link.isNotEmpty()) f.setText(link)
        val from = field(getString(R.string.section_from))
        val to = field(getString(R.string.section_to))
        c.addView(f)
        c.addView(from)
        c.addView(to)
        val dlg = android.app.AlertDialog.Builder(this).setView(c).create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.setButton(android.app.AlertDialog.BUTTON_POSITIVE, getString(R.string.trim_go)) { d, _ ->
            val url = f.text.toString().trim()
            val a = normTime(from.text.toString())
            val b = normTime(to.text.toString())
            d.dismiss()
            when {
                !url.startsWith("http") -> toast(getString(R.string.browser_bad_link))
                a == null || b == null -> toast(getString(R.string.section_bad))
                else -> startTrim(url, a + "-" + b)
            }
        }
        dlg.setButton(android.app.AlertDialog.BUTTON_NEGATIVE, getString(R.string.common_cancel)) { d, _ -> d.dismiss() }
        dlg.show()
    }

    private fun startTrim(url: String, section: String) {
        toast(getString(R.string.trim_started))
        Thread {
            try {
                val cookies = if (prefs.useCookies) CookieManager.getInstance().getCookie(url) ?: "" else ""
                val info = Engine.probe(this, url, cookies, "")
                val picks = Engine.videoPicks(this, info)
                val best = picks.maxByOrNull { it.size } ?: picks.lastOrNull()
                post {
                    if (best == null) {
                        toast(getString(R.string.probe_no_video))
                    } else {
                        DownloadService.start(
                            this, url, best, prefs.audioFormat, info.title ?: "",
                            cookies, "", prefs.saveTo, prefs.maxConcurrent,
                            qualityLabel(best), "t" + System.currentTimeMillis(), section, prefs.wifiOnly
                        )
                    }
                }
            } catch (t: Throwable) {
                post { toast(t.message ?: getString(R.string.err_unknown)) }
            }
        }.start()
    }

    private fun tile(icon: Int, label: String, action: () -> Unit): LinearLayout {
        val t = LinearLayout(this)
        t.orientation = LinearLayout.VERTICAL
        t.gravity = Gravity.START
        t.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        t.background = roundBg(T.SURFACE, 16, 1, T.LINE)
        t.setPadding(dp(14), dp(14), dp(14), dp(14))
        t.isClickable = true
        t.setOnClickListener { action() }
        val iv = ImageView(this)
        iv.setImageResource(icon)
        iv.setColorFilter(T.ACCENT)
        t.addView(iv, LinearLayout.LayoutParams(dp(22), dp(22)))
        val lbl = txt(label, 13, T.TEXT, true)
        lbl.setPadding(0, dp(10), 0, 0)
        lbl.maxLines = 1
        lbl.ellipsize = android.text.TextUtils.TruncateAt.END
        t.addView(lbl)
        return t
    }

    /** كارت التنزيل الشغال دلوقتي، وفيه إيقاف مؤقت وإلغاء. */
    private fun activeCard(col: LinearLayout) {
        val act = DownloadService.active
        val waiting = DownloadService.waiting
        if (act == null && waiting <= 0) return
        val c = card()
        c.addView(h3(getString(R.string.home_active)))
        val title = txt(if (act != null) act.title else getString(R.string.home_waiting), 14, T.TEXT, true)
        title.maxLines = 1
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        c.addView(title)
        if (act != null && act.total.isNotEmpty()) {
            c.addView(muted(getString(R.string.home_active_total, act.total)))
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 100
        if (act == null) bar.isIndeterminate = true else {
            bar.isIndeterminate = false
            bar.progress = act.percent.toInt()
        }
        bar.progressTintList = android.content.res.ColorStateList.valueOf(T.ACCENT)
        c.addView(bar)
        activeBar = bar
        val line = TextView(this)
        line.text = if (act != null) {
            getString(R.string.status_downloading, String.format(Locale.US, "%.0f", act.percent)) +
                (if (act.speed.isNotEmpty()) "  " + act.speed else "") +
                (if (act.eta.isNotEmpty()) "  " + act.eta else "")
        } else getString(R.string.home_waiting)
        line.textSize = 12f
        line.maxLines = 1
        line.ellipsize = android.text.TextUtils.TruncateAt.END
        line.typeface = T.regular(this)
        line.setTextColor(T.MUTED)
        c.addView(line)
        activeText = line
        // أزرار أيقونات بدل الكلام: إيقاف مؤقت وإلغاء
        val rowB = row()
        rowB.gravity = Gravity.CENTER_VERTICAL
        rowB.setPadding(0, dp(10), 0, 0)
        rowB.addView(iconButton(R.drawable.ic_pause, getString(R.string.notif_pause)) { DownloadService.pauseCurrent() })
        val gap = View(this)
        gap.layoutParams = LinearLayout.LayoutParams(dp(10), dp(1))
        rowB.addView(gap)
        rowB.addView(iconButton(R.drawable.ic_close, getString(R.string.common_cancel)) { DownloadService.stopCurrent() })
        c.addView(rowB)
        col.addView(c)
    }

    /** التنزيلات الموقوفة، كل واحد فيه استئناف أو مسح. */
    private fun pausedCard(col: LinearLayout) {
        val list = Tasks.paused(this)
        if (list.isEmpty()) return
        val c = card()
        c.addView(h3(getString(R.string.home_paused)))
        for ((i, t) in list.withIndex()) {
            if (i > 0) c.addView(dividerRow())
            val r = row()
            val name = txt(t.title, 13, T.TEXT, true)
            name.maxLines = 2
            name.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            r.addView(name)
            val go = smallButton(getString(R.string.notif_resume), true) { DownloadService.resume(this, t.id) }
            r.addView(go)
            val gap = View(this)
            gap.layoutParams = LinearLayout.LayoutParams(dp(6), dp(1))
            r.addView(gap)
            val drop = smallButton(getString(R.string.common_delete), false) {
                DownloadService.dropTask(this, t.id)
                render()
            }
            r.addView(drop)
            r.setPadding(0, dp(6), 0, dp(6))
            c.addView(r)
        }
        col.addView(c)
    }

    /** آخر التحميلات: ليستة عادية بخطوط فاصلة وزرار تشغيل، مش كروت. */
    private fun recentCard(col: LinearLayout) {
        val list = History.load(this).take(4)
        val head = row()
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(0, dp(14), 0, dp(6))
        val title = txt(getString(R.string.home_recent), 16, T.TEXT, true, Gravity.LEFT)
        title.maxLines = 1
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        head.addView(title)
        val all = txt(getString(R.string.history_all), 12, T.ACCENT, true, Gravity.RIGHT)
        all.maxLines = 1
        all.isClickable = true
        all.setPadding(dp(14), 0, 0, 0)
        all.setOnClickListener { showHistory() }
        head.addView(all, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        if (list.isEmpty()) {
            val c = card()
            c.addView(muted(getString(R.string.home_recent_empty)))
            c.addView(smallButton(getString(R.string.home_empty_cta), true) { manualLinkDialog() })
            col.addView(c)
            return
        }
        for ((i, e) in list.withIndex()) {
            val r = row()
            r.setPadding(0, dp(8), 0, dp(8))
            val disc = FrameLayout(this)
            disc.background = roundBg(T.SURFACE2, 100)
            val ic = ImageView(this)
            ic.setImageResource(if (e.kind == "audio") R.drawable.ic_playlist else R.drawable.ic_play)
            ic.setColorFilter(T.ACCENT)
            disc.addView(ic, FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER))
            r.addView(disc, LinearLayout.LayoutParams(dp(34), dp(34)))

            val texts = LinearLayout(this)
            texts.orientation = LinearLayout.VERTICAL
            texts.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            texts.setPadding(dp(12), 0, 0, 0)
            texts.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            val n = txt(e.title, 14, T.TEXT, true)
            n.maxLines = 1
            n.ellipsize = android.text.TextUtils.TruncateAt.END
            texts.addView(n)
            val bits = ArrayList<String>()
            if (e.size > 0) bits.add(sizeLabel(e.size))
            bits.add(dateLabel(e.at))
            texts.addView(txt(bits.joinToString(" • "), 11, T.MUTED))
            r.addView(texts)
            r.isClickable = true
            r.setOnClickListener { openPlayer(e) }
            col.addView(r)
            if (i < list.size - 1) {
                val line = View(this)
                line.setBackgroundColor(T.LINE)
                col.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            }
        }
    }

    private fun aboutCards(col: LinearLayout) {
        val app = card()
        app.addView(h3(getString(R.string.settings_about)))
        app.addView(row2(getString(R.string.app_name), VERSION))
        app.addView(row2(getString(R.string.settings_engine), "yt-dlp " + engineVersion))
        app.addView(muted(getString(R.string.app_engine_note)))
        col.addView(app)

        val perm = card()
        perm.addView(h3(getString(R.string.perm_title)))
        perm.addView(body(getString(R.string.perm_internet)))
        perm.addView(body(getString(R.string.perm_notif)))
        perm.addView(body(getString(R.string.perm_service)))
        perm.addView(body(getString(R.string.perm_storage)))
        col.addView(perm)
    }

    private fun sizeLabel(bytes: Long): String {
        if (bytes <= 0) return ""
        return getString(R.string.size_mb1, bytes / (1024.0 * 1024.0))
    }

    private fun dateLabel(at: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(at))

    // ------------------------------------------------------------------ شاشة الفحص

    private fun probeScreen(col: LinearLayout, inf: VideoInfo) {
        val t = card()
        t.addView(h2(inf.title ?: getString(R.string.fmt_video)))
        val d = inf.duration
        if (d > 0) t.addView(muted(getString(R.string.probe_duration, fmtDuration(d.toLong()))))
        col.addView(t)

        if (status.isNotEmpty()) {
            val st = txt(status, 13, T.MUTED, false, Gravity.CENTER)
            st.setPadding(dp(6), 0, dp(6), dp(10))
            col.addView(st)
        }

        val tabs = row()
        val vb = bigButton(
            getString(if (mode == 0) R.string.probe_tab_video_sel else R.string.probe_tab_video)
        ) { mode = 0; selected = null; refreshPicks() }
        val ab = bigButton(
            getString(if (mode == 1) R.string.probe_tab_audio_sel else R.string.probe_tab_audio)
        ) { mode = 1; selected = null; refreshPicks() }
        vb.layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(8) }
        ab.layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
        tabs.addView(vb)
        tabs.addView(ab)
        col.addView(tabs)

        if (mode == 1) {
            val af = card()
            af.addView(h3(getString(R.string.settings_audio_format)))
            af.addView(
                bigButton(
                    if (prefs.audioFormat == "mp3") "MP3 — ✓" else "MP3"
                ) { prefs.audioFormat = "mp3"; render() }
            )
            af.addView(
                bigButton(
                    if (prefs.audioFormat == "m4a") "M4A — ✓" else "M4A", false
                ) { prefs.audioFormat = "m4a"; render() }
            )
            col.addView(af)
        }

        col.addView(h3(getString(if (mode == 0) R.string.probe_qualities else R.string.probe_audio_qualities)))
        if (picks.isEmpty()) {
            val cc = card()
            cc.addView(body(getString(if (mode == 0) R.string.probe_no_video else R.string.probe_no_audio)))
            col.addView(cc)
        } else {
            for (p in picks) {
                val isSel = selected?.formatId == p.formatId && selected?.main == p.main
                col.addView(
                    pickCard(
                        p.main,
                        Engine.sizeOrDash(this, p.size, p.approx),
                        p.sub,
                        if (p.warn) getString(R.string.size_warn_compat) else "",
                        isSel
                    ) {
                        selected = p
                        prefs.lastPick = p.formatId
                        render()
                    }
                )
            }
        }

        val sel = selected
        if (sel != null) {
            val go = card()
            val sz = Engine.sizeOrDash(this, sel.size, sel.approx)
            val total = txt(
                if (sel.size <= 0L) getString(R.string.probe_total_unknown)
                else getString(R.string.probe_total_size, sz),
                13, T.TEXT, true
            )
            total.setPadding(0, 0, 0, dp(6))
            go.addView(total)
            // الشرح مكانه هنا، مرة واحدة، وبيظهر بس لما الصف المختار محتاج دمج
            if (sel.needsAudio) {
                val mn = txt(getString(R.string.merge_note), 11, T.MUTED, false, Gravity.RIGHT)
                mn.setPadding(0, 0, 0, dp(6))
                go.addView(mn)
            }
            go.addView(
                bigButton(
                    if (busy) getString(R.string.probe_downloading) else getString(R.string.probe_download)
                ) { if (!busy) startDownload(sel, inf.title ?: "") }
            )
            if (section.isNotEmpty()) {
                go.addView(muted(getString(R.string.probe_section_on, section)))
            }
            if (scheduledAt > 0) {
                go.addView(muted(getString(R.string.probe_scheduled, dateLabel(scheduledAt))))
            }
            go.addView(
                muted(
                    if (mode == 1) getString(R.string.probe_hint_audio, prefs.audioFormat.uppercase())
                    else getString(R.string.probe_hint_video)
                )
            )
            col.addView(go)
        } else if (picks.isNotEmpty()) {
            val hint = card()
            hint.addView(muted(getString(R.string.probe_pick_hint)))
            col.addView(hint)
        }

        if (busy) {
            val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            pb.isIndeterminate = true
            col.addView(pb)
        }

        val opt = card()
        opt.addView(h3(getString(R.string.probe_options)))
        opt.addView(settingRow("✂️", getString(R.string.probe_section), if (section.isEmpty()) "" else section, { sectionDialog() }))
        opt.addView(dividerRow())
        opt.addView(settingRow("⏰", getString(R.string.probe_schedule), if (scheduledAt > 0) dateLabel(scheduledAt) else "", { scheduleSheet() }))
        opt.addView(dividerRow())
        opt.addView(settingRow("👁", getString(R.string.probe_preview), "", { previewSelected() }))
        opt.addView(dividerRow())
        opt.addView(settingRow("📃", getString(R.string.probe_page_videos), "", { pageVideos() }))
        opt.addView(dividerRow())
        opt.addView(settingRow("🔔", getString(R.string.probe_watch), "", { watchPage() }))
        opt.addView(dividerRow())
        opt.addView(settingRow("📌", getString(R.string.probe_watched_list), "", { watchedDialog() }))
        col.addView(opt)

        val again = card()
        again.addView(settingRow("🔁", getString(R.string.probe_another), "", { resetProbe() }))
        again.addView(dividerRow())
        again.addView(settingRow("🌐", getString(R.string.home_browser), getString(R.string.common_open), {
            showBrowser(if (lastUrl.isNotEmpty()) lastUrl else null)
        }))
        again.addView(dividerRow())
        again.addView(settingRow("🗂", getString(R.string.home_history), "", { showHistory() }))
        col.addView(again)
    }

    private fun fmtDuration(sec: Long): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    private fun resetProbe() {
        info = null
        picks = emptyList()
        selected = null
        status = ""
        clipHint = ""
        section = ""
        scheduledAt = 0L
        render()
    }

    private fun refreshPicks() {
        val inf = info ?: return
        picks = if (mode == 0) Engine.videoPicks(this, inf) else Engine.audioChoices(this, inf)
        selected = picks.firstOrNull { it.formatId == prefs.lastPick } ?: pickByPreference(picks)
        status = if (picks.isEmpty()) getString(R.string.status_none) else getString(R.string.status_found, picks.size)
        render()
    }

    private fun probe(cookies: String = "", ua: String = "") {
        if (busy) return
        busy = true
        status = getString(R.string.status_probing)
        info = null
        picks = emptyList()
        selected = null
        section = ""
        scheduledAt = 0L
        render()
        val url = link
        Thread {
            try {
                val inf = Engine.probe(this, url, cookies, ua)
                val list = if (mode == 0) Engine.videoPicks(this, inf) else Engine.audioChoices(this, inf)
                val v = Engine.versionName(this)
                post {
                    info = inf
                    picks = list
                    engineVersion = v
                    selected = list.firstOrNull { it.formatId == prefs.lastPick } ?: pickByPreference(list)
                    busy = false
                    status = if (list.isEmpty()) getString(R.string.status_none) else getString(R.string.status_found, list.size)
                    render()
                }
            } catch (t: Throwable) {
                val msg = t.message ?: t.javaClass.simpleName
                post {
                    busy = false
                    status = getString(R.string.status_probe_failed, msg)
                    render()
                }
            }
        }.start()
    }

    private fun heightOf(p: Engine.Pick): Int =
        Regex("(\\d+)p").find(p.main)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun pickByPreference(list: List<Engine.Pick>): Engine.Pick? {
        if (list.isEmpty()) return null
        if (mode == 1) return list.firstOrNull()
        return when (prefs.defaultQuality) {
            "1080" -> list.filter { heightOf(it) in 1..1080 }.maxByOrNull { heightOf(it) } ?: list.last()
            "720" -> list.filter { heightOf(it) in 1..720 }.maxByOrNull { heightOf(it) } ?: list.last()
            "small" -> list.minByOrNull { heightOf(it) } ?: list.last()
            else -> list.maxByOrNull { heightOf(it) }
        }
    }

    private fun qualityLabel(p: Engine.Pick): String = p.main.ifEmpty { p.formatId }

    // ------------------------------------------------------------------ التنزيل

    private fun startDownload(p: Engine.Pick, title: String, scheduled: Long = 0L) {
        if (prefs.wifiOnly && !isOnWifi() && scheduled == 0L) {
            toast(getString(R.string.wifi_only_blocked))
            return
        }
        val cookies = if (prefs.useCookies) CookieManager.getInstance().getCookie(link) ?: "" else ""
        val ua = ""
        val taskId = "t" + System.currentTimeMillis()
        val rec = TaskRec(
            id = taskId,
            url = link,
            title = title.ifEmpty { getString(R.string.fmt_video) },
            quality = qualityLabel(p),
            formatId = p.formatId,
            needsAudio = p.needsAudio,
            audioOnly = p.audioOnly,
            ext = p.ext,
            audioFormat = prefs.audioFormat,
            saveTo = prefs.saveTo,
            cookies = cookies,
            ua = ua,
            state = if (scheduled > 0) "scheduled" else "running",
            createdAt = System.currentTimeMillis(),
            fireAt = scheduled,
            wifiOnly = prefs.wifiOnly,
            section = section
        )
        if (scheduled > 0) {
            Tasks.add(this, rec)
            Schedule.setAt(this, scheduled, scheduledIntent(rec))
            scheduledAt = scheduled
            toast(getString(R.string.probe_scheduled, dateLabel(scheduled)))
            render()
            return
        }
        busy = true
        status = getString(R.string.probe_downloading)
        try {
            DownloadService.start(
                this, link, p, prefs.audioFormat, rec.title, cookies, ua,
                prefs.saveTo, prefs.maxConcurrent, rec.quality, taskId, section, prefs.wifiOnly
            )
            section = ""
        } catch (t: Throwable) {
            busy = false
            status = getString(R.string.start_failed, t.message ?: t.javaClass.simpleName)
        }
        render()
    }

    private fun scheduledIntent(t: TaskRec): Intent {
        val i = Intent(this, DownloadService::class.java).setAction(DownloadService.ACTION_SCHEDULED)
        i.putExtra(DownloadService.EXTRA_TASK_ID, t.id)
        i.putExtra(DownloadService.EXTRA_URL, t.url)
        i.putExtra(DownloadService.EXTRA_FORMAT, t.formatId)
        i.putExtra(DownloadService.EXTRA_NEEDS_AUDIO, t.needsAudio)
        i.putExtra(DownloadService.EXTRA_AUDIO_ONLY, t.audioOnly)
        i.putExtra(DownloadService.EXTRA_EXT, t.ext)
        i.putExtra(DownloadService.EXTRA_AUDIO_FORMAT, t.audioFormat)
        i.putExtra(DownloadService.EXTRA_TITLE, t.title)
        i.putExtra(DownloadService.EXTRA_COOKIES, t.cookies)
        i.putExtra(DownloadService.EXTRA_UA, t.ua)
        i.putExtra(DownloadService.EXTRA_SAVE_TO, t.saveTo)
        i.putExtra(DownloadService.EXTRA_QUALITY, t.quality)
        i.putExtra(DownloadService.EXTRA_SECTION, t.section)
        i.putExtra(DownloadService.EXTRA_WIFI_ONLY, t.wifiOnly)
        return i
    }

    private fun sectionDialog() {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setPadding(dp(18), dp(16), dp(18), dp(8))
        c.addView(h3(getString(R.string.section_title)))
        val from = field(getString(R.string.section_from))
        val to = field(getString(R.string.section_to))
        if (section.contains("-")) {
            val parts = section.split("-")
            from.setText(parts.getOrNull(0) ?: "")
            to.setText(parts.getOrNull(1) ?: "")
        }
        c.addView(from)
        c.addView(to)
        val dlg = android.app.AlertDialog.Builder(this).setView(c).create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.setButton(android.app.AlertDialog.BUTTON_POSITIVE, getString(R.string.common_save)) { d, _ ->
            val a = normTime(from.text.toString())
            val b = normTime(to.text.toString())
            if (a == null || b == null) {
                toast(getString(R.string.section_bad))
            } else {
                section = a + "-" + b
                render()
            }
        }
        dlg.setButton(android.app.AlertDialog.BUTTON_NEUTRAL, getString(R.string.probe_section_clear)) { d, _ ->
            section = ""
            render()
        }
        dlg.setButton(android.app.AlertDialog.BUTTON_NEGATIVE, getString(R.string.common_cancel)) { d, _ -> d.dismiss() }
        dlg.show()
    }

    /** 01:30 أو 90 أو 1:02:03 → HH:MM:SS */
    private fun normTime(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        val parts = t.split(":")
        if (parts.size > 3) return null
        val nums = parts.map { it.toIntOrNull() ?: return null }
        val secs = when (nums.size) {
            1 -> nums[0]
            2 -> nums[0] * 60 + nums[1]
            else -> nums[0] * 3600 + nums[1] * 60 + nums[2]
        }
        if (secs < 0) return null
        return String.format(Locale.US, "%02d:%02d:%02d", secs / 3600, (secs % 3600) / 60, secs % 60)
    }

    private fun scheduleSheet() {
        bottomSheet(
            getString(R.string.schedule_title),
            listOf(
                getString(R.string.schedule_5) to false,
                getString(R.string.schedule_30) to false,
                getString(R.string.schedule_60) to false
            )
        ) { i ->
            val mins = listOf(5, 30, 60)[i]
            val at = System.currentTimeMillis() + mins * 60_000L
            scheduledAt = at
            render()
            toast(getString(R.string.probe_scheduled, dateLabel(at)))
            toast(getString(R.string.schedule_hint))
        }
    }

    private fun previewSelected() {
        val p = selected ?: return
        if (p.url.isEmpty()) {
            toast(getString(R.string.probe_preview_na))
            return
        }
        val i = Intent(this, PlayerActivity::class.java)
        i.putStringArrayListExtra(PlayerActivity.EXTRA_URIS, arrayListOf(p.url))
        i.putStringArrayListExtra(PlayerActivity.EXTRA_TITLES, arrayListOf(info?.title ?: p.main))
        i.putExtra(PlayerActivity.EXTRA_INDEX, 0)
        startActivity(i)
    }

    private fun pageVideos() {
        val url = link
        if (url.isEmpty()) return
        status = getString(R.string.page_scanning)
        render()
        Thread {
            val found = Engine.listPage(this, url, if (prefs.useCookies) CookieManager.getInstance().getCookie(url) ?: "" else "", "")
            post {
                status = ""
                if (found.isEmpty()) {
                    toast(getString(R.string.page_empty))
                    render()
                    return@post
                }
                pageDialog(found)
            }
        }.start()
    }

    private fun pageDialog(found: List<Triple<String, String, String>>) {
        val checked = BooleanArray(found.size) { true }
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setBackgroundColor(T.SURFACE)
        c.setPadding(dp(16), dp(16), dp(16), dp(16))
        c.addView(h3(getString(R.string.page_title, found.size)))
        val sc = ScrollView(this)
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        for ((i, v) in found.withIndex()) {
            val cb = android.widget.CheckBox(this)
            cb.isChecked = true
            cb.buttonTintList = android.content.res.ColorStateList.valueOf(T.ACCENT)
            cb.text = v.third.ifEmpty { v.second }
            cb.setTextColor(T.TEXT)
            cb.textSize = 13f
            cb.typeface = T.regular(this)
            cb.setOnCheckedChangeListener { _, b -> checked[i] = b }
            list.addView(cb)
        }
        sc.addView(list)
        c.addView(sc, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260)))
        val dlg = android.app.Dialog(this)
        c.addView(bigButton(getString(R.string.page_queue_all)) {
            var n = 0
            for ((i, v) in found.withIndex()) {
                if (!checked[i]) continue
                val rec = TaskRec(
                    id = "t" + System.currentTimeMillis() + "_" + i,
                    url = v.second,
                    title = v.third.ifEmpty { v.second },
                    quality = bulkQualityName(),
                    formatId = bulkFormat(),
                    needsAudio = false,
                    audioOnly = false,
                    ext = "mp4",
                    audioFormat = prefs.audioFormat,
                    saveTo = prefs.saveTo,
                    cookies = if (prefs.useCookies) CookieManager.getInstance().getCookie(v.second) ?: "" else "",
                    ua = "",
                    state = "running",
                    createdAt = System.currentTimeMillis(),
                    wifiOnly = prefs.wifiOnly,
                    section = ""
                )
                DownloadService.start(
                    this, rec.url, Engine.Pick("", bulkFormat(), false, false, "mp4", 0),
                    prefs.audioFormat, rec.title, rec.cookies, "", prefs.saveTo, prefs.maxConcurrent,
                    bulkQualityName(), rec.id, "", prefs.wifiOnly
                )
                n++
            }
            toast(if (n == 0) getString(R.string.page_none_selected) else getString(R.string.page_queued, n))
            render()
        })
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dlg.setContentView(c)
        dlg.window?.apply {
            setBackgroundDrawable(roundBg(T.SURFACE, 22))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    private fun watchPage() {
        val url = link
        if (url.isEmpty()) return
        status = getString(R.string.page_scanning)
        render()
        Thread {
            val found = Engine.listPage(this, url, if (prefs.useCookies) CookieManager.getInstance().getCookie(url) ?: "" else "", "")
            post {
                status = ""
                if (found.isEmpty()) {
                    toast(getString(R.string.probe_watch_failed))
                    render()
                    return@post
                }
                WatchStore.add(
                    this,
                    Watched(url, info?.title ?: url, found.map { it.first }.joinToString(","), System.currentTimeMillis())
                )
                WatchService.checkNow(this)
                toast(getString(R.string.probe_watch_added))
                render()
            }
        }.start()
    }

    private fun watchedDialog() {
        val list = WatchStore.load(this)
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setBackgroundColor(T.SURFACE)
        c.setPadding(dp(16), dp(16), dp(16), dp(16))
        c.addView(h3(getString(R.string.probe_watched_list)))
        if (list.isEmpty()) {
            c.addView(muted(getString(R.string.probe_watch_empty)))
        } else {
            for ((i, w) in list.withIndex()) {
                if (i > 0) c.addView(dividerRow())
                c.addView(settingRow("📌", w.title, getString(R.string.probe_watch_remove), {
                    WatchStore.remove(this, w.url)
                    toast(getString(R.string.probe_watch_remove))
                }))
            }
        }
        val dlg = android.app.Dialog(this)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dlg.setContentView(c)
        dlg.window?.apply {
            setBackgroundDrawable(roundBg(T.SURFACE, 22))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    // ------------------------------------------------------------------ سجل التحميلات

    private var histQuery = ""
    private var histFilter = 0
    private var histSort = 0
    private var histList: LinearLayout? = null

    private fun showHistory() {
        browserMode = false
        screenName = "history"
        histList = null
        val pair = scrollColumn()
        val col = pair.second

        val top = row()
        top.setPadding(0, 0, 0, dp(8))
        top.addView(smallButton(getString(R.string.common_back)) { render() })
        val title = txt(getString(R.string.home_history), 22, T.TEXT, true, Gravity.LEFT)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        top.addView(title)
        col.addView(top)

        val f = field(getString(R.string.history_search))
        // حقل البحث صغير، والمساحة الباقية للسجل نفسه
        f.textSize = 13f
        f.setPadding(dp(12), dp(7), dp(12), dp(7))
        (f.layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(6)
        f.setText(histQuery)
        f.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun afterTextChanged(s: android.text.Editable?) {
                histQuery = s?.toString() ?: ""
                fillHistory()
            }
        })
        col.addView(f)

        // زرار واحد للترتيب والفلترة بدل صفين شرائح
        val bar = row()
        bar.setPadding(0, 0, 0, dp(6))
        val sortNames = listOf(R.string.history_sort_new, R.string.history_sort_site, R.string.history_sort_size)
        val filterNames = listOf(R.string.history_all, R.string.history_video, R.string.history_audio)
        val cur = getString(sortNames[histSort]) + " • " + getString(filterNames[histFilter])
        val lbl = txt(getString(R.string.history_options), 12, T.MUTED, false, Gravity.RIGHT)
        lbl.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        bar.addView(lbl)
        bar.addView(smallButton(cur) { historyOptionsSheet() })
        col.addView(bar)

        val holder = LinearLayout(this)
        holder.orientation = LinearLayout.VERTICAL
        holder.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        histList = holder
        col.addView(holder)
        setScreen(pair.first)
        fillHistory()
    }

    private fun entryKey(e: DlEntry): String = e.at.toString() + "|" + e.title

    /** «!» معلومات الملف بس: مفيش أي فحص ومفيش أي حاجة بتتغير. */
    private fun entryInfo(e: DlEntry) {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setPadding(dp(18), dp(16), dp(18), dp(10))
        c.addView(h3(getString(R.string.entry_info_title)))
        fun line(k: String, v: String) {
            if (v.isEmpty()) return
            val r = row()
            val l = txt(k, 12, T.MUTED, false, Gravity.RIGHT)
            l.layoutParams = LinearLayout.LayoutParams(dp(80), ViewGroup.LayoutParams.WRAP_CONTENT)
            val val2 = txt(v, 13, T.TEXT, false, Gravity.RIGHT)
            val2.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            r.addView(l)
            r.addView(val2)
            r.setPadding(0, dp(4), 0, dp(4))
            c.addView(r)
        }
        line(getString(R.string.entry_info_name), e.title)
        if (e.size > 0) line(getString(R.string.entry_info_size), sizeLabel(e.size))
        line(getString(R.string.entry_info_format), e.ext.uppercase())
        line(getString(R.string.entry_info_quality), e.quality)
        line(getString(R.string.entry_info_date), dateLabel(e.at))
        line(getString(R.string.entry_info_folder), e.dir)
        val dlg = android.app.AlertDialog.Builder(this).setView(c).create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.setButton(android.app.AlertDialog.BUTTON_POSITIVE, getString(R.string.common_close)) { d, _ -> d.dismiss() }
        dlg.show()
    }

    /** قائمة السطر: كل الإجراءات هنا، والمسح آخر واحدة وبيسأل تاني. */
    private fun entryMenu(e: DlEntry) {
        val opts = listOf(
            getString(R.string.common_open) to false,
            getString(R.string.history_convert_mp3) to false,
            getString(R.string.history_compress) to false,
            getString(R.string.history_add_playlist) to false,
            getString(R.string.file_missing_remove_row) to false
        )
        bottomSheet(getString(R.string.history_menu), opts) { i ->
            when (i) {
                0 -> openFile(e)
                1 -> convert(e, "audio")
                2 -> convert(e, "video")
                3 -> addToPlaylist(e)
                4 -> confirmRemove(e)
            }
        }
    }

    /** ورقة الترتيب والفلترة: نفس الشرائح القديمة، بس في مكان واحد. */
    private fun historyOptionsSheet() {
        val sorts = listOf(R.string.history_sort_new, R.string.history_sort_site, R.string.history_sort_size)
        val filters = listOf(R.string.history_all, R.string.history_video, R.string.history_audio)
        val opts = ArrayList<Pair<String, Boolean>>()
        for ((i, r) in sorts.withIndex()) opts.add(getString(r) to (histSort == i))
        for ((i, r) in filters.withIndex()) opts.add(getString(r) to (histFilter == i))
        bottomSheet(getString(R.string.history_options), opts) { i ->
            if (i < sorts.size) histSort = i else histFilter = i - sorts.size
            showHistory()
        }
    }

    private fun fillHistory() {
        val holder = histList ?: return
        holder.removeAllViews()
        var list = History.load(this)
        if (histFilter == 1) list = list.filter { it.kind != "audio" }
        if (histFilter == 2) list = list.filter { it.kind == "audio" }
        val q = histQuery.trim()
        if (q.isNotEmpty()) list = list.filter { it.title.contains(q, ignoreCase = true) }
        list = when (histSort) {
            1 -> list.sortedBy { it.url.substringAfter("://").substringBefore("/") }
            2 -> list.sortedByDescending { it.size }
            else -> list.sortedByDescending { it.at }
        }
        if (list.isEmpty()) {
            val c = card()
            c.addView(muted(getString(if (History.load(this).isEmpty()) R.string.history_empty else R.string.history_none_found)))
            holder.addView(c)
            return
        }
        for (e in list) {
            val c = card()
            // الضغط على الكارت نفسه بيشغّل الملف، زي أي سجل تحميلات
            c.isClickable = true
            c.setOnClickListener { openPlayer(e) }
            val head = txt(e.title, 14, T.TEXT, true)
            head.maxLines = 2
            head.ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            c.addView(head)
            val bits = ArrayList<String>()
            if (e.size > 0) bits.add(sizeLabel(e.size))
            if (e.quality.isNotEmpty()) bits.add(e.quality)
            bits.add(dateLabel(e.at))
            if (e.ext.isNotEmpty()) bits.add(e.ext.uppercase())
            c.addView(muted(bits.joinToString(" • ")))
            if (missingKeys.contains(entryKey(e))) {
                val gone = txt(getString(R.string.file_missing_badge), 12, T.ERR, true)
                gone.setPadding(0, dp(4), 0, 0)
                c.addView(gone)
            }
            // مفيش أي فحص للملف هنا، ومفيش زرار مسح: «!» معلومات بس، والمسح من «قائمة» بعد تأكيد
            c.setOnLongClickListener { entryMenu(e); true }
            val acts = row()
            acts.setPadding(0, dp(8), 0, 0)
            acts.addView(smallButton(getString(R.string.common_play), true) { openPlayer(e) })
            acts.addView(gap())
            acts.addView(smallButton(getString(R.string.common_share)) { shareFile(e) })
            acts.addView(gap())
            acts.addView(smallButton(getString(R.string.common_open)) { openFile(e) })
            c.addView(acts)
            val acts2 = row()
            acts2.setPadding(0, dp(6), 0, 0)
            acts2.addView(smallButton(getString(R.string.history_menu)) { entryMenu(e) })
            acts2.addView(gap())
            acts2.addView(smallButton("!") { entryInfo(e) })
            c.addView(acts2)
            holder.addView(c)
        }
    }

    // ------------------------------------------------------------------ قوائم التشغيل

    private fun showPlaylists() {
        browserMode = false
        screenName = "playlists"
        val pair = scrollColumn()
        val col = pair.second
        val top = row()
        top.setPadding(0, 0, 0, dp(8))
        top.addView(smallButton(getString(R.string.common_back)) { render() })
        val title = txt(getString(R.string.pl_title), 22, T.TEXT, true, Gravity.LEFT)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        top.addView(title)
        col.addView(top)

        val add = card()
        add.addView(smallButton(getString(R.string.pl_new), true) { newPlaylistDialog() })
        col.addView(add)

        val list = Playlists.load(this)
        if (list.isEmpty()) {
            val c = card()
            c.addView(muted(getString(R.string.pl_empty)))
            col.addView(c)
        }
        for (p in list) {
            val c = card()
            val head = row()
            val nm = txt(p.name, 16, T.TEXT, true, Gravity.LEFT)
            nm.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            head.addView(nm)
            head.addView(pill(getString(R.string.pl_count, p.items.size), T.ACCENT))
            c.addView(head)
            for (item in p.items.take(6)) {
                val r = row()
                val t = muted(item.title)
                t.maxLines = 1
                t.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                r.addView(t)
                r.addView(smallButton("✕") {
                    Playlists.removeItem(this, p.name, item.uri)
                    toast(getString(R.string.pl_removed))
                    showPlaylists()
                })
                c.addView(r)
            }
            val acts = row()
            acts.setPadding(0, dp(8), 0, 0)
            acts.addView(smallButton(getString(R.string.pl_play_all), true) { playPlaylist(p) })
            acts.addView(gap())
            acts.addView(smallButton(getString(R.string.pl_delete)) {
                Playlists.delete(this, p.name)
                toast(getString(R.string.pl_deleted))
                showPlaylists()
            })
            c.addView(acts)
            col.addView(c)
        }
        setScreen(pair.first)
    }

    private fun newPlaylistDialog() {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setPadding(dp(18), dp(16), dp(18), dp(8))
        c.addView(h3(getString(R.string.pl_new)))
        val f = field(getString(R.string.pl_new_hint))
        c.addView(f)
        val dlg = android.app.AlertDialog.Builder(this).setView(c).create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.setButton(android.app.AlertDialog.BUTTON_POSITIVE, getString(R.string.pl_new)) { d, _ ->
            if (Playlists.create(this, f.text.toString())) {
                d.dismiss()
                showPlaylists()
            } else {
                toast(getString(R.string.pl_exists))
            }
        }
        dlg.setButton(android.app.AlertDialog.BUTTON_NEGATIVE, getString(R.string.common_cancel)) { d, _ -> d.dismiss() }
        dlg.show()
    }

    private fun addToPlaylist(e: DlEntry) {
        val list = Playlists.load(this)
        if (list.isEmpty()) {
            toast(getString(R.string.pl_none_yet))
            newPlaylistDialog()
            return
        }
        val opts = list.map { it.name to false } + (getString(R.string.pl_new) to false)
        bottomSheet(getString(R.string.pl_pick), opts) { idx ->
            if (idx >= list.size) {
                newPlaylistDialog()
            } else {
                val ok = Playlists.addItem(this, list[idx].name, PlItem(e.title, e.uri, e.at))
                toast(getString(if (ok) R.string.pl_added else R.string.pl_exists))
            }
        }
    }

    private fun playPlaylist(p: Playlist) {
        if (p.items.isEmpty()) {
            toast(getString(R.string.pl_empty))
            return
        }
        val here = p.items.filter { it.uri.isNotEmpty() && canOpen(Uri.parse(it.uri)) }
        if (here.isEmpty()) {
            toast(getString(R.string.pl_all_missing))
            return
        }
        val i = Intent(this, PlayerActivity::class.java)
        i.putStringArrayListExtra(PlayerActivity.EXTRA_URIS, ArrayList(here.map { it.uri }))
        i.putStringArrayListExtra(PlayerActivity.EXTRA_TITLES, ArrayList(here.map { it.title }))
        i.putExtra(PlayerActivity.EXTRA_INDEX, 0)
        startActivity(i)
    }

    // ------------------------------------------------------------------ الإحصائيات

    private fun showStats() {
        browserMode = false
        screenName = "stats"
        val pair = scrollColumn()
        val col = pair.second
        val top = row()
        top.setPadding(0, 0, 0, dp(8))
        top.addView(smallButton(getString(R.string.common_back)) { render() })
        val title = txt(getString(R.string.stats_title), 22, T.TEXT, true, Gravity.LEFT)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        top.addView(title)
        col.addView(top)

        val all = History.load(this)
        if (all.isEmpty()) {
            val c = card()
            c.addView(muted(getString(R.string.stats_empty)))
            col.addView(c)
            setScreen(pair.first)
            return
        }
        val totalSize = all.sumOf { it.size }
        val vids = all.count { it.kind == "video" }
        val auds = all.count { it.kind == "audio" }
        val files = all.count { it.kind == "file" }
        val week = all.count { it.at > System.currentTimeMillis() - 7L * 24 * 3600 * 1000 }
        val c1 = card()
        c1.addView(row2(getString(R.string.stats_count), all.size.toString()))
        c1.addView(row2(getString(R.string.stats_size), sizeLabel(totalSize)))
        c1.addView(row2(getString(R.string.stats_kinds), "$vids / $auds / $files"))
        c1.addView(row2(getString(R.string.stats_week), week.toString()))
        col.addView(c1)

        val sites = all
            .groupBy { it.url.substringAfter("://").substringBefore("/").removePrefix("www.") }
            .entries.filter { it.key.isNotBlank() }
            .sortedByDescending { it.value.size }
            .take(5)
        if (sites.isNotEmpty()) {
            val c2 = card()
            c2.addView(h3(getString(R.string.stats_sites)))
            for (s in sites) {
                val bytes = s.value.sumOf { it.size }
                c2.addView(row2(s.key, "${s.value.size} • " + sizeLabel(bytes)))
            }
            col.addView(c2)
        }
        val biggest = all.maxByOrNull { it.size }
        if (biggest != null) {
            val c3 = card()
            c3.addView(h3(getString(R.string.stats_biggest)))
            val nm = txt(biggest.title, 13, T.TEXT, false)
            nm.maxLines = 2
            c3.addView(nm)
            c3.addView(muted(sizeLabel(biggest.size)))
            col.addView(c3)
        }
        setScreen(pair.first)
    }

    // ------------------------------------------------------------------ أي ملف

    private fun anyFileDialog() {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setPadding(dp(18), dp(16), dp(18), dp(8))
        c.addView(h3(getString(R.string.any_file_title)))
        val f = field(getString(R.string.any_file_hint))
        readClipboardLink()?.let { if (it.startsWith("http")) f.setText(it) }
        c.addView(f)
        val dlg = android.app.AlertDialog.Builder(this).setView(c).create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.setButton(android.app.AlertDialog.BUTTON_POSITIVE, getString(R.string.any_file_start)) { d, _ ->
            val u = f.text.toString().trim()
            if (!u.startsWith("http://") && !u.startsWith("https://")) {
                toast(getString(R.string.any_file_bad))
            } else {
                startAnyFile(u)
                d.dismiss()
            }
        }
        dlg.setButton(android.app.AlertDialog.BUTTON_NEGATIVE, getString(R.string.common_cancel)) { d, _ -> d.dismiss() }
        dlg.show()
    }

    private fun startAnyFile(url: String) {
        val name = url.substringAfterLast('/').substringBefore('?').ifEmpty { getString(R.string.common_file) }
        DownloadService.start(
            this,
            url,
            Engine.Pick("", DownloadService.FORMAT_DIRECT, false, false, "bin", 0),
            prefs.audioFormat,
            name,
            "",
            "",
            prefs.saveTo,
            prefs.maxConcurrent,
            "",
            "t" + System.currentTimeMillis(),
            "",
            prefs.wifiOnly
        )
        toast(getString(R.string.status_probing))
        render()
    }

    /** كارت بيعرض لينك الكليبورد أول ما التطبيق يتفتح، لو الإعداد مفعّل. */
    private fun clipboardOffer(col: LinearLayout) {
        if (!prefs.clipWatch) return
        val link0 = readClipboardLink() ?: return
        if (!link0.startsWith("http")) return
        if (link0 == prefs.lastClipOffer) return
        val c = card()
        c.addView(txt(getString(R.string.clip_offer), 13, T.TEXT, true))
        val u = muted(link0)
        u.maxLines = 1
        c.addView(u)
        val acts = row()
        acts.setPadding(0, dp(8), 0, 0)
        acts.addView(smallButton(getString(R.string.clip_offer_dl), true) {
            prefs.lastClipOffer = link0
            startAnyFile(link0)
        })
        acts.addView(gap())
        acts.addView(smallButton(getString(R.string.clip_offer_later)) {
            prefs.lastClipOffer = link0
            render()
        })
        c.addView(acts)
        col.addView(c)
    }

    /** زرار دايرة فيه أيقونة مرسومة، عشان الأزرار تبقى أيقونات مش كلام. */
    private fun iconButton(icon: Int, label: String, onClick: () -> Unit): View {
        val f = FrameLayout(this)
        f.background = roundBg(T.SURFACE2, 100, 1, T.LINE)
        f.isClickable = true
        f.contentDescription = label
        f.setOnClickListener { onClick() }
        val iv = ImageView(this)
        iv.setImageResource(icon)
        iv.setColorFilter(T.TEXT)
        f.addView(iv, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
        f.layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        return f
    }

    private fun gap(): View {
        val v = View(this)
        v.layoutParams = LinearLayout.LayoutParams(dp(6), dp(1))
        return v
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus", "ogg" -> "audio/ogg"
        "aac" -> "audio/aac"
        else -> "*/*"
    }

    /**
     * بيفتح الملف بنفس الطريقة اللي المشغل هيفتحه بيها، عشان الحكم يبقى حقيقي.
     * اللي مش مقدرين نتأكد منه (صلاحية مثلاً) بنسيبه للمشغل بدل ما نقول الملف راح.
     */
    private fun canOpen(uri: Uri, diag: MutableList<String>? = null, what: String = "فتح"): Boolean {
        return try {
            val fd = contentResolver.openAssetFileDescriptor(uri, "r")
            if (fd == null) {
                diag?.add(what + ": مفيش مقبض للملف")
                false
            } else {
                fd.close()
                diag?.add(what + ": تمام")
                true
            }
        } catch (e: java.io.FileNotFoundException) {
            diag?.add(what + ": FileNotFoundException")
            false
        } catch (t: Throwable) {
            diag?.add(what + ": " + t.javaClass.simpleName + " " + (t.message ?: ""))
            true
        }
    }

    private fun mediaPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= 33) {
        arrayOf("android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO")
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun hasMediaPermission(): Boolean =
        mediaPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun askMediaPermission(e: DlEntry) {
        pendingRetry = e
        try { requestPermissions(mediaPermissions(), 11) } catch (t: Throwable) { pendingRetry = null }
    }

    private fun appVersionText(): String = try {
        val pi = packageManager.getPackageInfo(packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else 0L
        (pi.versionName ?: "?") + " (" + code + ")"
    } catch (t: Throwable) {
        "?"
    }

    private fun galleryCollections(): List<Pair<Uri, String>> {
        val out = ArrayList<Pair<Uri, String>>()
        out.add(Pair(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "فيديو"))
        out.add(Pair(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "صوت"))
        if (Build.VERSION.SDK_INT >= 29) {
            out.add(Pair(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, "تنزيلات"))
            out.add(Pair(android.provider.MediaStore.Files.getContentUri("external"), "ملفات"))
        }
        return out
    }

    /** بيدوّر على الملف في المعرض بالاسم، وبالمجلد لو معانا. بيرجّع لينك مقروء. */
    private fun findByMediaStore(e: DlEntry, diag: MutableList<String>?, withPath: Boolean): Uri? {
        if (e.title.isEmpty()) return null
        val cols = arrayOf(android.provider.MediaStore.MediaColumns._ID)
        val nameSel = android.provider.MediaStore.MediaColumns.DISPLAY_NAME + "=?"
        val sel: String
        val args: Array<String>
        if (withPath && e.dir.isNotEmpty()) {
            sel = nameSel + " AND " + android.provider.MediaStore.MediaColumns.RELATIVE_PATH + "=?"
            args = arrayOf(e.title, e.dir.trimEnd('/') + "/")
        } else {
            sel = nameSel
            args = arrayOf(e.title)
        }
        val tag = if (withPath) " (اسم+مجلد)" else " (اسم)"
        for ((coll, label) in galleryCollections()) {
            try {
                var hit: Uri? = null
                contentResolver.query(coll, cols, sel, args, null)?.use { c ->
                    if (c.moveToFirst()) hit = android.content.ContentUris.withAppendedId(coll, c.getLong(0))
                }
                val h = hit
                if (h == null) {
                    diag?.add("المعرض " + label + tag + ": مفيش")
                } else if (canOpen(h, diag, "المعرض " + label + tag)) {
                    return h
                }
            } catch (t: Throwable) {
                diag?.add("المعرض " + label + tag + ": " + t.javaClass.simpleName + " " + (t.message ?: ""))
            }
        }
        return null
    }

    private fun findByPath(e: DlEntry, diag: MutableList<String>?): Uri? {
        if (e.dir.isEmpty() || e.title.isEmpty()) return null
        return try {
            @Suppress("DEPRECATION")
            val base = android.os.Environment.getExternalStoragePublicDirectory(e.dir.substringBefore("/"))
            val f = File(File(base, e.dir.substringAfter("/", "")), e.title)
            if (f.exists() && f.length() > 0L) {
                diag?.add("المسار: تمام " + f.absolutePath)
                Uri.fromFile(f)
            } else {
                diag?.add("المسار: مش موجود " + f.absolutePath)
                null
            }
        } catch (t: Throwable) {
            diag?.add("المسار: " + t.javaClass.simpleName)
            null
        }
    }

    /**
     * بيرجّع لينك شغال للملف، أو null لو الملف نفسه مش موجود.
     * الأول المعرض (اسم + مجلد) لأن ده اللي بيشتغل مع التخزين المحدود، وبعدين اللينك المحفوظ، وبعدين المسار القديم.
     */
    private fun resolveFileUri(e: DlEntry, diag: MutableList<String>? = null): Uri? {
        diag?.add("نسخة " + appVersionText())
        diag?.add("المحفوظ: " + e.uri.ifEmpty { "(فاضي)" })
        diag?.add("المجلد: " + e.dir.ifEmpty { "(فاضي)" })
        diag?.add("صلاحية المعرض: " + if (hasMediaPermission()) "تمام" else "مش ممنوحة")

        val storedIsContent = e.uri.startsWith("content://")
        // اللينك اللي التطبيق كتبه بيخص صف واحد بالظبط، فبنجرّبه الأول قبل أي بحث بالاسم
        if (storedIsContent) {
            val u = Uri.parse(e.uri)
            if (canOpen(u, diag, "اللينك المحفوظ")) {
                diag?.add("النتيجة: " + u)
                return u
            }
        }
        val byNamePath = findByMediaStore(e, diag, true)
        if (byNamePath != null) {
            History.setUri(this, e.at, e.title, byNamePath.toString())
            missingKeys.remove(entryKey(e))
            diag?.add("النتيجة: " + byNamePath)
            return byNamePath
        }
        if (e.uri.isNotEmpty() && !storedIsContent) {
            val u = Uri.parse(e.uri)
            if (canOpen(u, diag, "اللينك المحفوظ")) {
                diag?.add("النتيجة: " + u)
                return u
            }
        }
        val byName = findByMediaStore(e, diag, false)
        if (byName != null) {
            History.setUri(this, e.at, e.title, byName.toString())
            diag?.add("النتيجة: " + byName)
            return byName
        }
        val byPath = findByPath(e, diag)
        if (byPath != null) {
            History.setUri(this, e.at, e.title, byPath.toString())
            diag?.add("النتيجة: " + byPath)
            return byPath
        }
        diag?.add("النتيجة: مفيش ملف")
        missingKeys.add(entryKey(e))
        if (diag != null) {
            try { StartupLog.append(this, "ملف مش موجود: " + diag.joinToString(" | ")) } catch (t: Throwable) { }
        }
        return null
    }

    private fun playUri(u: Uri, e: DlEntry) {
        val i = Intent(this, PlayerActivity::class.java)
        i.putStringArrayListExtra(PlayerActivity.EXTRA_URIS, arrayListOf(u.toString()))
        i.putStringArrayListExtra(PlayerActivity.EXTRA_TITLES, arrayListOf(e.title))
        i.putExtra(PlayerActivity.EXTRA_INDEX, 0)
        startActivity(i)
    }

    /** الملف مش موجود: بنقول كده، وبنعرض التشخيص، وبنسيب القرار ليه. مفيش أي مسح تلقائي. */
    private fun showFileMissing(e: DlEntry, lines: List<String>) {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setPadding(dp(18), dp(16), dp(18), dp(10))
        c.addView(h3(getString(R.string.file_missing_title)))
        c.addView(body(getString(R.string.file_missing_msg)))
        c.addView(muted(e.title))
        val d = txt(lines.joinToString("\n"), 9, T.MUTED, false, Gravity.LEFT)
        d.setTextIsSelectable(true)
        d.setPadding(0, dp(8), 0, 0)
        c.addView(d)
        // المسح اختيار صغير تحت، مش زرار أساسي
        val rem = txt(getString(R.string.file_missing_remove_row), 12, T.MUTED, true, Gravity.LEFT)
        rem.setPadding(0, dp(14), 0, 0)
        rem.isClickable = true
        c.addView(rem)
        val dlg = android.app.AlertDialog.Builder(this).setView(c).create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        rem.setOnClickListener { dlg.dismiss(); confirmRemove(e) }
        dlg.setButton(android.app.AlertDialog.BUTTON_POSITIVE, getString(R.string.file_missing_retry)) { dd, _ ->
            dd.dismiss()
            val u = resolveFileUri(e)
            if (u == null) toast(getString(R.string.file_missing_still)) else playUri(u, e)
        }
        dlg.setButton(android.app.AlertDialog.BUTTON_NEGATIVE, getString(R.string.file_missing_phone_player)) { dd, _ ->
            dd.dismiss()
            openInPhonePlayer(e)
        }
        dlg.show()
        if (!hasMediaPermission()) askMediaPermission(e)
    }

    private fun openInPhonePlayer(e: DlEntry) {
        val u = resolveFileUri(e)
        if (u == null) {
            if (!hasMediaPermission()) { askMediaPermission(e); return }
            toast(getString(R.string.file_missing_still))
            return
        }
        try {
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(u, mimeOf(e.title))
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(i)
        } catch (t: Throwable) {
            toast(t.message ?: getString(R.string.err_unknown))
        }
    }

    private fun confirmRemove(e: DlEntry) {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setPadding(dp(18), dp(16), dp(18), dp(8))
        c.addView(h3(getString(R.string.remove_confirm_title)))
        c.addView(muted(e.title))
        val dlg = android.app.AlertDialog.Builder(this).setView(c).create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.setButton(android.app.AlertDialog.BUTTON_POSITIVE, getString(R.string.file_missing_remove)) { d, _ ->
            History.remove(this, e.at, e.title)
            missingKeys.remove(entryKey(e))
            toast(getString(R.string.history_removed_toast))
            fillHistory()
            d.dismiss()
        }
        dlg.setButton(android.app.AlertDialog.BUTTON_NEGATIVE, getString(R.string.common_cancel)) { d, _ ->
            d.dismiss()
        }
        dlg.show()
    }

    private fun openFile(e: DlEntry) {
        val lines = ArrayList<String>()
        val u = resolveFileUri(e, lines)
        if (u == null) { showFileMissing(e, lines); return }
        try {
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(u, mimeOf(e.title))
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (t: Throwable) {
            toast(t.message ?: getString(R.string.err_unknown))
        }
    }

    private fun shareFile(e: DlEntry) {
        val lines = ArrayList<String>()
        val u = resolveFileUri(e, lines)
        if (u == null) { showFileMissing(e, lines); return }
        try {
            val i = Intent(Intent.ACTION_SEND)
            i.type = mimeOf(e.title)
            i.putExtra(Intent.EXTRA_STREAM, u)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, getString(R.string.notif_share_chooser)))
        } catch (t: Throwable) {
            toast(t.message ?: getString(R.string.err_unknown))
        }
    }

    private fun openPlayer(e: DlEntry) {
        val lines = ArrayList<String>()
        val u = resolveFileUri(e, lines)
        if (u == null) { showFileMissing(e, lines); return }
        playUri(u, e)
    }

    private fun convert(e: DlEntry, mode: String) {
        if (mode == "video" && e.kind == "audio") {
            toast(getString(R.string.convert_need_video))
            return
        }
        val lines = ArrayList<String>()
        val u = resolveFileUri(e, lines)
        if (u == null) { showFileMissing(e, lines); return }
        try {
            ConvertService.start(this, u.toString(), mode, e.title)
            toast(getString(R.string.convert_started))
        } catch (t: Throwable) {
            toast(t.message ?: getString(R.string.err_unknown))
        }
    }

    // ------------------------------------------------------------------ الحافظة واللينك

    private fun readClipboardLink(): String? {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount == 0) return null
            val text = clip.getItemAt(0).coerceToText(this)?.toString() ?: return null
            Regex("https?://[^\\s]+").find(text)?.value
        } catch (e: Exception) {
            null
        }
    }

    /** بيقرا الحافظة وقت الضغط بس، ومش بيقراها في الخلفية. */
    private fun pickFromClipboard() {
        if (busy) return
        val url = readClipboardLink()
        if (url == null) {
            clipHint = getString(R.string.home_no_link)
            status = ""
            render()
            return
        }
        link = url
        clipHint = getString(R.string.home_link_taken, url)
        status = ""
        probe()
    }

    private fun manualLinkDialog() {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setPadding(dp(18), dp(16), dp(18), dp(8))
        c.addView(h3(getString(R.string.home_manual)))
        val f = field("https://...")
        f.setText(link)
        c.addView(f)
        val dlg = android.app.AlertDialog.Builder(this).setView(c).create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.setButton(android.app.AlertDialog.BUTTON_POSITIVE, getString(R.string.probe_download)) { d, _ ->
            val raw = f.text.toString().trim()
            val t = Regex("https?://[^\\s]+").find(raw)?.value
            if (t != null) {
                link = t
                clipHint = getString(R.string.home_link_taken, t)
                probe()
            } else if (raw.isEmpty()) {
                toast(getString(R.string.browser_type_link_first))
            } else {
                // مش لينك: بنفتح المتصفح وندوّر عليه بالكلام اللي كتبه
                toast(getString(R.string.browser_not_link_searching))
                showBrowser(raw)
            }
        }
        dlg.setButton(android.app.AlertDialog.BUTTON_NEGATIVE, getString(R.string.common_cancel)) { d, _ -> d.dismiss() }
        dlg.show()
    }

    private fun bottomSheet(title: String, options: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
        val dlg = android.app.Dialog(this)
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.setBackgroundColor(T.SURFACE)
        c.setPadding(dp(14), dp(14), dp(14), dp(18))
        c.addView(h3(title))
        for ((i, opt) in options.withIndex()) {
            if (i > 0) c.addView(dividerRow())
            c.addView(settingRow(if (opt.second) "✓" else "•", opt.first, "", {
                dlg.dismiss()
                onPick(i)
            }))
        }
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dlg.setContentView(c)
        dlg.window?.apply {
            setBackgroundDrawable(roundBg(T.SURFACE, 22))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    // ------------------------------------------------------------------ المتصفح

    private fun showBrowser(startUrl: String?) {
        screenName = "browser"
        browserMode = true
        val container = FrameLayout(this)
        container.setBackgroundColor(T.BG)
        container.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.layoutDirection = container.layoutDirection
        column.setBackgroundColor(T.BG)

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.layoutDirection = container.layoutDirection
        bar.setBackgroundColor(T.SURFACE)
        bar.setPadding(dp(8), dp(8), dp(8), dp(6))
        bar.gravity = Gravity.CENTER_VERTICAL

        val home = smallButton(getString(R.string.browser_home)) { showBrowserHome() }
        val back = smallButton(getString(R.string.browser_back)) { webView?.let { if (it.canGoBack()) it.goBack() } }
        val fwd = smallButton(getString(R.string.browser_forward)) { webView?.let { if (it.canGoForward()) it.goForward() } }
        val reload = smallButton(getString(R.string.browser_reload)) { webView?.reload() }
        backBtn = back
        fwdBtn = fwd
        bar.addView(home)
        bar.addView(back)
        bar.addView(fwd)
        bar.addView(reload)
        column.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val addrRow = LinearLayout(this)
        addrRow.orientation = LinearLayout.HORIZONTAL
        addrRow.layoutDirection = container.layoutDirection
        addrRow.setBackgroundColor(T.SURFACE)
        addrRow.setPadding(dp(8), 0, dp(8), dp(8))
        addrRow.gravity = Gravity.CENTER_VERTICAL

        val addr = field(getString(R.string.browser_paste_or_type))
        addr.textDirection = View.TEXT_DIRECTION_LTR
        addr.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
        addressField = addr
        val go = smallButton(getString(R.string.common_open), true) {
            openInput(addr.text.toString())
        }
        addrRow.addView(addr)
        addrRow.addView(go)
        column.addView(addrRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val host = txt("", 11, T.MUTED)
        host.setPadding(dp(12), 0, dp(12), dp(6))
        hostLine = host
        column.addView(host)

        val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        pb.isIndeterminate = true
        pb.visibility = View.GONE
        progressBar = pb
        column.addView(pb, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)))

        val holder = FrameLayout(this)
        val wv = WebView(this)
        val ws: WebSettings = wv.settings
        ws.javaScriptEnabled = true
        ws.domStorageEnabled = true
        ws.databaseEnabled = true
        ws.loadWithOverviewMode = true
        ws.useWideViewPort = true
        ws.setSupportZoom(true)
        ws.builtInZoomControls = true
        ws.displayZoomControls = false
        ws.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        ws.mediaPlaybackRequiresUserGesture = false
        ws.userAgentString = ws.userAgentString + " Hammelha/3.1"
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): android.webkit.WebResourceResponse? {
                val u = request?.url?.toString() ?: return null
                if (SafeWeb.blockedUrl(this@MainActivity, u)) {
                    return android.webkit.WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        java.io.ByteArrayInputStream(ByteArray(0))
                    )
                }
                if (prefs.adBlock && AdBlock.blocked(u)) {
                    return android.webkit.WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        java.io.ByteArrayInputStream(ByteArray(0))
                    )
                }
                return null
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                loadingState(true, null)
                if (url != null && SafeWeb.blockedUrl(this@MainActivity, url)) {
                    showBlocked(Uri.parse(url).host ?: "")
                    return
                }
                if (url != null) {
                    pageUrl = url
                    val q = searchQuery
                    if (q != null && url != googleSearch(q)) {
                        // خرج من صفحة النتايج: الشريط يرجع لعنوان الصفحة
                        searchQuery = null
                        addressField?.setText(url)
                    }
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url?.toString() ?: return false
                if (SafeWeb.blockedUrl(this@MainActivity, u)) {
                    showBlocked(Uri.parse(u).host ?: "")
                    return true
                }
                blockHit = false
                loadFailed = false
                val safe = SafeWeb.enforceSearch(u)
                if (safe != null) {
                    // محرك بحث بدون فلتر: بنعيد التحميل بالفلتر
                    view?.loadUrl(safe)
                    return true
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                loadingState(false, null)
                if (url != null && url != "about:blank") {
                    pageUrl = url
                    lastUrl = url
                    val ok = !blockHit && !loadFailed &&
                        (url.startsWith("http://") || url.startsWith("https://"))
                    if (ok) {
                        try {
                            val h = Uri.parse(url).host ?: ""
                            // المحجوب وفشل التحميل مش بيدخلوا السجل أصلاً
                            if (h.isNotEmpty() && !SafeWeb.blocked(this@MainActivity, h)) {
                                prefs.addRecentSite(h)
                            }
                        } catch (t: Throwable) { }
                    }
                }
                updateBrowserUi()
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request != null && request.isForMainFrame) {
                    loadFailed = true
                    loadingState(false, error?.description?.toString() ?: getString(R.string.browser_error_title))
                }
            }
        }
        holder.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        webView = wv

        val homeView = buildBrowserHome()
        homeOverlay = homeView
        holder.addView(homeView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val errView = buildErrorView()
        errView.visibility = View.GONE
        errorOverlay = errView
        holder.addView(errView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val blkView = buildBlockView()
        blkView.visibility = View.GONE
        blockOverlay = blkView
        holder.addView(blkView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        column.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        container.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val dl = TextView(this)
        dl.text = getString(R.string.browser_download_page)
        dl.textSize = 15f
        dl.typeface = T.bold(this)
        dl.gravity = Gravity.CENTER
        dl.maxLines = 1
        dl.setTextColor(if (T.isDark) T.BG else 0xFFFFFFFF.toInt())
        dl.background = roundBg(T.ACCENT, 26)
        dl.elevation = dp(6).toFloat()
        dl.setPadding(dp(26), dp(14), dp(26), dp(14))
        dl.isClickable = true
        dl.alpha = 0.5f
        dlButton = dl
        val dlp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        dlp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        dlp.bottomMargin = dp(26)
        container.addView(dl, dlp)
        dl.setOnClickListener {
            val u = webView?.url
            if (u.isNullOrEmpty() || u == "about:blank" || homeOverlay?.visibility == View.VISIBLE) {
                toast(getString(R.string.browser_open_video_first))
            } else {
                pageUrl = u
                lastUrl = u
                link = u
                val cookies = if (prefs.useCookies) CookieManager.getInstance().getCookie(u) ?: "" else ""
                val ua = webView?.settings?.userAgentString ?: ""
                leaveBrowser()
                probe(cookies, ua)
            }
        }

        container.setOnApplyWindowInsetsListener { _, insets ->
            val bottom = if (Build.VERSION.SDK_INT >= 30)
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            else @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            val lp = dlButton?.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                lp.bottomMargin = dp(26) + bottom
                dlButton?.layoutParams = lp
            }
            insets
        }

        setScreen(container)
        if (startUrl.isNullOrEmpty()) showBrowserHome() else openInput(startUrl)
    }

    private fun buildBrowserHome(): View {
        val pair = scrollColumn()
        val col = pair.second
        val c = card()
        c.addView(h3(getString(R.string.browser_home_title)))
        c.addView(body(getString(R.string.browser_home_body)))
        c.addView(bigButton(getString(R.string.brand_facebook)) { loadUrl("https://www.facebook.com") })
        c.addView(bigButton(getString(R.string.brand_instagram), false) { loadUrl("https://www.instagram.com") })
        val f = field(getString(R.string.browser_paste_hint))
        f.textDirection = View.TEXT_DIRECTION_LTR
        c.addView(f)
        c.addView(bigButton(getString(R.string.browser_open_link), false) {
            openInput(f.text.toString())
        })
        c.addView(muted(getString(R.string.browser_note)))
        col.addView(c)

        // تنظيف ذاتي: أي حاجة اتسجلت غلط في نسخة قديمة (موقع محجوب أو اسم مشفّر
        // من محاولة فاشلة) بتتشال أول ما الشاشة تفتح.
        for (h in prefs.recentSites()) {
            if (h.startsWith("xn--") || SafeWeb.blocked(this, h)) prefs.removeRecentSite(h)
        }
        val visited = prefs.recentSites()
        if (visited.isNotEmpty()) {
            val v = card()
            val head = row()
            head.gravity = Gravity.CENTER_VERTICAL
            val ttl = h3(getString(R.string.browser_visited))
            ttl.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            head.addView(ttl)
            head.addView(smallButton(getString(R.string.hist_clear)) { confirmClearVisited() })
            v.addView(head)
            for ((i, h) in visited.withIndex()) {
                if (i > 0) v.addView(dividerRow())
                val r = row()
                r.gravity = Gravity.CENTER_VERTICAL
                r.minimumHeight = dp(52)
                r.setPadding(dp(4), dp(4), dp(4), dp(4))
                val ic = txt("🌐", 15, T.ACCENT, false, Gravity.CENTER)
                ic.layoutParams = LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.WRAP_CONTENT)
                r.addView(ic)
                val lab = txt(h, 14, T.TEXT, false)
                lab.maxLines = 1
                lab.ellipsize = android.text.TextUtils.TruncateAt.END
                lab.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                lab.isClickable = true
                lab.setOnClickListener { loadUrl("https://" + h) }
                r.addView(lab)
                r.addView(smallButton(getString(R.string.hist_remove)) { confirmRemoveVisited(h) })
                v.addView(r)
            }
            col.addView(v)
        }
        return pair.first
    }

    private fun confirmClearVisited() {
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.hist_clear_title))
            .setMessage(getString(R.string.hist_clear_body))
            .setPositiveButton(getString(R.string.hist_clear_yes)) { _, _ ->
                prefs.clearRecentSites()
                refreshBrowserHome()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.show()
    }

    private fun confirmRemoveVisited(host: String) {
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.hist_remove_title))
            .setMessage(host)
            .setPositiveButton(getString(R.string.hist_remove)) { _, _ ->
                prefs.removeRecentSite(host)
                refreshBrowserHome()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.show()
    }

    /** بيعيد بناء صفحة البداية عشان السجل يبان بعد المسح من غير ما يخرج من المتصفح. */
    private fun refreshBrowserHome() {
        val old = homeOverlay
        val holder = old?.parent as? android.view.ViewGroup
        if (old == null || holder == null) {
            showBrowserHome()
            return
        }
        val idx = holder.indexOfChild(old)
        holder.removeView(old)
        val fresh = buildBrowserHome()
        homeOverlay = fresh
        holder.addView(fresh, idx, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        showBrowserHome()
    }

    private fun buildErrorView(): View {
        val wrap = FrameLayout(this)
        wrap.setBackgroundColor(T.BG)
        val c = card()
        c.addView(h3(getString(R.string.browser_error_title)))
        val t = txt("", 13, T.MUTED)
        errorText = t
        c.addView(t)
        c.addView(bigButton(getString(R.string.common_retry)) {
            loadUrl(if (pageUrl.isNotEmpty()) pageUrl else "https://www.facebook.com")
        })
        c.addView(bigButton(getString(R.string.browser_home), false) { showBrowserHome() })
        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.gravity = Gravity.CENTER
        lp.leftMargin = dp(16)
        lp.rightMargin = dp(16)
        wrap.addView(c, lp)
        return wrap
    }

    private fun buildBlockView(): View {
        val wrap = FrameLayout(this)
        wrap.setBackgroundColor(T.BG)
        val c = card()
        c.addView(h3(getString(R.string.block_site_title)))
        c.addView(body(getString(R.string.block_site_body)))
        c.addView(bigButton(getString(R.string.browser_back)) {
            blockOverlay?.visibility = View.GONE
            val wv = webView
            if (wv != null && wv.canGoBack()) wv.goBack() else showBrowserHome()
        })
        c.addView(bigButton(getString(R.string.browser_home), false) {
            blockOverlay?.visibility = View.GONE
            showBrowserHome()
        })
        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.gravity = Gravity.CENTER
        lp.leftMargin = dp(16)
        lp.rightMargin = dp(16)
        wrap.addView(c, lp)
        return wrap
    }

    private fun showBrowserHome() {
        homeOverlay?.visibility = View.VISIBLE
        errorOverlay?.visibility = View.GONE
        blockOverlay?.visibility = View.GONE
        progressBar?.visibility = View.GONE
        pageUrl = ""
        searchQuery = null
        blockHit = false
        loadFailed = false
        addressField?.setText("")
        hostLine?.text = ""
        updateBrowserUi()
    }

    private fun loadUrl(u: String) {
        val wv = webView ?: return
        blockHit = false
        loadFailed = false
        var url = u.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url
        searchQuery = null
        val host0 = try { Uri.parse(url).host ?: "" } catch (t: Throwable) { "" }
        if (SafeWeb.blocked(this, host0)) {
            addressField?.setText(url)
            showBlocked(host0)
            return
        }
        pageUrl = url
        homeOverlay?.visibility = View.GONE
        errorOverlay?.visibility = View.GONE
        addressField?.setText(url)
        wv.loadUrl(url)
        updateBrowserUi()
    }

    /**
     * بيفرّق اللينك من الكلام. لينك يعني: فيه سكيم، أو اسم نطاق لاتيني فيه نقطة
     * وآخره حروف. أي حاجة تانية (عربي، فيه مسافة، من غير نقطة) تبقى بحث.
     */
    private fun isAddress(t: String): Boolean {
        val s = t.trim()
        if (s.isEmpty()) return false
        if (s.startsWith("http://") || s.startsWith("https://")) return true
        if (s.any { it.isWhitespace() }) return false
        if (s.any { it.code > 127 }) return false
        if (!s.contains('.')) return false
        val host = s.substringBefore('/').substringBefore('?').substringBefore('#')
        if (host.isEmpty() || host.startsWith('.') || host.endsWith('.') || host.contains("..")) return false
        // عنوان IP بيتفتح زي ما هو
        val parts = host.split('.')
        if (parts.size == 4 && parts.all { it.isNotEmpty() && it.all { c -> c.isDigit() } }) return true
        val tld = host.substringAfterLast('.')
        return tld.length >= 2 && tld.all { it.isLetter() }
    }

    private fun googleSearch(q: String): String = SafeWeb.searchUrl(q)

    /** مدخل واحد للشريط وخانة صفحة البداية: لينك بيتفتح، وكلام بيتعمله بحث. */
    private fun openInput(raw: String) {
        val s = raw.trim()
        if (s.isEmpty()) {
            toast(getString(R.string.browser_type_link_first))
            return
        }
        if (isAddress(s)) {
            loadUrl(s)
        } else if (SafeWeb.badQuery(s)) {
            // الكلام نفسه مرفوض: مفيش أي طلب بيطلع
            blockedSearchDialog(s)
        } else {
            loadSearch(s)
        }
    }

    /** رسالة واضحة إن البحث اترفض، والكلام بيفضل في الشريط عشان يعدّله. */
    private fun blockedSearchDialog(q: String) {
        addressField?.setText(q)
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.block_search_title))
            .setMessage(getString(R.string.block_search_body))
            .setPositiveButton(getString(R.string.block_ok), null)
            .create()
        dlg.window?.setBackgroundDrawable(roundBg(T.SURFACE, 20))
        dlg.show()
    }

    /** صفحة الحجب: بتتغطى على المتصفح نفسه، والصفحة ما بتتحملش أصلاً. */
    private fun showBlocked(host: String) {
        blockHit = true
        try { webView?.stopLoading() } catch (t: Throwable) { }
        homeOverlay?.visibility = View.GONE
        errorOverlay?.visibility = View.GONE
        blockOverlay?.visibility = View.VISIBLE
        pageUrl = ""
        hostLine?.text = if (host.isNotEmpty()) getString(R.string.block_host_line, host)
        else getString(R.string.block_site_title)
        updateBrowserUi()
    }

    /** بحث في جوجل، والكلام الأصلي بيفضل في الشريط زي ما هو. */
    private fun loadSearch(q: String) {
        val wv = webView ?: return
        blockHit = false
        loadFailed = false
        val url = googleSearch(q)
        searchQuery = q
        pageUrl = url
        homeOverlay?.visibility = View.GONE
        errorOverlay?.visibility = View.GONE
        addressField?.setText(q)
        wv.loadUrl(url)
        updateBrowserUi()
    }

    private fun loadingState(loading: Boolean, error: String?) {
        progressBar?.visibility = if (loading) View.VISIBLE else View.GONE
        if (error != null) {
            errorText?.text = getString(R.string.browser_error_reason, error)
            errorOverlay?.visibility = View.VISIBLE
            homeOverlay?.visibility = View.GONE
        }
        if (!loading && error == null) errorOverlay?.visibility = View.GONE
        updateBrowserUi()
    }

    private fun updateBrowserUi() {
        val wv = webView ?: return
        val hasPage = pageUrl.isNotEmpty() && pageUrl != "about:blank" && homeOverlay?.visibility != View.VISIBLE
        backBtn?.alpha = if (wv.canGoBack()) 1f else 0.45f
        fwdBtn?.alpha = if (wv.canGoForward()) 1f else 0.45f
        dlButton?.alpha = if (hasPage) 1f else 0.45f
        if (hasPage) {
            val q = searchQuery
            if (q != null) {
                hostLine?.text = getString(R.string.browser_searching_for, q)
            } else {
                val host = try { Uri.parse(pageUrl).host ?: "" } catch (e: Exception) { "" }
                hostLine?.text = getString(R.string.browser_you_are_in, host)
            }
        }
    }

    private fun leaveBrowser() {
        browserMode = false
        try { webView?.destroy() } catch (t: Throwable) { }
        webView = null
        homeOverlay = null
        errorOverlay = null
        blockOverlay = null
        dlButton = null
    }

    override fun onBackPressed() {
        // والشاشة مقفولة، الرجوع مش بيعمل حاجة
        if (lockOverlay?.visibility == View.VISIBLE) return
        // المتصفح الأول: تاريخ الصفحات، وبعدين صفحة البداية، وبعدين الرئيسية
        if (browserMode) {
            val wv = webView
            if (homeOverlay?.visibility != View.VISIBLE && wv != null && wv.canGoBack()) {
                wv.goBack()
            } else if (homeOverlay?.visibility != View.VISIBLE && pageUrl.isNotEmpty()) {
                showBrowserHome()
            } else {
                leaveBrowser()
                render()
            }
            return
        }
        // أي شاشة جوه التطبيق ترجع للرئيسية، مش تخرج منه
        if (screenName != "home") {
            render()
            return
        }
        // شاشة نتيجة اللينك (البروب) بردو ترجع للرئيسية
        if (info != null) {
            resetProbe()
            render()
            return
        }
        // على الرئيسية: تأكيد بالدوسة التانية في خلال ثانيتين
        val now = System.currentTimeMillis()
        if (now - lastBackAt in 1..2000) {
            lastBackAt = 0L
            super.onBackPressed()
            return
        }
        lastBackAt = now
        toast(getString(R.string.back_again_exit))
    }

    // ------------------------------------------------------------------ الإعدادات

    private fun qualityLabelOf(): String = getString(
        when (prefs.defaultQuality) {
            "1080" -> R.string.quality_1080
            "720" -> R.string.quality_720
            "small" -> R.string.quality_small
            else -> R.string.quality_best
        }
    )

    private fun saveLabelOf(): String =
        getString(if (prefs.saveTo == "downloads") R.string.save_downloads else R.string.save_movies)

    private fun lockTimeoutLabel(): String = getString(
        when (prefs.lockTimeout) {
            30 -> R.string.lock_timeout_30
            60 -> R.string.lock_timeout_60
            300 -> R.string.lock_timeout_300
            else -> R.string.lock_timeout_0
        }
    )

    private fun showSettings() {
        browserMode = false
        screenName = "settings"
        val pair = scrollColumn()
        val col = pair.second

        val top = row()
        top.setPadding(0, 0, 0, dp(6))
        top.addView(smallButton(getString(R.string.common_back)) { render() })
        val title = txt(getString(R.string.settings_title), 22, T.TEXT, true, Gravity.LEFT)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        top.addView(title)
        col.addView(top)

        // المظهر واللغة
        col.addView(sectionHeader(getString(R.string.settings_look)))
        val look = card()
        look.addView(settingRow("🎨", getString(R.string.settings_theme), "", null))
        val chips = row()
        chips.setPadding(0, dp(2), 0, dp(6))
        val c1 = chip(getString(R.string.theme_light), prefs.theme == "light") {
            prefs.theme = "light"; T.apply(false); applySystemBars(); showSettings()
        }
        val c2 = chip(getString(R.string.theme_dark), prefs.theme == "dark") {
            prefs.theme = "dark"; T.apply(true); applySystemBars(); showSettings()
        }
        val c3 = chip(getString(R.string.theme_system), prefs.theme == "system") {
            prefs.theme = "system"; T.apply(resolveDark()); applySystemBars(); showSettings()
        }
        c1.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        c2.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        c3.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f)
        chips.addView(c1)
        chips.addView(c2)
        chips.addView(c3)
        look.addView(chips)
        look.addView(dividerRow())
        look.addView(settingRow("🌍", getString(R.string.settings_language), "", null))
        val langs = row()
        langs.setPadding(0, dp(2), 0, dp(6))
        val l1 = chip(getString(R.string.language_ar), prefs.language == Lang.AR) { switchLanguage(Lang.AR) }
        val l2 = chip(getString(R.string.language_en), prefs.language == Lang.EN) { switchLanguage(Lang.EN) }
        l1.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        l2.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        langs.addView(l1)
        langs.addView(l2)
        look.addView(langs)
        col.addView(look)

        // الحماية
        col.addView(sectionHeader(getString(R.string.settings_lock_section)))
        val sec = card()
        val hasDeviceLock = Lock.deviceSecure(this)
        sec.addView(switchRow("🔒", getString(R.string.lock_switch), prefs.lockEnabled && hasDeviceLock) { on ->
            if (on && !Lock.deviceSecure(this)) {
                toast(getString(R.string.lock_needs_device_lock))
                showSettings()
                return@switchRow
            }
            prefs.lockEnabled = on
            if (on) {
                Lock.markLocked()
                applyLockIfNeeded()
            } else {
                Lock.unlockedAt = System.currentTimeMillis()
                hideLock()
            }
        })
        sec.addView(muted(getString(R.string.lock_sub)))
        if (!hasDeviceLock) {
            val warn = txt(getString(R.string.lock_needs_device_lock), 12, T.WARN, false)
            warn.setPadding(dp(6), dp(6), dp(6), dp(6))
            sec.addView(warn)
        }
        sec.addView(dividerRow())
        sec.addView(settingRow("⏱", getString(R.string.lock_timeout), lockTimeoutLabel(), {
            bottomSheet(
                getString(R.string.lock_timeout),
                listOf(
                    getString(R.string.lock_timeout_0) to (prefs.lockTimeout == 0),
                    getString(R.string.lock_timeout_30) to (prefs.lockTimeout == 30),
                    getString(R.string.lock_timeout_60) to (prefs.lockTimeout == 60),
                    getString(R.string.lock_timeout_300) to (prefs.lockTimeout == 300)
                )
            ) { i ->
                prefs.lockTimeout = listOf(0, 30, 60, 300)[i]
                showSettings()
            }
        }))
        col.addView(sec)

        // المتصفح
        col.addView(sectionHeader(getString(R.string.settings_browser_section)))
        val brw = card()
        brw.addView(switchRow("🛡", getString(R.string.settings_adblock), prefs.adBlock) { on ->
            prefs.adBlock = on
            if (on) toast(getString(R.string.settings_adblock)) else toast(getString(R.string.settings_adblock))
        })
        brw.addView(muted(getString(R.string.settings_adblock_sub)))
        col.addView(brw)

        // التحميل
        col.addView(sectionHeader(getString(R.string.settings_download)))
        val dl = card()
        dl.addView(settingRow("🎞", getString(R.string.settings_quality), qualityLabelOf(), {
            bottomSheet(
                getString(R.string.settings_quality),
                listOf(
                    getString(R.string.quality_best) to (prefs.defaultQuality == "best"),
                    getString(R.string.quality_1080) to (prefs.defaultQuality == "1080"),
                    getString(R.string.quality_720) to (prefs.defaultQuality == "720"),
                    getString(R.string.quality_small) to (prefs.defaultQuality == "small")
                )
            ) { i ->
                prefs.defaultQuality = listOf("best", "1080", "720", "small")[i]
                showSettings()
            }
        }))
        dl.addView(dividerRow())
        dl.addView(settingRow("🎵", getString(R.string.settings_audio_format), prefs.audioFormat.uppercase(), {
            bottomSheet(
                getString(R.string.settings_audio_format),
                listOf("MP3" to (prefs.audioFormat == "mp3"), "M4A" to (prefs.audioFormat == "m4a"))
            ) { i ->
                prefs.audioFormat = if (i == 0) "mp3" else "m4a"
                showSettings()
            }
        }))
        dl.addView(dividerRow())
        dl.addView(settingRow("⇅", getString(R.string.settings_concurrent), "" + prefs.maxConcurrent, {
            bottomSheet(
                getString(R.string.settings_concurrent),
                listOf(
                    "1" to (prefs.maxConcurrent == 1),
                    "2" to (prefs.maxConcurrent == 2),
                    "3" to (prefs.maxConcurrent == 3)
                )
            ) { i ->
                prefs.maxConcurrent = i + 1
                showSettings()
            }
        }))
        col.addView(dl)

        // مكان الحفظ
        col.addView(sectionHeader(getString(R.string.settings_save)))
        val sv = card()
        sv.addView(settingRow("📁", getString(R.string.settings_save), saveLabelOf(), {
            bottomSheet(
                getString(R.string.settings_save),
                listOf(
                    getString(R.string.save_movies) to (prefs.saveTo == "movies"),
                    getString(R.string.save_downloads) to (prefs.saveTo == "downloads")
                )
            ) { i ->
                prefs.saveTo = if (i == 0) "movies" else "downloads"
                showSettings()
            }
        }))
        val path = muted(prefs.savePathText(this))
        path.setPadding(dp(6), dp(2), dp(6), dp(8))
        sv.addView(path)
        sv.addView(dividerRow())
        sv.addView(switchRow("🗂", getString(R.string.settings_folders), prefs.foldersPerSite) {
            prefs.foldersPerSite = it
        })
        sv.addView(muted(getString(R.string.settings_folders_sub)))
        col.addView(sv)

        // الشبكة
        col.addView(sectionHeader(getString(R.string.settings_network)))
        val net = card()
        net.addView(switchRow("📶", getString(R.string.settings_wifi), prefs.wifiOnly) {
            prefs.wifiOnly = it
        })
        net.addView(dividerRow())
        net.addView(switchRow("🍪", getString(R.string.settings_cookies), prefs.useCookies) {
            prefs.useCookies = it
        })
        col.addView(net)

        // الإشعارات
        col.addView(sectionHeader(getString(R.string.settings_notifs)))
        val nt = card()
        nt.addView(switchRow("🔔", getString(R.string.settings_notify_progress), prefs.notifyProgress) {
            prefs.notifyProgress = it
        })
        nt.addView(dividerRow())
        nt.addView(switchRow("✅", getString(R.string.settings_notify_done), prefs.notifyDone) {
            prefs.notifyDone = it
        })
        col.addView(nt)

        // المحرك
        col.addView(sectionHeader(getString(R.string.settings_engine)))
        val en = card()
        en.addView(settingRow("⚙️", getString(R.string.settings_engine_version), "yt-dlp " + engineVersion, null))
        en.addView(dividerRow())
        en.addView(settingRow("🔄", getString(R.string.settings_engine_update), "", { doUpdate() }))
        val last = muted(prefs.lastEngineUpdate.ifEmpty { getString(R.string.settings_engine_note) })
        last.setPadding(dp(6), dp(2), dp(6), dp(8))
        en.addView(last)
        col.addView(en)

        // التخزين
        col.addView(sectionHeader(getString(R.string.settings_storage)))
        val st = card()
        st.addView(settingRow("🧹", getString(R.string.settings_clean), "", {
            val dir = File(cacheDir, "dl")
            var n = 0
            dir.listFiles()?.forEach { if (it.deleteRecursively()) n++ }
            toast(getString(R.string.settings_cleaned, n))
        }))
        val note = muted(getString(R.string.settings_clean_note))
        note.setPadding(dp(6), dp(2), dp(6), dp(8))
        st.addView(note)
        col.addView(st)

        // عن التطبيق
        col.addView(sectionHeader(getString(R.string.settings_about)))
        val about = card()
        about.addView(settingRow("ℹ️", getString(R.string.app_name), getString(R.string.settings_version, VERSION), null))
        about.addView(dividerRow())
        about.addView(settingRow("📝", getString(R.string.settings_log), "", {
            Share.copy(this, getString(R.string.settings_log), StartupLog.read(this))
            toast(getString(R.string.settings_log_copied))
        }))
        col.addView(about)

        val perm = card()
        perm.addView(h3(getString(R.string.perm_title)))
        perm.addView(body(getString(R.string.perm_internet)))
        perm.addView(body(getString(R.string.perm_notif)))
        perm.addView(body(getString(R.string.perm_service)))
        perm.addView(body(getString(R.string.perm_storage)))
        col.addView(perm)

        setScreen(pair.first)
    }

    private fun switchLanguage(code: String) {
        if (prefs.language == code) return
        prefs.language = code
        Lang.set(this, code)
        // أسماء قنوات الإشعارات بتتغير مع اللغة، فبنمسحها عشان تتعمل من جديد
        try {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            for (id in listOf("download", "done", "convert", "watch")) nm.deleteNotificationChannel(id)
        } catch (t: Throwable) { }
        recreate()
    }

    private fun doUpdate() {
        status = getString(R.string.status_engine_updating)
        toast(getString(R.string.status_engine_updating))
        Thread {
            val r = Engine.update(this)
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            prefs.lastEngineUpdate = r + " — " + stamp
            post {
                engineVersion = Engine.versionName(this)
                toast(r)
                showSettings()
            }
        }.start()
    }

    // ------------------------------------------------------------------ الأخطاء

    private fun showCrash(t: Throwable) {
        val pair = scrollColumn()
        val col = pair.second
        col.addView(h2(getString(R.string.crash_title)))
        val c = card()
        c.addView(body(getString(R.string.crash_body)))
        col.addView(c)
        col.addView(bigButton(getString(R.string.common_retry)) { recreate() })
        setScreen(pair.first)
    }

    private fun installCrashHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try {
                StartupLog.append(this, "crash: " + e.javaClass.name + ": " + e.message)
                StartupLog.append(this, android.util.Log.getStackTraceString(e))
            } catch (x: Throwable) { }
            if (prev != null) prev.uncaughtException(thread, e)
        }
    }

    companion object {
        const val VERSION = "3.1"
    }
}
