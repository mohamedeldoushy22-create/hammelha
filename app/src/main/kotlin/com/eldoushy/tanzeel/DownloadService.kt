package com.eldoushy.tanzeel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * خدمة التنزيل: بتشغّل المحرك، وبتلتزم بإعدادات المستخدم
 * (عدد التحميلات في نفس الوقت، إشعار التقدم، إشعار الانتهاء).
 */
class DownloadService : Service() {

    companion object {
        const val CH_DL = "download"
        const val CH_DONE = "done"
        const val NOTIF_ID = 41

        const val EXTRA_URL = "url"
        const val EXTRA_FORMAT = "format"
        const val EXTRA_NEEDS_AUDIO = "needsAudio"
        const val EXTRA_AUDIO_ONLY = "audioOnly"
        const val EXTRA_EXT = "ext"
        const val EXTRA_AUDIO_FORMAT = "audioFormat"
        const val EXTRA_TITLE = "title"
        const val EXTRA_COOKIES = "cookies"
        const val EXTRA_UA = "ua"
        const val EXTRA_SAVE_TO = "saveTo"
        const val EXTRA_QUALITY = "quality"
        const val EXTRA_TASK_ID = "taskId"
        const val EXTRA_SECTION = "section"
        const val EXTRA_WIFI_ONLY = "wifiOnly"

        const val ACTION_PAUSE = "com.eldoushy.tanzeel.PAUSE"
        const val ACTION_RESUME = "com.eldoushy.tanzeel.RESUME"
        const val ACTION_CANCEL = "com.eldoushy.tanzeel.CANCEL"
        const val ACTION_SCHEDULED = "com.eldoushy.tanzeel.SCHEDULED"
        const val ACTION_RETRY_FULL = "com.eldoushy.tanzeel.RETRY_FULL"

        /** صيغة خاصة معناها: نزّل اللينك زي ما هو بأي امتداد، من غير محرك الفيديو. */
        const val FORMAT_DIRECT = "direct"
        const val EXTRA_SIZE = "sizeBytes"
        const val EXTRA_APPROX = "sizeApprox"
        const val PAUSED_NOTIF = NOTIF_ID + 3

        private val queue = ArrayDeque<Intent>()
        private val running = AtomicInteger(0)

        @Volatile var progressListener: ((Float, Long, String) -> Unit)? = null
        @Volatile var doneListener: ((String, Boolean) -> Unit)? = null

        /** التحميل اللي شغال دلوقتي، عشان الرئيسية تعرضه */
        data class Active(val title: String, val percent: Float, val speed: String, val eta: String, val total: String = "")

        @Volatile var active: Active? = null
        @Volatile var activeTaskId: String = ""
        @Volatile var waiting: Int = 0
        @Volatile var stateListener: (() -> Unit)? = null

        /** عنصر في قايمة الانتظار، للعرض في الشاشة بس. */
        data class QueueItem(val id: String, val title: String, val running: Boolean, val section: String)

        /** اللي شغال دلوقتي وبعده اللي في الانتظار، بالترتيب. */
        fun snapshot(): List<QueueItem> {
            val out = ArrayList<QueueItem>()
            val act = active
            if (act != null && activeTaskId.isNotEmpty()) {
                out.add(QueueItem(activeTaskId, act.title, true, ""))
            }
            synchronized(queue) {
                for (i in queue) {
                    out.add(
                        QueueItem(
                            i.getStringExtra(EXTRA_TASK_ID) ?: "",
                            i.getStringExtra(EXTRA_TITLE) ?: "",
                            false,
                            i.getStringExtra(EXTRA_SECTION) ?: ""
                        )
                    )
                }
            }
            return out
        }

        /** ترتيب مهمة في الانتظار: لفوق أو لتحت. */
        fun moveQueued(id: String, up: Boolean): Boolean {
            synchronized(queue) {
                val list = ArrayList(queue)
                val at = list.indexOfFirst { it.getStringExtra(EXTRA_TASK_ID) == id }
                if (at < 0) return false
                val to = if (up) at - 1 else at + 1
                if (to < 0 || to >= list.size) return false
                val item = list.removeAt(at)
                list.add(to, item)
                queue.clear()
                queue.addAll(list)
            }
            stateListener?.invoke()
            return true
        }

        /** إلغاء مهمة لسه في الانتظار، قبل ما تبدأ. */
        fun cancelQueued(id: String): Boolean {
            var ok = false
            synchronized(queue) {
                val it = queue.iterator()
                while (it.hasNext()) {
                    if (it.next().getStringExtra(EXTRA_TASK_ID) == id) { it.remove(); ok = true; break }
                }
            }
            if (ok) {
                waiting = synchronized(queue) { queue.size }
                stateListener?.invoke()
            }
            return ok
        }

        /** بيلغي التحميل الشغال دلوقتي ويمسح الجزئي */
        fun stopCurrent() {
            val job = Engine.currentJob
            if (job.isNotEmpty()) Engine.cancel(job)
        }

        /** بيوقف التحميل الشغال مؤقتاً ويسيب الجزئي عشان نكمّل */
        fun pauseCurrent() {
            val job = Engine.currentJob
            if (job.isNotEmpty()) Engine.pause(job)
        }

        /** بيكمّل تنزيل موقوف من النقطة اللي وقف عندها */
        fun resume(ctx: Context, id: String) {
            val t = Tasks.find(ctx, id) ?: return
            val i = Intent(ctx, DownloadService::class.java)
            i.putExtra(EXTRA_TASK_ID, t.id)
            i.putExtra(EXTRA_URL, t.url)
            i.putExtra(EXTRA_FORMAT, t.formatId)
            i.putExtra(EXTRA_NEEDS_AUDIO, t.needsAudio)
            i.putExtra(EXTRA_AUDIO_ONLY, t.audioOnly)
            i.putExtra(EXTRA_EXT, t.ext)
            i.putExtra(EXTRA_AUDIO_FORMAT, t.audioFormat)
            i.putExtra(EXTRA_TITLE, t.title)
            i.putExtra(EXTRA_COOKIES, t.cookies)
            i.putExtra(EXTRA_UA, t.ua)
            i.putExtra(EXTRA_SAVE_TO, t.saveTo)
            i.putExtra(EXTRA_QUALITY, t.quality)
            i.putExtra(EXTRA_SECTION, t.section)
            i.putExtra(EXTRA_WIFI_ONLY, t.wifiOnly)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        /** بيمسح تنزيل موقوف وملفه الجزئي */
        fun dropTask(ctx: Context, id: String) {
            Tasks.remove(ctx, id)
            Tasks.deletePartial(ctx, id)
            try {
                ctx.getSystemService(NotificationManager::class.java).cancel(PAUSED_NOTIF)
            } catch (t: Throwable) { }
        }

        private fun speedOf(line: String): String {
            val m = Regex("at\\s+([0-9.]+\\s?[KMG]i?B/s)").find(line)
            return m?.groupValues?.get(1)?.replace("iB", "B") ?: ""
        }

        private fun etaOf(line: String, etaSec: Long, unit: String): String {
            val m = Regex("ETA\\s+([0-9:]+)").find(line)
            if (m != null) return m.groupValues[1]
            if (etaSec <= 0) return ""
            return if (etaSec >= 60) (etaSec / 60).toString() + ":" + String.format(java.util.Locale.US, "%02d", etaSec % 60)
            else etaSec.toString() + " " + unit
        }

        fun start(
            ctx: Context,
            url: String,
            pick: Engine.Pick,
            audioFormat: String,
            title: String,
            cookies: String = "",
            ua: String = "",
            saveTo: String = "movies",
            maxConcurrent: Int = 1,
            quality: String = "",
            taskId: String = "t" + System.currentTimeMillis(),
            section: String = "",
            wifiOnly: Boolean = false
        ) {
            val i = Intent(ctx, DownloadService::class.java)
            i.putExtra(EXTRA_TASK_ID, taskId)
            i.putExtra(EXTRA_URL, url)
            i.putExtra(EXTRA_FORMAT, pick.formatId)
            i.putExtra(EXTRA_NEEDS_AUDIO, pick.needsAudio)
            i.putExtra(EXTRA_AUDIO_ONLY, pick.audioOnly)
            i.putExtra(EXTRA_EXT, pick.ext)
            i.putExtra(EXTRA_AUDIO_FORMAT, audioFormat)
            i.putExtra(EXTRA_TITLE, title)
            i.putExtra(EXTRA_COOKIES, cookies)
            i.putExtra(EXTRA_UA, ua)
            i.putExtra(EXTRA_SAVE_TO, saveTo)
            i.putExtra(EXTRA_QUALITY, quality)
            i.putExtra(EXTRA_SECTION, section)
            i.putExtra(EXTRA_WIFI_ONLY, wifiOnly)
            i.putExtra(EXTRA_SIZE, pick.size)
            i.putExtra(EXTRA_APPROX, pick.approx)
            i.putExtra("maxConcurrent", maxConcurrent)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }

    private lateinit var prefs: Prefs

    /** بيتقفل لما المستخدم يلغي تنزيل مباشر شغال. */
    @Volatile
    private var directAbort = false

    /** الحجم الكلي للمهمة الشغالة زي ما ظهر في اختيار الجودة. */
    private var activeTotal = ""

    /** نص من الموارد بلغة المستخدم، عشان الإشعارات تتكلم بنفس لغة الواجهة. */
    private fun s(id: Int, vararg args: Any): String = Lang.ctx(this).getString(id, *args)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val req = intent
        if (req != null && req.action != null) {
            val id = req.getStringExtra(EXTRA_TASK_ID) ?: ""
            when (req.action) {
                ACTION_PAUSE -> {
                    pauseCurrent()
                    return START_NOT_STICKY
                }
                ACTION_RESUME -> {
                    if (id.isNotEmpty()) {
                        startForeground(NOTIF_ID, progressNotification(0f, s(R.string.notif_resume), true))
                        val t = Tasks.find(this, id)
                        if (t != null) {
                            val i = Intent(this, DownloadService::class.java)
                            i.putExtra(EXTRA_TASK_ID, t.id)
                            i.putExtra(EXTRA_URL, t.url)
                            i.putExtra(EXTRA_FORMAT, t.formatId)
                            i.putExtra(EXTRA_NEEDS_AUDIO, t.needsAudio)
                            i.putExtra(EXTRA_AUDIO_ONLY, t.audioOnly)
                            i.putExtra(EXTRA_EXT, t.ext)
                            i.putExtra(EXTRA_AUDIO_FORMAT, t.audioFormat)
                            i.putExtra(EXTRA_TITLE, t.title)
                            i.putExtra(EXTRA_COOKIES, t.cookies)
                            i.putExtra(EXTRA_UA, t.ua)
                            i.putExtra(EXTRA_SAVE_TO, t.saveTo)
                            i.putExtra(EXTRA_QUALITY, t.quality)
                            Tasks.remove(this, id)
                            try { getSystemService(NotificationManager::class.java).cancel(PAUSED_NOTIF) } catch (t2: Throwable) { }
                            synchronized(queue) { queue.addLast(i) }
                            pump()
                        }
                    }
                    return START_NOT_STICKY
                }
                ACTION_RETRY_FULL -> {
                    // نفس التنزيل بس من غير قص: لل مواقع اللي مش بتدعم المقاطع
                    val full = Intent(this, DownloadService::class.java)
                    full.putExtras(req)
                    full.removeExtra(EXTRA_SECTION)
                    full.putExtra(EXTRA_TASK_ID, "t" + System.currentTimeMillis())
                    startForeground(NOTIF_ID, progressNotification(0f, s(R.string.notif_waiting), true))
                    synchronized(queue) { queue.addLast(full) }
                    pump()
                    return START_NOT_STICKY
                }
                ACTION_CANCEL -> {
                    directAbort = true
                    if (id.isNotEmpty()) dropTask(this, id)
                    return START_NOT_STICKY
                }
                ACTION_SCHEDULED -> {
                    if (id.isNotEmpty()) Tasks.remove(this, id)
                    val wifiOnly = req.getBooleanExtra(EXTRA_WIFI_ONLY, false)
                    if (wifiOnly && !isOnWifi()) {
                        val again = Intent(this, DownloadService::class.java).setAction(ACTION_SCHEDULED)
                        again.putExtras(req)
                        again.putExtra(EXTRA_TASK_ID, id)
                        again.putExtra(EXTRA_WIFI_ONLY, true)
                        Schedule.setAt(this, System.currentTimeMillis() + 15 * 60 * 1000L, again)
                        Tasks.add(
                            this,
                            TaskRec(
                                id = id,
                                url = req.getStringExtra(EXTRA_URL) ?: "",
                                title = req.getStringExtra(EXTRA_TITLE) ?: s(R.string.notif_app),
                                quality = req.getStringExtra(EXTRA_QUALITY) ?: "",
                                formatId = req.getStringExtra(EXTRA_FORMAT) ?: "best",
                                needsAudio = req.getBooleanExtra(EXTRA_NEEDS_AUDIO, false),
                                audioOnly = req.getBooleanExtra(EXTRA_AUDIO_ONLY, false),
                                ext = req.getStringExtra(EXTRA_EXT) ?: "mp4",
                                audioFormat = req.getStringExtra(EXTRA_AUDIO_FORMAT) ?: "mp3",
                                saveTo = req.getStringExtra(EXTRA_SAVE_TO) ?: prefs.saveTo,
                                cookies = req.getStringExtra(EXTRA_COOKIES) ?: "",
                                ua = req.getStringExtra(EXTRA_UA) ?: "",
                                state = "scheduled",
                                createdAt = System.currentTimeMillis(),
                                fireAt = System.currentTimeMillis() + 15 * 60 * 1000L,
                                wifiOnly = true,
                                section = req.getStringExtra(EXTRA_SECTION) ?: ""
                            )
                        )
                        stateListener?.invoke()
                        return START_NOT_STICKY
                    }
                }
            }
        }
        if (req == null || req.getStringExtra(EXTRA_URL).isNullOrEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        // لازم نستدعي startForeground فوراً، حتى لو الطلب مستني دوره
        startForeground(NOTIF_ID, progressNotification(0f, s(R.string.notif_waiting), true))
        synchronized(queue) { queue.addLast(req) }
        pump()
        return START_NOT_STICKY
    }

    private fun pump() {
        val max = maxOf(1, prefs.maxConcurrent)
        while (true) {
            var next: Intent? = null
            synchronized(queue) {
                if (running.get() < max && queue.isNotEmpty()) next = queue.removeFirst()
            }
            val job = next ?: return
            launch(job)
        }
    }

    private fun launch(intent: Intent) {
        running.incrementAndGet()
        val url = intent.getStringExtra(EXTRA_URL) ?: ""
        val formatId = intent.getStringExtra(EXTRA_FORMAT) ?: "best"
        val direct = formatId == FORMAT_DIRECT
        val needsAudio = intent.getBooleanExtra(EXTRA_NEEDS_AUDIO, false)
        val audioOnly = intent.getBooleanExtra(EXTRA_AUDIO_ONLY, false)
        val ext = intent.getStringExtra(EXTRA_EXT) ?: "mp4"
        val audioFormat = intent.getStringExtra(EXTRA_AUDIO_FORMAT) ?: "mp3"
        val cookies = intent.getStringExtra(EXTRA_COOKIES) ?: ""
        val ua = intent.getStringExtra(EXTRA_UA) ?: ""
        val saveTo = intent.getStringExtra(EXTRA_SAVE_TO) ?: prefs.saveTo
        val quality = intent.getStringExtra(EXTRA_QUALITY) ?: ""
        val section = intent.getStringExtra(EXTRA_SECTION) ?: ""
        val title = intent.getStringExtra(EXTRA_TITLE) ?: s(R.string.notif_app)
        val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: ("t" + System.currentTimeMillis())
        activeTaskId = taskId
        val sizeBytes = intent.getLongExtra(EXTRA_SIZE, 0L)
        activeTotal = if (sizeBytes > 0) Engine.sizeLabel(this, sizeBytes, intent.getBooleanExtra(EXTRA_APPROX, false)) else ""
        active = Active(title, 0f, "", "", activeTotal)
        waiting = synchronized(queue) { queue.size }
        stateListener?.invoke()

        val pick = Engine.Pick("", formatId, needsAudio, audioOnly, ext, 0)
        Thread {
            var ok = false
            var paused = false
            var savedName = ""
            try {
                if (!Engine.init(this)) throw RuntimeException(s(R.string.engine_not_ready, Engine.lastError))
                val outDir = Tasks.dirOf(this, taskId)
                val file: File
                if (direct) {
                    directAbort = false
                    file = directDownload(url, outDir) { progress, eta ->
                        active = Active(title, progress, "", etaOf("", eta, s(R.string.eta_seconds)), activeTotal)
                        stateListener?.invoke()
                        if (prefs.notifyProgress) {
                            notifyProgress(progress, s(R.string.notif_downloading, String.format(java.util.Locale.US, "%.0f", progress)))
                        }
                        progressListener?.invoke(progress, eta, "")
                    }
                } else {
                    file = Engine.download(this, url, pick, audioFormat, outDir, cookies, ua, section) { progress, eta, line ->
                    active = Active(title, progress, speedOf(line ?: ""), etaOf(line ?: "", eta, s(R.string.eta_seconds)), activeTotal)
                    stateListener?.invoke()
                    val etaText = if (eta > 0) " " + s(R.string.notif_remaining, eta.toString()) else ""
                    if (prefs.notifyProgress) {
                        notifyProgress(progress, s(R.string.notif_downloading, String.format(java.util.Locale.US, "%.0f", progress)) + etaText)
                    }
                    progressListener?.invoke(progress, eta, line)
                    }
                }
                savedName = file.name
                val isAudio = !direct && (audioOnly || file.extension.lowercase() in listOf("mp3", "m4a", "opus", "ogg", "aac"))
                val rel = relPathOf(url, isAudio, saveTo)
                val uri = if (direct) saveAnyFile(file, "Download/تنزيل") else saveToGallery(this, file, isAudio, rel)
                ok = uri != null
                if (ok) {
                    if (prefs.notifyDone) notifyDone(savedName, uri!!)
                    val dir = if (direct) "Download/تنزيل" else rel
                    History.add(
                        this,
                        DlEntry(
                            title = savedName,
                            size = file.length(),
                            quality = quality,
                            at = System.currentTimeMillis(),
                            uri = uri.toString(),
                            kind = if (direct) "file" else if (isAudio) "audio" else "video",
                            dir = dir,
                            ext = file.extension.lowercase(),
                            url = url
                        )
                    )
                    Tasks.deletePartial(this, taskId)
                    StartupLog.append(this, "تنزيل خلص: " + savedName)
                } else {
                    throw RuntimeException(s(R.string.err_save_failed))
                }
            } catch (t: Throwable) {
                paused = t is PausedException
                val cancelled = t is CancelledException
                val msg = when {
                    paused -> s(R.string.err_paused)
                    cancelled -> s(R.string.err_cancelled)
                    else -> t.message ?: t.javaClass.simpleName
                }
                if (paused) {
                    Tasks.add(
                        this,
                        TaskRec(
                            id = taskId, url = url, title = title, quality = quality,
                            formatId = formatId, needsAudio = needsAudio, audioOnly = audioOnly,
                            ext = ext, audioFormat = audioFormat, saveTo = saveTo,
                            cookies = cookies, ua = ua, state = "paused",
                            createdAt = System.currentTimeMillis(), section = section,
                            wifiOnly = intent.getBooleanExtra(EXTRA_WIFI_ONLY, false)
                        )
                    )
                    if (prefs.notifyDone) notifyPaused(title, taskId)
                    doneListener?.invoke(msg, false)
                } else {
                    StartupLog.append(this, "download failed: " + msg)
                    if (cancelled) Tasks.deletePartial(this, taskId)
                    if (prefs.notifyDone && !cancelled) {
                        if (section.isNotEmpty()) notifyTrimFailed(intent) else notifyError(msg)
                    }
                    doneListener?.invoke(msg, false)
                }
            } finally {
                running.decrementAndGet()
                if (activeTaskId == taskId) activeTaskId = ""
                active = null
                waiting = synchronized(queue) { queue.size }
                stateListener?.invoke()
                if (ok) doneListener?.invoke(savedName, true)
                pump()
                if (running.get() == 0) {
                    synchronized(queue) {
                        if (queue.isEmpty()) {
                            stopForeground(true)
                            stopSelf()
                        }
                    }
                }
            }
        }.start()
    }

    // ---------------------------------------------------------- إشعارات

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        val a = NotificationChannel(CH_DL, s(R.string.notif_channel_download), NotificationManager.IMPORTANCE_LOW)
        a.setShowBadge(false)
        nm.createNotificationChannel(a)
        val b = NotificationChannel(CH_DONE, s(R.string.notif_channel_done), NotificationManager.IMPORTANCE_DEFAULT)
        nm.createNotificationChannel(b)
    }

    private fun progressNotification(progress: Float, text: String, indeterminate: Boolean): Notification {
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH_DL) else Notification.Builder(this)
        b.setContentTitle(s(R.string.notif_app))
        b.setContentText(text)
        b.setSmallIcon(android.R.drawable.stat_sys_download)
        b.setOngoing(true)
        if (indeterminate) b.setProgress(100, 0, true) else b.setProgress(100, progress.toInt(), false)
        if (!indeterminate && activeTaskId.isNotEmpty()) {
            b.addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                    s(R.string.notif_pause),
                    actionIntent(ACTION_PAUSE, activeTaskId, 21)
                ).build()
            )
        }
        return b.build()
    }

    private fun actionIntent(action: String, taskId: String, code: Int): PendingIntent {
        val i = Intent(this, DownloadService::class.java).setAction(action).putExtra(EXTRA_TASK_ID, taskId)
        return PendingIntent.getService(
            this, code, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** إشعار التنزيل الموقوف، وفيه زرار استئناف وإلغاء. */
    private fun notifyPaused(title: String, taskId: String) {
        try {
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH_DONE) else Notification.Builder(this)
            b.setContentTitle(s(R.string.notif_paused_title))
            b.setContentText(title)
            b.setSmallIcon(android.R.drawable.ic_media_pause)
            b.setOngoing(false)
            b.setAutoCancel(true)
            b.addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_play),
                    s(R.string.notif_resume),
                    actionIntent(ACTION_RESUME, taskId, 22)
                ).build()
            )
            b.addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    s(R.string.notif_cancel),
                    actionIntent(ACTION_CANCEL, taskId, 23)
                ).build()
            )
            getSystemService(NotificationManager::class.java).notify(PAUSED_NOTIF, b.build())
        } catch (t: Throwable) { }
    }

    private fun notifyProgress(progress: Float, text: String) {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, progressNotification(progress, text, false))
        } catch (e: Throwable) { }
    }

    private fun openIntent(uri: Uri, mime: String): PendingIntent {
        val i = Intent(Intent.ACTION_VIEW)
        i.setDataAndType(uri, mime)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            this, 7, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun shareIntent(uri: Uri, mime: String): PendingIntent {
        val send = Intent(Intent.ACTION_SEND)
        send.type = mime
        send.putExtra(Intent.EXTRA_STREAM, uri)
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, s(R.string.notif_share_chooser))
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            this, 9, chooser,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun isOnWifi(): Boolean = try {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val net = cm.activeNetwork
        val caps = if (net != null) cm.getNetworkCapabilities(net) else null
        caps != null && (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET))
    } catch (t: Throwable) {
        true
    }

    private fun notifyDone(name: String, uri: Uri) {
        try {
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH_DONE) else Notification.Builder(this)
            b.setContentTitle(s(R.string.notif_done_title))
            b.setContentText(name)
            b.setSmallIcon(android.R.drawable.stat_sys_download_done)
            b.setAutoCancel(true)
            b.setContentIntent(openIntent(uri, mimeOf(name)))
            b.addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_share),
                    s(R.string.notif_share),
                    shareIntent(uri, mimeOf(name))
                ).build()
            )
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 1, b.build())
        } catch (e: Throwable) { }
    }

    /** القص فشل: بنقولها بالعربي وبنعرض زرار ينزّل الملف كامل. */
    private fun notifyTrimFailed(src: Intent) {
        try {
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH_DONE) else Notification.Builder(this)
            b.setContentTitle(s(R.string.notif_error_title))
            b.setContentText(s(R.string.trim_unsupported))
            b.setSmallIcon(android.R.drawable.stat_notify_error)
            b.setAutoCancel(true)
            val pi = PendingIntent.getService(
                this, 31,
                Intent(this, DownloadService::class.java).setAction(ACTION_RETRY_FULL).putExtras(src),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.stat_sys_download),
                    s(R.string.trim_download_full), pi
                ).build()
            )
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 2, b.build())
        } catch (t: Throwable) { }
    }

    private fun notifyError(msg: String) {
        try {
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH_DONE) else Notification.Builder(this)
            b.setContentTitle(s(R.string.notif_error_title))
            b.setContentText(msg)
            b.setSmallIcon(android.R.drawable.stat_notify_error)
            b.setAutoCancel(true)
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 2, b.build())
        } catch (e: Throwable) { }
    }

    // ---------------------------------------------------------- الحفظ

    /**
     * تنزيل لينك مباشر لأي امتداد (PDF، ZIP، صورة، صوت...) من غير محرك الفيديو.
     * بيرجع الملف اللي اتنزل في مجلد المهمة، والتحويل لمكتبة الموبايل بيحصل بعده.
     */
    private fun directDownload(url: String, outDir: File, onProgress: (Float, Long) -> Unit): File {
        var target = url
        var redirects = 0
        var conn: java.net.HttpURLConnection
        while (true) {
            val c = java.net.URL(target).openConnection() as java.net.HttpURLConnection
            c.instanceFollowRedirects = true
            c.connectTimeout = 25000
            c.readTimeout = 25000
            c.setRequestProperty("User-Agent", "Mozilla/5.0")
            c.connect()
            val code = c.responseCode
            if (code in 300..399 && redirects < 6) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrEmpty()) throw RuntimeException("HTTP " + code)
                target = if (loc.startsWith("http")) loc else java.net.URL(java.net.URL(target), loc).toString()
                redirects++
                continue
            }
            if (code !in 200..299) throw RuntimeException("HTTP " + code)
            conn = c
            break
        }
        var name = android.net.Uri.parse(target).lastPathSegment ?: ""
        name = name.substringAfterLast('/')
        val cd = conn.getHeaderField("Content-Disposition")
        if (!cd.isNullOrEmpty()) {
            val m = Regex("filename\\*?=(?:UTF-8''|\")?([^\";]+)").find(cd)
            if (m != null) {
                val raw = m.groupValues[1].trim()
                name = try { java.net.URLDecoder.decode(raw, "UTF-8") } catch (t: Throwable) { raw }
            }
        }
        if (name.isEmpty()) name = "file-" + System.currentTimeMillis()
        if (!name.contains('.')) name = name + ".bin"
        outDir.mkdirs()
        val out = File(outDir, name)
        val total = conn.contentLengthLong
        var done = 0L
        val started = System.currentTimeMillis()
        conn.inputStream.use { ins ->
            java.io.FileOutputStream(out).use { fos ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    if (directAbort) throw CancelledException()
                    val n = ins.read(buf)
                    if (n <= 0) break
                    fos.write(buf, 0, n)
                    done += n
                    val pct = if (total > 0) (done * 100.0 / total).toFloat() else 0f
                    val secs = ((System.currentTimeMillis() - started) / 1000).coerceAtLeast(1)
                    val left = if (total > 0 && done > 0) (total - done) / (done / secs) else 0L
                    onProgress(pct.coerceIn(0f, 100f), left)
                }
            }
        }
        conn.disconnect()
        if (out.length() == 0L) throw RuntimeException(s(R.string.err_unknown))
        return out
    }

    /** حفظ أي ملف في مجلد التنزيل العام، مش مكتبة الفيديو. */
    private fun saveAnyFile(file: File, relPath: String): Uri? {
        val safeName = file.name.replace("/", "-")
        val mime = mimeOf(file.name)
        if (Build.VERSION.SDK_INT >= 29) {
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, if (mime == "*/*") "application/octet-stream" else mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(collection, values) ?: return null
            contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            return uri
        }
        @Suppress("DEPRECATION")
        val base = Environment.getExternalStoragePublicDirectory(relPath.substringBefore("/"))
        val dir = File(base, relPath.substringAfter("/"))
        if (!dir.exists() && !dir.mkdirs()) return null
        val dest = File(dir, safeName)
        file.copyTo(dest, overwrite = true)
        MediaScannerConnection.scanFile(this, arrayOf(dest.absolutePath), arrayOf(mime), null)
        return FileProvider.getUriForFile(this, packageName + ".files", dest)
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

    /** مكان الحفظ، ومعاه مجلد الموقع لو الإعداد مفعّل. */
    private fun relPathOf(url: String, isAudio: Boolean, saveTo: String): String {
        val base = when {
            isAudio -> "Music/تنزيل"
            saveTo == "downloads" -> "Download/تنزيل"
            else -> "Movies/تنزيل"
        }
        if (!prefs.foldersPerSite) return base
        return base + "/" + Sites.folderOf(url)
    }

    private fun saveToGallery(ctx: Context, file: File, isAudio: Boolean, relPath: String): Uri? {
        val mime = mimeOf(file.name)
        val safeName = file.name.replace("/", "-")
        if (Build.VERSION.SDK_INT >= 29) {
            val collection = if (isAudio)
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val relative = relPath
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(collection, values) ?: return null
            ctx.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            ctx.contentResolver.update(uri, values, null, null)
            return uri
        }
        @Suppress("DEPRECATION")
        val base = Environment.getExternalStoragePublicDirectory(
            relPath.substringBefore("/")
        )
        val dir = File(base, relPath.substringAfter("/"))
        if (!dir.exists() && !dir.mkdirs()) return null
        val dest = File(dir, safeName)
        file.copyTo(dest, overwrite = true)
        MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf(mime), null)
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", dest)
    }
}
