package com.zidongqiao.shell.core

import android.content.Context
import com.zidongqiao.shell.accessibility.FloatStatus
import com.zidongqiao.shell.bridge.ScriptBridge
import com.zidongqiao.shell.bridge.ScriptStop
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import org.mozilla.javascript.Context as RhinoContext

/**
 * 脚本运行时。用 Rhino 解释执行 JS，一个项目一条线程，互不干扰。
 *
 * 三个必须知道的约束：
 *  1. Android 上没有 JIT 编译条件，Rhino 只能跑解释模式（optimizationLevel = -1）。
 *  2. 解释模式仍然支持指令计数回调，靠它才能停住脚本里的死循环。
 *  3. Context 不能跨线程复用，每条脚本线程自己 enter / exit。
 *
 * 桥接刻意不用 Context.javaToJS 注入 Java 对象。
 * 那条路会走 Rhino 的 NativeJavaObject → BeanProperties，而 BeanProperties 依赖
 * java.beans，Android 没有这个包，一碰就是 NoClassDefFoundError，直接崩进程。
 * 所以所有能力都用 BaseFunction 手搓成纯 Rhino 函数，一个 Java 反射都不走。
 */
class JsEngine(
    private val appContext: Context,
    private val log: (level: String, source: String, msg: String) -> Unit
) : ScriptEngine {

    private class Run(
        val thread: Thread,
        @Volatile var stop: Boolean = false
    )

    private val runs = ConcurrentHashMap<String, Run>()

    /** 用户主动点了停的标记。有这个标记就不自动重启，别跟人对着干 */
    private val stopRequested = ConcurrentHashMap.newKeySet<String>()

    /** 自动重启次数。跑得够久就清零重新给机会 */
    private val restarts = ConcurrentHashMap<String, Int>()

    private val _running = MutableStateFlow<Set<String>>(emptySet())
    override val running: StateFlow<Set<String>> = _running.asStateFlow()

    // ---------------- 对外接口 ----------------

    override fun load(projectId: String, scriptDir: File) {
        // 脚本目录由 ScriptStore 负责准备，这里不重复做
    }

    override fun start(projectId: String) {
        if (runs.containsKey(projectId)) {
            log("WARN", projectId, "已在运行，忽略重复启动")
            return
        }
        stopRequested.remove(projectId)
        val dir = ScriptStore.scriptDir(appContext, projectId)
        val main = File(dir, "main.js")
        if (!main.exists()) {
            log("ERR", projectId, "脚本缺失：${main.absolutePath}")
            return
        }
        val code = try {
            main.readText(Charsets.UTF_8)
        } catch (e: Exception) {
            log("ERR", projectId, "脚本读取失败：${e.message}")
            return
        }

        val bridge = ScriptBridge(
            service = { com.zidongqiao.shell.accessibility.AutoAccessibilityService.instance },
            log = { level, msg -> log(level, projectId, msg) },
            projectId = projectId,
            appContext = appContext,
            stopFlag = { runs[projectId]?.stop ?: true },
            stopSelf = { stop(projectId) }
        )

        val thread = Thread({
            var crash: String? = null
            val startedAt = System.currentTimeMillis()
            try {
                // 先验一下 Rhino 在这台机器上到底能不能起来。
                // 起不来就写日志收工，别让 Error 一路逃到进程层把 App 带走。
                val smoke = smokeTest()
                if (smoke != null) {
                    log("ERR", projectId, "Rhino 自检失败：" + smoke)
                    crash = "Rhino 自检失败"
                    return@Thread
                }
                if (!execute(projectId, code, bridge, main.absolutePath)) {
                    crash = "脚本内部异常"
                }
            } catch (t: Throwable) {
                // 连 Error 一起兜。脚本里任何东西炸掉都不能把整个 App 带走。
                crash = describe(t)
                log("ERR", projectId, "脚本线程异常逃逸：" + describe(t))
            } finally {
                runs.remove(projectId)
                _running.value = _running.value - projectId
                FloatStatus.bindStop(null)
                log("INFO", projectId, "脚本线程结束")
                afterDeath(projectId, crash, startedAt)
            }
        }, "js-$projectId")

        val run = Run(thread)
        runs[projectId] = run
        _running.value = _running.value + projectId
        // 状态条常驻左下角：绿点在跑、灰点结束、红点异常，点一下直接停
        FloatStatus.bindStop { stop(projectId) }
        FloatStatus.show("脚本启动")
        log("OK", projectId, "脚本已启动")
        try {
            thread.start()
        } catch (t: Throwable) {
            runs.remove(projectId)
            _running.value = _running.value - projectId
            log("ERR", projectId, "线程起不来：" + describe(t))
        }
    }

    override fun stop(projectId: String) {
        val r = runs[projectId]
        if (r == null) {
            log("WARN", projectId, "没有在跑的脚本")
            return
        }
        // 先记下「这是人点的停」，免得退出后被自动重启
        stopRequested.add(projectId)
        r.stop = true
        r.thread.interrupt()
        log("WARN", projectId, "已发出停止信号")
    }

    fun isRunning(projectId: String): Boolean = runs.containsKey(projectId)

    // ---------------- 执行 ----------------

    /**
     * Rhino 冒烟测试：起一个最小上下文，算个 1+1。
     * 返回 null 表示正常，返回字符串就是失败原因。
     * 在 Android 上最常炸的是缺 java.beans（BeanProperties 用到），
     * 以及优化器相关类在解释模式下的初始化问题。
     */
    private fun smokeTest(): String? {
        return try {
            val f = object : ContextFactory() {}
            val r = f.call { cx ->
                cx.optimizationLevel = -1
                cx.languageVersion = RhinoContext.VERSION_ES6
                val scope = cx.initStandardObjects()
                RhinoContext.toString(cx.evaluateString(scope, "1+1", "smoke", 1, null))
            }
            if (r == "2") null else "返回了 $r，不是 2"
        } catch (t: Throwable) {
            describe(t)
        }
    }

    /**
     * 跑脚本。返回 true 表示正常跑完或被用户停掉，false 表示内部抛了异常。
     * 上层靠这个返回值决定要不要自动重启，所以异常必须如实往上报，不能吞掉。
     */
    private fun execute(projectId: String, code: String, bridge: ScriptBridge, name: String): Boolean {
        val factory = StopAwareFactory(runs[projectId])
        try {
            factory.call { cx ->
                cx.optimizationLevel = -1
                cx.languageVersion = RhinoContext.VERSION_ES6
                // 每两万条指令检查一次停止标志，死循环也能被叫停
                cx.setInstructionObserverThreshold(20_000)

                val scope = cx.initStandardObjects()
                installConsole(cx, scope, projectId)
                installUi(cx, scope, bridge)
                cx.evaluateString(scope, SHIM, "shim", 1, null)
                cx.evaluateString(scope, code, name, 1, null)

                // 顶层跑完后，如果脚本定义了 run()，再调用一次
                val fn = scope.get("run", scope)
                if (fn is org.mozilla.javascript.Function) {
                    fn.call(cx, scope, scope, emptyArray())
                }
                null
            }
            // 跑到这里说明脚本自己走完了，不是被停也不是崩
            FloatStatus.finish("脚本结束")
            return true
        } catch (e: ScriptStop) {
            log("WARN", projectId, "脚本已停止")
            FloatStatus.finish("已停止")
            return true
        } catch (e: InterruptedException) {
            log("WARN", projectId, "脚本被中断")
            FloatStatus.finish("已停止")
            return true
        } catch (t: Throwable) {
            if (t is ScriptStop || t.cause is ScriptStop) {
                log("WARN", projectId, "脚本已停止")
                FloatStatus.finish("已停止")
                return true
            }
            // 停止时线程被 interrupt，异常链里会带 InterruptedException。
            // 这不是脚本算错了，按"已停止"处理，别报成异常
            if (containsInterrupt(t)) {
                log("WARN", projectId, "脚本已停止")
                FloatStatus.finish("已停止")
                return true
            }
            // 停止时给线程发 interrupt，中途可能冒出 InterruptedException 的包装。
            // 那不是崩溃，是正常停止，不能报成异常
            if (isInterrupt(t)) {
                log("WARN", projectId, "脚本已停止")
                FloatStatus.finish("已停止")
                return true
            }
            log("ERR", projectId, "脚本异常：" + describe(t))
            FloatStatus.fail("异常停止")
            return false
        }
    }

    /**
     * 脚本线程死掉后的善后。
     *
     * 分两类，这是关键：
     *  · 用户自己点的停、或者脚本正常跑完 —— 什么都不做。
     *  · 脚本内部抛异常 —— 只要无障碍还在，5 秒后自动拉起来，
     *    最多连续两次；跑够 3 分钟后再崩，次数清零重新给机会。
     *  · 无障碍服务都没了 —— 那是致命的，重启也读不到界面，直接不重启并写清楚原因。
     */
    private fun afterDeath(projectId: String, crash: String?, startedAt: Long) {
        if (crash == null) {
            restarts.remove(projectId)
            return
        }
        if (stopRequested.remove(projectId)) {
            // 用户点了停，别自动重启
            return
        }
        if (com.zidongqiao.shell.accessibility.AutoAccessibilityService.instance == null) {
            log("ERR", projectId, "无障碍服务不在了，重启也读不到界面，先停。去设置里重新打开无障碍")
            return
        }
        val lasted = System.currentTimeMillis() - startedAt
        var n = restarts[projectId] ?: 0
        if (lasted > 180_000) n = 0
        if (n >= 2) {
            log("ERR", projectId, "已自动重启 2 次仍然异常退出，不再重启。原因：" + crash)
            return
        }
        restarts[projectId] = n + 1
        log("WARN", projectId, "脚本异常退出（" + crash + "），5 秒后自动重启，第 " + (n + 1) + "/2 次")
        FloatStatus.show("异常退出，5 秒后重启")
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (runs.containsKey(projectId)) return@postDelayed
            if (com.zidongqiao.shell.accessibility.AutoAccessibilityService.instance == null) {
                log("ERR", projectId, "要重启时无障碍已经没了，放弃重启")
                return@postDelayed
            }
            log("INFO", projectId, "自动重启中…")
            start(projectId)
        }, 5000)
    }

    /** 把 throwable 连同最内层原因写清楚，崩了就靠这条日志定位 */
    /** 异常链里有没有 InterruptedException —— 有就说明是被停止打断的，不是崩溃 */
    private fun containsInterrupt(t: Throwable): Boolean {
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is InterruptedException) return true
            cur = cur.cause
            depth++
        }
        return false
    }

    /** 异常链里有没有 InterruptedException（停止时的正常现象） */
    private fun isInterrupt(t: Throwable): Boolean {
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is InterruptedException) return true
            cur = cur.cause
            depth++
        }
        return false
    }

    private fun describe(t: Throwable): String {
        val sb = StringBuilder()
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 4) {
            if (depth > 0) sb.append(" ← ")
            sb.append(cur.javaClass.simpleName).append(": ").append(cur.message ?: "无消息")
            cur = cur.cause
            depth++
        }
        return sb.toString()
    }

    // ---------------- 注入 ----------------

    private fun installConsole(cx: RhinoContext, scope: Scriptable, projectId: String) {
        val console = cx.newObject(scope)
        listOf("log", "info", "warn", "error", "debug").forEach { level ->
            ScriptableObject.putProperty(console, level, object : BaseFunction() {
                override fun call(
                    cx: RhinoContext,
                    scope: Scriptable,
                    thisObj: Scriptable,
                    args: Array<Any>
                ): Any {
                    val msg = args.joinToString(" ") { RhinoContext.toString(it) }
                    log(if (level == "error") "ERR" else "INFO", projectId, msg)
                    return RhinoContext.getUndefinedValue()
                }
            })
        }
        ScriptableObject.putProperty(scope, "console", console)
    }

    /**
     * 把桥接能力挂成一个纯 Rhino 对象 `ui`。
     * 每个方法都是 BaseFunction，参数从 args 里按位置取，走不到任何 Java 反射。
     */
    private fun installUi(cx: RhinoContext, scope: Scriptable, b: ScriptBridge) {
        val ui = cx.newObject(scope)

        fun def(name: String, body: (Array<Any>) -> Any?) {
            ScriptableObject.putProperty(ui, name, object : BaseFunction() {
                override fun call(
                    cx: RhinoContext,
                    scope: Scriptable,
                    thisObj: Scriptable,
                    args: Array<Any>
                ): Any? = body(args)

                override fun getFunctionName(): String = name
                override fun getArity(): Int = 0
            })
        }

        fun s(a: Array<Any>, i: Int): String =
            if (i < a.size) RhinoContext.toString(a[i]) else ""

        fun d(a: Array<Any>, i: Int, def: Double): Double =
            if (i < a.size) RhinoContext.toNumber(a[i]) else def

        // ---- 查找与点击 ----
        def("click") { a -> b.clickOf((0 until a.size).map { s(a, it) }.toTypedArray()) }
        def("exists") { a -> b.existsOf((0 until a.size).map { s(a, it) }.toTypedArray()) }
        def("clickId") { a -> b.clickId(s(a, 0)) }
        def("clickNear") { a -> b.clickNear(s(a, 0), s(a, 1)) }
        def("nodes") { a -> b.nodesOf((0 until a.size).map { s(a, it) }.toTypedArray()) }
        // 一次抄全屏，脚本拿这份清单自己做判断，省掉反复整树遍历
        def("screen") { b.screenOf() }
        def("tap") { a -> b.tap(d(a, 0, 0.0).toFloat(), d(a, 1, 0.0).toFloat()) }
        def("tapRect") { a ->
            b.tapRect(
                d(a, 0, 0.0).toInt(), d(a, 1, 0.0).toInt(),
                d(a, 2, 0.0).toInt(), d(a, 3, 0.0).toInt()
            )
        }

        // ---- 手势 ----
        def("swipe") { a ->
            b.swipe(
                d(a, 0, 0.5).toFloat(), d(a, 1, 0.7).toFloat(),
                d(a, 2, 0.5).toFloat(), d(a, 3, 0.3).toFloat(),
                d(a, 4, 320.0).toInt()
            )
        }
        def("swipeUp") { b.swipeUp() }
        def("swipeDown") { b.swipeDown() }
        def("back") { b.back() }
        def("smartBack") { b.smartBack() }
        def("waitLoad") { a -> b.waitLoad(d(a, 0, 800.0).toInt(), d(a, 1, 1800.0).toInt()) }
        def("home") { b.home() }

        // ---- 工具 ----
        def("sleep") { a -> b.sleep(d(a, 0, 0.0).toLong()); null }
        def("rand") { a -> b.rand(d(a, 0, 0.0).toInt(), d(a, 1, 0.0).toInt()) }
        def("param") { a -> b.param(s(a, 0), s(a, 1)) }
        def("params") { a -> b.paramsJson() }
        def("log") { a -> b.log(a.joinToString(" ") { RhinoContext.toString(it) }); null }
        def("toast") { a -> b.toast(a.joinToString(" ") { RhinoContext.toString(it) }); null }
        def("width") { b.screenWidth() }
        def("height") { b.screenHeight() }
        def("pkg") { b.foregroundPackage() }
        def("ready") { b.ready() }
        def("stop") { b.stop(); null }

        ScriptableObject.putProperty(scope, "ui", ui)
    }

    /**
     * 指令计数回调。解释模式下按阈值周期性触发，
     * 一旦当前线程被要求停止，就在这里抛出把脚本连根拔掉。
     */
    private class StopAwareFactory(private val run: Run?) : ContextFactory() {
        override fun observeInstructionCount(cx: RhinoContext, instructionCount: Int) {
            if (run == null || run.stop || Thread.currentThread().isInterrupted) {
                throw ScriptStop()
            }
        }
    }

    private companion object {
        /** 只留两个全局简写，其余全部挂在 ui 上 */
        val SHIM = """
            var log = function (m) { ui.log(String(m)); };
            var sleep = function (ms) { ui.sleep(ms); };
        """.trimIndent()
    }
}