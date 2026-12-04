package com.zidongqiao.shell.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zidongqiao.shell.core.RunState
import com.zidongqiao.shell.core.ScriptProject
import com.zidongqiao.shell.core.ShellState
import com.zidongqiao.shell.ui.components.GlowCard
import com.zidongqiao.shell.ui.components.HairLine
import com.zidongqiao.shell.ui.components.MiniStat
import com.zidongqiao.shell.ui.components.PulseDot
import com.zidongqiao.shell.ui.components.RingGauge
import com.zidongqiao.shell.ui.components.SectionHeader
import com.zidongqiao.shell.ui.components.TagPill
import com.zidongqiao.shell.ui.components.ThinBar
import com.zidongqiao.shell.ui.theme.Palette

@Composable
fun ConsoleScreen(
    shell: ShellState,
    projects: List<ScriptProject>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onToggle: (String) -> Unit,
    onOpen: (String) -> Unit,
    onOpenAccessibility: () -> Unit
) {
    val running = projects.count { it.state == RunState.RUNNING }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { TopBar(refreshing, onRefresh) }
        item { HeroCard(shell, running, projects.size, onOpenAccessibility) }
        item {
            SectionHeader("项目", "全部启动", onAction = {
                projects.filter { it.state != RunState.RUNNING }.forEach { onToggle(it.id) }
            })
        }
        items(projects, key = { it.id }) { p ->
            ProjectCard(p, onOpen = { onOpen(p.id) }, onToggle = { onToggle(p.id) })
        }
        item {
            Text(
                text = "脚本全部走热更通道，改选择器只需更新配置，不需要重新装包",
                color = Palette.TextFaint,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp, start = 2.dp)
            )
        }
    }
}

@Composable
private fun TopBar(refreshing: Boolean, onRefresh: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Brush.linearGradient(listOf(Palette.Primary, Palette.Accent))),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFF07110D))
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "放手",
                color = Palette.Text,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp
            )
            Text(
                "脚本热更 · 远程改 不用重装",
                color = Palette.TextFaint,
                fontSize = 11.sp
            )
        }
        val spin by rememberInfiniteTransition(label = "spin").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
            label = "deg"
        )
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Palette.SurfaceHi)
                .border(1.dp, Palette.Border, CircleShape)
                .clickable { onRefresh() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = "检查更新",
                tint = if (refreshing) Palette.Primary else Palette.TextDim,
                modifier = Modifier.size(19.dp).rotate(if (refreshing) spin else 0f)
            )
        }
    }
}

@Composable
private fun HeroCard(
    shell: ShellState,
    running: Int,
    total: Int,
    onOpenAccessibility: () -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.verticalGradient(listOf(Color(0xFF16202B), Color(0xFF0E141C)))
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(Palette.Primary.copy(0.35f), Palette.Border, Palette.Accent.copy(0.18f))
                ),
                RoundedCornerShape(24.dp)
            )
    ) {
        // 角落光晕
        Box(
            Modifier
                .size(190.dp)
                .background(
                    Brush.radialGradient(
                        listOf(Palette.Primary.copy(0.10f), Color.Transparent)
                    )
                )
        )
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PulseDot(if (running > 0) Palette.Primary else Palette.TextFaint, size = 7.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    if (running > 0) "引擎在线" else "引擎待命",
                    color = if (running > 0) Palette.Primary else Palette.TextDim,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onOpenAccessibility() }
                ) {
                    TagPill(
                        if (shell.accessibilityOn) "无障碍 已开" else "无障碍 未开",
                        if (shell.accessibilityOn) Palette.Primary else Palette.Warn
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                RingGauge(
                    progress = if (total == 0) 0f else running.toFloat() / total,
                    color = Palette.Primary,
                    modifier = Modifier.size(104.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "$running/$total",
                            color = Palette.Text,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text("运行中", color = Palette.TextFaint, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    StatusLine("无障碍服务", shell.accessibilityOn, if (shell.accessibilityOn) "已连接" else "未连接")
                    StatusLine("脚本引擎", shell.engineReady, if (shell.engineReady) "就绪" else "空闲")
                    StatusLine("更新通道", shell.channelOnline, shell.channelName)
                }
            }

            Spacer(Modifier.height(16.dp))
            HairLine()
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                MiniStat("${shell.totalRuns}", "今日执行", Palette.Text)
                MiniStat("${shell.okRuns}", "成功", Palette.Primary)
                MiniStat("${shell.failRuns}", "失败", if (shell.failRuns > 0) Palette.Danger else Palette.TextFaint)
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, ok: Boolean, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(if (ok) Palette.Primary else Palette.TextFaint)
        )
        Spacer(Modifier.width(7.dp))
        Text(label, color = Palette.TextDim, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text(
            value,
            color = if (ok) Palette.Text else Palette.TextFaint,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun ProjectCard(p: ScriptProject, onOpen: () -> Unit, onToggle: () -> Unit) {
    val progress = if (p.dailyQuota == 0) 0f else p.todayRuns.toFloat() / p.dailyQuota
    GlowCard(
        accent = p.accent,
        padding = 14.dp,
        modifier = Modifier.clickable { onOpen() }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.accent.copy(alpha = 0.13f))
                    .border(1.dp, p.accent.copy(alpha = 0.30f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    p.badge,
                    color = p.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        p.name,
                        color = Palette.Text,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (p.pendingUpdate) {
                        Spacer(Modifier.width(6.dp))
                        TagPill("有新版本", Palette.Accent)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    "脚本 ${p.scriptVersion} · ${p.lastSync}同步",
                    color = Palette.TextFaint,
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = p.state == RunState.RUNNING,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF06140E),
                    checkedTrackColor = Palette.Primary,
                    checkedBorderColor = Palette.Primary,
                    uncheckedThumbColor = Palette.TextFaint,
                    uncheckedTrackColor = Palette.SurfaceHi,
                    uncheckedBorderColor = Palette.Border
                ),
                modifier = Modifier.scale(0.82f)
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(p.desc, color = Palette.TextDim, fontSize = 12.sp, maxLines = 1)

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TagPill(p.state.label, p.state.color)
            Spacer(Modifier.width(10.dp))
            ThinBar(progress, p.accent, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Text(
                "${p.todayRuns}/${p.dailyQuota}",
                color = Palette.TextDim,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}