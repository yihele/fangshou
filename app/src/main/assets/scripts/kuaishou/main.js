/**
 * 快手 · 看广告
 * 主版 com.smile.gifmaker 与 极速版 com.kuaishou.nebula 通用。
 * 脚本只认文本，不认控件 id——两边的 id 完全不一样，而且会变。
 *
 * 这一版只做两件事，故意点到广告就停：
 *   1. 判断当前是不是任务界面
 *   2. 点中「450万」那张卡右侧的「领福利」
 *
 * 为什么点到就停：广告页长什么样还没拿到控件树，
 * 关广告那一步只能靠猜，猜错会让脚本在广告里乱点、卡死。
 * 先确认前两步准不准，广告页的数据补上再往下写。
 */

/** 任务界面认两样：标题「任务中心」和「看广告得金币」。两个都在才算站稳 */
function isTaskPage() {
    return ui.exists("任务中心") && ui.exists("看广告得金币");
}

/**
 * 回到任务列表最上面。
 * 列表能一直往下滚，「看广告得金币」在顶部，滚下去之后就点不到了，
 * 所以每轮开始先往回拉几下。
 */
function backToTop() {
    for (var i = 0; i < 3; i++) {
        ui.swipeDown();
        ui.sleep(ui.rand(260, 520));
    }
}

function run() {
    ui.log("=== 快手看广告 · 验证版 ===");

    if (!ui.ready()) {
        ui.log("无障碍没连上，退出");
        return;
    }

    // 壳启动脚本时会把快手拉到前台，这里等它切过来再读界面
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

    backToTop();

    // 「看广告得金币」全屏只有一处，拿它当锚点；
    // 「领福利」一屏有五个，只写文本会点错，必须缩到这张卡里再找。
    var ok = ui.clickNear("看广告得金币", "领福利");
    if (!ok) {
        ui.log("没点中「450万」旁边的领福利，可能卡片不在屏幕内");
        return;
    }
    ui.log("已点中 450万 那张卡的领福利，等广告起来");

    ui.sleep(ui.rand(2000, 3000));

    ui.log("广告应该已经打开。关广告这一步还没写，脚本到此为止。");
    ui.log("把广告页的控件树抓下来，才能补关闭逻辑。");
    ui.stop();
}
