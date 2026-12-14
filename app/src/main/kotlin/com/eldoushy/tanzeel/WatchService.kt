package com.eldoushy.tanzeel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder

/**
 * بيفحص الصفحات المتابعة كل فترة، وبيبعت إشعار بس لما ينزل فيديو جديد.
 * مبينزّلش حاجة لوحده خالص.
 */
class WatchService : Service() {

    companion object {
        const val CH = "watch"
        const val NOTIF = 81
        const val PERIOD = 6 * 60 * 60 * 1000L

        fun checkNow(ctx: Context) {
            val i = Intent(ctx, WatchService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun scheduleNext(ctx: Context) {
            Schedule.setAt(ctx, System.currentTimeMillis() + PERIOD, Intent(ctx, WatchService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun s(id: Int, vararg args: Any): String = Lang.ctx(this).getString(id, *args)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CH, s(R.string.notif_channel_watch), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this)
        b.setContentTitle(s(R.string.notif_watch_checking))
        b.setSmallIcon(android.R.drawable.ic_popup_sync)
        b.setOngoing(true)
        b.setProgress(0, 0, true)
        startForeground(NOTIF, b.build())

        Thread {
            try {
                for (w in WatchStore.load(this)) {
                    val found = Engine.listPage(this, w.url)
                    if (found.isEmpty()) continue
                    val ids = found.map { it.first }
                    val seen = w.ids.split(",").filter { it.isNotEmpty() }.toSet()
                    val fresh = found.filter { it.first !in seen }
                    if (seen.isNotEmpty() && fresh.isNotEmpty()) notifyNew(w, fresh.first(), fresh.size)
                    WatchStore.add(this, w.copy(ids = ids.joinToString(","), at = System.currentTimeMillis()))
                }
            } catch (t: Throwable) {
            } finally {
                stopForeground(true)
                stopSelf()
            }
        }.start()
        scheduleNext(this)
        return START_NOT_STICKY
    }

    private fun notifyNew(w: Watched, first: Triple<String, String, String>, count: Int) {
        try {
            val open = Intent(this, MainActivity::class.java)
            open.putExtra("watchUrl", first.second)
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(
                this, 5, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this)
            b.setContentTitle(s(R.string.notif_watch_new, w.title))
            b.setContentText(if (count > 1) s(R.string.notif_watch_new_many, count) else s(R.string.notif_watch_new_one))
            b.setSmallIcon(android.R.drawable.ic_dialog_info)
            b.setAutoCancel(true)
            b.setContentIntent(pi)
            getSystemService(NotificationManager::class.java).notify(NOTIF + 1, b.build())
        } catch (t: Throwable) { }
    }
}
