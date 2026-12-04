package com.zidongqiao.shell.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.random.Random
import com.zidongqiao.shell.core.AccessibilityEntry

/** 准星反查的结果 */
data class HitNode(
    val text: String,
    val desc: String,
    val cls: String,
    val bounds: Rect,
    val clickableBounds: Rect,
    val hasClickable: Boolean
) {
    /** 用来定位的名字：优先 text，没文本就用 desc */
    val label: String get() = text.ifEmpty { desc }
}

/**
 * 执行层。壳里唯一真正碰界面的地方，脚本通过 [com.zidongqiao.shell.bridge.ScriptBridge] 调用。
 *
 * 这里只放与业务无关的原子能力：找节点、点节点、滑、返回、读文本。
 * 具体流程一律不写在这里，全部由热更脚本决定。
 */
class AutoAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        // 上次关掉之前是开着的，就自动恢复抓取球
        try {
            FloatGrab.restore(this)
        } catch (t: Throwable) {
            // 悬浮球起不来不能影响服务本身
        }
        // 用户刚从壳里跳去系统设置开的这个开关：开关一打开，就把壳的主界面拉回前台，
        // 省得压在系统设置里按好几次返回。不是从壳跳过去的不会动作
        try {
            AccessibilityEntry.backIfPending(this)
        } catch (t: Throwable) {
            // 跳不回来也不能影响服务本身
        }
        // 无障碍连上的这一刻把前台服务拉起来，给进程一个前台身份，降低被系统清理的概率。
        // 放在这里而不是 App.onCreate：此时进程有系统绑定的服务，不受后台启动前台服务的限制
        KeepAliveService.start(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 事件按需分发给脚本引擎；当前只保留最近一次事件供脚本查询
        event?.let { lastEventPackage = it.packageName?.toString() }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ---------------- 原子能力 ----------------

    /** 当前窗口根节点 */
    fun root(): AccessibilityNodeInfo? = rootInActiveWindow

    /** 按文本包含匹配，返回第一个可见节点 */
    fun findByText(text: String, contains: Boolean = true): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val exact = !contains
        return collect(root).firstOrNull { node ->
            val t = node.text?.toString().orEmpty()
            val d = node.contentDescription?.toString().orEmpty()
            val hit = t.contains(text) || d.contains(text)
            if (exact) t == text || d == text else hit
        }
    }

    /** 按控件 id 匹配（完整 id，形如 com.xxx:id/yyy） */
    fun findById(id: String): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return root.findAccessibilityNodeInfosByViewId(id)?.firstOrNull()
    }

    /** 按文本批量匹配，脚本写多套选择器兜底时用 */
    fun findFirst(vararg texts: String): AccessibilityNodeInfo? =
        texts.firstNotNullOfOrNull { findByText(it) }

    /** 按文本收集全部匹配节点，脚本按屏幕位置自己挑 */
    fun findAllByText(text: String, contains: Boolean = true): List<AccessibilityNodeInfo> {
        val root = rootInActiveWindow ?: return emptyList()
        val exact = !contains
        return collect(root).filter { node ->
            val t = node.text?.toString().orEmpty()
            val d = node.contentDescription?.toString().orEmpty()
            if (exact) t == text || d == text else t.contains(text) || d.contains(text)
        }.toList()
    }

    /** 同名节点有几个 */
    fun countByText(text: String): Int = findAllByText(text).count {
        val r = Rect()
        it.getBoundsInScreen(r)
        r.width() > 0 && r.height() > 0
    }

    /** 在某个子树里按文本找，锚点定位用 */
    fun findByTextIn(rootNode: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? =
        collect(rootNode).firstOrNull { node ->
            node.text?.toString().orEmpty().contains(text) ||
                    node.contentDescription?.toString().orEmpty().contains(text)
        }

    /** 从某个节点往上找最近的可点击祖先，找不到就返回自己 */
    fun clickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var n = node
        var depth = 0
        while (n != null && !n.isClickable && depth < 6) {
            n = n.parent
            depth++
        }
        return n ?: node
    }

    /**
     * 按屏幕坐标反查节点，也就是「这个点上盖着的是什么控件」。
     * 取面积最小的那个（树里越深的节点通常越小），再顺着往上找最近的可点击祖先。
     *
     * 这是取点的核心：准星落在哪，就查哪，不需要真的点下去。
     */
    fun hitTest(x: Int, y: Int): HitNode? {
        val root = rootInActiveWindow ?: return null
        val rect = Rect()
        var best: AccessibilityNodeInfo? = null
        var bestArea = Long.MAX_VALUE

        for (n in collect(root)) {
            n.getBoundsInScreen(rect)
            if (rect.width() <= 0 || rect.height() <= 0) continue
            if (x < rect.left || x >= rect.right || y < rect.top || y >= rect.bottom) continue
            // 排除壳自己的悬浮窗，不然准星会查到自己
            if (n.packageName?.toString() == packageName) continue
            val area = rect.width().toLong() * rect.height()
            if (area in 1 until bestArea) {
                bestArea = area
                best = n
            }
        }
        val target = best ?: return null

        val self = Rect().also { target.getBoundsInScreen(it) }
        // 往上找最近的可点击祖先；最多爬 6 层，防止爬到根上变成点全屏
        var clickable: AccessibilityNodeInfo? = target
        var depth = 0
        while (clickable != null && !clickable.isClickable && depth < 6) {
            clickable = clickable.parent
            depth++
        }
        val clickRect = Rect()
        if (clickable != null) {
            clickable.getBoundsInScreen(clickRect)
        }

        return HitNode(
            text = target.text?.toString().orEmpty(),
            desc = target.contentDescription?.toString().orEmpty(),
            cls = target.className?.toString().orEmpty(),
            bounds = self,
            clickableBounds = clickRect,
            hasClickable = clickable != null && clickRect.width() > 0
        )
    }

    /**
     * 点击节点。点的是节点自身 bounds 内的随机位置，避免每次都落在中心被判定为机器。
     */
    fun clickNode(node: AccessibilityNodeInfo?): Boolean {
        node ?: return false
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false
        // 内缩 30%，在这个区域内随机取点
        val insetX = (rect.width() * 0.3f).toInt()
        val insetY = (rect.height() * 0.3f).toInt()
        val x = Random.nextInt(rect.left + insetX, rect.right - insetX + 1).toFloat()
        val y = Random.nextInt(rect.top + insetY, rect.bottom - insetY + 1).toFloat()
        return tap(x, y)
    }

    /**
     * 屏幕坐标点击。
     * 坐标必须先在本地验一遍：算出来的 NaN / 越界坐标丢给 dispatchGesture，
     * 有的机型会直接抛异常，异常冒到脚本线程就是整个脚本停掉。
     */
    fun tap(x: Float, y: Float): Boolean {
        if (!validPoint(x, y)) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** 滑动 */
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 320): Boolean {
        if (!validPoint(x1, y1) || !validPoint(x2, y2)) return false
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** 坐标合法性：不能是 NaN / 无穷，也不能跑到屏幕外面 */
    private fun validPoint(x: Float, y: Float): Boolean {
        if (x.isNaN() || y.isNaN() || x.isInfinite() || y.isInfinite()) return false
        val dm = resources.displayMetrics
        return x >= 0f && y >= 0f && x <= dm.widthPixels && y <= dm.heightPixels
    }

    /** 全局返回 */
    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    /**
     * 智能退一步。只做一次，做完让调用方自己判断页面到哪了。
     *
     * 为什么不能所有页面都按系统返回：
     *  1. 快手里「别走！精品好书任你挑」那种挽留弹窗是模态层，系统返回对它无效，
     *     只能点「坚持离开」，点「换一批」会被塞另一本书，越跑越远。
     *  2. 小说推广落地页（顶部「免 · 看视频免广告」、底部「上滑继续观看视频」）
     *     按系统返回有时白屏或把整个插入式页面栈搞乱，得点左上角那个箭头。
     *
     * 顺序：挽留弹窗 → 落地页左上角箭头 → 页面上方的返回/关闭类按钮 → 系统返回。
     */
    fun smartBackOnce(): Boolean {
        // ① 挽留弹窗
        val leave = findByText("坚持离开")
        if (leave != null) {
            return clickNode(clickableAncestor(leave))
        }

        // ② 推广落地页：顶部「免」+「看视频免广告」或底部「上滑继续观看视频」
        val isLanding = findByText("看视频免广告") != null || findByText("上滑继续观看视频") != null
        val arrow = findTopButton("返回")
        if (isLanding) {
            if (arrow != null) return clickNode(clickableAncestor(arrow))
            return back()
        }

        // ③ 普通页面：先找自带的返回/关闭按钮，找不到再交给系统
        val own = arrow
            ?: findTopButton("关闭")
            ?: findTopButton("取消")
        if (own != null) return clickNode(clickableAncestor(own))
        return back()
    }

    /**
     * 在屏幕上半部分找带某个描述或文字的按钮。
     * 只认上半屏，是因为页面底部的「返回顶部」「关闭推荐」之类的字会把点击带偏。
     */
    fun findTopButton(label: String): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val rect = Rect()
        val topLimit = resources.displayMetrics.heightPixels / 2
        return collect(root).firstOrNull { node ->
            node.getBoundsInScreen(rect)
            if (rect.height() <= 0) return@firstOrNull false
            if (rect.top > topLimit) return@firstOrNull false
            val t = node.text?.toString().orEmpty()
            val d = node.contentDescription?.toString().orEmpty()
            t.contains(label) || d.contains(label)
        }
    }

    /** 遍历整棵节点树 */
    private fun collect(root: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            yield(node)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
    }

    companion object {
        @Volatile
        var instance: AutoAccessibilityService? = null
            private set

        @Volatile
        var lastEventPackage: String? = null

        val isConnected: Boolean get() = instance != null
    }
}