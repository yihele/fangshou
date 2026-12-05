package com.zidongqiao.shell.bridge

import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.zidongqiao.shell.accessibility.AutoAccessibilityService
import com.zidongqiao.shell.accessibility.FloatStatus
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

    /**
     * 锚点定位点击：同一个按钮在一屏上有好几个（比如五个「领福利」），
     * 光靠按钮文本会点错，必须先靠锚点文本缩到那张卡片上，再在卡片里找按钮。
     *
     * 做法是从锚点节点往上爬，找到第一个「自己下面能找到目标文本」的祖先，
     * 那个祖先就是这张卡片的容器。然后再在容器里点目标。
     *
     * 爬升上限 8 层，再往上就爬到根节点了，那时候等于没定位，直接放弃。
     */
    fun clickNear(anchor: String, target: String): Boolean {
        gate()
        val svc = service() ?: return false
        if (anchor.isBlank() || target.isBlank()) return false

        var up = svc.findByText(anchor)
        if (up == null) {
            log("WARN", "锚点未找到：$anchor")
            return false
        }
        var depth = 0
        while (up != null && depth <= 8) {
            val hit = svc.findByTextIn(up, target)
            if (hit != null) {
                val ok = svc.clickNode(svc.clickableAncestor(hit))
                log(
                    if (ok) "OK" else "WARN",
                    "锚点「$anchor」下点击「$target」${if (ok) "成功" else "失败"}（爬升 $depth 层）"
                )
                return ok
            }
            up = up.parent
            depth++
        }
        log("WARN", "在锚点「$anchor」附近没找到「$target」")
        return false
    }

    /** 坐标点击，脚本兜底用 */
    fun tap(x: Float, y: Float): Boolean {
        gate()
        return service()?.tap(x, y) ?: false
    }

    /**
     * 按文本找节点，返回 JSON 数组字符串，形如
     * [{"t":"领福利","x1":849,"y1":654,"x2":1042,"y2":750,"on":true}]
     *
     * on 表示这块区域和屏幕可视区有没有交集 —— H5 页面的整页坐标会远超屏幕高度，
     * 不在可视区的节点点了是白发，脚本必须靠这个字段先筛一遍。
     * 多个文本一起传时按顺序依次收集，结果合并。
     */
    fun nodesOf(args: Array<Any>): String {
        gate()
        val texts = args.map { it.toString() }.filter { it.isNotEmpty() }
        if (texts.isEmpty()) return "[]"
        val svc = service() ?: return "[]"
        val dm = svc.resources.displayMetrics
        val sw = dm.widthPixels
        val sh = dm.heightPixels

        val rect = Rect()
        val sb = StringBuilder("[")
        var first = true
        for (t in texts) {
            for (n in svc.findAllByText(t)) {
                n.getBoundsInScreen(rect)
                val w = rect.width()
                val h = rect.height()
                if (w <= 0 || h <= 0) continue
                val onScreen = rect.bottom > 0 && rect.top < sh && rect.right > 0 && rect.left < sw
                if (!first) sb.append(',')
                first = false
                sb.append("{\"t\":\"").append(jsonEscape(n.text?.toString() ?: n.contentDescription?.toString() ?: ""))
                sb.append("\",\"x1\":").append(rect.left)
                sb.append(",\"y1\":").append(rect.top)
                sb.append(",\"x2\":").append(rect.right)
                sb.append(",\"y2\":").append(rect.bottom)
                sb.append(",\"on\":").append(onScreen)
                sb.append('}')
            }
        }
        return sb.append(']').toString()
    }

    /**
     * 在一块矩形里随机点，内缩 25% 再取点。
     * 用于「已经知道按钮在哪一块，但不想每次都点同一个像素」的场景。
     */
    fun tapRect(x1: Int, y1: Int, x2: Int, y2: Int): Boolean {
        gate()
        val svc = service() ?: return false
        val left = minOf(x1, x2)
        val right = maxOf(x1, x2)
        val top = minOf(y1, y2)
        val bottom = maxOf(y1, y2)
        if (right - left < 8 || bottom - top < 8) return false
        val ix = ((right - left) * 0.25f).toInt()
        val iy = ((bottom - top) * 0.25f).toInt()
        val x = Random.nextInt(left + ix, right - ix + 1).toFloat()
        val y = Random.nextInt(top + iy, bottom - iy + 1).toFloat()
        return svc.tap(x, y)
    }

    private fun jsonEscape(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c < ' ') sb.append(' ') else sb.append(c)
            }
        }
        return sb.toString()
    }

    /**
     * 一次把整屏带文字的控件全抄回来，给脚本当「清单」用。
     *
     * 为什么要这个：脚本每判断一件事，原来的做法是单独查一次关键词，
     * 每次都从根节点重新走一遍整棵树，而且「查不到」是最坏情况——必须走完全程。
     * 一个循环里要判断六七件事，就是走六七趟，广告页那种页面一趟就一两秒，
     * 线程被自己的查询占死，表现就是脚本卡住不动。
     *
     * 这里一趟走完，把文字和位置一起带回去，脚本在本地对清单做判断，
     * 一趟顶原来六七趟。
     *
     * limit 是护栏：页面控件多到离谱时走到上限就停，宁可少抄也不要卡死。
     */
    fun screenOf(limit: Int = 800): String {
        gate()
        val svc = service() ?: return "[]"
        val dm = svc.resources.displayMetrics
        val sw = dm.widthPixels
        val sh = dm.heightPixels
        val top = svc.rootInActiveWindow ?: return "[]"

        val rect = Rect()
        val sb = StringBuilder("[")
        var first = true
        var count = 0
        val queue = ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
        queue.add(top)
        while (queue.isNotEmpty() && count < limit) {
            val n = queue.removeFirst()
            val t = n.text?.toString() ?: n.contentDescription?.toString() ?: ""
            if (t.isNotEmpty()) {
                n.getBoundsInScreen(rect)
                val w = rect.width()
                val h = rect.height()
                if (w > 0 && h > 0) {
                    val onScreen = rect.bottom > 0 && rect.top < sh && rect.right > 0 && rect.left < sw
                    if (!first) sb.append(',')
                    first = false
                    sb.append("{\"t\":\"").append(jsonEscape(t))
                    sb.append("\",\"x1\":").append(rect.left)
                    sb.append(",\"y1\":").append(rect.top)
                    sb.append(",\"x2\":").append(rect.right)
                    sb.append(",\"y2\":").append(rect.bottom)
                    sb.append(",\"on\":").append(onScreen)
                    sb.append('}')
                    count++
                }
            }
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it) }
            }
        }
        return sb.append(']').toString()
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

    /**
     * 智能退一步：挽留弹窗点「坚持离开」、推广落地页点左上角箭头，
     * 普通页面先找自带返回按钮，最后才用系统返回。只退一步，退完由脚本自己看页面。
     */
    fun smartBack(): Boolean {
        gate()
        return service()?.smartBackOnce() ?: false
    }

    /** 等页面稳定。页面刚切完就去读控件树，拿到的多半是残缺的 */
    fun waitLoad(minMs: Int, maxMs: Int): Boolean {
        gate()
        val lo = minMs.coerceIn(0, 30_000)
        val hi = maxMs.coerceAtLeast(lo).coerceIn(0, 30_000)
        sleep(if (hi == lo) lo.toLong() else Random.nextLong(lo.toLong(), hi.toLong()).coerceAtLeast(1L))
        return true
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
            try {
                Thread.sleep(step)
            } catch (e: InterruptedException) {
                // 停止按钮会给脚本线程发 interrupt。原来是让 InterruptedException
                // 直接穿过 Rhino 的调用栈，最后冒成 ClassCastException 报"脚本异常"。
                // 这里就地转成正常的"已停止"，走正常的停止分支
                throw ScriptStop()
            }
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

    /**
     * 屏幕上的气泡提示，给用户看脚本现在在干什么。
     * Toast 必须在主线程弹，脚本线程直接 post 过去，不阻塞脚本。
     * 同时写一份到日志页，两边都能对上。
     */
    fun toast(msg: String) {
        log("INFO", msg)
        val text = msg.take(60)
        // 先走无障碍状态条（脚本运行时壳在后台，系统 Toast 会被拦），
        // 服务没起来或加不上窗口时才退回系统 Toast
        if (FloatStatus.show(text)) return
        mainHandler.post {
            try {
                Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                // 个别系统禁后台 Toast，失败就算了，日志里还有
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 屏幕宽高，坐标换算用 */
    fun screenWidth(): Int = service()?.resources?.displayMetrics?.widthPixels ?: 0
    fun screenHeight(): Int = service()?.resources?.displayMetrics?.heightPixels ?: 0

    /**
     * 当前前台应用包名。
     * 优先读活动窗口，而不是「最后一个无障碍事件」——
     * 事件是滞后的，脚本刚起来时可能还停在壳自己身上。
     */
    fun foregroundPackage(): String =
        service()?.rootInActiveWindow?.packageName?.toString()
            ?: AutoAccessibilityService.lastEventPackage.orEmpty()

    /** 脚本主动结束自己 */
    fun stop() {
        log("WARN", "脚本主动停止")
        stopSelf()
    }

    /** 无障碍服务是否已连接 */
    fun ready(): Boolean = AutoAccessibilityService.isConnected
}