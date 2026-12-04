/**
 * 快手 · 看广告
 * 主版 com.smile.gifmaker 与 极速版 com.kuaishou.nebula 通用。
 * 只认文本，不认控件 id——两边的 id 不一样，而且会变。
 *
 * 一轮的流程：
 *   认任务界面 → 点「450万」那张卡的「领福利」
 *   → 等广告倒计时走完 → 出现「已成功领取」→ 随机停 0~30 秒 → 点关闭
 *   → 弹出「领取奖励」框 → 随机停 0~5 秒 → 点「领取奖励」
 *   → 回任务界面 → 下一轮
 *
 * 广告页是快手自家的激励视频（#award_video_root_view），
 * 倒计时那行文本形如「17s后可领取1095金币」，
 * 所以「还在不在倒计时」直接看这行里有没有「后可领取」就行，不用碰 id。
 * 倒计时结束金币自动到账，那行文本变成「已成功领取1095金币」。
 * 关掉广告后会再弹一个奖励确认框，两种形态：
 *   普通的：「领取奖励」+「放弃奖励」，点「领取奖励」；
 *   付费的：按钮是「领取额外奖励」(正版) 或「领取额外金币」(极速版)，一律不点；
 *          有「放弃奖励」就点它，没有就点右上角 close_view。
 * 右上角的叉不碰，「换一个」也不碰。
 */

/** 任务界面认两样：标题「任务中心」和「看广告得金币」。两个都在才算站稳 */
function isTaskPage() {
    return ui.exists("任务中心") && ui.exists("看广告得金币");
}

/** 倒计时还在跑 */
function counting() {
    return ui.exists("后可领取");
}

/**
 * 气泡提示。壳 0.4.5 起才有 ui.toast；老壳没有这个函数，
 * 直接调会抛 TypeError 把脚本打断，所以这里降级成写日志。
 */
function toast(msg) {
    if (typeof ui.toast === "function") {
        ui.toast(msg);
    } else {
        ui.log(msg);
    }
}

/** 从「17s后可领取1095金币」里抠出剩余秒数，抠不到返回 -1 */
function countdownLeft() {
    var list = JSON.parse(ui.nodes("后可领取"));
    for (var i = 0; i < list.length; i++) {
        var m = /(\d+)\s*[sS秒]后可领取/.exec(list[i].t || "");
        if (m) return parseInt(m[1], 10);
    }
    return -1;
}

/**
 * 广告播完、金币已经到账。
 * 文本形如「已成功领取1095金币」，「已成功领取」是固定的，中间数字每轮都变，
 * 所以用正则认，不能写死数字。
 */
function earned() {
    var list = JSON.parse(ui.nodes("已成功领取"));
    for (var i = 0; i < list.length; i++) {
        if (/已成功领取\d+金币/.test(list[i].t || "")) return true;
    }
    return false;
}

/**
 * 关掉广告之后弹出的奖励确认框。
 * 普通的是「领取奖励」；付费的按钮两版不一样，正版叫「领取额外奖励」，
 * 极速版叫「领取额外金币」，统一用「领取额外」去认。
 */
function hasClaim() {
    return ui.exists("领取奖励") || ui.exists("领取额外");
}

/**
 * 付费的额外奖励框。两版文案都有「点击看5秒并付费」，
 * 按钮是「领取额外奖励」或「领取额外金币」。这个不能点，点了要掏钱。
 */
function isPaidClaim() {
    return ui.exists("点击看5秒并付费") || ui.exists("领取额外");
}

/**
 * 退出付费框。
 * 正版有「放弃奖励」就点它；极速版没有这个按钮，只有右上角那个 close_view，
 * 就点 close_view。两个都是按文本/contentDescription 找，不碰控件 id。
 */
function dropPaidClaim() {
    if (ui.exists("放弃奖励")) {
        if (ui.click("放弃奖励")) {
            ui.log("付费框：已点放弃奖励");
            return true;
        }
    }
    if (ui.exists("close_view")) {
        if (ui.click("close_view")) {
            ui.log("付费框：没有放弃奖励，已点右上角关闭");
            return true;
        }
    }
    ui.log("付费框：放弃奖励和关闭都没点上");
    return false;
}

/**
 * 点广告页那个关闭小图标。
 * 它在「已成功领取1095金币」这行的右边，位置跟着文本走，
 * 所以用文本节点的 bounds 往右推，不写死像素，也不碰 id。
 */
