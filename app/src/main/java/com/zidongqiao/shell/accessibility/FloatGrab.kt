package com.zidongqiao.shell.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import com.zidongqiao.shell.core.DumpUploader
import com.zidongqiao.shell.core.Recorder
import com.zidongqiao.shell.core.ShellLog
import com.zidongqiao.shell.ui.screens.StepScreen

/**
 * 悬浮工具条。壳级功能，跟具体项目无关——任何 App 界面上都能用。
 *
 * 平时是一个小球，点开是一条工具条：
 *   抓（原生控件树）、网（H5 网页）、准星（取点写脚本）、等（插一段随机延迟）、
 *   滑（插一次随机上滑）、步（看已录的步骤）、×（关掉）
 *
 * 窗口类型用 TYPE_ACCESSIBILITY_OVERLAY，走无障碍服务自带的窗口权限，
 * 不需要用户再去设置里单独授权「显示在其他应用上层」。
 *
 * 抓住的东西一律：本地存档 → 剪贴板 → 自动上传 Gitee 的 dump 分支。
 */
object FloatGrab {

    private const val SP = "grab"
    private const val KEY_ON = "on"
    private const val KEY_WAIT_MIN = "wait_min"
    private const val KEY_WAIT_MAX = "wait_max"

    private var wrap: LinearLayout? = null
    private var ball: View? = null
    private var bar: LinearLayout? = null
    private var lp: WindowManager.LayoutParams? = null
    private var wm: WindowManager? = null

    private val main = Handler(Looper.getMainLooper())

    fun isOn(ctx: Context): Boolean = ctx.getSharedPreferences(SP, 0).getBoolean(KEY_ON, false)

    private fun setOn(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(SP, 0).edit().putBoolean(KEY_ON, on).apply()
    }

    fun started(): Boolean = wrap != null

    fun toggle(svc: AccessibilityService): Boolean {
        return if (wrap != null) {
            hide(svc)
            setOn(svc, false)
            FloatPick.hide()
            false
        } else {
            show(svc)
            setOn(svc, true)
            wrap != null
        }
    }

    /** 服务连上时如果上次是开着，自动恢复 */
    fun restore(svc: AccessibilityService) {
        if (isOn(svc) && wrap == null) show(svc)
    }

    /** 按目标状态设置，不翻转 */
    fun setEnabled(svc: AccessibilityService, on: Boolean): Boolean {
        if (on == started()) {
            if (on) setOn(svc, true)
            return started()
        }
        return toggle(svc)
    }

    // ---------------- 等待区间，设置页和工具条共用 ----------------

    fun waitRange(ctx: Context): Pair<Int, Int> {
        val sp = ctx.getSharedPreferences(SP, 0)
        val lo = sp.getInt(KEY_WAIT_MIN, 0)
        val hi = sp.getInt(KEY_WAIT_MAX, 3000)
        return if (hi < lo) lo to lo else lo to hi
    }

    fun setWaitRange(ctx: Context, min: Int, max: Int) {
        ctx.getSharedPreferences(SP, 0).edit()
            .putInt(KEY_WAIT_MIN, min.coerceAtLeast(0))
            .putInt(KEY_WAIT_MAX, max.coerceAtLeast(min))
            .apply()
    }

