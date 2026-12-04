package com.zidongqiao.shell

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zidongqiao.shell.core.ShellRepository
import com.zidongqiao.shell.ui.components.HairLine
import com.zidongqiao.shell.ui.screens.ConsoleScreen
import com.zidongqiao.shell.ui.screens.LogsScreen
import com.zidongqiao.shell.ui.screens.ScriptsScreen
import com.zidongqiao.shell.ui.screens.SettingsScreen
import com.zidongqiao.shell.ui.theme.Palette
import com.zidongqiao.shell.ui.theme.ZidongQiaoTheme

class MainActivity : ComponentActivity() {

    private val repo by lazy { (application as App).repo }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
    }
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
    val shell by repo.shell.collectAsState()
    val projects by repo.projects.collectAsState()
    val logs by repo.logs.collectAsState()
    val refreshing by repo.refreshing.collectAsState()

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
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.weight(1f)) {
                Crossfade(targetState = tab, animationSpec = tween(220), label = "tab") { current ->
                    when (current) {
                        Tab.CONSOLE -> ConsoleScreen(
                            shell = shell,
                            projects = projects,
                            refreshing = refreshing,
                            onRefresh = { repo.checkUpdate() },
                            onToggle = { repo.toggleProject(it) },
                            onOpenAccessibility = onOpenAccessibility
                        )

                        Tab.SCRIPTS -> ScriptsScreen(
                            shell = shell,
                            projects = projects,
                            refreshing = refreshing,
                            onCheck = { repo.checkUpdate() }
                        )

                        Tab.LOGS -> LogsScreen(logs = logs, onClear = { repo.clearLogs() })

                        Tab.SETTINGS -> SettingsScreen(appVersion = shell.appVersion)
                    }
                }
            }
            BottomBar(current = tab, onSelect = { tab = it })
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