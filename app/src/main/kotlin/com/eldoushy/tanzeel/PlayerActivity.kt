package com.eldoushy.tanzeel

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.VideoView

/**
 * مشغّل جوه التطبيق: الفيديو في النص بعرضه ونسبته، تحته شريط التقدم، وتحته صف أيقونات واحد.
 * بيقفل بنفس قفل التطبيق، وفيه صورة في صورة بأزرار أيقونات.
 */
class PlayerActivity : Activity() {

    companion object {
        const val EXTRA_URIS = "uris"
        const val EXTRA_TITLES = "titles"
        const val EXTRA_INDEX = "index"
        private const val PIP_ASPECT_W = 16
        private const val PIP_ASPECT_H = 9
    }

    private lateinit var prefs: Prefs
    private lateinit var video: VideoView
    private lateinit var videoBox: FrameLayout
    private lateinit var seek: SeekBar
    private lateinit var tvPos: TextView
    private lateinit var tvDur: TextView
    private lateinit var tvTitle: TextView
    private lateinit var playBtn: FrameLayout
    private lateinit var playIcon: ImageView
    private lateinit var content: LinearLayout
    private lateinit var lockView: LinearLayout
    private lateinit var pipOverlay: LinearLayout
    private lateinit var pipPlay: ImageView
    private lateinit var pipBar: ProgressBar
    private val chrome: MutableList<View> = ArrayList()
    private lateinit var fallbackRow: LinearLayout
    private lateinit var fallbackText: TextView
    private var ticks = 0

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pipHide: Runnable? = null
    private var ticker: Runnable? = null

    private var uris: ArrayList<String> = ArrayList()
    private var titles: ArrayList<String> = ArrayList()
    private var index = 0
    private var speed = 1f
    private var unlocked = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        T.apply(darkTheme())

        uris = intent.getStringArrayListExtra(EXTRA_URIS) ?: ArrayList()
        titles = intent.getStringArrayListExtra(EXTRA_TITLES) ?: ArrayList()
        index = intent.getIntExtra(EXTRA_INDEX, 0)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        root.background = backdrop()
        setContentView(root)

        lockView = LinearLayout(this)
        lockView.orientation = LinearLayout.VERTICAL
        lockView.gravity = Gravity.CENTER
        lockView.layoutDirection = root.layoutDirection
        lockView.background = backdrop()
        val lockGlyph = ImageView(this)
        lockGlyph.setImageResource(R.drawable.ic_lock)
        lockGlyph.setColorFilter(T.ACCENT)
        lockView.addView(lockGlyph, LinearLayout.LayoutParams(dp(40), dp(40)))
        val l1 = txt(getString(R.string.player_lock_title), 18, T.TEXT, true, Gravity.CENTER)
        l1.setPadding(0, dp(14), 0, dp(4))
        lockView.addView(l1)
        lockView.addView(txt(getString(R.string.player_lock_body), 13, T.MUTED, false, Gravity.CENTER))
        val unlock = smallButton(getString(R.string.lock_unlock)) { askUnlock() }
        val ulp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        ulp.topMargin = dp(18)
        lockView.addView(unlock, ulp)
        root.addView(lockView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        content = buildPlayer()
        content.visibility = View.GONE
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        if (prefs.lockEnabled && Lock.deviceSecure(this) && Lock.shouldLock(this, prefs)) {
            lockView.visibility = View.VISIBLE
            askUnlock()
        } else {
            open()
        }
    }

    private fun darkTheme(): Boolean = when (prefs.theme) {
        "light" -> false
        "dark" -> true
        else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    /** خلفية متدرجة هادية بدل السواد الغامق. */
    private fun backdrop(): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(0xFF0C1A29.toInt(), 0xFF07101B.toInt())
    )

