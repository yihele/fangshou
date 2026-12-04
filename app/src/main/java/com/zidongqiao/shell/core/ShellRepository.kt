package com.zidongqiao.shell.core

import android.content.Context
import android.content.Intent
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

    /** 脚本运行时。一个项目一条线程，真实运行状态回灌到界面 */
    val engine: JsEngine = JsEngine(appContext) { level, source, msg ->
        scope.launch { log(parseLevel(level), source, msg) }
    }

    init {
        ScriptStore.seedFromAssets(appContext)
        syncShell()
        // 界面上的运行状态只认引擎的真实状态，不靠人工改
        scope.launch {
            engine.running.collect { set ->
                _projects.value = _projects.value.map { p ->
                    when {
                        p.id in set && p.state != RunState.RUNNING -> p.copy(state = RunState.RUNNING)
                        p.id !in set && p.state == RunState.RUNNING -> p.copy(state = RunState.PAUSED)
                        else -> p
                    }
                }
                syncShell()
            }
        }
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
            val localVer = ScriptStore.currentVer(appContext, d.id)
            ScriptProject(
                id = d.id,
                name = d.name,
                badge = d.badge,
                pkg = d.pkg,
                scriptVersion = when {
                    localVer > 0 -> "v$localVer"
                    remoteVer > 0 -> "待更新 v$remoteVer"
                    else -> "未配置"
                },
                state = old?.state ?: RunState.IDLE,
                todayRuns = old?.todayRuns ?: 0,
                dailyQuota = if (d.quota > 0) d.quota else 100,
                successRate = old?.successRate ?: 100,
                lastSync = old?.lastSync ?: "刚刚同步",
                accent = parseColor(d.accent, Palette.Primary),
                desc = d.desc,
                pendingUpdate = remoteVer > localVer,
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
        syncScripts(next)
    }

    /**
     * 清单里带了脚本包的项目，逐个比对版本并静默更新。
     * 正在跑的项目跳过，运行中换掉 main.js 会让逻辑前后不一致。
     */
    private fun syncScripts(list: List<ScriptProject>) {
        scope.launch(Dispatchers.IO) {
            for (p in list) {
                if (p.scriptUrl.isBlank()) continue
                if (engine.isRunning(p.id)) continue

                val pkg = ScriptPkg(
                    ver = p.scriptVerInt,
                    url = p.scriptUrl,
                    md5 = p.scriptMd5,
                    sig = p.scriptSig
                )
                val cur = ScriptStore.currentVer(appContext, p.id)
                when (val r = ScriptUpdater.update(appContext, p.id, pkg, cur)) {
                    is ScriptUpdater.Result.Done -> withContext(Dispatchers.Main) {
                        _projects.value = _projects.value.map {
                            if (it.id == p.id) it.copy(scriptVersion = "v${r.ver}", pendingUpdate = false)
                            else it
                        }
                        log(LogLevel.OK, p.name, "脚本已更新到 v${r.ver}")
                    }

                    is ScriptUpdater.Result.Failed -> withContext(Dispatchers.Main) {
                        log(LogLevel.ERR, p.name, "脚本更新失败：${r.msg}")
                    }

                    else -> Unit
                }
            }
        }
    }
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

    /** 这个项目当前是不是在跑，UI 拿它决定点一下是启动还是停止 */
    fun isRunning(id: String): Boolean = engine.isRunning(id)

    /**
     * 启动/停止一个项目。
     * choice 只在启动时用，由用户在弹框里选：拉起哪个 App，还是他自己已经摆好了界面。
     * 正在跑的时候点就是停，choice 忽略。
     */
    fun toggleProject(id: String, choice: LaunchChoice? = null) {
        val p = _projects.value.firstOrNull { it.id == id } ?: return

        // 正在跑 → 停
        if (engine.isRunning(id)) {
            engine.stop(id)
            return
        }

        // 启动前的两道检查，任何一道不过都不启动
        if (!isAccessibilityEnabled()) {
            log(LogLevel.WARN, p.name, "无障碍服务没开，先去系统设置里打开")
            return
        }
        if (!ScriptStore.hasScript(appContext, id)) {
            log(LogLevel.ERR, p.name, "这个项目还没有脚本（本地无 main.js）")
            return
        }

        when (choice) {
            is LaunchChoice.App -> {
                val target = launchApp(choice.pkg)
                if (target == null) {
                    log(LogLevel.ERR, p.name, "拉不起 ${choice.pkg}，可能没装")
                    return
                }
                log(LogLevel.INFO, p.name, "已把 ${AppNames.of(target)} 拉到前台，等它起来再跑")
                scope.launch {
                    delay(1800)
                    engine.start(id)
                }
            }

            LaunchChoice.Manual -> {
                // 用户自己把目标 App 摆到前台了，壳这会儿在后台，
                // 直接交给引擎；脚本开头会自己确认前台是不是目标包名。
                log(LogLevel.INFO, p.name, "按「已经开好了」启动，直接跑")
                scope.launch {
                    delay(800)
                    engine.start(id)
                }
            }

            null -> log(LogLevel.WARN, p.name, "没有选要打开的 App，先不启动")
        }
    }

    /** 当前活动窗口的包名，比「最后一个无障碍事件」准 */
    private fun currentForeground(): String =
        com.zidongqiao.shell.accessibility.AutoAccessibilityService.instance
            ?.rootInActiveWindow?.packageName?.toString()
            ?: com.zidongqiao.shell.accessibility.AutoAccessibilityService.lastEventPackage.orEmpty()

    /** 按包名拉起 App，拉得起来返回包名，拉不起来返回 null */
    private fun launchApp(pkg: String): String? {
        return try {
            val i = appContext.packageManager.getLaunchIntentForPackage(pkg) ?: return null
            i.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                        Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT
            )
            appContext.startActivity(i)
            pkg
        } catch (t: Throwable) {
            log(LogLevel.WARN, "启动器", "拉起 $pkg 失败：" + t.message)
            null
        }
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

    /** 壳级模块（悬浮抓取球、dump 上传）往日志页写东西的入口 */
    fun appendShellLog(msg: String) {
        log(LogLevel.INFO, "抓取", msg)
    }

    /**
     * 无障碍被系统收走时由保活服务回调，一个进程只报一次。
     *
     * 只做三件事：把还在跑的脚本停掉、把项目状态改成异常、写一条说得清的日志。
     * 界面原来会一直显示「运行中」，实际上什么都读不到，那样比报错更耽误事。
     */
    fun onAccessibilityLost() {
        engine.running.value.toList().forEach { engine.stop(it) }
        log(
            LogLevel.ERR,
            "保活",
            "无障碍服务已被系统关闭，脚本已停。这是系统收回权限，App 自己开不回来，" +
                "要去系统设置 → 无障碍 里重新打开"
        )
        _projects.value = _projects.value.map { p ->
            if (p.state == RunState.RUNNING) p.copy(state = RunState.ERROR) else p
        }
        syncShell()
    }

    private fun log(level: LogLevel, source: String, message: String) {
        _logs.value = (
            listOf(LogLine(fmt.format(Date()), level, source, message)) + _logs.value
            ).take(200)
    }

    /** 引擎回写日志时把字符串级别转成枚举 */
    private fun parseLevel(s: String): LogLevel = when (s.uppercase()) {
        "OK" -> LogLevel.OK
        "WARN" -> LogLevel.WARN
        "ERR" -> LogLevel.ERR
        else -> LogLevel.INFO
    }

    // ---------------- 兜底数据 ----------------

    /** 清单拉不到时显示的默认项目，保证首装离线也有东西看 */
    private fun defaultProjects() = listOf(
        ScriptProject(
            id = "kuaishou", name = "快手 · 看广告", badge = "快手",
            pkg = "com.smile.gifmaker|com.kuaishou.nebula", scriptVersion = "待同步",
            state = RunState.IDLE, todayRuns = 0, dailyQuota = 120, successRate = 100,
            lastSync = "未同步", accent = Palette.Primary,
            desc = "主版和极速版通用，翻宝箱、看广告、循环下一轮"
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