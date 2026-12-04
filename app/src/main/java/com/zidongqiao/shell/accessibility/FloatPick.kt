package com.zidongqiao.shell.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.zidongqiao.shell.core.Recorder
import com.zidongqiao.shell.core.ShellLog

/**
 * 取点器。框架级功能，跟具体项目无关，快手抖音任何界面都能用。
 *
 * 关键设计：它只取点，不点界面。
 * 准星落在一个控件上，按一下，壳拿坐标去无障碍树里反查这个位置是什么控件，
 * 把 text / desc / 位置摊给你看，你确认之后它往录制流水里加一行代码。
 * 界面往前走靠你自己用手点，壳一下都不碰。
 *
 * 这样做的好处是没有「按下去就跳转」的副作用，想在哪一步停就在哪一步停。
 */
object FloatPick {

    private enum class Mode { IDLE, WAIT_ANCHOR }

    private var cross: View? = null
    private var crossLp: WindowManager.LayoutParams? = null
    private var panel: View? = null
    private var panelLp: WindowManager.LayoutParams? = null
    private var wm: WindowManager? = null
    private var svc: AccessibilityService? = null

    private var mode = Mode.IDLE
    private var pendingTarget: HitNode? = null

    private const val SP = "record"
    private const val KEY_PROJECT = "project"

    private val main = Handler(Looper.getMainLooper())

    /** 当前录给哪个项目 */
    fun targetProject(ctx: Context): String =
        ctx.getSharedPreferences(SP, 0).getString(KEY_PROJECT, "").orEmpty()

    fun setTargetProject(ctx: Context, id: String) {
        ctx.getSharedPreferences(SP, 0).edit().putString(KEY_PROJECT, id).apply()
    }

    fun started(): Boolean = cross != null

    // ---------------- 准星 ----------------

