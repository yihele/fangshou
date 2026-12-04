package com.zidongqiao.shell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zidongqiao.shell.accessibility.AutoAccessibilityService
import com.zidongqiao.shell.accessibility.FloatGrab
import com.zidongqiao.shell.accessibility.FloatPick
import com.zidongqiao.shell.core.LaunchChoice
import com.zidongqiao.shell.core.Net
import com.zidongqiao.shell.core.ScriptProject
import com.zidongqiao.shell.core.SelfUpdater
import com.zidongqiao.shell.core.ShellRepository
import com.zidongqiao.shell.ui.components.HairLine
import com.zidongqiao.shell.ui.components.LaunchPickerDialog
import com.zidongqiao.shell.ui.components.UpdateDialog
import com.zidongqiao.shell.ui.screens.ConsoleScreen
import com.zidongqiao.shell.ui.screens.DumpScreen
import com.zidongqiao.shell.ui.screens.LogsScreen
import com.zidongqiao.shell.ui.screens.ProjectDetailScreen
import com.zidongqiao.shell.ui.screens.ScriptsScreen
import com.zidongqiao.shell.ui.screens.SettingsScreen
import com.zidongqiao.shell.ui.screens.StepScreen
import com.zidongqiao.shell.ui.theme.Palette
import com.zidongqiao.shell.ui.theme.ZidongQiaoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {

    private val repo by lazy { (application as App).repo }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 保活通知要用通知权限（Android 13 起是运行时权限），没有它通知栏那条提示不显示
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            try {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
            } catch (t: Throwable) {
                // 拒了也不影响脚本，只是看不到那条保活通知
            }
        }
        setContent {
            ZidongQiaoTheme {
                Root(
                    repo = repo,
                    onOpenAccessibility = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        repo.syncShell()
        // 界面在前台时启动前台服务不受限制，这里补一刀：
        // 万一无障碍服务那边的启动被系统拦了，打开一次应用也能把保活挂上
        com.zidongqiao.shell.accessibility.KeepAliveService.start(this)
    }
}

/** LocalContext 常常是包了一层的 ContextWrapper，顺着 baseContext 找到真正的 Activity */
private fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private enum class Tab(val label: String, val icon: ImageVector) {
    CONSOLE("控制台", Icons.Rounded.SpaceDashboard),
    SCRIPTS("脚本", Icons.Rounded.Extension),
    LOGS("日志", Icons.Rounded.ReceiptLong),
    SETTINGS("设置", Icons.Rounded.Tune)
}

@Composable
private fun Root(repo: ShellRepository, onOpenAccessibility: () -> Unit) {
    var tab by remember { mutableStateOf(Tab.CONSOLE) }
    var openedId by remember { mutableStateOf<String?>(null) }
    val shell by repo.shell.collectAsState()
    val projects by repo.projects.collectAsState()
    val logs by repo.logs.collectAsState()
    val refreshing by repo.refreshing.collectAsState()
    val update by repo.update.collectAsState()

    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var lastStep by remember { mutableStateOf(-1) }
    // 下好并校验过的安装包，非空时按钮变成「安装」，不再自动弹安装器
    var apkReady by remember { mutableStateOf<File?>(null) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val main = remember { Handler(Looper.getMainLooper()) }

    var showDump by remember { mutableStateOf(false) }
    var grabOn by remember { mutableStateOf(FloatGrab.isOn(ctx)) }
    var recProject by remember { mutableStateOf(FloatPick.targetProject(ctx)) }
    var waitMin by remember { mutableStateOf(FloatGrab.waitRange(ctx).first) }
    var waitMax by remember { mutableStateOf(FloatGrab.waitRange(ctx).second) }

    // 点启动时先弹框问：拉哪个 App，还是用户已经自己摆好了
    var picker by remember { mutableStateOf<ScriptProject?>(null) }

    fun requestToggle(id: String) {
        if (repo.isRunning(id)) {
            repo.toggleProject(id)
            return
        }
        picker = projects.firstOrNull { it.id == id }
    }

    // 返回键：子页面逐层退回，主界面连按两次才退出
    val lastBack = remember { LongArray(1) }
    BackHandler {
        when {
            showDump -> showDump = false
            openedId != null -> openedId = null
            tab != Tab.CONSOLE -> tab = Tab.CONSOLE
            else -> {
                val now = SystemClock.elapsedRealtime()
                if (now - lastBack[0] <= 2000) {
                    ctx.findActivity()?.finish()
                } else {
                    lastBack[0] = now
                    Toast.makeText(ctx, "再按一次退出", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Palette.BgTop,
                    0.28f to Palette.Bg,
                    1f to Color(0xFF07090C)
                )
            )
    ) {
        // 整个界面统一让出键盘高度。Activity 开了 edge-to-edge，
        // 清单里的 adjustResize 不生效，只能在这里自己处理，否则输入框会被键盘盖住
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            val opened = projects.firstOrNull { it.id == openedId }
            Box(Modifier.weight(1f)) {
                when {
                    showDump -> DumpScreen(onBack = { showDump = false })
                    opened != null -> ProjectDetailScreen(
                        project = opened,
                        onBack = { openedId = null },
                        onToggle = { requestToggle(opened.id) }
                    )
                    else -> Crossfade(targetState = tab, animationSpec = tween(220), label = "tab") { current ->
                        when (current) {
                            Tab.CONSOLE -> ConsoleScreen(
                                shell = shell,
                                projects = projects,
                                refreshing = refreshing,
                                onRefresh = { repo.checkUpdate() },
                                onToggle = { requestToggle(it) },
                                onOpen = { openedId = it },
                                onOpenAccessibility = onOpenAccessibility
                            )

                            Tab.SCRIPTS -> ScriptsScreen(
                                shell = shell,
                                projects = projects,
                                refreshing = refreshing,
                                onCheck = { repo.checkUpdate() }
                            )

                            Tab.LOGS -> LogsScreen(logs = logs, onClear = { repo.clearLogs() })

                            Tab.SETTINGS -> SettingsScreen(
                                appVersion = shell.appVersion,
                                grabOn = grabOn,
                                grabReady = shell.accessibilityOn,
                                onGrabChange = { want ->
                                    val svc = AutoAccessibilityService.instance
                                    if (svc != null) {
                                        grabOn = FloatGrab.setEnabled(svc, want)
                                    } else {
                                        grabOn = false
                                    }
                                },
                                onOpenDump = { showDump = true },
                                recordProject = recProject,
                                projectNames = projects.map { it.id to it.name },
                                onPickProject = { id ->
                                    recProject = id
                                    FloatPick.setTargetProject(ctx, id)
                                },
                                waitMin = waitMin,
                                waitMax = waitMax,
                                onWaitChange = { lo, hi ->
                                    val lo2 = lo.coerceAtLeast(0)
                                    val hi2 = hi.coerceAtLeast(lo2)
                                    waitMin = lo2
                                    waitMax = hi2
                                    FloatGrab.setWaitRange(ctx, lo2, hi2)
                                },
                                onOpenSteps = {
                                    try {
                                        val i = Intent(ctx, StepScreen::class.java)
                                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        ctx.startActivity(i)
                                    } catch (t: Throwable) {
                                        // 起不来就算了，别崩
                                    }
                                },
                                accessibilityOn = shell.accessibilityOn,
                                onOpenAccessibility = {
                                    // 掉了只能人自己回去开，应用没有任何办法程序化打开它
                                    try {
                                        ctx.startActivity(
                                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    } catch (t: Throwable) {
                                        Toast.makeText(ctx, "打不开无障碍设置页", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onIgnoreBattery = {
                                    // 先试「忽略电池优化」的授权弹窗，被 ROM 拦了就退回应用详情页
                                    val ok = try {
                                        ctx.startActivity(
                                            Intent(
                                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                android.net.Uri.parse("package:${ctx.packageName}")
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                        true
                                    } catch (t: Throwable) {
                                        false
                                    }
                                    if (!ok) {
                                        try {
                                            ctx.startActivity(
                                                Intent(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    android.net.Uri.parse("package:${ctx.packageName}")
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        } catch (t: Throwable) {
                                            Toast.makeText(ctx, "打不开设置页", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
            if (opened == null && !showDump) {
                BottomBar(current = tab, onSelect = { tab = it })
            }
        }

        val release = update
        if (release != null) {
            UpdateDialog(
                release = release,
                progress = progress,
                ready = apkReady != null,
                error = error,
                onDismiss = {
                    error = null
                    progress = null
                    apkReady = null
                    repo.dismissUpdate()
                },
                onConfirm = {
                    error = null
                    val done = apkReady
                    if (done != null) {
                        // 已经下好并校验过，这一下点的就是安装
                        when (SelfUpdater.install(ctx, done)) {
                            SelfUpdater.InstallResult.STARTED -> {
                                apkReady = null
                                error = null
                            }
                            SelfUpdater.InstallResult.NEED_PERMISSION ->
                                error = "已跳到授权页，打开「安装未知应用」后回来点安装"
                            SelfUpdater.InstallResult.FAILED -> error = "调起安装失败，检查文件是否完整"
                        }
                    } else {
                        lastStep = -1
                        progress = 0f
                        scope.launch {
                            val file = SelfUpdater.apkFile(ctx)
                            val ok = withContext(Dispatchers.IO) {
                                Net.download(release.url, file, release.size) { p ->
                                    val step = (p * 100).toInt()
                                    if (step != lastStep) {
                                        lastStep = step
                                        main.post { progress = p }
                                    }
                                }
                            }
                            progress = null
                            if (!ok) {
                                error = "下载失败，检查网络后重试"
                                return@launch
                            }
                            if (release.md5.isNotEmpty()) {
                                val real = withContext(Dispatchers.IO) { Net.md5(file) }
                                if (!real.equals(release.md5, ignoreCase = true)) {
                                    file.delete()
                                    error = "安装包校验不通过，已丢弃"
                                    return@launch
                                }
                            }
                            // 下完并校验通过就直接调起系统安装器，不再让用户多点一下。
                            // 先记下文件，万一授权没开或调起失败，按钮还能当「安装」重试用
                            apkReady = file
                            when (SelfUpdater.install(ctx, file)) {
                                SelfUpdater.InstallResult.STARTED -> {
                                    apkReady = null
                                    error = null
                                    repo.dismissUpdate()
                                }
                                SelfUpdater.InstallResult.NEED_PERMISSION ->
                                    error = "已跳到授权页，打开「安装未知应用」后回来点安装"
                                SelfUpdater.InstallResult.FAILED ->
                                    error = "调起安装失败，点下面按钮重试"
                            }
                        }
                    }
                }
            )
        }

        // 启动前问一句：拉哪个 App，还是用户已经自己摆好了
        picker?.let { p ->
            val pkgs = p.pkg.split('|').map { it.trim() }.filter { it.isNotEmpty() }
            LaunchPickerDialog(
                projectName = p.name,
                pkgs = pkgs,
                onDismiss = { picker = null },
                onPick = { choice ->
                    picker = null
                    if (choice is LaunchChoice.Manual) {
                        // 壳先退到后台，露出来的就是用户已经摆好的那个界面
                        ctx.findActivity()?.moveTaskToBack(true)
                    }
                    repo.toggleProject(p.id, choice)
                }
            )
        }
    }
}

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color(0xF00C1016))
            .navigationBarsPadding()
    ) {
        HairLine()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Tab.entries.forEach { t ->
                val selected = t == current
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelect(t) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                if (selected) Palette.Primary.copy(alpha = 0.13f) else Color.Transparent
                            )
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            t.icon,
                            contentDescription = t.label,
                            tint = if (selected) Palette.Primary else Palette.TextFaint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        t.label,
                        color = if (selected) Palette.Primary else Palette.TextFaint,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}