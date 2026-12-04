package com.zidongqiao.shell.accessibility

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.zidongqiao.shell.App
import com.zidongqiao.shell.MainActivity

/**
 * 保活。前台服务 + 常驻通知，给进程一个「正在干活」的身份。
 *
 * 为什么需要它：无障碍服务本身不是前台身份，进程在系统眼里就是个普通后台应用，
 * 国产 ROM 清后台时直接连进程一起杀，无障碍开关随之被系统关掉 —— 而且安卓不会自己开回来。
 * 挂上前台服务以后，清理时会明显绕开你。这只降低概率，做不到百分之百。
 *
 * 顺带干一件更要紧的事：每 10 秒看一眼无障碍还在不在。
 * 原来最坑的地方是无障碍已经被关了，界面还显示「运行中」，你回到广告页它又"活"了，
 * 谁也判断不出到底死没死。现在一掉线就写日志、把项目状态改成异常，通知栏也直接写清楚。
 *
 * 无障碍关掉超过 2 分钟就自己退场，免得一直挂个通知烦人。
 */
class KeepAliveService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var offSince = 0L
    private var seenAlive = false
    private var lastText = ""

    private val tick = object : Runnable {
        override fun run() {
            try {
                check()
            } catch (t: Throwable) {
                // 保活自己不能崩，崩了整个进程就没人守着了
            }
            handler.postDelayed(this, 10_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startForegroundCompat(build("待命中"))
        handler.postDelayed(tick, 800)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 被系统杀掉后自动回来。回来时如果无障碍还没连上，上面的 check() 会如实报告
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun check() {
        val app = applicationContext as? App ?: return
        val alive = AutoAccessibilityService.instance != null

        if (alive) {
            seenAlive = true
            offSince = 0L
            val running = app.repo.engine.running.value
            val text = if (running.isEmpty()) "待命中 · 无障碍正常"
            else "运行中 · ${running.size} 个脚本"
            setText(text)
            return
        }

        // 从没连上过（进程被系统重启后的冷启动），别误报，给 60 秒等它连上
        if (!seenAlive) {
            if (offSince == 0L) offSince = SystemClock.elapsedRealtime()
            setText("等待无障碍服务连接")
            if (SystemClock.elapsedRealtime() - offSince > 60_000) stopSelf()
            return
        }

        if (offSince == 0L) {
            offSince = SystemClock.elapsedRealtime()
            app.repo.onAccessibilityLost()
        }
        setText("无障碍已被关闭，脚本已停")
        if (SystemClock.elapsedRealtime() - offSince > 120_000) stopSelf()
    }

    private fun setText(text: String) {
        if (text == lastText) return
        lastText = text
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(ID, build(text))
        } catch (t: Throwable) {
            // 通知发不出去不影响服务本身
        }
    }

    private fun build(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("放手")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) != null) return
        val ch = NotificationChannel(CHANNEL, "脚本运行", NotificationManager.IMPORTANCE_LOW)
        ch.description = "脚本运行期间保持进程存活"
        ch.setShowBadge(false)
        ch.enableVibration(false)
        ch.setSound(null, null)
        nm.createNotificationChannel(ch)
    }

    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID, n)
        }
    }

    companion object {
        private const val CHANNEL = "fangshou_keepalive"
        private const val ID = 1001

        /**
         * 从哪里拉起。放在无障碍服务的 onServiceConnected 里调最稳：
         * 此时进程有系统绑定的服务，不受「后台不能启动前台服务」的限制。
         */
        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, KeepAliveService::class.java))
            } catch (t: Throwable) {
                // 起不来就算了，不能让无障碍服务跟着挂
            }
        }
    }
}
