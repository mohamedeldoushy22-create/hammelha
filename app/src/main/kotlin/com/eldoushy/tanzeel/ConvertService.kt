package com.eldoushy.tanzeel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.MediaStore
import java.io.File

/** محرك ffmpeg اللي جوه التطبيق (المكتبة بتفكّه كملف libffmpeg.so). */
object Ffmpeg {
    fun bin(ctx: Context): File? {
        val c = listOf(
            File(ctx.applicationInfo.nativeLibraryDir, "libffmpeg.so"),
            File(ctx.applicationInfo.nativeLibraryDir, "ffmpeg"),
            File(ctx.filesDir, "ffmpeg")
        )
        return c.firstOrNull { it.exists() && it.canExecute() }
    }

    fun run(bin: File, args: List<String>): Int {
        val pb = ProcessBuilder(listOf(bin.absolutePath) + args)
        pb.redirectErrorStream(true)
        val p = pb.start()
        try { p.inputStream.bufferedReader().forEachLine { } } catch (t: Throwable) { }
        return try { p.waitFor() } catch (t: Throwable) { -1 }
    }
}

/** تحويل فيديو لصوت، أو ضغط فيديو بحجم أصغر، بـ ffmpeg اللي جوه التطبيق. */
class ConvertService : Service() {

    companion object {
        const val EXTRA_URI = "uri"
        const val EXTRA_MODE = "mode"
        const val EXTRA_TITLE = "title"
        const val NOTIF = 61
        const val CH = "convert"

        fun start(ctx: Context, uri: String, mode: String, title: String) {
            val i = Intent(ctx, ConvertService::class.java)
            i.putExtra(EXTRA_URI, uri)
            i.putExtra(EXTRA_MODE, mode)
            i.putExtra(EXTRA_TITLE, title)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun s(id: Int, vararg args: Any): String = Lang.ctx(this).getString(id, *args)

    private fun notif(text: String): Notification {
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this)
        b.setContentTitle(s(R.string.notif_convert_title))
        b.setContentText(text)
        b.setSmallIcon(android.R.drawable.stat_sys_download)
        b.setOngoing(true)
        b.setProgress(0, 0, true)
        return b.build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CH, s(R.string.notif_channel_convert), NotificationManager.IMPORTANCE_LOW))
        }
        startForeground(NOTIF, notif(s(R.string.notif_converting)))
        val uriStr = intent?.getStringExtra(EXTRA_URI) ?: ""
        val mode = intent?.getStringExtra(EXTRA_MODE) ?: "audio"
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: s(R.string.common_file)
        Thread {
            var done = false
            var msg = s(R.string.convert_failed_generic)
            try {
                val bin = Ffmpeg.bin(this) ?: throw RuntimeException(s(R.string.err_no_engine_bin))
                val src = File(cacheDir, "conv_in_" + System.currentTimeMillis())
                contentResolver.openInputStream(Uri.parse(uriStr))?.use { input ->
                    src.outputStream().use { out -> input.copyTo(out) }
                } ?: throw RuntimeException(s(R.string.err_cant_read_file))
                val ext = if (mode == "audio") "mp3" else "mp4"
                val dst = File(cacheDir, "conv_out_" + System.currentTimeMillis() + "." + ext)
                val args = if (mode == "audio") {
                    listOf("-y", "-i", src.absolutePath, "-vn", "-c:a", "libmp3lame", "-b:a", "192k", dst.absolutePath)
                } else {
                    listOf(
                        "-y", "-i", src.absolutePath, "-vf", "scale=-2:720", "-c:v", "libx264",
                        "-crf", "28", "-preset", "veryfast", "-c:a", "aac", "-b:a", "128k", dst.absolutePath
                    )
                }
                val code = Ffmpeg.run(bin, args)
                if (code != 0 || !dst.exists() || dst.length() <= 0L) throw RuntimeException(s(R.string.err_ffmpeg_failed))
                val before = src.length()
                val after = dst.length()
                val saved = save(dst, mode == "audio")
                if (saved == null) throw RuntimeException(s(R.string.err_cant_save))
                History.add(
                    this,
                    DlEntry(
                        title = dst.name,
                        size = after,
                        quality = if (mode == "audio") "MP3" else s(R.string.convert_quality_label),
                        at = System.currentTimeMillis(),
                        uri = saved.toString(),
                        kind = if (mode == "audio") "audio" else "video",
                        dir = if (mode == "audio") s(R.string.convert_dir_audio) else s(R.string.convert_dir_video),
                        ext = ext,
                        url = ""
                    )
                )
                msg = s(R.string.convert_before_after, title, mb(before), mb(after))
                done = true
                src.delete()
                dst.delete()
            } catch (t: Throwable) {
                msg = title + ": " + (t.message ?: s(R.string.notif_convert_failed))
            } finally {
                val nm = getSystemService(NotificationManager::class.java)
                val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this)
                b.setContentTitle(if (done) s(R.string.notif_convert_done) else s(R.string.notif_convert_failed))
                b.setContentText(msg)
                b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                b.setAutoCancel(true)
                nm.notify(NOTIF + 1, b.build())
                stopForeground(true)
                stopSelf()
            }
        }.start()
        return START_NOT_STICKY
    }

    private fun mb(b: Long): String =
        s(R.string.size_mb1, b / (1024.0 * 1024.0))

    private fun save(file: File, audio: Boolean): Uri? {
        return try {
            val mime = if (audio) "audio/mpeg" else "video/mp4"
            if (Build.VERSION.SDK_INT >= 29) {
                val collection = if (audio) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val rel = if (audio) s(R.string.convert_dir_audio) else s(R.string.convert_dir_video)
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(collection, values) ?: return null
                contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
                uri
            } else null
        } catch (t: Throwable) {
            null
        }
    }
}
