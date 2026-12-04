/**
 * 快手 · 看广告
 * 主版 com.smile.gifmaker 与 极速版 com.kuaishou.nebula 通用。
 *
 * 取数据的思路：不再「查一次跑一趟」，而是每秒抄一份全屏清单。
 * 原来的写法每判断一件事就单独查一次关键词，每次都从根节点走完整棵树，
 * 一个循环要判断六七件，就是走六七趟；广告页一趟一两秒，线程被自己占死，
 * 表现就是脚本卡住、状态条也不动。
 * 现在一趟抄完，所有判断都对着这份清单做。
 *
 * 一轮的流程：
 *   认任务界面 → 点「450万」那张卡的「领福利」
 *   → 等广告倒计时走完 → 出现「已成功领取」→ 随机停 0~30 秒 → 点关闭
 *   → 弹奖励框 → 随机停 0~5 秒 → 普通框点「领取奖励」，付费框放弃
 *   → 点完可能又开一个新广告，继续等它播完，直到回到任务页
 *
 * 广告是连续的，所以处理广告是个循环，不是一条直线，上限 3 分钟。
 */

// ---------------- 抄屏幕 ----------------

/**
 * 抄一次全屏，把所有要用的信息一次算出来。
 * 返回的对象里，判断结果和坐标都齐了，后面直接对这份清单做决定。
 */
function snap() {
    var arr;
    try {
        arr = JSON.parse(ui.screen());
    } catch (e) {
        arr = [];
    }

    var s = {
        task: false,        // 有「任务中心」
        ad: false,          // 有「看广告得金币」
        taskPage: false,    // 两个都有，算站稳任务页
        counting: false,    // 倒计时还在跑
        left: -1,           // 还剩几秒
        earned: false,      // 金币已到账
        adCloseX: -1,       // 广告页那个关闭图标的坐标
        adCloseY: -1,
        claim: false,       // 有奖励框
        paid: false,        // 是付费的那种
        claimX: -1,         // 「领取奖励」按钮坐标
        claimY: -1,
        giveUpX: -1,        // 「放弃奖励」坐标
        giveUpY: -1,
        cvX: -1,            // 右上角 close_view 坐标
        cvY: -1
    };

    for (var i = 0; i < arr.length; i++) {
        var n = arr[i];
        if (!n.on) continue;
        var t = n.t || "";

        var cx = (n.x1 + n.x2) / 2;
        var cy = (n.y1 + n.y2) / 2;

        if (t.indexOf("任务中心") >= 0) s.task = true;
        if (t.indexOf("看广告得金币") >= 0) s.ad = true;

        if (t.indexOf("后可领取") >= 0) {
            s.counting = true;
            var m = /(\d+)\s*[sS秒]后可领取/.exec(t);
            if (m) s.left = parseInt(m[1], 10);
        }

        if (/已成功领取\d+金币/.test(t)) {
            s.earned = true;
            // 关闭图标在这行文字的右边、半行高处
            var lh = n.y2 - n.y1;
            s.adCloseX = n.x2 + lh * 0.55;
            s.adCloseY = (n.y1 + n.y2) / 2;
        }

        if (t.indexOf("领取额外") >= 0) {
            s.paid = true;
            s.claim = true;
        } else if (t.indexOf("领取奖励") >= 0) {
            s.claim = true;
            if (s.claimX < 0 && t.indexOf("额外") < 0) {
                s.claimX = cx;
                s.claimY = cy;
            }
        }

        if (t.indexOf("点击看5秒并付费") >= 0) {
            s.paid = true;
            s.claim = true;
        }

        if (t.indexOf("放弃奖励") >= 0) {
            s.giveUpX = cx;
            s.giveUpY = cy;
        }
        if (t.indexOf("close_view") >= 0) {
            s.cvX = cx;
            s.cvY = cy;
        }
    }

    s.taskPage = s.task && s.ad;
    return s;
}

function isTaskPage() {
    return snap().taskPage;
}