function closeAd() {
    var list = JSON.parse(ui.nodes("已成功领取"));
    var n = null;
    for (var i = 0; i < list.length; i++) {
        if (/已成功领取\d+金币/.test(list[i].t || "") && list[i].on) {
            n = list[i];
            break;
        }
    }
    if (n == null) return false;
    var lineH = n.y2 - n.y1;        // 拿文本行高当尺度，换屏幕也能对上比例
    var cx = n.x2 + lineH * 0.55;   // 关闭图标在文本右边缘外半个行高左右
    var cy = (n.y1 + n.y2) / 2;
    ui.log("点关闭 (" + Math.round(cx) + "," + Math.round(cy) + ")");
    return ui.tap(cx, cy);
}

/**
 * 在广告页里按「点击文本」找东西点。
 * 参数是用竖线分开的多个文本，从左到右谁先匹配上就点谁，一次只点一个。
 * 走的是按文本片段找控件，不是正则引擎，填普通文字就行。
 */
function clickOneByTexts(spec) {
    var parts = spec.split("|");
    for (var i = 0; i < parts.length; i++) {
        var p = parts[i].trim();
        if (!p) continue;
        var list = JSON.parse(ui.nodes(p));
        for (var j = 0; j < list.length; j++) {
            var n = list[j];
            if (n.on && n.x2 > n.x1 && n.y2 > n.y1) {
                var cx = (n.x1 + n.x2) / 2;
                var cy = (n.y1 + n.y2) / 2;
                toast("点开「" + p + "」");
                ui.log("命中「" + p + "」，点 (" + Math.round(cx) + "," + Math.round(cy) + ")");
                return ui.tap(cx, cy) ? p : null;
            }
        }
    }
    return null;
}

/**
 * 点开落地页之后：等加载 → 随机 1~5 次向上滑 → 按返回退回广告页。
 * 往上滑是看下面的内容；人在不在都行，到点自己退。
 */
function browseOpened() {
    toast("页面加载中");
    ui.log("点开了，先等 3 秒加载");
    ui.sleep(3000);

    var times = ui.rand(1, 6);   // 1~5 次
    toast("开始浏览，向上滑 " + times + " 次");
    ui.log("随机向上滑 " + times + " 次");
    for (var i = 0; i < times; i++) {
        if (!ui.ready()) break;
        if (isTaskPage() || counting() || earned() || hasClaim()) break;
        ui.swipeUp();
        toast("上滑 " + (i + 1) + "/" + times);
        ui.sleep(ui.rand(1500, 3000));
    }

    ui.sleep(ui.rand(1500, 3000));

    toast("退回广告页");
    for (var k = 0; k < 3; k++) {
        if (isTaskPage() || counting() || earned() || hasClaim()) break;
        ui.back();
        ui.sleep(1200);
    }
}

/**
 * 等广告走完。返回 true 表示已经回到任务界面。
 *
 * 三段：
 *   1. 盯着倒计时，直到出现「已成功领取」或者奖励确认框
 *   2. 随机停 0~30 秒，点关闭广告
 *   3. 关闭后会弹「领取奖励」，再停 0~5 秒点它
 */
