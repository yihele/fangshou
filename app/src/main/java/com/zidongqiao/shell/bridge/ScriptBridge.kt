package com.zidongqiao.shell.bridge

import com.zidongqiao.shell.accessibility.AutoAccessibilityService
import kotlin.random.Random

/**
 * 脚本可调用的全部能力。引擎把它注册成一个全局对象（JS 里叫 `ui`），脚本里只写：
 *
 *     if (ui.click("领取奖励", "看广告")) { ui.sleep(1200); ui.back() }
 *
 * 这一层是壳与脚本之间唯一的契约。改这里等于改脚本 API 版本，需要同步升版本号。
 */
class ScriptBridge(
    private val service: () -> AutoAccessibilityService?,
    private val log: (level: String, msg: String) -> Unit
) {

    // ---- 查找与点击 ----

    /** 依次尝试多个文本，命中即点击，返回是否成功 */
    fun click(vararg texts: String): Boolean {
        val svc = service() ?: run {
            log("ERR", "无障碍服务未连接，click 失败")
            return false
        }
        val node = svc.findFirst(*texts) ?: run {
            log("WARN", "未匹配到节点：${texts.joinToString("/")}")
            return false
        }
        val ok = svc.clickNode(node)
        log(if (ok) "OK" else "WARN", "点击「${node.text ?: node.contentDescription}」${if (ok) "成功" else "失败"}")
        return ok
    }

    /** 按控件 id 点击，完整 id，例如 com.kuaishou.nebula:id/reward */
    fun clickId(id: String): Boolean {
        val svc = service() ?: return false
        val node = svc.findById(id) ?: run {
            log("WARN", "未找到控件 $id")
            return false
        }
        return svc.clickNode(node)
    }

    /** 坐标点击，脚本兜底用 */
    fun tap(x: Float, y: Float): Boolean = service()?.tap(x, y) ?: false

    /** 文本是否存在 */
    fun exists(vararg texts: String): Boolean {
        val svc = service() ?: return false
        return svc.findFirst(*texts) != null
    }

    // ---- 手势 ----

    fun swipeUp(): Boolean = inScreen { s, w, h -> s.swipe(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.3f) }
    fun swipeDown(): Boolean = inScreen { s, w, h -> s.swipe(w * 0.5f, h * 0.3f, w * 0.5f, h * 0.72f) }
    fun back(): Boolean = service()?.back() ?: false
    fun home(): Boolean = service()?.home() ?: false

    // ---- 工具 ----

    /** 等待，脚本里唯一的阻塞调用；引擎本身跑在独立线程，不阻塞 UI */
    fun sleep(ms: Long) = Thread.sleep(ms.coerceIn(0, 60_000))

    /** 区间随机毫秒，给节奏加抖动 */
    fun rand(min: Int, max: Int): Int = if (max <= min) min else Random.nextInt(min, max)

    fun log(msg: String) = log("INFO", msg)

    private inline fun inScreen(block: (AutoAccessibilityService, Int, Int) -> Boolean): Boolean {
        val svc = service() ?: return false
        val dm = svc.resources.displayMetrics
        return block(svc, dm.widthPixels, dm.heightPixels)
    }
}