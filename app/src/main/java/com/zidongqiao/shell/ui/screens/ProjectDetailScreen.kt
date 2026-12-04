package com.zidongqiao.shell.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zidongqiao.shell.core.ParamDef
import com.zidongqiao.shell.core.ParamStore
import com.zidongqiao.shell.core.RunState
import com.zidongqiao.shell.core.ScriptProject
import com.zidongqiao.shell.ui.components.GlowCard
import com.zidongqiao.shell.ui.components.HairLine
import com.zidongqiao.shell.ui.components.PulseDot
import com.zidongqiao.shell.ui.components.SectionHeader
import com.zidongqiao.shell.ui.components.TagPill
import com.zidongqiao.shell.ui.theme.Palette
import kotlinx.coroutines.launch

/**
 * 单个项目的详情。参数表单完全由清单里的 params 决定，
 * 加项目、加参数都不用改这里。
 */
@Composable
fun ProjectDetailScreen(
    project: ScriptProject,
    onBack: () -> Unit,
    onToggle: () -> Unit
) {
    // 键盘让位统一在 MainActivity 根布局处理，这里不再单独加 imePadding，
    // 否则会叠加两遍，内容被顶得太高
    Column(Modifier.fillMaxSize()) {
        // 顶栏
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Palette.SurfaceHi)
                    .border(1.dp, Palette.Border, CircleShape)
                    .clickable { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = Palette.TextDim,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    project.name,
                    color = Palette.Text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    // 一个项目可以挂多个包名，用 | 分隔，展示时拆开
                    project.pkg.split('|')
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                        .ifBlank { "未配置包名" },
                    color = Palette.TextFaint,
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            TagPill(project.state.label, project.state.color)
        }

        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { OverviewCard(project) }

            item { SectionHeader("参数", "${project.params.size} 项") }

            if (project.params.isEmpty()) {
                item {
                    GlowCard(accent = Palette.TextFaint) {
                        Text(
                            "该项目还没有配置参数",
                            color = Palette.Text,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "在清单里给这个项目加上 params 数组，这里会自动出现对应的表单项，不用改代码。",
                            color = Palette.TextFaint,
                            fontSize = 11.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            } else {
                items(project.params, key = { it.key }) { def ->
                    ParamRow(project.id, def)
                }
            }

            item {
                Text(
                    "参数只保存在本机，不会上传。",
                    color = Palette.TextFaint,
                    fontSize = 10.5.sp,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }
        }

        // 底部启停
        Column(
            Modifier
                .fillMaxWidth()
                .background(Color(0xF00C1016))
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            HairLine()
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (project.state == RunState.RUNNING)
                            Brush.horizontalGradient(listOf(Palette.SurfaceHi, Palette.SurfaceHi))
                        else
                            Brush.horizontalGradient(listOf(project.accent, Palette.Primary))
                    )
                    .clickable { onToggle() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (project.state == RunState.RUNNING) "暂停这个项目" else "启动这个项目",
                    color = if (project.state == RunState.RUNNING) Palette.TextDim else Color(0xFF04140D),
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun OverviewCard(project: ScriptProject) {
    GlowCard(accent = project.accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(project.accent.copy(alpha = 0.13f))
                    .border(1.dp, project.accent.copy(alpha = 0.30f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(project.badge, color = project.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(project.desc, color = Palette.Text, fontSize = 12.5.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PulseDot(project.state.color, size = 6.dp, animated = project.state == RunState.RUNNING)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "脚本 ${project.scriptVersion} · ${project.lastSync}",
                        color = Palette.TextFaint,
                        fontSize = 10.5.sp
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        HairLine()
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Mini(project.todayRuns.toString(), "今日")
            Mini("${project.dailyQuota}", "上限")
            Mini("${project.successRate}%", "成功率")
        }
    }
}

@Composable
private fun Mini(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            color = Palette.Text,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        Text(label, color = Palette.TextFaint, fontSize = 10.sp)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ParamRow(projectId: String, def: ParamDef) {
    val ctx = LocalContext.current
    val initial = remember(def.key) { ParamStore.get(ctx, projectId, def.key, def.def) }
    var value by remember(def.key) { mutableStateOf(initial) }

    GlowCard(accent = Palette.TextFaint, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(def.label, color = Palette.Text, fontSize = 13.5.sp)
                if (def.hint.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(def.hint, color = Palette.TextFaint, fontSize = 10.5.sp, lineHeight = 15.sp)
                }
            }
            Spacer(Modifier.width(12.dp))

            when (def.type) {
                "switch" -> {
                    val checked = value.equals("true", true) || value == "1"
                    Switch(
                        checked = checked,
                        onCheckedChange = {
                            value = it.toString()
                            ParamStore.set(ctx, projectId, def.key, value)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF06140E),
                            checkedTrackColor = Palette.Primary,
                            checkedBorderColor = Palette.Primary,
                            uncheckedThumbColor = Palette.TextFaint,
                            uncheckedTrackColor = Palette.SurfaceHi,
                            uncheckedBorderColor = Palette.Border
                        ),
                        modifier = Modifier.scale(0.78f)
                    )
                }

                else -> {
                    val numeric = def.type == "number"
                    // 键盘弹起来后这个输入框可能落到键盘后面，
                    // 拿到焦点就主动把自己滚到可见区域
                    val bring = remember { BringIntoViewRequester() }
                    val scope = rememberCoroutineScope()
                    Box(
                        Modifier
                            .width(if (numeric) 96.dp else 132.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.30f))
                            .border(1.dp, Palette.BorderSoft, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 9.dp)
                    ) {
                        BasicTextField(
                            value = value,
                            onValueChange = {
                                value = it
                                ParamStore.set(ctx, projectId, def.key, it)
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = Palette.Text,
                                fontSize = 12.5.sp,
                                textAlign = if (numeric) TextAlign.End else TextAlign.Start,
                                fontFamily = if (numeric) FontFamily.Monospace else FontFamily.Default
                            ),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text
                            ),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.Primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { st ->
                                    if (st.isFocused) scope.launch { bring.bringIntoView() }
                                }
                                .bringIntoViewRequester(bring)
                        )
                    }
                }
            }
        }
    }
}