    private fun txt(s: String, size: Int, color: Int, bold: Boolean, align: Int): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size.toFloat()
        t.setTextColor(color)
        t.typeface = if (bold) T.bold(this) else T.regular(this)
        t.gravity = align or Gravity.CENTER_VERTICAL
        t.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        t.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        return t
    }

    private fun dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).toInt()

    /** زرار أيقونة: دايرة فيها رسم، من غير أي كلام. */
    private fun iconButton(icon: Int, label: String, size: Int, filled: Boolean, onClick: () -> Unit): FrameLayout {
        val f = FrameLayout(this)
        f.background = if (filled) roundBg(T.ACCENT, 100) else roundBg(T.SURFACE2, 100, 1, T.LINE)
        f.isClickable = true
        f.contentDescription = label
        f.setOnClickListener { onClick() }
        val iv = ImageView(this)
        iv.setImageResource(icon)
        iv.setColorFilter(if (filled) T.BG else T.TEXT)
        val inner = (size * 0.42f).toInt()
        f.addView(iv, FrameLayout.LayoutParams(dp(inner), dp(inner), Gravity.CENTER))
        f.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        f.tag = iv
        return f
    }

    private fun buildPlayer(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.layoutDirection = if (Lang.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        c.background = backdrop()

        // ١) عنوان الملف، سطر واحد
        tvTitle = txt(currentTitle(), 14, T.TEXT, true, Gravity.CENTER)
        tvTitle.maxLines = 1
        tvTitle.ellipsize = android.text.TextUtils.TruncateAt.END
        tvTitle.setPadding(dp(20), dp(14), dp(20), dp(6))
        c.addView(tvTitle)
        chrome.add(tvTitle)

        // ٢) الفيديو: بيملأ العرض بنسبته، في نص المساحة
        videoBox = FrameLayout(this)
        videoBox.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF10202F.toInt(), 0xFF0A1420.toInt())
        )
        video = VideoView(this)
        videoBox.addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        pipOverlay = buildPipOverlay()
        pipOverlay.visibility = View.GONE
        videoBox.addView(pipOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        videoBox.setOnClickListener { if (isInPip()) showPipControls() else togglePlay() }
        videoBox.setOnTouchListener { _, _ -> if (isInPip()) showPipControls(); false }
        val startH = resources.displayMetrics.widthPixels * 9 / 16
        videoBox.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, startH)
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
        body.layoutDirection = c.layoutDirection
        body.addView(videoBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, startH))
        c.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        video.setOnPreparedListener { mp ->
            try { mp.playbackParams = mp.playbackParams.setSpeed(speed) } catch (t: Throwable) { }
            seek.max = 1000
            fitVideo(mp.videoWidth, mp.videoHeight)
            if (!isInPip()) video.start()
            refreshPlayIcon()
            startTicker()
        }
        video.setOnErrorListener { _, what, extra ->
            showFallback(getString(R.string.player_failed, "$what/$extra"))
            true
        }
        video.setOnCompletionListener {
            if (index + 1 < uris.size) {
                index++
                tvTitle.text = currentTitle()
                play()
            } else {
                refreshPlayIcon()
            }
        }

        // ٣) شريط التقدم: الوقت الحالي، الشريط، المدة
        val prog = LinearLayout(this)
        prog.orientation = LinearLayout.HORIZONTAL
        prog.layoutDirection = c.layoutDirection
        prog.gravity = Gravity.CENTER_VERTICAL
        prog.setPadding(dp(16), dp(10), dp(16), dp(2))
        tvPos = txt("0:00", 11, T.MUTED, false, Gravity.CENTER)
        tvDur = txt("--:--", 11, T.MUTED, false, Gravity.CENTER)
        tvPos.minWidth = dp(40)
        tvDur.minWidth = dp(40)
        prog.addView(tvPos)
        seek = SeekBar(this)
        seek.max = 1000
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    val total = video.duration
                    if (total > 0) video.seekTo((total.toLong() * p / 1000).toInt())
                    tvPos.text = fmt(if (total > 0) (total.toLong() * p / 1000).toInt() else 0)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { }
            override fun onStopTrackingTouch(sb: SeekBar?) { }
        })
        prog.addView(seek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
            marginEnd = dp(8)
        })
        prog.addView(tvDur)
        val gapAbove = View(this)
        body.addView(gapAbove, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14)))
        body.addView(prog)
        chrome.add(prog)

        // ٤) صف واحد من الأيقونات: قفل، سرعة، رجوع ١٠، تشغيل، تقديم ١٠، صورة في صورة، إغلاق
        val ctl = LinearLayout(this)
        ctl.orientation = LinearLayout.HORIZONTAL
        ctl.layoutDirection = c.layoutDirection
        ctl.gravity = Gravity.CENTER_VERTICAL
        ctl.setPadding(dp(12), dp(18), dp(12), dp(26))

        ctl.addView(iconButton(R.drawable.ic_lock, getString(R.string.player_lock_btn), 38, false) { relock() })
        ctl.addView(spacer(4))
        val speedBtn = iconButton(R.drawable.ic_speed, getString(R.string.player_speed), 38, false) { speedSheet() }
        speedBtn.contentDescription = getString(R.string.player_speed)
        ctl.addView(speedBtn)
        ctl.addView(spacer(4))
        ctl.addView(iconButton(R.drawable.ic_back10, getString(R.string.player_back10), 42, false) { jump(-10) })

        val mid = LinearLayout.LayoutParams(dp(60), dp(60))
        mid.marginStart = dp(6)
        mid.marginEnd = dp(6)
        playBtn = iconButton(R.drawable.ic_play, getString(R.string.player_play_pause), 60, true) { togglePlay() }
        playIcon = playBtn.tag as ImageView
        ctl.addView(playBtn, mid)

        ctl.addView(iconButton(R.drawable.ic_fwd10, getString(R.string.player_fwd10), 42, false) { jump(10) })
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            ctl.addView(spacer(4))
            ctl.addView(iconButton(R.drawable.ic_pip, getString(R.string.player_pip), 38, false) { enterPip() })
        }
        ctl.addView(spacer(4))
        ctl.addView(iconButton(R.drawable.ic_close, getString(R.string.player_close), 38, false) { finish() })
        c.addView(ctl)
        chrome.add(ctl)

        // شبكة أمان: لو الملف مشتغلش، زرار يفتحه في مشغل الموبايل
        fallbackRow = LinearLayout(this)
        fallbackRow.orientation = LinearLayout.VERTICAL
        fallbackRow.layoutDirection = c.layoutDirection
        fallbackRow.gravity = Gravity.CENTER_HORIZONTAL
        fallbackRow.setPadding(dp(20), 0, dp(20), dp(18))
        fallbackRow.visibility = View.GONE
        fallbackText = txt("", 12, T.MUTED, false, Gravity.CENTER)
        fallbackText.setPadding(0, 0, 0, dp(8))
        fallbackRow.addView(fallbackText)
        fallbackRow.addView(smallButton(getString(R.string.player_open_external), true) { openExternal() })
        c.addView(fallbackRow)
        chrome.add(fallbackRow)
        return c
    }

    private fun spacer(w: Int): View {
        val v = View(this)
        v.layoutParams = LinearLayout.LayoutParams(dp(w), dp(1))
        return v
    }

    /** الفيديو بنسبة أبعاده الحقيقية، في نص المساحة، من غير تمدد. */
    private fun fitVideo(vw: Int, vh: Int) {
        if (vw <= 0 || vh <= 0) return
        val boxW = if (videoBox.width > 0) videoBox.width else resources.displayMetrics.widthPixels
        if (boxW <= 0) return
        val w = boxW
        val h = (w.toLong() * vh / vw).toInt().coerceAtLeast(dp(80))
        video.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        videoBox.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)
        video.requestLayout()
    }

    private fun isInPip(): Boolean = android.os.Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode

    private fun refreshPlayIcon() {
        try {
            val playing = video.isPlaying
            playIcon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            pipPlay.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        } catch (t: Throwable) { }
    }

    private fun togglePlay() {
        try {
            if (video.isPlaying) video.pause() else video.start()
        } catch (t: Throwable) { }
        refreshPlayIcon()
        if (isInPip()) showPipControls()
    }

    private fun jump(seconds: Int) {
        val total = video.duration
        if (total <= 0) return
        val target = (video.currentPosition + seconds * 1000).coerceIn(0, total)
        video.seekTo(target)
        updateTimes()
    }

    /** كل ما اللاعب يبقى عنده مدة، الشريط والمدة يتحدّثوا؛ وقبل كده بنعرض --:-- */
    private fun startTicker() {
        ticker?.let { handler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                updateTimes()
                handler.postDelayed(this, 500)
            }
        }
        ticker = r
        handler.post(r)
    }

    private fun updateTimes() {
        try {
            val total = video.duration
            // الموضع ما يعديش المدة أبداً، ولو المدة لسه مش معروفة بنعرض --:--
            val raw = video.currentPosition
            val pos = if (total > 0) raw.coerceIn(0, total) else raw
            tvPos.text = fmt(pos)
            tvDur.text = if (total > 0) fmt(total) else "--:--"
            if (total > 0) seek.progress = (pos * 1000L / total).toInt().coerceIn(0, 1000)
            if (isInPip()) pipBar.progress = if (total > 0) (pos * 100 / total).coerceIn(0, 100) else 0
            if (total <= 0) {
                ticks++
                if (ticks == 6 && fallbackRow.visibility != View.VISIBLE) {
                    showFallback(getString(R.string.player_no_media))
                }
            } else {
                ticks = 0
            }
        } catch (t: Throwable) { }
    }

    private fun fmt(ms: Int): String {
        if (ms <= 0) return "0:00"
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(java.util.Locale.US, "%d:%02d", m, s)
    }

    private fun speedSheet() {
        val opts = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val items = opts.map { v ->
            val t = if (v == 1f) getString(R.string.player_speed_normal) else v.toString().replace(".0", "") + "×"
            t to (v == speed)
        }
        sheetList(getString(R.string.player_speed), items) { i -> setSpeed(opts[i]) }
    }

    private fun setSpeed(v: Float) {
        speed = v
        try {
            val f = VideoView::class.java.getDeclaredField("mMediaPlayer")
            f.isAccessible = true
            val mp = f.get(video) as? android.media.MediaPlayer
            mp?.let { it.playbackParams = it.playbackParams.setSpeed(v) }
        } catch (t: Throwable) { }
    }

    /** أزرار نافذة الصورة في الصورة: أيقونات فوق شريط غامق خفيف. */
    private fun buildPipOverlay(): LinearLayout {
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.gravity = Gravity.CENTER
        wrap.layoutDirection = View.LAYOUT_DIRECTION_RTL
        // مسافة من حواف النافذة عشان شريط النظام فوق ما يغطّيش الأزرار
        wrap.setPadding(dp(8), dp(10), dp(8), dp(8))

        val buttons = LinearLayout(this)
        buttons.orientation = LinearLayout.HORIZONTAL
        buttons.gravity = Gravity.CENTER
        buttons.background = roundBg(0xB3000000.toInt(), 10)
        buttons.setPadding(dp(10), dp(6), dp(10), dp(6))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.gravity = Gravity.CENTER
        wrap.addView(buttons, lp)

        pipPlay = ImageView(this)
        pipPlay.setImageResource(R.drawable.ic_pause)
        pipPlay.setColorFilter(0xFFFFFFFF.toInt())
        pipPlay.isClickable = true
        pipPlay.setOnClickListener { togglePlay() }
        buttons.addView(pipPlay, LinearLayout.LayoutParams(dp(26), dp(26)))

        val gapv = View(this)
        buttons.addView(gapv, LinearLayout.LayoutParams(dp(14), dp(1)))

        val close = ImageView(this)
        close.setImageResource(R.drawable.ic_close)
        close.setColorFilter(0xFFFFFFFF.toInt())
        close.isClickable = true
        close.setOnClickListener { finish() }
        buttons.addView(close, LinearLayout.LayoutParams(dp(22), dp(22)))

        pipBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        pipBar.max = 100
        pipBar.progressTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
        pipBar.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x55FFFFFF)
        val blp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3))
        blp.gravity = Gravity.BOTTOM
        wrap.addView(pipBar, blp)

        wrap.setOnClickListener { showPipControls() }
        return wrap
    }

    /**
     * في نافذة الصورة في الصورة الأزرار بتفضل ظاهرة على طول: النظام بياخد أول لمسة
     * عشان يظهر شريطه، فالإخفاء التلقائي كان بيخلي الأزرار مش بتظهر خالص.
     */
    private fun showPipControls() {
        try {
            pipOverlay.bringToFront()
            pipOverlay.visibility = View.VISIBLE
            refreshPlayIcon()
        } catch (t: Throwable) { }
    }

    private fun enterPip() {
        if (android.os.Build.VERSION.SDK_INT < 26) return
        try {
            val b = PictureInPictureParams.Builder()
                .setAspectRatio(android.util.Rational(PIP_ASPECT_W, PIP_ASPECT_H))
                .build()
            enterPictureInPictureMode(b)
        } catch (t: Throwable) { }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        try {
            for (v in chrome) v.visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
            if (isInPictureInPictureMode) {
                if (!video.isPlaying) video.start()
                refreshPlayIcon()
                showPipControls()
                startTicker()
            } else {
                pipOverlay.visibility = View.GONE
            }
        } catch (t: Throwable) { }
    }

    private fun currentTitle(): String = if (index in titles.indices) titles[index] else getString(R.string.player_now)

    private fun play() {
        val u = uris.getOrNull(index) ?: run {
            showFallback(getString(R.string.player_no_media))
            return
        }
        tvDur.text = "--:--"
        tvPos.text = "0:00"
        seek.progress = 0
        ticks = 0
        // بنحدد المصدر بعد ما الشاشة تترسم، عشان سطح العرض يبقى موجود
        video.post {
            try {
                video.setVideoURI(Uri.parse(u))
                video.requestFocus()
                video.start()
            } catch (t: Throwable) {
                showFallback(t.message ?: getString(R.string.player_no_media))
            }
        }
    }

    private fun showFallback(msg: String) {
        try {
            fallbackText.text = msg
            fallbackRow.visibility = View.VISIBLE
        } catch (t: Throwable) { }
    }

    /** يفتح الملف في مشغل الموبايل لو مشغل التطبيق فشل. */
    private fun openExternal() {
        val u = uris.getOrNull(index) ?: return
        try {
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(Uri.parse(u), "video/*")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(Intent.createChooser(i, getString(R.string.player_open_external)))
        } catch (t: Throwable) {
            try {
                val i = Intent(Intent.ACTION_VIEW).setData(Uri.parse(u))
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
            } catch (t2: Throwable) {
                showFallback(t2.message ?: getString(R.string.err_unknown))
            }
        }
    }

    private fun relock() {
        if (!prefs.lockEnabled) {
            prefs.lockEnabled = true
        }
        Lock.markLocked()
        content.visibility = View.GONE
        lockView.visibility = View.VISIBLE
        try { video.pause() } catch (t: Throwable) { }
        askUnlock()
    }

    private fun askUnlock() {
        if (unlocked && lockView.visibility == View.VISIBLE) unlocked = false
        Lock.authenticate(this) { ok ->
            if (ok) open() else finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (Lock.onActivityResult(requestCode, resultCode)) {
            if (resultCode != RESULT_OK) finish()
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun open() {
        unlocked = true
        Lock.markUnlocked()
        lockView.visibility = View.GONE
        content.visibility = View.VISIBLE
        play()
    }

    override fun onPause() {
        super.onPause()
        // الدخول لنافذة الصورة في الصورة مش معناه إن الفيديو يقف
        if (!isInPip()) {
            try { video.pause() } catch (t: Throwable) { }
        }
        refreshPlayIcon()
    }

    override fun onDestroy() {
        super.onDestroy()
        ticker?.let { handler.removeCallbacks(it) }
        pipHide?.let { handler.removeCallbacks(it) }
    }
}