function waitAdDone() {
    // ---- 第一段：等广告结束 ----
    var waited = 0;
    var ended = false;
    while (waited < 150000) {
        if (!ui.ready()) return false;
        if (isTaskPage()) return true;
        if (earned() || hasClaim()) { ended = true; break; }

        if (counting()) {
            if (waited % 3000 === 0) {
                var left = countdownLeft();
                if (left >= 0) toast("等待广告 " + left + "s");
                else toast("等待广告");
            }
            ui.sleep(1000);
            waited += 1000;
            continue;
        }

        // 倒计时没了，给一秒让它切到结算态
        ui.sleep(1000);
        waited += 1000;
        if (earned() || hasClaim()) { ended = true; break; }
        if (!counting()) { ended = true; break; }
    }

    if (!ended) {
        ui.log("等广告超时，按返回兜底");
        if (!isTaskPage()) {
            ui.back();
            ui.sleep(2000);
        }
        return isTaskPage();
    }

    // ---- 第二段：金币到账后随机停 0~30 秒，再点关闭 ----
    if (earned() && !hasClaim()) {
        var stopSec = ui.rand(0, 31);
        toast("金币已到账，停留 " + stopSec + " 秒");
        ui.log("金币已到账，随机停 " + stopSec + " 秒再关广告");
        for (var i = 0; i < stopSec; i++) {
            if (!ui.ready() || isTaskPage()) break;
            if (i > 0 && i % 3 === 0) toast("停留中，还剩 " + (stopSec - i) + " 秒");
            ui.sleep(1000);
        }
        if (isTaskPage()) return true;

        // 0~30 秒之后，配了「点击文本」就点开一个看看，看完滑几下再退回来
        var spec = ui.param("clickTexts", "");
        if (spec) {
            if (clickOneByTexts(spec) != null) {
                browseOpened();
                if (isTaskPage()) return true;
            } else {
                ui.log("「点击文本」里没有能匹配上的，直接关广告");
            }
        }

        toast("关闭广告");
        closeAd();
        ui.sleep(2500);
        if (isTaskPage()) return true;
    }

    // ---- 第三段：关闭广告会弹奖励确认框，等 0~5 秒再动手 ----
    // 普通框点「领取奖励」；付费框走 dropPaidClaim，绝不点领取额外奖励/金币
    if (hasClaim()) {
        var gapSec = ui.rand(0, 6);
        if (isPaidClaim()) {
            toast("付费奖励框，等 " + gapSec + " 秒");
            ui.log("付费额外奖励框，等 " + gapSec + " 秒后退出");
        } else {
            toast("奖励框出来了，等 " + gapSec + " 秒");
            ui.log("奖励框出来了，等 " + gapSec + " 秒再点领取奖励");
        }
        ui.sleep(gapSec * 1000);
        if (isTaskPage()) return true;

        if (isPaidClaim()) {
            dropPaidClaim();
            toast("已放弃付费奖励");
        } else if (ui.click("领取奖励")) {
            toast("已领奖励");
            ui.log("已点领取奖励");
        } else {
            ui.log("点领取奖励失败");
        }
        ui.sleep(2500);
        if (isTaskPage()) return true;
    }

    // ---- 兜底：还没回任务页就按返回 ----
    if (!isTaskPage()) {
        ui.back();
        ui.sleep(2000);
    }
    return isTaskPage();
}

function run() {
    toast("脚本启动");
    ui.log("=== 快手看广告 ===");

    if (!ui.ready()) {
        ui.log("无障碍没连上，退出");
        return;
    }

    // 壳启动脚本时会把快手拉到前台，等它切过来再读界面
    ui.sleep(1500);

    var pkg = ui.pkg();
    ui.log("当前前台：" + (pkg || "读不到"));
    if (pkg && pkg.indexOf("kuaishou") < 0 && pkg.indexOf("gifmaker") < 0) {
        ui.log("当前不在快手，退出");
        return;
    }

    if (!isTaskPage()) {
        ui.log("没认出任务界面：缺「任务中心」或「看广告得金币」，退出");
        return;
    }
    toast("已到任务中心");
    ui.log("已确认在任务界面");

    var total = parseInt(ui.param("rounds", "20"), 10);
    if (isNaN(total) || total <= 0) total = 20;
    ui.log("计划跑 " + total + " 轮，每轮结束后停 0~5 秒再点领福利");

    var done = 0;
    for (var n = 1; n <= total; n++) {
        if (!ui.ready()) {
            ui.log("无障碍断了，停");
            break;
        }

        // 每轮先确认还站在任务界面，被弹走就往回退
        if (!isTaskPage()) {
            ui.back();
            ui.sleep(1200);
            if (!isTaskPage()) {
                ui.log("第 " + n + " 轮：不在任务界面，停");
                break;
            }
        }

        // 「看广告得金币」只有一处，拿它当锚点；
        // 「领福利」一屏有五个，只写文本会点错，必须缩到这张卡里再找。
        var ok = ui.clickNear("看广告得金币", "领福利");
        if (!ok) {
            ui.log("第 " + n + " 轮：没点中领福利，可能卡片不在屏幕里");
            ui.sleep(ui.rand(2000, 3500));
            continue;
        }
        toast("点击领福利，等广告");
        ui.log("第 " + n + " 轮：已点领福利，等广告");

        ui.sleep(ui.rand(2000, 3000));

        if (!waitAdDone()) {
            ui.log("第 " + n + " 轮：广告没正常结束，先停一下");
            ui.sleep(3000);
            if (!isTaskPage()) {
                ui.log("回不到任务界面，脚本停止");
                break;
            }
        }

        done++;
        toast("第 " + n + " 轮完成");
        ui.log("第 " + n + " 轮完成，累计 " + done + " 轮");

        // 回到任务页后停 0~5 秒，下一轮重新点「领福利」再开一次广告
        ui.sleep(ui.rand(0, 6) * 1000);
    }

    toast("脚本结束，成功 " + done + " 轮");
    ui.log("跑完了，成功 " + done + " 轮");
}