    @Synchronized
    fun show(service: AccessibilityService) {
        if (cross != null) return
        svc = service
        val manager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val d = service.resources.displayMetrics.density
        val dp = { v: Int -> (v * d).toInt() }
        val size = dp(56)

        // 一个空心圆 + 十字，中间留空，尽量不挡住底下的字
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x00000000)
            setStroke(dp(2), 0xFFFF4D6A.toInt())
        }
        val v = View(service).apply {
            background = ring
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }

        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = service.resources.displayMetrics.widthPixels / 2
        lp.y = service.resources.displayMetrics.heightPixels / 2

        var dragging = false
        var downRawX = 0f
        var downRawY = 0f
        var originX = 0
        var originY = 0

        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = false
                    downRawX = e.rawX
                    downRawY = e.rawY
                    originX = lp.x
                    originY = lp.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downRawX
                    val dy = e.rawY - downRawY
                    if (!dragging && (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6))) dragging = true
                    if (dragging) {
                        lp.x = originX + dx.toInt()
                        lp.y = originY + dy.toInt()
                        clamp(lp, size, service)
                        try {
                            manager.updateViewLayout(v, lp)
                        } catch (t: Throwable) {
                            // 窗口没了，忽略
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        // 没拖动就是按了一下，取这个位置下面的控件
                        val cx = lp.x + size / 2
                        val cy = lp.y + size / 2
                        pickAt(service, cx, cy)
                    }
                }
            }
            true
        }

        try {
            manager.addView(v, lp)
            cross = v
            crossLp = lp
            wm = manager
            ShellLog.add("准星已出现")
        } catch (t: Throwable) {
            ShellLog.add("准星显示失败：${t.message}")
            toast(service, "准星显示失败：" + t.message)
        }
    }

    @Synchronized
    fun hide() {
        cross?.let { v ->
            try {
                wm?.removeView(v)
            } catch (t: Throwable) {
                // 已被系统移除
            }
        }
        cross = null
        crossLp = null
        hidePanel()
        mode = Mode.IDLE
        pendingTarget = null
        ShellLog.add("准星已收起")
    }

    /** 准星不能拖出屏幕，也不能碰到状态栏 */
    private fun clamp(lp: WindowManager.LayoutParams, size: Int, service: AccessibilityService) {
        val dm = service.resources.displayMetrics
        lp.x = lp.x.coerceIn(0, dm.widthPixels - size)
        lp.y = lp.y.coerceIn(0, dm.heightPixels - size)
    }

    // ---------------- 反查与确认 ----------------

    /** 反查和计数这两件事只挂在具体服务上，从宽类型转一下 */
    private fun auto(service: AccessibilityService): AutoAccessibilityService? =
        service as? AutoAccessibilityService

    private fun pickAt(service: AccessibilityService, x: Int, y: Int) {
        // 先藏准星再查，否则某些机器上悬浮窗会抢走当前窗口，查到的是自己
        cross?.visibility = View.INVISIBLE
        main.postDelayed({
            val hit = try {
                auto(service)?.hitTest(x, y)
            } catch (t: Throwable) {
                ShellLog.add("反查失败：" + t.message)
                null
            }
            cross?.visibility = View.VISIBLE

            if (hit == null || hit.label.isBlank()) {
                toast(service, "这个位置没查到控件（可能是画布渲染，无控件树）")
                ShellLog.add("准星 $x,$y 没查到控件")
                return@postDelayed
            }
            when (mode) {
                Mode.IDLE -> showTargetPanel(service, hit)
                Mode.WAIT_ANCHOR -> {
                    val tgt = pendingTarget
                    if (tgt == null) {
                        mode = Mode.IDLE
                        return@postDelayed
                    }
                    commitWithAnchor(service, tgt, hit)
                }
            }
        }, 80)
    }

    /** 目标控件的信息面板 */
    private fun showTargetPanel(service: AccessibilityService, hit: HitNode) {
        val count = try {
            auto(service)?.countByText(hit.label) ?: 1
        } catch (t: Throwable) {
            1
        }

        val ctx = service
        val d = ctx.resources.displayMetrics.density
        val dp = { v: Int -> (v * d).toInt() }

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(0xF21E2126.toInt())
                setStroke(dp(1), 0x44FFFFFF)
            }
        }

        fun line(title: String, value: String, color: Int = 0xFFE8EAED.toInt()) {
            val tv = TextView(ctx).apply {
                text = if (value.isBlank()) "$title：（空）" else "$title：$value"
                textSize = 12.5f
                setTextColor(color)
                setPadding(0, dp(3), 0, dp(3))
            }
            card.addView(tv)
        }

        val title = TextView(ctx).apply {
            text = if (count > 1) "识别到控件（同名 $count 个）" else "识别到控件（唯一个）"
            textSize = 14.5f
            setTextColor(if (count > 1) 0xFFFFB020.toInt() else 0xFF3DDC97.toInt())
            setPadding(0, 0, 0, dp(6))
        }
        card.addView(title)

        line("文本", hit.text)
        line("描述", hit.desc)
        line("类型", hit.cls.substringAfterLast('.'))
        line("位置", "${hit.bounds.left},${hit.bounds.top} → ${hit.bounds.right},${hit.bounds.bottom}")
        if (hit.hasClickable) {
            line("可点区域", "${hit.clickableBounds.left},${hit.clickableBounds.top} → " +
                    "${hit.clickableBounds.right},${hit.clickableBounds.bottom}", 0xFF9AA0A6.toInt())
        } else {
            line("可点区域", "没找到可点的父控件，可能点不动", 0xFFFF7A7A.toInt())
        }

        val btns = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }

        val cancel = TextView(ctx).apply {
            text = "取消"
            textSize = 13.5f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(dp(6), dp(8), dp(16), dp(8))
            setOnClickListener {
                hidePanel()
                mode = Mode.IDLE
                pendingTarget = null
            }
        }

        val anchor = TextView(ctx).apply {
            text = "先要锚点"
            textSize = 13.5f
            setTextColor(0xFF7FD4FF.toInt())
            setPadding(dp(10), dp(8), dp(16), dp(8))
            setOnClickListener {
                hidePanel()
                pendingTarget = hit
                mode = Mode.WAIT_ANCHOR
                toast(service, "把准星拖到锚点上，再按一下")
                ShellLog.add("等你选锚点：目标是「${hit.label}」")
            }
        }

        val ok = TextView(ctx).apply {
            text = if (count > 1) "仍然直接写" else "写入这一步"
            textSize = 13.5f
            setTextColor(0xFF3DDC97.toInt())
            setPadding(dp(10), dp(8), dp(6), dp(8))
            setOnClickListener {
                hidePanel()
                mode = Mode.IDLE
                pendingTarget = null
                commit(service, hit, null)
            }
        }

        btns.addView(cancel)
        btns.addView(anchor)
        btns.addView(ok)
        card.addView(btns)

        showPanel(service, card, dp)
    }

    private fun showPanel(service: AccessibilityService, view: View, dp: (Int) -> Int) {
        hidePanel()
        val manager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val lp = WindowManager.LayoutParams(
            dp(300),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.CENTER
        try {
            manager.addView(view, lp)
            panel = view
            panelLp = lp
        } catch (t: Throwable) {
            ShellLog.add("信息面板显示失败：" + t.message)
        }
    }

    private fun hidePanel() {
        panel?.let { v ->
            try {
                wm?.removeView(v)
            } catch (t: Throwable) {
                // 已被移除
            }
        }
        panel = null
        panelLp = null
    }

    // ---------------- 落成步骤 ----------------

    private fun commit(service: AccessibilityService, target: HitNode, anchor: HitNode?) {
        val project = targetProject(service)
        if (project.isBlank()) {
            toast(service, "还没选录给哪个项目，先去工具条上选")
            ShellLog.add("录制失败：没有目标项目")
            return
        }

        val code = if (anchor != null) {
            "ui.clickNear(\"${esc(anchor.label)}\", \"${esc(target.label)}\");"
        } else {
            "ui.click(\"${esc(target.label)}\");"
        }
        val note = if (anchor != null) "锚点「${anchor.label}」→ 点「${target.label}」"
        else "点「${target.label}」"

        Recorder.append(service, project, Recorder.KIND_CLICK, code, note)
        val n = Recorder.list(service, project).size
        ShellLog.add("[$project] 记下第 $n 步：$note")
        toast(service, "已记下第 $n 步：$note")
    }

    private fun commitWithAnchor(service: AccessibilityService, target: HitNode, anchor: HitNode) {
        mode = Mode.IDLE
        pendingTarget = null
        if (anchor.label == target.label) {
            toast(service, "锚点和目标同一个，换一个位置当锚点")
            return
        }
        commit(service, target, anchor)
    }

    /** 生成代码时把引号转义掉，不然会把 JS 写坏 */
    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")

    private fun toast(ctx: Context, msg: String) {
        main.post {
            try {
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                // 后台线程兜底
            }
        }
    }
}