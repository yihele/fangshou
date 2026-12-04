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
 * 判断一段文字像不像「按钮」，而不是一段说明文字。
 *
 * 这是踩过的坑：广告卡片里有句「这部剧有毒。五分钟入迷。点击继续观看…」，
 * 里头就带着「继续观看」四个字。按原来的包含匹配，脚本把它当成弹窗上的按钮点了，
 * 点下去正好压到卡片的「免费阅读」，一头扎进小说页。
 *
 * 按钮的共性：字短、以关键词开头、中间没有标点、不带「点击」「上滑」这种提示语。
 */
function isBtnText(t, word) {
    var v = (t || "").replace(/^\s+|\s+$/g, "");
    if (v.indexOf(word) !== 0) return false;      // 必须是以关键词开头
    if (v.length > 10) return false;              // 按钮不会有这么长
    if (/[。，,！!？?…、：:]/.test(v)) return false; // 带标点的是句子
    if (v.indexOf("点击") >= 0) return false;     // 「点击继续观看」是提示语
    if (v.indexOf("上滑") >= 0) return false;     // 「上滑继续观看视频」是页面提示
    return true;
}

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
        leaveY: -1,
        landing: false,     // 自己点开的落地页（小说页、推广视频页），既不是广告也不是任务页
        live: false,        // 快手直播间（广告跳转或误点带进去的）
        home: false         // 快手推荐首页（退过头了）
    };

    // 「继续看」类：点了会再播一个广告，能多拿金币
    var CONT = ["继续观看", "继续看", "再看一个", "看视频再得", "再看视频"];
    // 「离开」类：不看了，直接把弹窗关掉
    var LEAVE = ["残忍离开", "狠心离开", "坚持退出", "直接领取", "立即领取",
        "我知道了", "以后再说", "暂不观看", "放弃"];

    var liveHit = 0;    // 直播间特征命中数
    var homeHit = 0;    // 首页底部页签命中数
    for (var i = 0; i < arr.length; i++) {
        var n = arr[i];
        if (!n.on) continue;
        var t = n.t || "";

        // 直播间：这几个字只在直播场景出现
        if (t.indexOf("热卖推荐榜") >= 0 || t.indexOf("直播回放") >= 0 ||
            t.indexOf("说点什么") >= 0 || t.indexOf("去抢购") >= 0) liveHit++;
        // 首页底部页签，命中两个以上才算（单个词太容易误伤）
        if (t === "精选" || t === "同城" || t === "发布" || t === "消息" || t === "我") homeHit++;

        var cx = (n.x1 + n.x2) / 2;
        var cy = (n.y1 + n.y2) / 2;

        if (t.indexOf("任务中心") >= 0) s.task = true;
        if (t.indexOf("看广告得金币") >= 0) s.ad = true;

        // 自己点进去的落地页。这两种是实机上遇到过的：
        //  小说视频页：底部有「目录·共N章」「阅读原文」，正文里有「第N章」
        //  推广视频页：顶部「看视频免广告」，底部「上滑继续观看视频」
        if (t.indexOf("阅读原文") >= 0 || t.indexOf("目录·共") >= 0 ||
            /第\d+章/.test(t) || t.indexOf("看视频免广告") >= 0 ||
            t.indexOf("上滑继续观看视频") >= 0) {
            s.landing = true;
        }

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
        // 另外要求控件本身不高：一段正文往往很高，里面的关键词不算按钮
        var j;
        var shortNode = (n.y2 - n.y1) <= 220;
        if (!s.cont && shortNode) {
            for (j = 0; j < CONT.length; j++) {
                if (isBtnText(t, CONT[j])) {
                    s.cont = true;
                    s.contText = CONT[j];
                    s.contX = cx;
                    s.contY = cy;
                    break;
                }
            }
        }
        // 离开类。「放弃奖励」是奖励框自己的按钮，已经单独认过，这里排除掉
        if (!s.leave && shortNode && t.indexOf("放弃奖励") < 0) {
            for (j = 0; j < LEAVE.length; j++) {
                if (isBtnText(t, LEAVE[j])) {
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
    s.live = liveHit >= 2;
    s.home = homeHit >= 2;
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
 * 页面防抖等待。壳 0.5.2 起有 ui.waitLoad，老壳没有就退回 sleep + 随机。
 * 这样脚本包不挑壳版本，装的是 0.5.1 也不会因为少个函数直接报错。
 */
function waitLoad(lo, hi) {
    if (typeof ui.waitLoad === "function") {
        ui.waitLoad(lo, hi);
    } else {
        ui.sleep(ui.rand(lo, hi));
    }
}

/**
 * 智能退一步。新壳会判断挽留弹窗、推广落地页该点哪儿；
 * 老壳没有这个能力，退回系统返回。
 */
function smartBack() {
    if (typeof ui.smartBack === "function") {
        return ui.smartBack();
    }
    return ui.back();
}

/**
 * 退一步，并且退完固定歇 3~5 秒。
 * 所有返回动作都必须走这里：页面退出的动画和页面栈切换要时间，
 * 退完立刻读界面，读到的还是上一页的残影，判断全错。
 */
function backStep() {
    // 退之前先看一眼：已经在任务页或者已经退到首页，就一步都不该再退。
    // 原来只加延迟不判断，退完还是认不出界面，就接着退，一路把任务页退穿到推荐页。
    var before = snap();
    if (before.taskPage) {
        ui.log("已经在任务页，不用返回");
        return false;
    }
    if (before.home) {
        ui.log("已经在快手首页，不再返回");
        return false;
    }
    smartBack();
    waitLoad(3000, 5000);

    var after = snap();
    if (after.taskPage) {
        ui.log("退完已经回到任务页，停手");
        return true;
    }
    if (after.home) {
        ui.log("退过头了：已经到推荐首页，立刻停手");
        return false;
    }
    return true;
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
 * 在清单里按「点击文本」找候选节点。
 *
 * 关键词按填写的先后顺序优先，同一个关键词命中多个节点时取**面积最大**的那个。
 * 为什么取最大：快手这类卡片上同一个词会出现两遍，一遍是灰色小标签
 * 「小说推荐 免费阅读」，一遍是下面的大按钮。按遍历顺序取第一个经常点到小标签，
 * 点上去什么都没发生，脚本却以为点过了。按钮一定比标签大。
 */
function findSpecNode(spec, arr) {
    var parts = spec.split("|");
    for (var i = 0; i < parts.length; i++) {
        var p = parts[i].trim();
        if (!p) continue;
        var best = null;
        var bestArea = -1;
        for (var j = 0; j < arr.length; j++) {
            var n = arr[j];
            if (!n.on) continue;
            if ((n.t || "").indexOf(p) < 0) continue;
            var area = (n.x2 - n.x1) * (n.y2 - n.y1);
            if (area > bestArea) {
                bestArea = area;
                best = n;
            }
        }
        if (best != null) return { word: p, node: best };
    }
    return null;
}

/** 在节点范围内随机取点，不固定打中心（真人也不会每次都点正中间） */
function tapInside(n) {
    var w = n.x2 - n.x1;
    var h = n.y2 - n.y1;
    var x = n.x1 + w * (0.18 + Math.random() * 0.64);
    var y = n.y1 + h * (0.28 + Math.random() * 0.44);
    return ui.tap(x, y);
}

/**
 * 点开落地页之后：等加载 → 随机 1~3 次向上滑 → 智能退出，退回广告页。
 *
 * 这一段原来最容易把脚本带沟里：
 *  · 快手里这类「免费阅读 / 看视频免广告」页面，系统返回经常无效或者白屏，
 *    顶上那个箭头才管用；有的还会弹「别走！精品好书任你挑」的挽留框，
 *    只能点「坚持离开」。
 *  · 页面刚跳转就去读控件树，拿到的是半截的，读出来的东西全是错。
 * 所以每一步之间都要 waitLoad，退出统一交给 smartBack()，由壳判断该点哪儿。
 */
/**
 * 按「点击文本」配置在屏幕上找一次。找到就点，返回命中的节点；没找到返回 null。
 *
 * 每次调用都必定留一行日志（命中 / 没找到 / 点了没跳走），
 * 这样「到底有没有执行到这一步」从日志就能直接看出来，不用再反推。
 */
function tryClickSpec(spec, attempt) {
    var raw;
    try { raw = JSON.parse(ui.screen()); } catch (e) { raw = []; }
    var hit = findSpecNode(spec, raw);
    if (hit == null) {
        ui.log("第 " + attempt + " 次扫：扫了 " + raw.length + " 个文字节点，没有「" + spec + "」");
        return null;
    }
    var b = hit.node;
    ui.log("第 " + attempt + " 次扫：命中「" + hit.word + "」 [" +
        b.x1 + "," + b.y1 + "][" + b.x2 + "," + b.y2 + "]，点进去");

    // 点完立刻验一次：页面跳走了才算点成。
    // 原来点一下就当成功，实际经常点在没反应的标签上，然后整条广告都不再补点。
    tapInside(b);
    waitLoad(900, 1400);
    var after;
    try { after = JSON.parse(ui.screen()); } catch (e) { after = []; }
    // 跳走的样子：卡片上的字没了，或者已经站在落地页（小说页/推广视频页）上。
    // 注意不能用「已成功领取」判断——广告页本来就一直有这行字，拿它当跳转信号会永远判成功。
    var landed = false;
    for (var k = 0; k < after.length; k++) {
        var t2 = after[k].t || "";
        if (t2.indexOf("阅读原文") >= 0 || t2.indexOf("目录") >= 0 ||
            t2.indexOf("看视频免广告") >= 0 || t2.indexOf("上滑继续观看视频") >= 0) {
            landed = true;
            break;
        }
    }
    var stillThere = findSpecNode(spec, after) != null;
    if (stillThere && !landed) {
        ui.log("第 " + attempt + " 次：点了没反应，卡片还在原位");
        return null;
    }
    ui.log("第 " + attempt + " 次：点开了「" + hit.word + "」");
    return hit;
}

function browseOpened() {
    toast("页面加载中");
    ui.log("点开了，等页面稳定");
    waitLoad(1500, 2500);

    var times = ui.rand(3, 9);   // 3~8 次
    toast("浏览：向上滑 " + times + " 次");
    ui.log("随机向上滑 " + times + " 次");
    for (var i = 0; i < times; i++) {
        if (!ui.ready()) return false;
        var s = snap();
        if (s.taskPage || s.counting || s.earned || s.claim) return true;
        // 冒挽留框就别滑了，先退出去
        if (ui.exists("坚持离开")) break;
        ui.swipeUp();
        waitLoad(5000, 10000);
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
        if (!backStep()) break;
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
        if (!backStep()) {
            ui.log(tag + "：刹车了，不再继续退");
            break;
        }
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
    var landingTries = 0;   // 从落地页往外退了几次
    var creativeOpened = false;  // 当前这支广告是否已经点开过卡片
    var creativeTries = 0;       // 当前这支广告扫了几次「点击文本」
    var liveTries = 0;           // 误入直播间后往外退了几次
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

        // 1.5 误入直播间：点「点击文本」被带进去，或者广告本身就是直播引流。
        // 直播间里全是商品和「去抢购」，认不出来就会一路按返回，最后退穿到首页。
        if (s.live) {
            idleMs = 0;
            liveTries++;
            if (liveTries > 4) {
                ui.log("在直播间退了 4 次还没出去，先放手");
                return snap().taskPage;
            }
            toast("误入直播间，退出 " + liveTries + "/4");
            ui.log("识别到直播间，退出去第 " + liveTries + " 次");
            if (!backStep()) return snap().taskPage;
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
                    ui.log("付费框：放弃奖励和关闭都没找到，退一步");
                    backStep();
                }
                toast("已放弃付费奖励");
            } else if (s3.claimX >= 0) {
                ui.tap(s3.claimX, s3.claimY);
                toast("已领奖励");
                ui.log("已点领取奖励");
                // 领完这支就结束了，后面是新的一支，计数跟着清零
                closeTries = 0;
                creativeOpened = false;
                creativeTries = 0;
                stayed = false;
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
                // 下面这支是全新广告，所有「这支广告做过什么」的计数一起清零，
                // 否则上一支点过卡片/关过广告，新的一支就再也不点了
                stayed = false;
                closeTries = 0;
                creativeOpened = false;
                creativeTries = 0;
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

            // 「点击文本」要在金币一到账就开始找，不能等随机停留。
            // 停留有几秒到三十秒，快手经常在这期间把广告收走、退回任务页。
            //
            // 这里有三个原来写错的地方，一起改了：
            //  · 原来只扫一次就把 clickedCreative 置 true，卡片晚渲染就永远点不到
            //    → 改成最多扫 3 次，扫不到不封口
            //  · 原来条件里带着 closeTries === 0，同一支广告关过一次就再也不点
            //    → 去掉这把锁，点不点卡片和关了几次没有关系
            //  · 原来点一下就当成功，其实可能点在没反应的小标签上
            //    → 点完立刻验页面是否跳走，没跳算这次失败，继续重试
            var spec = ui.param("clickTexts", "");
            // 只在这页确实是广告页时才点。直播间/商品页里的「去抢购」「立即购买」
            // 也会命中关键词，点进去就是另一个页面，还退不出来
            if (spec && !s.live && !s.home && !creativeOpened && creativeTries < 3) {
                creativeTries++;
                var hit = tryClickSpec(spec, creativeTries);
                if (hit != null) {
                    creativeOpened = true;
                    browseOpened();
                    spentMs += 9000;
                    var sBack = snap();
                    if (sBack.taskPage) return true;
                    if (sBack.landing) continue;
                } else if (creativeTries < 3) {
                    // 卡片常常比金币晚一两秒才渲染出来，等一会儿回到循环顶重新抄清单再扫
                    ui.log("卡片可能还没渲染，等 1~2 秒再扫第 " + (creativeTries + 1) + " 次");
                    waitLoad(1200, 2000);
                    continue;
                } else {
                    ui.log("「" + spec + "」扫了 3 次都没有，这条广告直接关");
                }
            }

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

            if (closeTries >= 3) {
                ui.log("关广告点了 3 次还没关掉，不再硬点，退一步");
                backStep();
                return snap().taskPage;
            }
            closeTries++;
            toast("关闭广告");
            // 重新抄一份，别用进落地页之前那份旧坐标
            var sClose = snap();
            if (sClose.adCloseX > 0) {
                ui.log("点关闭 (" + Math.round(sClose.adCloseX) + "," + Math.round(sClose.adCloseY) + ")");
                ui.tap(sClose.adCloseX, sClose.adCloseY);
            } else {
                ui.log("没拿到关闭图标的位置");
            }
            stayed = false;
            ui.sleep(2500);
            spentMs += 2500;
            continue;
        }

        // 5. 自己点进去的落地页（小说页 / 推广视频页）
        // 这不是「认不出界面」，是明明知道自己在哪、但还没退出去。
        // 原来这一档被归到「什么都没认出来」，只能干等 30 秒然后放弃，表现就是一直转圈。
        if (s.landing) {
            idleMs = 0;
            landingTries++;
            if (landingTries > 8) {
                ui.log("落地页退了 8 次还出不来，先放手");
                return false;
            }
            toast("还在落地页，退出去 " + landingTries + "/8");
            ui.log("识别到落地页（小说页/推广页），退一步，第 " + landingTries + " 次");
            if (!backStep()) return snap().taskPage;
            continue;
        }
        // 什么都认不出来的空档里，先确认自己没跑出任务流程
        if (s.home) {
            ui.log("已经跑到快手首页，不按返回，本轮收工");
            return false;
        }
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
