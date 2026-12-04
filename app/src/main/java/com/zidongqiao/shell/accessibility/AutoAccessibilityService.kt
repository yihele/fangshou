package com.zidongqiao.shell.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.random.Random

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

    /** 文本批量匹配，脚本写多套选择器兜底时用 */
    fun findFirst(vararg texts: String): AccessibilityNodeInfo? =
        texts.firstNotNullOfOrNull { findByText(it) }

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

    /** 屏幕坐标点击 */
    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** 滑动 */
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 320): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** 全局返回 */
    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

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