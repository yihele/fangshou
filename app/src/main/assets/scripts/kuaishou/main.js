/**
 * 快手极速版 · 看广告
 *
 * 当前是「链路验证版」：只做检测和日志，不执行任何点击。
 * 目的是确认五件事能通——脚本能加载、参数能读、无障碍能连、日志能回传、停止能生效。
 * 业务逻辑等真机的控件树 dump 出来之后再写，那时候才知道该点什么。
 */

function run() {
    ui.log("脚本启动");
    ui.log("屏幕 " + ui.width() + " x " + ui.height());
    ui.log("无障碍服务：" + (ui.ready() ? "已连接" : "未连接"));

    var p = ui.params();
    ui.log("参数：" + JSON.stringify(p));

    var rounds = parseInt(ui.param("rounds", "20"), 10);
    if (isNaN(rounds) || rounds <= 0) rounds = 20;

    var interval = parseInt(ui.param("interval", "8"), 10);
    if (isNaN(interval) || interval < 2) interval = 8;

    ui.log("计划巡检 " + rounds + " 次，间隔约 " + interval + " 秒");

    for (var i = 1; i <= rounds; i++) {
        // 间隔带随机，不让节奏固定成机器
        ui.sleep(ui.rand(interval * 1000, (interval + 3) * 1000));

        var pkg = ui.pkg();
        var inApp = pkg.indexOf("kuaishou") >= 0;
        ui.log("第 " + i + " 次 | 前台：" + (pkg || "未知") + (inApp ? "" : "（不在快手，跳过）"));
        if (!inApp) continue;

        // 只检测存在性，不点击
        var marks = [];
        if (ui.exists("领取奖励", "看广告得")) marks.push("奖励入口");
        if (ui.exists("跳过", "关闭广告")) marks.push("广告浮层");
        if (ui.exists("宝箱", "开宝箱")) marks.push("宝箱");
        ui.log(marks.length ? "检测到：" + marks.join("、") : "本页没检测到已知入口");
    }

    ui.log("巡检结束");
}