    @Synchronized
    fun show(svc: AccessibilityService) {
        if (wrap != null) return
        val manager = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val d = svc.resources.displayMetrics.density
        val dp = { v: Int -> (v * d).toInt() }

        val root = LinearLayout(svc).apply {
            orientation = LinearLayout.VERTICAL
        }

        // ---- 折叠态：一个小球 ----
        val dot = TextView(svc).apply {
            text = "手"
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xE62A7DFF.toInt())
                setStroke(dp(1), 0x88FFFFFF.toInt())
            }
        }
        val dotLp = LinearLayout.LayoutParams(dp(46), dp(46))
        root.addView(dot, dotLp)

        // ---- 展开态：横向工具条 ----
        val tools = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(4), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(0xE6222226.toInt())
                setStroke(dp(1), 0x55FFFFFF)
            }
            visibility = View.GONE
        }

        fun key(label: String, color: Int, size: Float = 14f): TextView = TextView(svc).apply {
            text = label
            textSize = size
            setTextColor(color)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }

        val kGrab = key("抓", Color.WHITE)
        val kWeb = key("网", 0xFF7FD4FF.toInt())
        val kPick = key("准星", 0xFFFF4D6A.toInt(), 13f)
        val kWait = key("等", 0xFFFFC24D.toInt())
        val kSwipe = key("滑", 0xFF9BE15D.toInt())
        val kStep = key("步0", 0xFFB0B0B0.toInt(), 12f)
        val kClose = key("×", 0xFFAAAAAA.toInt(), 16f)

        listOf(kGrab, kWeb, kPick, kWait, kSwipe, kStep, kClose).forEach { tools.addView(it) }
        root.addView(tools)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        params.x = svc.resources.displayMetrics.widthPixels - dp(70)
        params.y = dp(150)

        // 按键既能点也能拖：手指按在任意键上，动起来就是挪工具条，不动就是点它。
        // 不这么做的话，只有按键之间的缝隙能拖，实际根本拖不动。
        fun bindDrag(v: View, onClick: (() -> Unit)?) {
            var drag = false
            var sx = 0f
            var sy = 0f
            var ox = 0
            var oy = 0
            v.setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        drag = false
                        sx = e.rawX
                        sy = e.rawY
                        ox = params.x
                        oy = params.y
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - sx
                        val dy = e.rawY - sy
                        if (!drag && (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6))) drag = true
                        if (drag) {
                            val dm = svc.resources.displayMetrics
                            params.x = (ox + dx.toInt()).coerceIn(0, dm.widthPixels - dp(60))
                            params.y = (oy + dy.toInt()).coerceIn(0, dm.heightPixels - dp(60))
                            try {
                                manager.updateViewLayout(root, params)
                            } catch (t: Throwable) {
                                // 窗口已移除
                            }
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!drag) onClick?.invoke()
                    }
                }
                true
            }
        }

        fun refreshSteps() {
            val p = FloatPick.targetProject(svc)
            val n = if (p.isBlank()) 0 else Recorder.list(svc, p).size
            kStep.text = "步$n"
        }
        refreshSteps()

        bindDrag(dot) {
            dot.visibility = View.GONE
            tools.visibility = View.VISIBLE
            refreshSteps()
        }
        bindDrag(tools, null)

        bindDrag(kStep) {
            if (FloatPick.targetProject(svc).isBlank()) {
                toast(svc, "先在设置里选一个目标项目")
                return@bindDrag
            }
            try {
                val i = Intent(svc, StepScreen::class.java)
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                svc.startActivity(i)
            } catch (t: Throwable) {
                ShellLog.add("打开步骤页失败：" + t.message)
            }
        }

        bindDrag(kGrab) { grabNodes(svc) }
        bindDrag(kWeb) { grabWeb(svc) }
        bindDrag(kPick) {
            if (FloatPick.started()) {
                FloatPick.hide()
                toast(svc, "准星已收起")
            } else {
                FloatPick.show(svc)
                toast(svc, "把准星拖到要点的控件上，按一下")
            }
        }
        bindDrag(kWait) {
            val p = FloatPick.targetProject(svc)
            if (p.isBlank()) {
                toast(svc, "先选目标项目")
                return@bindDrag
            }
            val (lo, hi) = waitRange(svc)
            Recorder.append(
                svc, p, Recorder.KIND_WAIT,
                "ui.sleep(ui.rand($lo, $hi));",
                "等待 ${lo}~${hi} 毫秒"
            )
            refreshSteps()
            toast(svc, "已插入等待 ${lo}~${hi}ms")
            ShellLog.add("[$p] 记下一步等待 ${lo}~${hi}ms")
        }
        bindDrag(kSwipe) {
            val p = FloatPick.targetProject(svc)
            if (p.isBlank()) {
                toast(svc, "先选目标项目")
                return@bindDrag
            }
            Recorder.append(svc, p, Recorder.KIND_SWIPE, "ui.swipeUp();", "随机上滑一次")
            refreshSteps()
            toast(svc, "已插入上滑")
            ShellLog.add("[$p] 记下一步上滑")
        }
        bindDrag(kClose) {
            hide(svc)
            setOn(svc, false)
            FloatPick.hide()
            toast(svc, "工具条已关，回 App 里可以再开")
        }

        try {
            manager.addView(root, params)
            wrap = root
            ball = dot
            bar = tools
            lp = params
            wm = manager
            ShellLog.add("工具条已显示")
        } catch (t: Throwable) {
            ShellLog.add("工具条显示失败：${t.message}")
            toast(svc, "工具条显示失败：" + t.message)
        }
    }

    /** 步骤数变了，工具条上的计数跟着跳 */
    fun refreshStepCount(ctx: Context) {
        main.post {
            val p = FloatPick.targetProject(ctx)
            val n = if (p.isBlank()) 0 else Recorder.list(ctx, p).size
            (bar?.getChildAt(5) as? TextView)?.text = "步$n"
        }
    }

    @Synchronized
    fun hide(ctx: Context) {
        val v = wrap ?: return
        try {
            wm?.removeView(v)
        } catch (t: Throwable) {
            // 已经被系统移除
        }
        wrap = null
        ball = null
        bar = null
        lp = null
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