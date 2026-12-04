package com.zidongqiao.shell.core

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.zidongqiao.shell.MainActivity

/**
 * 跳出壳去开无障碍，再自己跳回来。
 *
 * 以前的问题：从壳里点「无障碍服务状态」跳到系统设置，开关打开之后
 * 还压在系统设置里，得按好几次返回才回到壳。系统设置的层级各厂商不一样，
 * 写死按几次返回不可靠，所以改成把壳自己的界面重新拉到前台。
 *
 * 做法分两头：
 * 1. 跳设置之前记一笔（带时间戳），说明这次是壳跳出去的用户
 * 2. 无障碍服务连上的回调里看这一笔，还在有效期内就把主界面拉到前台
 *
 * 只认「从壳跳出去」这一种情况：用户自己去系统设置里开的，
 * 没有这一笔，就不动界面，免得莫名其妙弹出来。
 */
object AccessibilityEntry {

    private const val PREF = "shell_entry"
    private const val KEY_AT = "pending_back_at"

    /** 这一笔只管 5 分钟。时间过了说明用户早走了，回来的时候不该再抢前台 */
    private const val VALID_MS = 5 * 60 * 1000L

    /** 服务连上到界面真正可交互之间有一点空档，等一下再拉，动作更稳 */
    private const val DELAY_MS = 800L

    /** 打开系统无障碍设置页，并记下「是壳跳出去的」 */
    fun openSettings(ctx: Context) {
        try {
            getPrefs(ctx).edit().putLong(KEY_AT, System.currentTimeMillis()).apply()
        } catch (t: Throwable) {
            // 记不上就只跳设置，回来还得手按返回，不影响别的
        }
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t: Throwable) {
            // 打不开设置页由调用方决定怎么提示
            throw t
        }
    }

    /**
     * 无障碍服务连上后调。刚才确实是壳跳出去的，就把主界面拉回来。
     *
     * 为什么用 startActivity 而不是连按返回：系统设置是独立的任务栈，
     * 按返回只会在设置内部一层层退，退几次取决于厂商层级；直接把我们的
     * 任务栈提到前台是一步到位的。
     */
    fun backIfPending(svc: AccessibilityService) {
        val prefs = try {
            getPrefs(svc)
        } catch (t: Throwable) {
            return
        }
        val at = prefs.getLong(KEY_AT, 0L)
        if (at <= 0L) return
        // 不管这次用不用，都清掉，避免下次连上时又莫名跳一回
        try {
            prefs.edit().remove(KEY_AT).apply()
        } catch (t: Throwable) {
        }
        if (System.currentTimeMillis() - at > VALID_MS) return
        if (System.currentTimeMillis() < at) return   // 时间被改过，当作过期

        Handler(Looper.getMainLooper()).postDelayed({
            try {
                val i = Intent(svc, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                svc.startActivity(i)
            } catch (t: Throwable) {
                // 被 ROM 拦了就维持原样，用户手按返回，不会更糟
            }
        }, DELAY_MS)
    }

    private fun getPrefs(ctx: Context) =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}
