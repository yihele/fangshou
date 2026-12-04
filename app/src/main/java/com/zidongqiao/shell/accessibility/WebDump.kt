package com.zidongqiao.shell.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 网页（H5 / WebView）内容抓取。
 *
 * 和 NodeDump 的区别：
 * 1. 先给 WebView 打一次无障碍焦点再读。Chrome 内核的网页节点是懒加载的，
 *    不聚焦直接 dump 经常只拿到一个空壳。
 * 2. 找到 WebView 就只展开它的子树，避免原生外壳的噪音。
 * 3. 额外输出两份清单：按位置排序的纯文本、可点击元素。写脚本时直接能抄。
 * 4. 找不到 WebView 时明确写在文件头，不要让人误以为是没抓到。
 */
object WebDump {

    private const val MAX_NODES = 8000
    private const val MAX_CHARS = 500_000
    private const val MAX_WEBVIEW = 8

    fun dump(svc: AccessibilityService): String {
        val dm = svc.resources.displayMetrics
        val sb = StringBuilder(16384)

        var root = try {
            svc.rootInActiveWindow
        } catch (t: Throwable) {
            null
        }
        val pkg = root?.packageName?.toString() ?: "?"
        sb.append("pkg=").append(pkg).append("\n")
        sb.append("screen=").append(dm.widthPixels).append("x").append(dm.heightPixels).append("\n")

        if (root == null) {
            sb.append("root=null（当前窗口拿不到无障碍树，可能被系统限制）")
            return sb.toString()
        }

        // 第一遍找 WebView，打焦点让它把内部节点展开出来
        var webs = ArrayList<AccessibilityNodeInfo>()
        collectWeb(root, webs, 0)
        val firstRound = webs.size

        if (webs.isNotEmpty()) {
            for (w in webs) {
                try {
                    w.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
                } catch (t: Throwable) {
                    // 个别实现不支持，忽略
                }
            }
            try {
                Thread.sleep(320)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            root = try {
                svc.rootInActiveWindow
            } catch (t: Throwable) {
                root
            }
            webs = ArrayList()
            if (root != null) collectWeb(root, webs, 0)
        }

        sb.append("webview=").append(if (webs.isEmpty()) firstRound else webs.size).append("\n")

        if (webs.isEmpty()) {
            sb.append("note=这个页面没有找到 WebView 节点\n")
            sb.append("note=如果它确实是网页，说明这个 App 把网页内容对无障碍屏蔽了，")
            sb.append("这种情况下任何工具都读不到，只能靠截图识别\n")
        }

        val texts = ArrayList<TextItem>()
        val clicks = ArrayList<TextItem>()
        val counter = intArrayOf(0)

        sb.append("\n=== 结构 ===\n")
        if (webs.isNotEmpty()) {
            for (w in webs) {
                walk(w, 0, sb, texts, clicks, counter)
            }
        } else {
            // 没有 WebView 也照样把整棵树里有文字的节点整理出来，视频号/RN/Flutter 页面同样适用
            walk(root, 0, sb, texts, clicks, counter)
        }

        texts.sortWith(compareBy({ it.top }, { it.left }))
        sb.append("\n=== 文本（按 y 排序，共 ").append(texts.size).append(" 条）===\n")
        val seen = HashSet<String>()
        for (it in texts) {
            val key = it.top.toString() + "|" + it.text
            if (!seen.add(key)) continue
            sb.append('[').append(it.left).append(',').append(it.top).append("] ")
                .append(it.text).append('\n')
        }

        sb.append("\n=== 可点（共 ").append(clicks.size).append(" 处）===\n")
        val seen2 = HashSet<String>()
        for (it in clicks) {
            val key = it.top.toString() + "|" + it.left.toString() + "|" + it.text
            if (!seen2.add(key)) continue
            sb.append("[").append(it.left).append(',').append(it.top).append("][")
                .append(it.right).append(',').append(it.bottom).append("] ")
                .append(it.text).append('\n')
        }

        if (sb.length > MAX_CHARS) {
            sb.setLength(MAX_CHARS)
            sb.append("\n...（已截断）")
        }
        return sb.toString()
    }

    private class TextItem(val top: Int, val left: Int, val right: Int, val bottom: Int, val text: String)

    private fun collectWeb(n: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>, depth: Int) {
        if (n == null || depth > 80 || out.size >= MAX_WEBVIEW) return
        val cls = n.className?.toString() ?: ""
        if (cls.contains("WebView")) {
            out.add(n)
            return   // 找到就不再往下找，避免把内部同名节点重复算成多个网页
        }
        for (i in 0 until n.childCount) {
            collectWeb(n.getChild(i), out, depth + 1)
        }
    }

    private fun walk(
        n: AccessibilityNodeInfo?,
        depth: Int,
        sb: StringBuilder,
        texts: MutableList<TextItem>,
        clicks: MutableList<TextItem>,
        counter: IntArray
    ) {
        if (n == null || counter[0] >= MAX_NODES || sb.length > MAX_CHARS) return
        counter[0]++

        val cls = n.className?.toString()?.substringAfterLast('.') ?: ""
        val txt = n.text?.toString()?.replace('\n', ' ') ?: ""
        val cd = n.contentDescription?.toString()?.replace('\n', ' ') ?: ""
        val rid = n.viewIdResourceName?.substringAfterLast('/') ?: ""
        val clickable = n.isClickable
        val editable = n.isEditable
        val scrollable = n.isScrollable

        val interesting = txt.isNotEmpty() || cd.isNotEmpty() || rid.isNotEmpty() ||
                clickable || editable || scrollable

        if (interesting) {
            val r = Rect()
            n.getBoundsInScreen(r)
            if (r.width() > 0 && r.height() > 0) {
                for (i in 0 until depth) sb.append("  ")
                sb.append(cls)
                if (rid.isNotEmpty()) sb.append(" #").append(rid)
                if (txt.isNotEmpty()) sb.append(" text=\"").append(txt).append("\"")
                if (cd.isNotEmpty()) sb.append(" cd=\"").append(cd).append("\"")
                if (clickable) sb.append(" click")
                if (editable) sb.append(" edit")
                if (scrollable) sb.append(" scroll")
                sb.append(" [").append(r.left).append(',').append(r.top)
                    .append("][").append(r.right).append(',').append(r.bottom).append("]")
                sb.append('\n')

                val label = if (txt.isNotEmpty()) txt else cd
                if (label.isNotEmpty() && label.length <= 200) {
                    texts.add(TextItem(r.top, r.left, r.right, r.bottom, label))
                    if (clickable) clicks.add(TextItem(r.top, r.left, r.right, r.bottom, label))
                }
            }
        }

        for (i in 0 until n.childCount) {
            walk(n.getChild(i), depth + 1, sb, texts, clicks, counter)
        }
    }
}