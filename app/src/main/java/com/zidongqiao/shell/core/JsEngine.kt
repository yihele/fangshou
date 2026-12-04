package com.zidongqiao.shell.core

import android.content.Context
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
 * 几个必须知道的约束：
 *  1. Android 上没有 JIT 编译条件，Rhino 只能跑解释模式（optimizationLevel = -1），
 *     速度大约是桌面的三分之一，对操作手机的节奏完全够用。
 *  2. 解释模式仍然支持指令计数回调，靠它才能停住脚本里的死循环。
 *  3. Context 不能跨线程复用，每条脚本线程自己 enter / exit。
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

        val holder = arrayOfNulls<Run>(1)
        val thread = Thread({
            try {
                execute(projectId, code, bridge, main.absolutePath)
            } finally {
                runs.remove(projectId)
                _running.value = _running.value - projectId
                log("INFO", projectId, "脚本线程结束")
            }
        }, "js-$projectId")

        val run = Run(thread)
        holder[0] = run
        runs[projectId] = run
        _running.value = _running.value + projectId
        log("OK", projectId, "脚本已启动")
        thread.start()
    }

    override fun stop(projectId: String) {
        val r = runs[projectId]
        if (r == null) {
            log("WARN", projectId, "没有在跑的脚本")
            return
        }
        r.stop = true
        r.thread.interrupt()
        log("WARN", projectId, "已发出停止信号")
    }

    fun isRunning(projectId: String): Boolean = runs.containsKey(projectId)

    // ---------------- 执行 ----------------

    private fun execute(projectId: String, code: String, bridge: ScriptBridge, name: String) {
        val factory = StopAwareFactory(runs[projectId])
        try {
            factory.call { cx ->
                cx.optimizationLevel = -1
                cx.languageVersion = RhinoContext.VERSION_ES6
                // 每两万条指令检查一次停止标志，死循环也能被叫停
                cx.setInstructionObserverThreshold(20_000)

                val scope = cx.initStandardObjects()
                installConsole(cx, scope, projectId)
                ScriptableObject.putProperty(scope, "__b", RhinoContext.javaToJS(bridge, scope))
                cx.evaluateString(scope, BRIDGE_SHIM, "bridge-shim", 1, null)
                cx.evaluateString(scope, code, name, 1, null)

                // 顶层跑完后，如果脚本定义了 run()，再调用一次
                val fn = scope.get("run", scope)
                if (fn is org.mozilla.javascript.Function) {
                    fn.call(cx, scope, scope, emptyArray())
                }
                null
            }
        } catch (e: ScriptStop) {
            log("WARN", projectId, "脚本已停止")
        } catch (e: InterruptedException) {
            log("WARN", projectId, "脚本被中断")
        } catch (e: Exception) {
            val cause = e.cause
            if (cause is ScriptStop || e is ScriptStop) {
                log("WARN", projectId, "脚本已停止")
            } else {
                log("ERR", projectId, "脚本异常：${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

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
     * 把 Kotlin 桥接对象包成 JS 里好用的 `ui`。
     * 包装的目的只有一个：把可变参数转成真数组，Rhino 调 Java 可变参数不稳。
     */
    private companion object {
        val BRIDGE_SHIM = """
            var ui = {
              click: function () {
                var a = [];
                for (var i = 0; i < arguments.length; i++) a.push(String(arguments[i]));
                return __b.clickOf(a);
              },
              exists: function () {
                var a = [];
                for (var i = 0; i < arguments.length; i++) a.push(String(arguments[i]));
                return __b.existsOf(a);
              },
              clickId: function (id) { return __b.clickId(String(id)); },
              clickNear: function (anchor, target) {
                return __b.clickNear(String(anchor), String(target));
              },
              nodes: function () {
                var a = [];
                for (var i = 0; i < arguments.length; i++) a.push(String(arguments[i]));
                return JSON.parse(__b.nodesOf(a));
              },
              tapRect: function (x1, y1, x2, y2) {
                return __b.tapRect(Number(x1), Number(y1), Number(x2), Number(y2));
              },
              tap: function (x, y) { return __b.tap(Number(x), Number(y)); },
              swipe: function (a, b, c, d, e) {
                return __b.swipe(Number(a), Number(b), Number(c), Number(d), Number(e || 320));
              },
              swipeUp: function () { return __b.swipeUp(); },
              swipeDown: function () { return __b.swipeDown(); },
              back: function () { return __b.back(); },
              home: function () { return __b.home(); },
              sleep: function (ms) { __b.sleep(Number(ms)); },
              rand: function (a, b) { return __b.rand(Number(a), Number(b)); },
              param: function (k, d) {
                return __b.param(String(k), d === undefined || d === null ? '' : String(d));
              },
              params: function () { return JSON.parse(__b.paramsJson()); },
              log: function (m) { __b.log(String(m)); },
              width: function () { return __b.screenWidth(); },
              height: function () { return __b.screenHeight(); },
              pkg: function () { return __b.foregroundPackage(); },
              ready: function () { return __b.ready(); },
              stop: function () { __b.stop(); }
            };
            var log = function (m) { ui.log(m); };
            var sleep = function (ms) { ui.sleep(ms); };
        """.trimIndent()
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
}