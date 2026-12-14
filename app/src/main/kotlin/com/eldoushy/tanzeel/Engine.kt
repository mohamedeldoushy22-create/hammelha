package com.eldoushy.tanzeel

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoFormat
import com.yausername.youtubedl_android.mapper.VideoInfo
import java.io.File

/** التنزيل اتوقف مؤقتاً بأمر المستخدم، والملف الجزئي محفوظ. */
class PausedException : RuntimeException("paused")

/** التنزيل اتلغى بأمر المستخدم. */
class CancelledException : RuntimeException("cancelled")

/**
 * غلاف بسيط حوالين youtubedl-android (yt-dlp + Python + ffmpeg جوه التطبيق).
 * مفيش أي مستخرج مكتوب بإيدينا: المكتبة هي اللي بتتعامل مع المواقع.
 */
object Engine {

    @Volatile private var ready = false
    @Volatile var lastError: String = ""

    /** رقم العملية اللي شغالة دلوقتي، عشان نقدر نوقفها */
    @Volatile var currentJob: String = ""
    @Volatile private var cancelledJob: String = ""
    @Volatile private var pausedJob: String = ""

    fun cancel(jobId: String) {
        if (jobId.isEmpty()) return
        cancelledJob = jobId
        try { YoutubeDL.getInstance().destroyProcessById(jobId) } catch (t: Throwable) { }
    }

    /** بيوقف العملية ويسيب الملف الجزئي، عشان نكمّل بعدين. */
    fun pause(jobId: String) {
        if (jobId.isEmpty()) return
        pausedJob = jobId
        try { YoutubeDL.getInstance().destroyProcessById(jobId) } catch (t: Throwable) { }
    }

    fun init(ctx: Context): Boolean {
        if (ready) return true
        synchronized(this) {
            if (ready) return true
            return try {
                YoutubeDL.getInstance().init(ctx.applicationContext)
                try { FFmpeg.getInstance().init(ctx.applicationContext) } catch (e: Throwable) { }
                ready = true
                StartupLog.append(ctx, "engine ready: " + versionName(ctx))
                true
            } catch (t: Throwable) {
                lastError = (t.message ?: t.javaClass.simpleName)
                StartupLog.append(ctx, "engine init failed: " + lastError)
                false
            }
        }
    }

    fun versionName(ctx: Context): String =
        try { YoutubeDL.getInstance().versionName(ctx) ?: "?" } catch (e: Throwable) { "?" }

    fun probe(ctx: Context, url: String, cookies: String = "", userAgent: String = ""): VideoInfo {
        if (!init(ctx)) throw RuntimeException(ctx.getString(R.string.engine_not_ready, lastError))
        val req = YoutubeDLRequest(url)
        if (cookies.isNotEmpty()) req.addOption("--add-header", "Cookie: " + cookies)
        if (userAgent.isNotEmpty()) req.addOption("--user-agent", userAgent)
        req.addOption("--no-playlist")
        return YoutubeDL.getInstance().getInfo(req)
    }

