package com.zidongqiao.shell.core

import android.content.Context
import android.provider.Settings
import com.zidongqiao.shell.ui.theme.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 壳的唯一状态源。
 *
 * 当前阶段：项目列表、运行计数为演示数据，无障碍开关为真实读取系统设置。
 * 接真实引擎时，只需替换 [startEngine] / [toggleProject] 的实现，UI 不用动。
 */
class ShellRepository(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.CHINA)

    private val _projects = MutableStateFlow(defaultProjects())
    val projects: StateFlow<List<ScriptProject>> = _projects.asStateFlow()

    private val _shell = MutableStateFlow(ShellState())
    val shell: StateFlow<ShellState> = _shell.asStateFlow()

    private val _logs = MutableStateFlow(seedLogs())
    val logs: StateFlow<List<LogLine>> = _logs.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    init {
        syncShell()
        startTicker()
    }

    /** 读取真实的系统无障碍开关状态，同步到壳状态 */
    fun syncShell() {
        val on = isAccessibilityEnabled()
        val running = _projects.value.count { it.state == RunState.RUNNING }
        val ok = _projects.value.sumOf { it.todayRuns * it.successRate / 100 }
        val total = _projects.value.sumOf { it.todayRuns }
        _shell.value = _shell.value.copy(
            accessibilityOn = on,
            engineReady = on && running > 0,
            channelOnline = true,
            totalRuns = total,
            okRuns = ok,
            failRuns = total - ok,
            scriptCount = _projects.value.size
        )
    }

    fun isAccessibilityEnabled(): Boolean {
        val expected = "${appContext.packageName}/${AutoAccessibilityName}"
        val enabled = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun toggleProject(id: String) {
        _projects.value = _projects.value.map { p ->
            if (p.id != id) p else p.copy(
                state = if (p.state == RunState.RUNNING) RunState.PAUSED else RunState.RUNNING
            )
        }
        val target = _projects.value.firstOrNull { it.id == id }
        if (target != null) {
            pushLog(
                LogLine(
                    time = fmt.format(Date()),
                    level = if (target.state == RunState.RUNNING) LogLevel.OK else LogLevel.WARN,
                    source = target.name,
                    message = if (target.state == RunState.RUNNING) "脚本已启动，等待目标页面" else "脚本已暂停"
                )
            )
        }
        syncShell()
    }

    /** 模拟一次“检查更新”，真实实现换成 Updater 拉 version.json */
    fun checkUpdate(onDone: (String) -> Unit = {}) {
        if (_refreshing.value) return
        scope.launch {
            _refreshing.value = true
            pushLog(LogLine(fmt.format(Date()), LogLevel.INFO, "更新通道", "正在比对版本清单…"))
            delay(900)
            _refreshing.value = false
            pushLog(LogLine(fmt.format(Date()), LogLevel.OK, "更新通道", "清单校验通过，全部为最新"))
            onDone("已是最新")
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun pushLog(line: LogLine) {
        _logs.value = (listOf(line) + _logs.value).take(200)
    }

    /** 每 6 秒产出一条心跳日志，让界面有真实的“在跑”感觉；接真实引擎后删掉即可 */
    private fun startTicker() {
        scope.launch {
            val phrases = listOf(
                "节点刷新完成" to LogLevel.INFO,
                "命中广告按钮，已点击" to LogLevel.OK,
                "倒计时 5s，等待关闭" to LogLevel.INFO,
                "页面结构变化，走坐标兜底" to LogLevel.WARN,
                "本次任务完成，进入间隔" to LogLevel.OK
            )
            while (true) {
                delay(6000)
                val running = _projects.value.filter { it.state == RunState.RUNNING }
                if (running.isEmpty()) continue
                val p = running.random()
                val (msg, level) = phrases.random()
                pushLog(LogLine(fmt.format(Date()), level, p.name, msg))
                _projects.value = _projects.value.map {
                    if (it.id == p.id) it.copy(todayRuns = (it.todayRuns + 1).coerceAtMost(it.dailyQuota))
                    else it
                }
                syncShell()
            }
        }
    }

    private fun defaultProjects() = listOf(
        ScriptProject(
            id = "kuaishou",
            name = "快手极速版 · 看广告",
            badge = "快手",
            pkg = "com.kuaishou.nebula",
            scriptVersion = "v1.4.2",
            state = RunState.RUNNING,
            todayRuns = 86,
            dailyQuota = 120,
            successRate = 97,
            lastSync = "8 分钟前",
            accent = Palette.Primary,
            desc = "自动翻宝箱、关广告、循环下一轮"
        ),
        ScriptProject(
            id = "fudai",
            name = "福袋 · 直播间抢包",
            badge = "福袋",
            pkg = "com.smile.gifmaker",
            scriptVersion = "v2.0.7",
            state = RunState.PAUSED,
            todayRuns = 34,
            dailyQuota = 80,
            successRate = 91,
            lastSync = "1 小时前",
            accent = Palette.Accent,
            desc = "进入指定直播间，识别福袋倒计时并参抢"
        ),
        ScriptProject(
            id = "xianyu",
            name = "闲鱼 · 多号巡检",
            badge = "闲鱼",
            pkg = "com.taobao.idlefish",
            scriptVersion = "v0.9.1",
            state = RunState.IDLE,
            todayRuns = 0,
            dailyQuota = 40,
            successRate = 100,
            lastSync = "昨天",
            accent = Palette.Warn,
            desc = "切换账号、检查消息与在售商品状态",
            pendingUpdate = true
        )
    )

    private fun seedLogs(): List<LogLine> {
        val base = Date().time
        fun t(offsetSec: Long) = fmt.format(Date(base - offsetSec * 1000))
        return listOf(
            LogLine(t(2), LogLevel.OK, "快手极速版 · 看广告", "第 86 轮完成，累计 +312 金币"),
            LogLine(t(9), LogLevel.INFO, "引擎", "无障碍事件通道正常，心跳 100ms"),
            LogLine(t(24), LogLevel.WARN, "快手极速版 · 看广告", "未找到「领取」按钮，已启用坐标兜底"),
            LogLine(t(38), LogLevel.OK, "福袋 · 直播间抢包", "已抢到福袋 ×1，倒计时 30s"),
            LogLine(t(66), LogLevel.INFO, "更新通道", "坚果云清单比对完成，无新版本"),
            LogLine(t(120), LogLevel.ERR, "闲鱼 · 多号巡检", "目标应用未安装，跳过本轮"),
            LogLine(t(180), LogLevel.OK, "引擎", "无障碍服务已连接，节点树可读")
        )
    }

    companion object {
        /** 无障碍服务的全限定类名，供系统设置比对 */
        const val AutoAccessibilityName = "com.zidongqiao.shell.accessibility.AutoAccessibilityService"
    }
}