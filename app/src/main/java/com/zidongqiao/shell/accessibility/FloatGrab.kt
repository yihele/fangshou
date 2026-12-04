package com.zidongqiao.shell.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.zidongqiao.shell.core.DumpUploader
import com.zidongqiao.shell.core.ShellLog

/**
 * 悬浮抓取器。这是壳级功能，跟具体项目无关——任何 App 界面上都能抓。
 *
 * 窗口类型用 TYPE_ACCESSIBILITY_OVERLAY，走无障碍服务自带的窗口权限，
 * 不需要用户再去设置里单独授权「显示在其他应用上层」。
 *
 * 抓到的内容：本地存档 → 复制到剪贴板 → 自动传到 Gitee 的 dump 分支。
 */
object FloatGrab {

    private const val SP = "grab"
    private const val KEY_ON = "on"

    private var bar: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var wm: WindowManager? = null

    private var dragging = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var originX = 0
    private var originY = 0

    private val main = Handler(Looper.getMainLooper())

    fun isOn(ctx: Context): Boolean = ctx.getSharedPreferences(SP, 0).getBoolean(KEY_ON, false)

    private fun setOn(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(SP, 0).edit().putBoolean(KEY_ON, on).apply()
    }

    fun started(): Boolean = bar != null

    fun toggle(svc: AccessibilityService): Boolean {
        return if (bar != null) {
            hide(svc)
            setOn(svc, false)
            false
        } else {
            show(svc)
            setOn(svc, true)
            bar != null
        }
    }

    /** 服务连上时如果上次是开着，自动恢复 */
    fun restore(svc: AccessibilityService) {
        if (isOn(svc) && bar == null) show(svc)
    }

    /** 按目标状态设置，不翻转。服务没连时返回当前实际状态 */
    fun setEnabled(svc: AccessibilityService, on: Boolean): Boolean {
        if (on == started()) {
            if (on) setOn(svc, true)
            return started()
        }
        return toggle(svc)
    }

    @Synchronized
    fun show(svc: AccessibilityService) {
        if (bar != null) return
        val manager = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = svc.resources.displayMetrics.density
        val dp = { v: Int -> (v * density).toInt() }

        val wrap = LinearLayout(svc)
        wrap.orientation = LinearLayout.HORIZONTAL
        wrap.gravity = Gravity.CENTER_VERTICAL
        wrap.setPadding(dp(12), dp(6), dp(6), dp(6))
        wrap.background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(0xE6222226.toInt())
            setStroke(dp(1), 0x55FFFFFF)
        }

        val grab = TextView(svc).apply {
            text = "抓"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        val web = TextView(svc).apply {
            text = "网"
            textSize = 15f
            setTextColor(0xFF7FD4FF.toInt())
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        val close = TextView(svc).apply {
            text = "×"
            textSize = 17f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(dp(8), 0, dp(8), dp(2))
        }
        wrap.addView(grab)
        wrap.addView(web)
        wrap.addView(close)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = svc.resources.displayMetrics.widthPixels - dp(96)
        lp.y = dp(160)

        grab.setOnClickListener { grabNodes(svc) }
        web.setOnClickListener { grabWeb(svc) }
        close.setOnClickListener {
            hide(svc)
            setOn(svc, false)
            toast(svc, "抓取球已关，回 App 里可以再开")
        }

        wrap.setOnTouchListener { _, e ->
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
                        try {
                            manager.updateViewLayout(wrap, lp)
                        } catch (t: Throwable) {
                            // 窗口已被移除，忽略
                        }
                    }
                }
            }
            dragging
        }

        try {
            manager.addView(wrap, lp)
            bar = wrap
            params = lp
            wm = manager
            ShellLog.add("抓取球已显示")
        } catch (t: Throwable) {
            ShellLog.add("抓取球显示失败：${t.message}")
            toast(svc, "抓取球显示失败：" + t.message)
        }
    }

    @Synchronized
    fun hide(ctx: Context) {
        val v = bar ?: return
        try {
            wm?.removeView(v)
        } catch (t: Throwable) {
            // 已经被系统移除
        }
        bar = null
        params = null
        wm = null
    }

    // ---------------- 两种抓取 ----------------

    /** 抓原生控件树 */
    private fun grabNodes(svc: AccessibilityService) {
        val root = try {
            svc.rootInActiveWindow
        } catch (t: Throwable) {
            null
        }
        val pkg = root?.packageName?.toString() ?: svc.packageName
        val dm = svc.resources.displayMetrics
        val text = NodeDump.dump(root, pkg, dm.widthPixels, dm.heightPixels)
        deliver(svc, "node", pkg, text, root == null)
    }

    /** 抓网页内容：先给 WebView 打焦点再读 */
    private fun grabWeb(svc: AccessibilityService) {
        toast(svc, "正在读网页内容…")
        Thread {
            val text = try {
                WebDump.dump(svc)
            } catch (t: Throwable) {
                ShellLog.add("网页抓取失败：" + t.message)
                toastAsync(svc, "网页抓取失败：" + t.message)
                return@Thread
            }
            val pkg = svc.rootInActiveWindow?.packageName?.toString() ?: svc.packageName
            deliver(svc, "web", pkg, text, false)
        }.start()
    }

    /** 统一出口：剪贴板 + 本地 + 上云 */
    private fun deliver(svc: AccessibilityService, prefix: String, pkg: String, text: String, empty: Boolean) {
        val name = DumpUploader.stampName(prefix, pkg)
        copy(svc, text)
        val saved = DumpUploader.saveLocal(svc, name, text) != null

        if (empty) {
            toastAsync(svc, "没拿到无障碍树（已复制 ${text.length} 字）")
            ShellLog.add("抓取失败：$pkg 当前窗口没有树")
            return
        }

        toastAsync(svc, "已复制 ${text.length} 字，${if (saved) "本地已存" else "本地写入失败"}，正在上云")
        ShellLog.add("抓取 $pkg → $name（${text.length} 字）")

        DumpUploader.uploadAsync(name, text) { ok, n ->
            toastAsync(svc, if (ok) "已上云 $n" else "上云失败，本地有留存")
        }
    }

    private fun copy(ctx: Context, text: String) {
        try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("node_dump", text))
        } catch (t: Throwable) {
            ShellLog.add("复制失败：${t.message}")
        }
    }

    private fun toast(ctx: Context, msg: String) {
        try {
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            // 后台线程里调也会被这里兜住
        }
    }

    private fun toastAsync(ctx: Context, msg: String) {
        main.post { toast(ctx, msg) }
    }
}