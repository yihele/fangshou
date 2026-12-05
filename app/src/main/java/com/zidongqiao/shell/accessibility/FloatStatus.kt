package com.zidongqiao.shell.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 脚本运行状态条。常驻在左下角，不走 Toast。
 *
 * 为什么不用 Toast：Android 11 起后台应用的 Toast 会被系统拦掉，
 * 而脚本跑起来时壳已经退到快手后面，一条都弹不出来。
 *
 * 为什么常驻而不是弹一下就收：一闪而过的提示看不出脚本是死是活。
 * 这条一直钉在屏幕上，绿点就是在跑，灰点红点就是停了，扫一眼就知道。
 * 点它一下可以把脚本停掉。
 *
 * 挂在无障碍服务上（TYPE_ACCESSIBILITY_OVERLAY），跟抓控件那个悬浮球同一条通道，
 * 不需要额外授权，也不受后台限制。
 */
object FloatStatus {

    private const val HIDE_AFTER_FINISH_MS = 6000L

    /** 按住多久才算"要停脚本"。脚本的点击都是一瞬，够不到这个时长 */
    private const val STOP_HOLD_MS = 1000L

    private var root: LinearLayout? = null
    private var dot: View? = null
    private var label: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var wm: WindowManager? = null
    private val main = Handler(Looper.getMainLooper())

    /** 点状态条时调这个，由 JsEngine 在启动脚本时挂上 */
    @Volatile
    private var stopAction: (() -> Unit)? = null

    /** 已经进入"结束/异常"状态。这时候点它是收起，不是停脚本 */
    @Volatile
    private var ended = false

    private val hideRunnable = Runnable { detach() }

    fun bindStop(action: (() -> Unit)?) {
        stopAction = action
    }

    /**
     * 显示或更新。无障碍服务没起、窗口加不上时返回 false，
     * 调用方据此降级到系统 Toast。
     */
    fun show(msg: String, running: Boolean = true): Boolean {
        val svc = AutoAccessibilityService.instance ?: return false
        var ok = false
        val run = {
            try {
                ensureView(svc)
                val w = wm
                val v = root
                if (w != null && v != null) {
                    ended = false
                    label?.text = msg
                    label?.setTextColor(if (running) GREEN else GRAY)
                    dot?.background = dotDrawable(svc, if (running) GREEN else GRAY)
                    if (v.parent == null) w.addView(v, lp)
                    v.visibility = View.VISIBLE
                    main.removeCallbacks(hideRunnable)
                    ok = true
                }
            } catch (e: Throwable) {
                // 悬浮窗被系统拒了就安静失败，交给调用方退回 Toast
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run()
        else {
            val latch = CountDownLatch(1)
            main.post {
                run()
                latch.countDown()
            }
            try {
                latch.await(200, TimeUnit.MILLISECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        return ok
    }

    /** 跑完了：变灰，留在屏幕上 */
    fun finish(msg: String) = endWith(msg, GRAY)

    /** 出错了：变红，留在屏幕上 */
    fun fail(msg: String) = endWith(msg, RED)

    private fun endWith(msg: String, color: Int) {
        val svc = AutoAccessibilityService.instance ?: return
        main.post {
            try {
                ensureView(svc)
                val w = wm
                val v = root
                if (w != null && v != null) {
                    ended = true
                    label?.text = msg
                    label?.setTextColor(color)
                    dot?.background = dotDrawable(svc, color)
                    if (v.parent == null) w.addView(v, lp)
                    v.visibility = View.VISIBLE
                    // 结束后不再自动消失：停在屏幕上让人看清最后是什么状态，
                    // 点一下才收起来。原来 6 秒就收，经常还没看清就没了。
                    main.removeCallbacks(hideRunnable)
                }
            } catch (e: Throwable) {
            }
        }
    }

    private fun ensureView(svc: AccessibilityService) {
        if (root != null) return
        wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val d = svc.resources.displayMetrics.density
        val row = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = (16 * d)
                setColor(Color.parseColor("#D9101820"))
                setStroke(1, Color.parseColor("#553DDC97"))
            }
        }

        val point = View(svc).apply {
            background = dotDrawable(svc, GREEN)
        }
        row.addView(point, LinearLayout.LayoutParams((8 * d).toInt(), (8 * d).toInt()).apply {
            marginEnd = (8 * d).toInt()
        })

        val tv = TextView(svc).apply {
            setTextColor(Color.parseColor("#3DDC97"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 2
            maxWidth = (svc.resources.displayMetrics.widthPixels * 0.72f).toInt()
        }
        row.addView(tv)

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.BOTTOM or Gravity.START
        p.x = (8 * d).toInt()
        p.y = (24 * d).toInt()

        // 触摸处理：按住不放满 1 秒才停脚本，短促一点什么都不做。
        //
        // 为什么不用 setOnLongClickListener：系统的长按判定是 500ms 左右，改不了。
        // 用户要的是 1 秒，所以自己按下和抬起的时间差。
        //
        // 为什么必须挡住单点：原来是单点就停，脚本自己点「坚持离开」时坐标压到
        // 这条状态条上，等于脚本把自己停了，日志还报成"脚本异常"。
        var pressAt = 0L
        row.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> pressAt = SystemClock.elapsedRealtime()
                MotionEvent.ACTION_UP -> {
                    val held = SystemClock.elapsedRealtime() - pressAt
                    if (held >= STOP_HOLD_MS) {
                        if (ended) {
                            detach()
                            ended = false
                        } else {
                            val act = stopAction
                            if (act != null) {
                                try {
                                    act()
                                } catch (t: Throwable) {
                                }
                            }
                        }
                    } else if (ended) {
                        // 已经结束了，点一下收起
                        detach()
                        ended = false
                    }
                }
                MotionEvent.ACTION_CANCEL -> pressAt = 0L
            }
            true
        }

        root = row
        dot = point
        label = tv
        lp = p
    }

    private fun dotDrawable(ctx: Context, color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    fun detach() {
        try {
            val v = root ?: return
            val w = wm ?: return
            if (v.parent != null) w.removeView(v)
        } catch (e: Throwable) {
        }
    }

    private val GREEN = Color.parseColor("#3DDC97")
    private val GRAY = Color.parseColor("#8A98A8")
    private val RED = Color.parseColor("#F05B5B")
}