/**
 * 气泡提示，同时也是左下角那条状态条上的文字。
 */
function toast(msg) {
    if (typeof ui.toast === "function") {
        ui.toast(msg);
    } else {
        ui.log(msg);
    }
}

/**
 * 等任务界面出现。
 * 快手启动时经常先弹点东西出来（活动框、青少年提示、版本提示之类），
 * 这时候认不出任务界面是正常的，不能一见弹窗就把脚本结束掉，
 * 留一段时间让人手动把弹窗关掉。
 */
function waitTaskPage(limitSec, hint) {
    var waited = 0;
    while (waited < limitSec * 1000) {
        if (!ui.ready()) return false;
        if (isTaskPage()) return true;
        if (waited % 5000 === 0) {
            var left = limitSec - Math.floor(waited / 1000);
            toast(hint + "，还剩 " + left + " 秒");
            ui.log(hint + "，还剩 " + left + " 秒");
        }
        ui.sleep(1000);
        waited += 1000;
    }
    return isTaskPage();
}

/**
 * 在清单里按「点击文本」找东西点。
 * 参数是用竖线分开的多个文本，从左到右谁先匹配上就点谁，一次只点一个。
 * 走的是文字包含匹配，填片段就行。
 */
function clickOneByTexts(spec, arr) {
    var parts = spec.split("|");
    for (var i = 0; i < parts.length; i++) {
        var p = parts[i].trim();
        if (!p) continue;
        for (var j = 0; j < arr.length; j++) {
            var n = arr[j];
            if (!n.on) continue;
            if ((n.t || "").indexOf(p) < 0) continue;
            var cx = (n.x1 + n.x2) / 2;
            var cy = (n.y1 + n.y2) / 2;
            toast("点开「" + p + "」");
            ui.log("命中「" + p + "」，点 (" + Math.round(cx) + "," + Math.round(cy) + ")");
            return ui.tap(cx, cy) ? p : null;
        }
    }
    return null;
}

/**
 * 点开落地页之后：等加载 → 随机 1~5 次向上滑 → 按返回退回广告页。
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
        var s = snap();
        if (s.taskPage || s.counting || s.earned || s.claim) break;
        ui.swipeUp();
        toast("上滑 " + (i + 1) + "/" + times);
        ui.sleep(ui.rand(1500, 3000));
    }

    ui.sleep(ui.rand(1500, 3000));

    toast("退回广告页");
    for (var k = 0; k < 3; k++) {
        var s2 = snap();
        if (s2.taskPage || s2.counting || s2.earned || s2.claim) break;
        ui.back();
        ui.sleep(1200);
    }
}

/**
 * 把这一波广告处理干净，回到任务页才算成功。
 *
 * 快手的广告是连续的：关掉一个、领完奖励，可能立刻又开一个。
 * 所以这里是个循环，不是一次性流程——
 * 每一圈先抄一份清单，问「现在是任务页吗」，不在就按当前状态处理一档，然后转回圈头。
 * 点完领取奖励不判失败，直接转回去；如果又开了新广告，下一圈会接着等它播完。
 * 整个循环最多跑 3 分钟，防止广告无限套下去。
 */
