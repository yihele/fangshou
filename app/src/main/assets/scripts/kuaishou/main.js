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
 *   → 关掉广告后常常再弹一个「继续观看 / 残忍离开」的框，点了又是新广告
 *   → 一直处理到回到任务页为止
 *
 * 广告是连续的，所以处理广告是个循环，不是一条直线。
 * 这个循环不按「总共跑了几分钟」掐断（那样会把正常的广告链误杀），
 * 而是按「连续多久什么都认不出来」判断是不是真卡住了。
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
        cvY: -1,
        cont: false,        // 有「继续观看」这类按钮（点了就是再来一个广告）
        contText: "",
        contX: -1,
        contY: -1,
        leave: false,       // 有「残忍离开」这类按钮（点了就退出广告）
        leaveText: "",
        leaveX: -1,
        leaveY: -1
    };

    // 「继续看」类：点了会再播一个广告，能多拿金币
    var CONT = ["继续观看", "继续看", "再看一个", "看视频再得", "再看视频"];
    // 「离开」类：不看了，直接把弹窗关掉
    var LEAVE = ["残忍离开", "狠心离开", "坚持退出", "直接领取", "立即领取",
        "我知道了", "以后再说", "暂不观看", "放弃"];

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

        // 继续观看类。奖励框上的字不参与，免得把「领取」当成「继续看」
        var j;
        if (!s.cont) {
            for (j = 0; j < CONT.length; j++) {
                if (t.indexOf(CONT[j]) >= 0) {
                    s.cont = true;
                    s.contText = CONT[j];
                    s.contX = cx;
                    s.contY = cy;
                    break;
                }
            }
        }
        // 离开类。「放弃奖励」是奖励框自己的按钮，已经单独认过，这里排除掉
        if (!s.leave && t.indexOf("放弃奖励") < 0) {
            for (j = 0; j < LEAVE.length; j++) {
                if (t.indexOf(LEAVE[j]) >= 0) {
                    s.leave = true;
                    s.leaveText = LEAVE[j];
                    s.leaveX = cx;
                    s.leaveY = cy;
                    break;
                }
            }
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
 * 点开落地页之后：等加载 → 随机 1~3 次向上滑 → 智能退出，退回广告页。
 *
 * 这一段原来最容易把脚本带沟里：
 *  · 快手里这类「免费阅读 / 看视频免广告」页面，系统返回经常无效或者白屏，
 *    顶上那个箭头才管用；有的还会弹「别走！精品好书任你挑」的挽留框，
 *    只能点「坚持离开」。
 *  · 页面刚跳转就去读控件树，拿到的是半截的，读出来的东西全是错。
 * 所以每一步之间都要 waitLoad，退出统一交给 ui.smartBack()，由壳判断该点哪儿。
 */
function browseOpened() {
    toast("页面加载中");
    ui.log("点开了，等页面稳定");
    ui.waitLoad(1500, 2500);

    var times = ui.rand(1, 4);   // 1~3 次，不无限滑
    toast("浏览：向上滑 " + times + " 次");
    ui.log("随机向上滑 " + times + " 次");
    for (var i = 0; i < times; i++) {
        if (!ui.ready()) return false;
        var s = snap();
        if (s.taskPage || s.counting || s.earned || s.claim) return true;
        // 冒挽留框就别滑了，先退出去
        if (ui.exists("坚持离开")) break;
        ui.swipeUp();
        ui.waitLoad(1200, 2500);
    }

    // 退出：最多试 3 次，每次退完都看一眼是不是已经回到广告页
    for (var k = 0; k < 3; k++) {
        if (!ui.ready()) return false;
        var s2 = snap();
        if (s2.taskPage || s2.counting || s2.earned || s2.claim) {
            ui.log("已退回广告页");
            return true;
        }
        toast("退出浏览页 " + (k + 1) + "/3");
        ui.log("退出浏览页，第 " + (k + 1) + " 次");
        ui.smartBack();
        ui.waitLoad(1200, 2000);
    }

    var s3 = snap();
    return !!(s3.taskPage || s3.counting || s3.earned || s3.claim);
}

/**
 * 回不到任务页时找路。顺序是有讲究的：
 * 先找弹窗上的按钮点（那才是真正挡住路的层），弹窗认不出来才按返回，
 * 而且按返回之前要先确认前台还在快手 —— 否则返回退掉的是快手自己，越退越远。
 */
function recoverToTask(tag) {
    for (var i = 0; i < 3; i++) {
        var s = snap();
        if (s.taskPage) return true;

        if (s.leave) {
            ui.log(tag + "：点「" + s.leaveText + "」关弹窗");
            ui.tap(s.leaveX, s.leaveY);
            ui.sleep(2000);
            continue;
        }
        if (s.cont) {
            ui.log(tag + "：点「" + s.contText + "」");
            ui.tap(s.contX, s.contY);
            ui.sleep(2000);
            continue;
        }

        var pkg = ui.pkg() || "";
        if (pkg.indexOf("kuaishou") < 0 && pkg.indexOf("gifmaker") < 0) {
            ui.log(tag + "：前台已经不是快手了（" + (pkg || "读不到") + "），不按返回");
            return false;
        }
        ui.log(tag + "：智能退一步");
        ui.smartBack();
        ui.waitLoad(1000, 1800);
    }
    return snap().taskPage;
}

/**
 * 把这一波广告处理干净，回到任务页才算成功。
 *
 * 循环不按总时长掐断：正常一轮里光「点开落地页→等加载→上滑 1~5 次→退回」
 * 就要二三十秒，加上广告本身和随机停留，很容易超过三分钟，按总时长算会把正常的链误杀。
 * 现在改成按「连续多久什么都认不出来」判断卡死，只要有状态在推进就继续跑。
 * 另外还有两道保险：单条广告链最多 8 分钟；「继续观看」最多点 5 次，防止弹窗套娃套不完。
 */
function settleAds() {
    var idleMs = 0;         // 连续认不出任何状态的时间
    var spentMs = 0;        // 总耗时，只做最后兜底
    var contCount = 0;      // 这条链上点了多少次「继续观看」
    var stayed = false;     // 金币到账后是否已经做过随机停留
    var closeTries = 0;     // 关广告点了几次
    var tick = 0;

    while (true) {
        if (!ui.ready()) return false;
        // 兜底：再怎么写都不该超过 8 分钟，超过就是有东西在循环套娃
        if (spentMs > 480000) {
            ui.log("这条广告链跑了 8 分钟还没结束，先放手");
            return snap().taskPage;
        }

        var s = snap();
        if (s.taskPage) return true;

        // 1. 还在倒计时
        if (s.counting) {
            idleMs = 0;
            if (tick % 3 === 0) {
                if (s.left >= 0) toast("等待广告 " + s.left + "s");
                else toast("等待广告");
            }
            tick++;
            ui.sleep(1000);
            spentMs += 1000;
            continue;
        }

        // 2. 奖励框：随机等 0~5 秒再动手
        if (s.claim) {
            idleMs = 0;
            var gapSec = ui.rand(0, 6);
            if (s.paid) {
                toast("付费奖励框，等 " + gapSec + " 秒");
                ui.log("付费额外奖励框，等 " + gapSec + " 秒后退出");
            } else {
                toast("奖励框出来了，等 " + gapSec + " 秒");
                ui.log("奖励框出来了，等 " + gapSec + " 秒再点领取奖励");
            }
            ui.sleep(gapSec * 1000);
            spentMs += gapSec * 1000;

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
            spentMs += 2500;
            continue;
        }

        // 3. 关了广告之后弹出来的框：里面一定有「继续观看」或「残忍离开」这类按钮。
        // 这一步就是原来漏掉的地方 —— 认不出来，就只能空转，最后被计时器误判成卡死。
        if (s.cont || s.leave) {
            idleMs = 0;
            if (s.cont && contCount < 5) {
                contCount++;
                toast("点了继续观看，等新广告 " + contCount + "/5");
                ui.log("弹窗：点「" + s.contText + "」，第 " + contCount + " 次，后面是新广告");
                ui.tap(s.contX, s.contY);
                stayed = false;   // 新广告会重新出「已成功领取」，停留要重新算
                ui.sleep(2500);
                spentMs += 2500;
                continue;
            }
            if (s.leave) {
                toast("关掉弹窗");
                ui.log("弹窗：点「" + s.leaveText + "」退出这批广告");
                ui.tap(s.leaveX, s.leaveY);
                ui.sleep(2000);
                spentMs += 2000;
                continue;
            }
            // 有「继续观看」但已经点了 5 次：不再套娃，找别的路
            ui.log("弹窗：继续观看已点 5 次，不再往下套");
            return false;
        }

        // 4. 金币到账、奖励框和弹窗都还没有
        if (s.earned) {
            idleMs = 0;

            if (!stayed) {
                stayed = true;
                var stopSec = ui.rand(0, 31);
                toast("金币已到账，停留 " + stopSec + " 秒");
                ui.log("金币到账，随机停 " + stopSec + " 秒再关广告");
                for (var i = 0; i < stopSec; i++) {
                    if (!ui.ready()) return false;
                    if (i > 0 && i % 3 === 0) {
                        var sw = snap();
                        if (sw.taskPage) return true;
                        // 冒出奖励框或弹窗就别再闷头停了，直接回去处理
                        if (sw.claim || sw.cont || sw.leave) break;
                        toast("停留中，还剩 " + (stopSec - i) + " 秒");
                    }
                    ui.sleep(1000);
                    spentMs += 1000;
                }
                continue;
            }

            // 停过了，配了「点击文本」就先点开一个看看，看完滑几下再退回来
            var spec = ui.param("clickTexts", "");
            if (spec && closeTries === 0) {
                var raw;
                try { raw = JSON.parse(ui.screen()); } catch (e) { raw = []; }
                if (clickOneByTexts(spec, raw) != null) {
                    browseOpened();
                    spentMs += 9000;
                    if (snap().taskPage) return true;
                } else {
                    ui.log("「点击文本」里没有能匹配上的，直接关广告");
                }
            }

            if (closeTries >= 3) {
                ui.log("关广告点了 3 次还没关掉，不再硬点");
                ui.back();
                ui.sleep(1500);
                return snap().taskPage;
            }
            closeTries++;
            toast("关闭广告");
            if (s.adCloseX > 0) {
                ui.log("点关闭 (" + Math.round(s.adCloseX) + "," + Math.round(s.adCloseY) + ")");
                ui.tap(s.adCloseX, s.adCloseY);
            } else {
                ui.log("没拿到关闭图标的位置");
            }
            stayed = false;
            ui.sleep(2500);
            spentMs += 2500;
            continue;
        }

        // 5. 什么都没认出来：可能在切页面、新广告还在加载，先等等
        idleMs += 1500;
        toast("没认出界面，等 " + Math.round(idleMs / 1000) + " 秒");
        ui.sleep(1500);
        spentMs += 1500;

        if (idleMs >= 30000) {
            ui.log("连续 30 秒认不出任何界面，先试关掉再看");
            var s4 = snap();
            if (s4.leave) {
                ui.tap(s4.leaveX, s4.leaveY);
                ui.sleep(2000);
            } else if (s4.cvX >= 0) {
                ui.tap(s4.cvX, s4.cvY);
                ui.sleep(2000);
            }
            return snap().taskPage;
        }
    }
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

        // 每轮先确认还站在任务界面，被弹走就往回找。
        // 退不回来也只算一次失败，不在这里把脚本停掉
        if (!isTaskPage()) {
            miss++;
            ui.log("第 " + n + " 轮：开场不在任务界面，找路（连续 " + miss + " 次）");
            if (!recoverToTask("第 " + n + " 轮开场")) {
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
            // 广告没处理干净，先找路，别急着把整个脚本停掉
            ui.log("第 " + n + " 轮：广告没处理完，开始找任务页");
            if (!recoverToTask("第 " + n + " 轮收尾")) {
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
