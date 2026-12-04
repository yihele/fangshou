package com.zidongqiao.shell.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 把当前屏幕的无障碍节点树压成一行一个节点的纯文本，用于人工核对控件结构。
 * 只输出有信息量的节点：有文字、有描述、有点击、可编辑、可滚动、或者有子节点。
 *
 * 格式：
 *   ClassName #viewId text="..." cd="..." click [left,top][right,bottom]
 */
object NodeDump {

    private const val MAX_CHARS = 300_000

    fun dump(root: AccessibilityNodeInfo?, pkg: String, w: Int, h: Int): String {
        if (root == null) return "pkg=$pkg\nscreen=${w}x$h\nroot=null（当前窗口拿不到无障碍树）"
        val sb = StringBuilder(16384)
        sb.append("pkg=").append(pkg).append("\n")
        sb.append("screen=").append(w).append("x").append(h).append("\n")
        val r = Rect()
        walk(root, 0, sb, r)
        if (sb.length > MAX_CHARS) {
            sb.setLength(MAX_CHARS)
            sb.append("\n...（已截断）")
        }
        return sb.toString()
    }

    private fun walk(n: AccessibilityNodeInfo, depth: Int, sb: StringBuilder, r: Rect) {
        if (sb.length > MAX_CHARS) return

        val cls = n.className?.toString()?.substringAfterLast('.') ?: ""
        val txt = n.text?.toString()?.replace('\n', ' ') ?: ""
        val cd = n.contentDescription?.toString()?.replace('\n', ' ') ?: ""
        val rid = n.viewIdResourceName?.substringAfterLast('/') ?: ""
        val clickable = n.isClickable
        val editable = n.isEditable
        val scrollable = n.isScrollable
        val selected = n.isSelected
        val checkable = n.isCheckable
        val checked = n.isChecked
        val enabled = n.isEnabled

        val interesting = txt.isNotEmpty() || cd.isNotEmpty() || rid.isNotEmpty() ||
                clickable || editable || scrollable || selected || checkable || n.childCount > 0

        if (interesting) {
            n.getBoundsInScreen(r)
            for (i in 0 until depth) sb.append("  ")
            sb.append(cls)
            if (rid.isNotEmpty()) sb.append(" #").append(rid)
            if (txt.isNotEmpty()) sb.append(" text=\"").append(txt).append("\"")
            if (cd.isNotEmpty()) sb.append(" cd=\"").append(cd).append("\"")
            if (clickable) sb.append(" click")
            if (editable) sb.append(" edit")
            if (scrollable) sb.append(" scroll")
            if (selected) sb.append(" selected")
            if (checkable) sb.append(if (checked) " checked" else " unchecked")
            if (!enabled) sb.append(" disabled")
            sb.append(" [").append(r.left).append(',').append(r.top)
                .append("][").append(r.right).append(',').append(r.bottom).append("]")
            sb.append("\n")
        }

        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            walk(c, depth + 1, sb, r)
        }
    }
}