function settleAds() {
    var budget = 180000;   // 3 分钟
    var spent = 0;
    var tick = 0;

    while (spent < budget) {
        if (!ui.ready()) return false;

        var s = snap();
        if (s.taskPage) return true;

        // 1. 还在倒计时
        if (s.counting) {
            if (tick % 3 === 0) {
                if (s.left >= 0) toast("等待广告 " + s.left + "s");
                else toast("等待广告");
            }
            tick++;
            ui.sleep(1000);
            spent += 1000;
            continue;
        }

        // 2. 金币到账、奖励框还没出来：随机停 0~30 秒，再点关闭
        if (s.earned && !s.claim) {
            var stopSec = ui.rand(0, 31);
            toast("金币已到账，停留 " + stopSec + " 秒");
            ui.log("金币已到账，随机停 " + stopSec + " 秒再关广告");
            var back = false;
            for (var i = 0; i < stopSec; i++) {
                if (!ui.ready()) break;
                // 每 3 秒才抄一次，停留期间不用盯那么紧
                if (i > 0 && i % 3 === 0) {
                    if (snap().taskPage) { back = true; break; }
                    toast("停留中，还剩 " + (stopSec - i) + " 秒");
                }
                ui.sleep(1000);
                spent += 1000;
            }
            if (back) return true;

            var s2 = snap();
            if (s2.taskPage) return true;

            // 配了「点击文本」就点开一个看看，看完滑几下再退回来
            var spec = ui.param("clickTexts", "");
            if (spec) {
                var raw;
                try { raw = JSON.parse(ui.screen()); } catch (e) { raw = []; }
                if (clickOneByTexts(spec, raw) != null) {
                    browseOpened();
                    spent += 9000;
                    if (snap().taskPage) return true;
                } else {
                    ui.log("「点击文本」里没有能匹配上的，直接关广告");
                }
            }

            toast("关闭广告");
            if (s2.adCloseX > 0) {
                ui.log("点关闭 (" + Math.round(s2.adCloseX) + "," + Math.round(s2.adCloseY) + ")");
                ui.tap(s2.adCloseX, s2.adCloseY);
            } else {
                ui.log("没拿到关闭图标的位置");
            }
            ui.sleep(2500);
            spent += 2500;
            continue;
        }

        // 3. 奖励框：随机等 0~5 秒再动手
        if (s.claim) {
            var gapSec = ui.rand(0, 6);
            if (s.paid) {
                toast("付费奖励框，等 " + gapSec + " 秒");
                ui.log("付费额外奖励框，等 " + gapSec + " 秒后退出");
            } else {
                toast("奖励框出来了，等 " + gapSec + " 秒");
                ui.log("奖励框出来了，等 " + gapSec + " 秒再点领取奖励");
            }
            ui.sleep(gapSec * 1000);
            spent += gapSec * 1000;

            var s3 = snap();
            if (s3.taskPage) return true;

            if (s3.paid) {
                // 付费框：有「放弃奖励」就点它，没有就点右上角 close_view，绝不点领取额外
                if (s3.giveUpX >= 0) {
                    ui.tap(s3.giveUpX, s3.giveUpY);
                    ui.log("付费框：已点放弃奖励");
                } else if (s3.cvX >= 0) {
                    ui.tap(s3.cvX, s3.cvY);
                    ui.log("付费框：没有放弃奖励，已点右上角关闭");
                } else {
                    ui.back();
                    ui.log("付费框：放弃奖励和关闭都没找到，按返回");
                }
                toast("已放弃付费奖励");
            } else if (s3.claimX >= 0) {
                ui.tap(s3.claimX, s3.claimY);
                toast("已领奖励");
                ui.log("已点领取奖励");
            } else {
                ui.log("没拿到领取奖励的位置");
            }
            ui.sleep(2500);
            spent += 2500;
            // 关键：点完回圈头。又开了新广告就走上面的倒计时分支继续等
            continue;
        }

        // 4. 什么都没认出来，多半正在切页面或新广告还没加载出来
        ui.sleep(1500);
        spent += 1500;
    }

    ui.log("3 分钟内没回到任务页");
    return snap().taskPage;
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

    // 快手可能还在启动，给 15 秒把前台让出来
    var pkg = "";
    var waitedPkg = 0;
    while (waitedPkg < 15000) {
        pkg = ui.pkg();
        if (pkg && (pkg.indexOf("kuaishou") >= 0 || pkg.indexOf("gifmaker") >= 0)) break;
        ui.sleep(1000);
        waitedPkg += 1000;
    }
    ui.log("当前前台：" + (pkg || "读不到"));
    if (!pkg || (pkg.indexOf("kuaishou") < 0 && pkg.indexOf("gifmaker") < 0)) {
        ui.log("等了 15 秒还是不在快手，退出");
        return;
    }

    // 快手启动常常先弹个活动框或提示框，这时候认不出任务界面很正常。
    // 不退出，留 60 秒给人手动把弹窗关掉
    if (!waitTaskPage(60, "没认出任务界面，弹窗请手动关掉")) {
        ui.log("等了 60 秒还没到任务界面，退出");
        return;
    }
    toast("已到任务中心");
    ui.log("已确认在任务界面");

    var total = parseInt(ui.param("rounds", "20"), 10);
    if (isNaN(total) || total <= 0) total = 20;
    ui.log("计划跑 " + total + " 轮，每轮结束后停 0~5 秒再点领福利");

    var done = 0;
    var miss = 0;   // 连续失败次数，连着 3 次才认输，不因为一次没回任务页就停
    for (var n = 1; n <= total; n++) {
        // 单轮里出什么错都不许把整个脚本带走：
        // 记一条日志、歇 3 秒、进下一轮。真正连续失败多次才停（下面用 miss 计数）
        try {
        if (!ui.ready()) {
            ui.log("无障碍断了，停");
            break;
        }

        // 每轮先确认还站在任务界面，被弹走就往回退。
        // 退不回来也只算一次失败，不在这里把脚本停掉
        if (!isTaskPage()) {
            miss++;
            ui.log("第 " + n + " 轮：开场不在任务界面，按返回找（连续 " + miss + " 次）");
            for (var m = 0; m < 3; m++) {
                if (isTaskPage()) break;
                ui.back();
                ui.sleep(1500);
            }
            if (!isTaskPage()) {
                if (miss >= 3) {
                    ui.log("连续 3 轮开场就回不到任务界面，脚本停止");
                    break;
                }
                continue;
            }
        }
        miss = 0;

        // 「看广告得金币」只有一处，拿它当锚点；
        // 「领福利」一屏有五个，只写文本会点错，必须缩到这张卡里再找。
        // 这个动作依赖父子结构，清单做不了，只能单独查，但每轮只查一次。
        var ok = ui.clickNear("看广告得金币", "领福利");
        if (!ok) {
            miss++;
            ui.log("第 " + n + " 轮：没点中领福利，可能卡片不在屏幕里（连续 " + miss + " 次）");
            if (miss >= 3) {
                ui.log("连续 3 次点不到领福利，脚本停止");
                break;
            }
            ui.sleep(ui.rand(2000, 3500));
            continue;
        }
        miss = 0;
        toast("点击领福利，等广告");
        ui.log("第 " + n + " 轮：已点领福利，等广告");

        ui.sleep(ui.rand(2000, 3000));

        if (!settleAds()) {
            // 广告没处理干净，先按返回找路，别急着把整个脚本停掉
            ui.log("第 " + n + " 轮：没回到任务界面，按返回找路");
            for (var k = 0; k < 3; k++) {
                if (isTaskPage()) break;
                ui.back();
                ui.sleep(1500);
            }
            if (!isTaskPage()) {
                miss++;
                ui.log("第 " + n + " 轮：还是回不到任务界面，跳过这一轮（连续 " + miss + " 次）");
                if (miss >= 3) {
                    ui.log("连续 3 轮回不到任务界面，脚本停止");
                    break;
                }
                continue;
            }
        }
        miss = 0;

        done++;
        toast("第 " + n + " 轮完成，累计 " + done + " 轮");
        ui.log("第 " + n + " 轮完成，累计 " + done + " 轮");

        // 回到任务页后停 0~5 秒，下一轮重新点「领福利」再开一次广告
        ui.sleep(ui.rand(0, 6) * 1000);
        } catch (e) {
            ui.log("第 " + n + " 轮出错：" + e + "，歇 3 秒继续");
            toast("第 " + n + " 轮出错，继续");
            ui.sleep(3000);
            continue;
        }
    }

    toast("脚本结束，成功 " + done + " 轮");
    ui.log("跑完了，成功 " + done + " 轮");
}