    /** بيجيب كل الفيديوهات اللي في صفحة أو حساب: (id, لينك, عنوان). */
    fun listPage(ctx: Context, url: String, cookies: String = "", userAgent: String = ""): List<Triple<String, String, String>> {
        if (!init(ctx)) return emptyList()
        val req = YoutubeDLRequest(url)
        if (cookies.isNotEmpty()) req.addOption("--add-header", "Cookie: " + cookies)
        if (userAgent.isNotEmpty()) req.addOption("--user-agent", userAgent)
        req.addOption("--flat-playlist")
        req.addOption("--no-warnings")
        req.addOption("--ignore-errors")
        req.addOption("--print", "%(id)s\t%(webpage_url)s\t%(title).80s")
        return try {
            val r = YoutubeDL.getInstance().execute(req)
            val out = r.out ?: ""
            out.split("\n").mapNotNull { line ->
                val parts = line.split("\t")
                if (parts.size >= 2 && parts[0].isNotBlank() && parts[1].startsWith("http")) {
                    Triple(parts[0], parts[1], if (parts.size > 2) parts[2] else "")
                } else null
            }.distinctBy { it.first }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun update(ctx: Context): String {
        if (!init(ctx)) return ctx.getString(R.string.engine_cant_init, lastError)
        return try {
            val st = YoutubeDL.getInstance().updateYoutubeDL(ctx)
            if (st == YoutubeDL.UpdateStatus.DONE) ctx.getString(R.string.engine_updated, versionName(ctx))
            else ctx.getString(R.string.engine_already, versionName(ctx))
        } catch (t: Throwable) {
            ctx.getString(R.string.engine_update_failed, t.message ?: t.javaClass.simpleName)
        }
    }

    /** اختيار واحد في قائمة الجودات. */
    data class Pick(
        val label: String,
        val formatId: String,
        val needsAudio: Boolean,
        val audioOnly: Boolean,
        val ext: String,
        val size: Long,
        /** صوت أصلي زي ما نزل من الموقع، من غير أي تحويل */
        val originalAudio: Boolean = false,
        /** السطر الكبير في الصف */
        val main: String = "",
        /** السطر الصغير في الصف */
        val sub: String = "",
        /** لينك الميديا المباشر لو الموقع بيديه، للمعاينة قبل التنزيل */
        val url: String = "",
        /** الحجم تقريبي لأن الموقع مش مدّي حجم دقيق */
        val approx: Boolean = false,
        /** الكوديك مش مدعوم على كل التليفونات، زي AV1 و VP9 */
        val warn: Boolean = false
    )

    private fun shortCodec(c: String?): String {
        if (c == null || c == "none" || c.isEmpty()) return ""
        val l = c.lowercase()
        return when {
            l.startsWith("avc") || l.startsWith("h264") -> "H.264"
            l.startsWith("hev") || l.startsWith("h265") -> "H.265"
            l.startsWith("vp9") || l.startsWith("vp09") -> "VP9"
            l.startsWith("av01") || l.startsWith("av1") -> "AV1"
            l.startsWith("mp4a") || l.startsWith("aac") -> "AAC"
            l.startsWith("opus") -> "Opus"
            l.startsWith("mp3") -> "MP3"
            else -> c.take(8)
        }
    }

    /** ميجا: رقم صحيح تحت ١٠٠، وعشري واحد فوق كده، و«تقريبا» لو الحجم مش دقيق. */
    fun sizeLabel(ctx: Context, bytes: Long, approx: Boolean): String {
        if (bytes <= 0) return ""
        val mb = bytes / (1024.0 * 1024.0)
        val base = if (mb >= 100) ctx.getString(R.string.size_mb1, mb) else ctx.getString(R.string.size_mb, mb)
        return if (approx) base + " " + ctx.getString(R.string.size_approx) else base
    }

    /**
     * نفس الحجم، بس بكلام مفهوم لو الرقم مش معروف.
     * أي حاجة تحت ميجا بنعتبرها مش معروفة، لأن «0 ميجا» أسوأ من «مش معروف».
     */
    fun sizeOrDash(ctx: Context, bytes: Long, approx: Boolean): String {
        val s = sizeLabel(ctx, bytes, approx)
        return if (s.isEmpty()) ctx.getString(R.string.size_unknown) else s
    }

    /** حجم ومصدره: دقيق من الموقع، أو تقريبي منه، أو محسوب من معدل البت والمدة. */
    private class Sz(val bytes: Long, val approx: Boolean)

    private fun estimateBytes(tbrKbps: Int, durationSec: Int): Long {
        if (tbrKbps <= 0 || durationSec <= 0) return 0L
        return (tbrKbps.toLong() * 1000L / 8L) * durationSec.toLong()
    }

    private fun sizeOf(f: VideoFormat, duration: Int): Sz {
        if (f.fileSize > 0) return Sz(f.fileSize, false)
        if (f.fileSizeApproximate > 0) return Sz(f.fileSizeApproximate, true)
        val est = estimateBytes(f.tbr, duration)
        if (est > 0) return Sz(est, true)
        return Sz(0L, true)
    }

    private fun sizeRank(f: VideoFormat, duration: Int): Long = sizeOf(f, duration).bytes

    private fun heightOf(p: Pick): Int =
        Regex("(\\d+)p").find(p.main)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun isAvc(codec: String?): Boolean {
        val l = (codec ?: "").lowercase()
        return l.startsWith("avc") || l.startsWith("h264")
    }

    private fun isVp9(codec: String?): Boolean {
        val l = (codec ?: "").lowercase()
        return l.startsWith("vp9") || l.startsWith("vp09")
    }

    private fun isAv1(codec: String?): Boolean {
        val l = (codec ?: "").lowercase()
        return l.startsWith("av01") || l.startsWith("av1")
    }

    /** الأصغر أولاً: H.264 قبل VP9 قبل AV1، وده اللي بيشتغل على أي تليفون. */
    private fun compatRank(f: VideoFormat): Int = when {
        isAvc(f.vcodec) -> 0
        isVp9(f.vcodec) -> 1
        isAv1(f.vcodec) -> 2
        else -> 3
    }

    /** اسم مفهوم للجودة، والدقة جنبه. */
    private fun friendlyName(height: Int, maxHeight: Int): String {
        val n = when {
            maxHeight > 0 && height >= maxHeight -> "الأصلية"
            height >= 2160 -> "4K"
            height >= 1440 -> "2K"
            height >= 1080 -> "FHD"
            height >= 720 -> "HD"
            else -> "SD"
        }
        return n + " " + height + "p"
    }

    /** اسم الصف: الدقة، وبعدها وصف الموقع، وبعدها معرّف الصيغة. مفيش صف اسمه «فيديو» وبس. */
    private fun resLabelOf(ctx: Context, f: VideoFormat): String {
        if (f.height > 0) return f.height.toString() + "p"
        val note = (f.formatNote ?: "").trim()
        if (note.isNotEmpty() && !isGenericNote(ctx, note)) return note
        val id = (f.formatId ?: "").trim()
        return if (id.isNotEmpty()) id else ctx.getString(R.string.fmt_video)
    }

    private fun isGenericNote(ctx: Context, note: String): Boolean {
        val n = note.lowercase()
        return n == "video" || n == "audio" || n == "default" || n == "فيديو" ||
            note == ctx.getString(R.string.fmt_video)
    }

    /** صف واحد لكل دقة: H.264 أولاً، وبعده اللي فيه صوت، وبعده الأكبر حجماً. */
    fun videoPicks(ctx: Context, info: VideoInfo): List<Pick> {
        val formats = info.formats ?: ArrayList<VideoFormat>()
        val dur = info.duration
        val byHeight = LinkedHashMap<Int, MutableList<VideoFormat>>()
        val others = ArrayList<VideoFormat>()
        for (f in formats) {
            if (f.formatId == null) continue
            val v = f.vcodec ?: ""
            val a = f.acodec ?: ""
            if (v == "none" && a.isNotEmpty() && a != "none") continue
            if (v == "none" && f.height <= 0 && (f.formatNote ?: "").isEmpty()) continue
            if (f.height > 0) {
                var list = byHeight[f.height]
                if (list == null) { list = ArrayList(); byHeight[f.height] = list }
                list.add(f)
            } else {
                others.add(f)
            }
        }
        val maxHeight = byHeight.keys.maxOrNull() ?: 0
        val bestAudio = formats
            .filter { (it.vcodec ?: "none") == "none" && (it.acodec ?: "none") != "none" }
            .maxByOrNull { sizeRank(it, dur) }
        val audioSz = if (bestAudio != null) sizeOf(bestAudio, dur) else Sz(0L, true)

        fun pickBest(list: List<VideoFormat>): VideoFormat? {
            val withAudio = list.filter { (it.acodec ?: "none") != "none" }
            val pool = if (withAudio.isNotEmpty()) withAudio else list
            // التوافق قبل الحجم: صف H.264 بيشتغل على أي تليفون
            return pool.sortedWith(compareBy({ compatRank(it) }, { -sizeRank(it, dur) })).firstOrNull()
        }

        val out = ArrayList<Pick>()
        for ((h, list) in byHeight) {
            val best = pickBest(list) ?: continue
            out.add(videoPickOf(ctx, best, friendlyName(h, maxHeight), audioSz, dur))
        }
        for (f in others) {
            val note = (f.formatNote ?: "").trim()
            val label = if (note.isNotEmpty() && !isGenericNote(ctx, note)) note.uppercase() else resLabelOf(ctx, f)
            out.add(videoPickOf(ctx, f, label, audioSz, dur))
        }
        // من الأقل للأعلى، والصفوف اللي من غير دقة في الآخر
        return uniqueLabels(out.sortedBy { if (heightOf(it) <= 0) Int.MAX_VALUE else heightOf(it) })
    }

    /** لو صفين طلع لهم نفس الاسم، بنزود معرّف الصيغة عشان يبقوا مختلفين. */
    private fun uniqueLabels(list: List<Pick>): List<Pick> {
        val counts = HashMap<String, Int>()
        for (p in list) counts[p.main] = (counts[p.main] ?: 0) + 1
        return list.map { p ->
            if ((counts[p.main] ?: 0) > 1 && p.formatId.isNotEmpty()) {
                val m = p.main + " • " + p.formatId
                p.copy(label = m + " — " + p.sub, main = m)
            } else {
                p
            }
        }
    }

    private fun videoPickOf(ctx: Context, f: VideoFormat, res: String, audio: Sz, duration: Int): Pick {
        val hasAudio = (f.acodec ?: "none") != "none"
        val fps = if (f.fps > 0) " " + f.fps + "fps" else ""
        val main = res + fps
        val own = sizeOf(f, duration)
        // الفيديو من غير صوت بيتنزّل معاه أحسن صوت، فالحجم الكلي = الاتنين مع بعض
        val total = if (hasAudio) own.bytes else own.bytes + audio.bytes
        val approx = own.approx || (!hasAudio && (audio.bytes <= 0L || audio.approx))
        val parts = ArrayList<String>()
        parts.add(f.ext ?: "mp4")
        val codec = shortCodec(f.vcodec)
        if (codec.isNotEmpty()) parts.add(codec)
        val sub = parts.filter { it.isNotEmpty() }.joinToString(" • ")
        return Pick(
            main + " — " + sub, f.formatId ?: "", !hasAudio, false, f.ext ?: "mp4",
            total, main = main, sub = sub, url = f.url ?: "", approx = approx,
            warn = !isAvc(f.vcodec)
        )
    }

    /**
     * صفوف تاب الصوت: MP3 و M4A، والصوت الأصلي من غير تحويل لو الموقع بيديه.
     * كلهم بياخدوا أفضل مصدر صوت متاح.
     */
    fun audioChoices(ctx: Context, info: VideoInfo): List<Pick> {
        val formats = info.formats ?: ArrayList<VideoFormat>()
        val dur = info.duration
        var best: VideoFormat? = null
        var bestKbps = -1.0
        for (f in formats) {
            if (f.formatId == null) continue
            val v = f.vcodec ?: "none"
            val a = f.acodec ?: "none"
            if (v != "none" || a == "none") continue
            val abr = if (f.abr > 0) f.abr.toDouble() else 0.0
            val kbps = if (abr > 0) abr else f.tbr.toDouble()
            if (kbps > bestKbps) { bestKbps = kbps; best = f }
        }
        val srcId = best?.formatId ?: "bestaudio"
        val kbps = if (bestKbps > 0) bestKbps else 0.0
        val sz = if (best != null) sizeOf(best, dur) else Sz(0L, true)

        fun bits(extra: String): String {
            val p = ArrayList<String>()
            if (kbps > 0) p.add(String.format(java.util.Locale.US, "%.0f", kbps) + " kbps")
            if (extra.isNotEmpty()) p.add(extra)
            return p.joinToString(" • ")
        }

        val out = ArrayList<Pick>()
        // MP3 و M4A بيتحوّلوا، فالحجم بعد التحويل تقريبي دايماً
        out.add(Pick("MP3", srcId, false, true, "mp3", sz.bytes, main = "MP3", sub = bits(""), url = best?.url ?: "", approx = true))
        out.add(Pick("M4A", srcId, false, true, "m4a", sz.bytes, main = "M4A", sub = bits(""), url = best?.url ?: "", approx = true))
        if (best != null) {
            val ext = best.ext ?: "m4a"
            out.add(
                Pick(
                    ctx.getString(R.string.fmt_original_audio), srcId, false, true, ext, sz.bytes, originalAudio = true,
                    main = ctx.getString(R.string.fmt_original_audio),
                    sub = bits(ctx.getString(R.string.fmt_original_audio_sub, ext)),
                    url = best.url ?: "",
                    approx = sz.approx
                )
            )
        }
        return out
    }

    /** بينزّل الملف في المجلد المؤقت، وبيرجّع الملف اللي نزل. */
    fun download(
        ctx: Context,
        url: String,
        pick: Pick,
        audioFormat: String,
        outDir: File,
        cookies: String = "",
        userAgent: String = "",
        section: String = "",
        onProgress: (Float, Long, String) -> Unit
    ): File {
        if (!init(ctx)) throw RuntimeException(ctx.getString(R.string.engine_not_ready, lastError))
        outDir.mkdirs()

        val req = YoutubeDLRequest(url)
        if (pick.audioOnly && pick.originalAudio) {
            req.addOption("-f", pick.formatId)
        } else if (pick.audioOnly) {
            req.addOption("-f", "bestaudio/" + pick.formatId)
            req.addOption("--extract-audio")
            req.addOption("--audio-format", audioFormat)
            req.addOption("--audio-quality", "0")
        } else if (pick.needsAudio) {
            req.addOption("-f", pick.formatId + "+bestaudio/" + pick.formatId)
            req.addOption("--merge-output-format", pick.ext)
        } else {
            req.addOption("-f", pick.formatId)
        }
        req.addOption("--continue")
        req.addOption("--no-mtime")
        if (section.isNotEmpty()) {
            req.addOption("--download-sections", "*" + section)
            req.addOption("--force-keyframes-at-cuts")
        }
        req.addOption("--no-playlist")
        if (cookies.isNotEmpty()) req.addOption("--add-header", "Cookie: " + cookies)
        if (userAgent.isNotEmpty()) req.addOption("--user-agent", userAgent)
        req.addOption("-o", outDir.absolutePath + "/%(title).80s.%(ext)s")

        val jobId = "job" + System.currentTimeMillis()
        currentJob = jobId
        try {
            YoutubeDL.getInstance().execute(req, jobId) { progress, eta, line ->
                onProgress(progress, eta, line ?: "")
            }
        } catch (t: Throwable) {
            if (pausedJob == jobId) throw PausedException()
            if (cancelledJob == jobId) throw CancelledException()
            throw t
        } finally {
            if (currentJob == jobId) currentJob = ""
            if (cancelledJob == jobId) cancelledJob = ""
            if (pausedJob == jobId) pausedJob = ""
        }

        val files = outDir.listFiles()?.filter { it.isFile && it.length() > 0 } ?: emptyList()
        if (files.isEmpty()) throw RuntimeException(ctx.getString(R.string.engine_no_file))
        return files.maxByOrNull { it.lastModified() }!!
    }
}
