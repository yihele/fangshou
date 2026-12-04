package com.zidongqiao.shell.core

import android.content.Context
import android.graphics.Color as AndroidColor
import android.provider.Settings
import androidx.compose.ui.graphics.Color
import com.zidongqiao.shell.ui.theme.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 壳的唯一状态源。
 *
 * 项目列表不再写死：启动或点刷新时去 Gitee 的 dist 分支拉 manifest.json，
 * 清单里有多少项目就渲染多少个。拉不到时退回内置那几条，保证界面不会是空的。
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

    /** 有新壳版本时非空，UI 据此弹窗 */
    private val _update = MutableStateFlow<ShellRelease?>(null)
    val update: StateFlow<ShellRelease?> = _update.asStateFlow()

    init {
        syncShell()
        startTicker()
        scope.launch { refreshFromCloud(silent = true) }
    }

    // ---------------- 云端清单 ----------------

    /**
     * 拉清单并刷新项目列表。失败时保留当前列表，只把通道状态置为离线。
     * @return 是否拉到并解析成功
     */
    suspend fun refreshFromCloud(silent: Boolean = false): Boolean {
        if (_refreshing.value) return false
        _refreshing.value = true
        return try {
            val text = withContext(Dispatchers.IO) { Net.fetchManifest() }
            val manifest = text?.let { Manifest.parse(it) }
            if (manifest == null) {
                _shell.value = _shell.value.copy(channelOnline = false)
                if (!silent) log(LogLevel.ERR, "更新通道", "清单拉取失败，沿用本地列表")
                false
            } else {
                applyManifest(manifest)
                true
            }
        } finally {
            _refreshing.value = false
        }
    }

    private fun applyManifest(manifest: Manifest) {
        val previous = _projects.value.associateBy { it.id }
        val next = manifest.projects.map { d ->
            val old = previous[d.id]
            val remoteVer = d.script?.ver ?: 0
            ScriptProject(
                id = d.id,
                name = d.name,
                badge = d.badge,
                pkg = d.pkg,
                scriptVersion = if (remoteVer > 0) "v$remoteVer" else "未配置",
                state = old?.state ?: RunState.IDLE,
                todayRuns = old?.todayRuns ?: 0,
                dailyQuota = if (d.quota > 0) d.quota else 100,
                successRate = old?.successRate ?: 100,
                lastSync = old?.lastSync ?: "刚刚",
                accent = parseColor(d.accent, Palette.Primary),
                desc = d.desc,
                pendingUpdate = old == null || (old.scriptVerInt < remoteVer),
                scriptVerInt = remoteVer,
                scriptUrl = d.script?.url.orEmpty(),
                scriptMd5 = d.script?.md5.orEmpty(),
                scriptSig = d.script?.sig.orEmpty(),
                params = d.params
            )
        }

        _projects.value = next
        _shell.value = _shell.value.copy(
            channelOnline = true,
            scriptCount = next.size
        )
        log(LogLevel.OK, "更新通道", "清单已更新，共 ${next.size} 个项目")

        manifest.shell?.let { sh ->
            val installed = SelfUpdater.installedCode(appContext)
            if (sh.versionCode > installed) {
                _update.value = sh
                log(LogLevel.INFO, "壳更新", "发现新版本 ${sh.versionName}")
            } else {
                log(LogLevel.INFO, "壳更新", "当前已是最新 ${sh.versionName}")
            }
        }
        syncShell()
    }

    /** 用户点了「稍后」 */
    fun dismissUpdate() {
        _update.value?.let { sh ->
            if (!sh.force) _update.value = null
        }
    }

    // ---------------- 本地状态 ----------------

    fun syncShell() {
        val on = isAccessibilityEnabled()
        val running = _projects.value.count { it.state == RunState.RUNNING }
        val total = _projects.value.sumOf { it.todayRuns }
        val ok = _projects.value.sumOf { it.todayRuns * it.successRate / 100 }
        _shell.value = _shell.value.copy(
            accessibilityOn = on,
            engineReady = on && running > 0,
            totalRuns = total,
            okRuns = ok,
            failRuns = total - ok,
            scriptCount = _projects.value.size
        )
    }

    fun isAccessibilityEnabled(): Boolean {
        val expected = "${appContext.packageName}/$AutoAccessibilityName"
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
            log(
                if (target.state == RunState.RUNNING) LogLevel.OK else LogLevel.WARN,
                target.name,
                if (target.state == RunState.RUNNING) "脚本已启动，等待目标页面" else "脚本已暂停"
            )
        }
        syncShell()
    }

    fun checkUpdate(onDone: (String) -> Unit = {}) {
        if (_refreshing.value) return
        scope.launch {
            log(LogLevel.INFO, "更新通道", "正在比对云端清单…")
            val ok = refreshFromCloud()
            onDone(if (ok) "已同步" else "拉取失败")
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun log(level: LogLevel, source: String, message: String) {
        _logs.value = (
            listOf(LogLine(fmt.format(Date()), level, source, message)) + _logs.value
            ).take(200)
    }

    /** 演示心跳：接真引擎后删掉 */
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
                log(level, p.name, msg)
                _projects.value = _projects.value.map {
                    if (it.id == p.id) it.copy(todayRuns = (it.todayRuns + 1).coerceAtMost(it.dailyQuota))
                    else it
                }
                syncShell()
            }
        }
    }

    // ---------------- 兜底数据 ----------------

    /** 清单拉不到时显示的默认项目，保证首装离线也有东西看 */
    private fun defaultProjects() = listOf(
        ScriptProject(
            id = "kuaishou", name = "快手极速版 · 看广告", badge = "快手",
            pkg = "com.kuaishou.nebula", scriptVersion = "待同步",
            state = RunState.IDLE, todayRuns = 0, dailyQuota = 120, successRate = 100,
            lastSync = "未同步", accent = Palette.Primary,
            desc = "自动翻宝箱、关广告、循环下一轮"
        ),
        ScriptProject(
            id = "fudai", name = "福袋 · 直播间抢包", badge = "福袋",
            pkg = "com.smile.gifmaker", scriptVersion = "待同步",
            state = RunState.IDLE, todayRuns = 0, dailyQuota = 80, successRate = 100,
            lastSync = "未同步", accent = Palette.Accent,
            desc = "进入指定直播间，进入福袋倒计时并参抢"
        ),
        ScriptProject(
            id = "xianyu", name = "闲鱼 · 多号巡检", badge = "闲鱼",
            pkg = "com.taobao.idlefish", scriptVersion = "待同步",
            state = RunState.IDLE, todayRuns = 0, dailyQuota = 40, successRate = 100,
            lastSync = "未同步", accent = Palette.Warn,
            desc = "切换账号、检查消息与在售商品状态"
        )
    )

    private fun seedLogs(): List<LogLine> {
        val base = Date().time
        fun t(offsetSec: Long) = fmt.format(Date(base - offsetSec * 1000))
        return listOf(
            LogLine(t(3), LogLevel.INFO, "引擎", "壳已启动，正在同步云端清单"),
            LogLine(t(30), LogLevel.WARN, "更新通道", "等待网络返回")
        )
    }

    private fun parseColor(hex: String, fallback: Color): Color = try {
        Color(AndroidColor.parseColor(hex))
    } catch (e: Exception) {
        fallback
    }

    companion object {
        const val AutoAccessibilityName = "com.zidongqiao.shell.accessibility.AutoAccessibilityService"
    }
}