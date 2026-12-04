package com.zidongqiao.shell.bridge

import android.content.Context
import com.zidongqiao.shell.accessibility.AutoAccessibilityService
import com.zidongqiao.shell.core.ParamStore
import kotlin.random.Random

/**
 * 脚本停止信号。Rhino 不能从外部强杀线程，所以每个动作前都查停止标志，
 * 一旦置位就抛出，沿调用栈一路退出脚本。
 */
class ScriptStop : RuntimeException("脚本已停止")

/**
 * 脚本可调用的全部原子能力。引擎把它注入成 JS 全局 `ui`。
 *
 * 两条设计原则：
 *  1. 只做「怎么做」，不做「做什么」——业务顺序全部由热更的 JS 决定
 *  2. 每个动作前过闸门，点暂停能立刻停下，不会卡在 sleep 里干等
 */
class ScriptBridge(
    private val service: () -> AutoAccessibilityService?,
    private val log: (level: String, msg: String) -> Unit,
    private val projectId: String,
    private val appContext: Context,
    private val stopFlag: () -> Boolean,
    private val stopSelf: () -> Unit
) {

    /** 每个动作前的闸门 */
    private fun gate() {
        if (stopFlag()) throw ScriptStop()
    }

    // ---------------- 查找与点击 ----------------

    /**
     * JS 侧统一走这个：click("文案A","文案B") 由 JS 包装层打包成数组传进来。
     * 用 Array<Any> 而不是 vararg，是因为 Rhino 对 Java 可变参数的支持不稳。
     */
    fun clickOf(args: Array<Any>): Boolean {
        gate()
        val texts = args.map { it.toString() }.filter { it.isNotEmpty() }
        if (texts.isEmpty()) return false
        val svc = service() ?: run {
            log("ERR", "无障碍服务未连接")
            return false
        }
        val node = svc.findFirst(*texts.toTypedArray()) ?: run {
            log("WARN", "未匹配到：${texts.joinToString(" / ")}")
            return false
        }
        val ok = svc.clickNode(node)
        log(if (ok) "OK" else "WARN", "点击「${node.text ?: node.contentDescription}」${if (ok) "成功" else "失败"}")
        return ok
    }

    fun existsOf(args: Array<Any>): Boolean {
        gate()
        val texts = args.map { it.toString() }.filter { it.isNotEmpty() }
        if (texts.isEmpty()) return false
        return service()?.findFirst(*texts.toTypedArray()) != null
    }

    /** 按控件 id 点击，完整 id，例如 com.kuaishou.nebula:id/reward */
    fun clickId(id: String): Boolean {
        gate()
        val svc = service() ?: return false
        val node = svc.findById(id) ?: run {
            log("WARN", "未找到控件 $id")
            return false
        }
        return svc.clickNode(node)
    }

    /** 坐标点击，脚本兜底用 */
    fun tap(x: Float, y: Float): Boolean {
        gate()
        return service()?.tap(x, y) ?: false
    }

    // ---------------- 手势 ----------------

    /** 带参数的滑动，坐标按屏幕比例给（0~1），换机型不用改脚本 */
    fun swipe(sx: Float, sy: Float, ex: Float, ey: Float, durationMs: Int): Boolean {
        gate()
        val svc = service() ?: return false
        val dm = svc.resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        return svc.swipe(sx * w, sy * h, ex * w, ey * h, durationMs.toLong().coerceIn(80L, 2000L))
    }

    /**
     * 上滑浏览。起止点、时长全部带随机，避免每次轨迹一模一样。
     * 纵向 0.68~0.78 高度滑到 0.26~0.36 高度。
     */
    fun swipeUp(): Boolean {
        gate()
        val y1 = 0.68f + Random.nextFloat() * 0.10f
        val y2 = 0.26f + Random.nextFloat() * 0.10f
        val x = 0.42f + Random.nextFloat() * 0.16f
        val dur = 260 + Random.nextInt(0, 220)
        return swipe(x, y1, x + (Random.nextFloat() - 0.5f) * 0.08f, y2, dur)
    }

    fun swipeDown(): Boolean {
        gate()
        val y1 = 0.26f + Random.nextFloat() * 0.10f
        val y2 = 0.68f + Random.nextFloat() * 0.10f
        val x = 0.42f + Random.nextFloat() * 0.16f
        val dur = 260 + Random.nextInt(0, 220)
        return swipe(x, y1, x, y2, dur)
    }

    /** 全局返回键 */
    fun back(): Boolean {
        gate()
        return service()?.back() ?: false
    }

    fun home(): Boolean {
        gate()
        return service()?.home() ?: false
    }

    // ---------------- 工具 ----------------

    /** 阻塞等待；分片检查停止标志，长等待也能被立刻打断 */
    fun sleep(ms: Long) {
        val total = ms.coerceIn(0, 120_000)
        var done = 0L
        while (done < total) {
            gate()
            val step = minOf(100L, total - done)
            Thread.sleep(step)
            done += step
        }
    }

    /** 区间随机毫秒 */
    fun rand(min: Int, max: Int): Int = if (max <= min) min else Random.nextInt(min, max)

    /** 读项目参数，没配过就用默认值 */
    fun param(key: String, def: String): String =
        ParamStore.get(appContext, projectId, key, def)

    /** 全部参数拼成 JSON 字符串，脚本自己 JSON.parse */
    fun paramsJson(): String {
        val map = ParamStore.all(appContext, projectId)
        val sb = StringBuilder("{")
        map.entries.forEachIndexed { i, (k, v) ->
            if (i > 0) sb.append(',')
            sb.append('"').append(k.replace("\\", "\\\\").replace("\"", "\\\"")).append("\":\"")
            sb.append(v.replace("\\", "\\\\").replace("\"", "\\\"")).append('"')
        }
        return sb.append('}').toString()
    }

    fun log(msg: String) = log("INFO", msg)

    /** 屏幕宽高，坐标换算用 */
    fun screenWidth(): Int = service()?.resources?.displayMetrics?.widthPixels ?: 0
    fun screenHeight(): Int = service()?.resources?.displayMetrics?.heightPixels ?: 0

    /** 当前前台应用包名 */
    fun foregroundPackage(): String = AutoAccessibilityService.lastEventPackage.orEmpty()

    /** 脚本主动结束自己 */
    fun stop() {
        log("WARN", "脚本主动停止")
        stopSelf()
    }

    /** 无障碍服务是否已连接 */
    fun ready(): Boolean = AutoAccessibilityService.isConnected
}