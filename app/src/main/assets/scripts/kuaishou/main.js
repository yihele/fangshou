/**
 * 快手 · 看广告
 * 主版 com.smile.gifmaker 与 极速版 com.kuaishou.nebula 通用。
 * 只认文本，不认控件 id——两边的 id 不一样，而且会变。
 *
 * 一轮的流程：
 *   认任务界面 → 回到列表顶 → 点「450万」那张卡的「领福利」
 *   → 等广告倒计时走完 → 回任务界面 → 下一轮
 *
 * 广告页是快手自家的激励视频（#award_video_root_view），
 * 倒计时那行文本形如「17s后可领取1095金币」，
 * 所以「还在不在倒计时」直接看这行里有没有「后可领取」就行，不用碰 id。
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
 * 回到任务列表最上面。
 * 列表能一直往下滚，「看广告得金币」在顶部，滚下去之后就点不到了。
 */
function backToTop() {
    for (var i = 0; i < 3; i++) {
        ui.swipeDown();
        ui.sleep(ui.rand(220, 420));
    }
}

/**
 * 广告页顶部的领取条，位置固定在状态栏下面一条。
 * 倒计时结束后如果没自己回到任务页，就点这一块试试。
 * 用屏幕比例算，不写死像素，换手机也能对上。
 */
function tapClaim() {
    var w = ui.width();
    var h = ui.height();
    ui.tapRect(w * 0.05, h * 0.055, w * 0.52, h * 0.087);
}

/**
 * 等广告走完。返回 true 表示已经回到任务界面。
 * 最多等 90 秒，超时也返回 false，交给上层决定。
 */
function waitAdDone() {
    var waited = 0;
    while (waited < 90000) {
        if (!ui.ready()) return false;
        if (isTaskPage()) return true;

        if (!counting()) {
            // 倒计时没了，给它两秒结算奖励
            ui.sleep(2000);
            if (isTaskPage()) return true;
            // 还没回去，点一下领取条
            tapClaim();
            ui.sleep(2200);
            if (isTaskPage()) return true;
            // 兜底：按返回退出广告
            ui.back();
            ui.sleep(1800);
            if (isTaskPage()) return true;
            return false;
        }

        ui.sleep(1000);
        waited += 1000;
    }
    return isTaskPage();
}

function run() {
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
    ui.log("已确认在任务界面");

    var total = parseInt(ui.param("rounds", "20"), 10);
    if (isNaN(total) || total <= 0) total = 20;
    var gap = parseInt(ui.param("interval", "6"), 10);
    if (isNaN(gap) || gap < 2) gap = 6;
    ui.log("计划跑 " + total + " 轮，轮间隔约 " + gap + " 秒");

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

        backToTop();

        // 「看广告得金币」只有一处，拿它当锚点；
        // 「领福利」一屏有五个，只写文本会点错，必须缩到这张卡里再找。
        var ok = ui.clickNear("看广告得金币", "领福利");
        if (!ok) {
            ui.log("第 " + n + " 轮：没点中领福利，可能卡片不在屏幕里");
            ui.sleep(ui.rand(2000, 3500));
            continue;
        }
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
        ui.log("第 " + n + " 轮完成，累计 " + done + " 轮");

        // 轮间隔带随机，别把节奏走成固定频率
        ui.sleep(ui.rand(gap * 1000, (gap + 3) * 1000));
    }

    ui.log("跑完了，成功 " + done + " 轮");
}
