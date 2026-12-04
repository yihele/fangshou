package com.zidongqiao.shell.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 脚本运行轨迹气泡。
 *
 * 为什么不用 Toast：Android 11 起后台应用的 Toast 会被系统拦掉，
 * 而脚本跑起来时壳已经退到快手后面，一条都弹不出来。国产 ROM 更严，
 * 连纯文本 Toast 也吞。
 *
 * 这里挂在无障碍服务上（TYPE_ACCESSIBILITY_OVERLAY），跟抓控件那个悬浮球同一条通道，
 * 不需要额外授权"显示在其他应用上层"，也不受后台限制。
 *
 * 窗口带 FLAG_NOT_TOUCHABLE，手指点下去直接穿透到下面的界面，压在哪儿都不影响操作。
 * 位置固定在左下角：左边距 8dp，底边距 24dp（24dp 是为了让开系统虚拟导航条）。
 */
object FloatToast {

    private const val SHOW_MS = 1500L
    private const val MAX_WIDTH_RATIO = 0.78f

    private var view: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var wm: WindowManager? = null
    private val main = Handler(Looper.getMainLooper())

    private val hideRunnable = Runnable { hide() }

    /**
     * 弹一条。无障碍服务没起或者悬浮窗加不上时返回 false，
     * 调用方据此降级到系统 Toast。
     */
    fun show(msg: String): Boolean {
        val svc = AutoAccessibilityService.instance ?: return false
        var ok = false

        val run = {
            try {
                ensureView(svc)
                val w = wm
                val v = view
                if (w != null && v != null) {
                    v.text = msg
                    if (v.parent == null) w.addView(v, lp)
                    v.alpha = 1f
                    v.visibility = View.VISIBLE
                    main.removeCallbacks(hideRunnable)
                    main.postDelayed(hideRunnable, SHOW_MS)
                    ok = true
                }
            } catch (e: Throwable) {
                // 悬浮窗被系统拒了就安静失败，交给调用方退回 Toast
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            run()
        } else {
            val latch = CountDownLatch(1)
            main.post {
                run()
                latch.countDown()
            }
            try {
                // 只是等主线程把窗口加上去，正常几毫秒就回来，
                // 给 200ms 上限是为了不拖慢脚本节奏
                latch.await(200, TimeUnit.MILLISECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        return ok
    }

    private fun ensureView(svc: AccessibilityService) {
        if (view != null) return
        wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val tv = TextView(svc).apply {
            textSize = 12.5f
            setTextColor(Color.parseColor("#3DDC97"))
            setPadding(dp(svc, 12), dp(svc, 7), dp(svc, 12), dp(svc, 7))
            background = GradientDrawable().apply {
                cornerRadius = dp(svc, 14).toFloat()
                setColor(Color.parseColor("#D9101820"))
                setStroke(dp(svc, 1), Color.parseColor("#553DDC97"))
            }
            maxWidth = (svc.resources.displayMetrics.widthPixels * MAX_WIDTH_RATIO).toInt()
            visibility = View.GONE
        }

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.BOTTOM or Gravity.START
        p.x = dp(svc, 8)
        p.y = dp(svc, 24)

        view = tv
        lp = p
    }

    private fun hide() {
        try {
            val v = view ?: return
            val w = wm ?: return
            if (v.parent != null) w.removeView(v)
        } catch (e: Throwable) {
        }
    }

    private fun dp(ctx: Context, v: Int): Int =
        (v * ctx.resources.displayMetrics.density).toInt()
}
