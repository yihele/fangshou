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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zidongqiao.shell.ui.components.GlowCard
import com.zidongqiao.shell.ui.components.HairLine
import com.zidongqiao.shell.ui.components.SectionHeader
import com.zidongqiao.shell.ui.theme.Palette

@Composable
fun SettingsScreen(
    appVersion: String,
    grabOn: Boolean,
    grabReady: Boolean,
    onGrabChange: (Boolean) -> Unit,
    onOpenDump: () -> Unit
) {
    var autoCheck by remember { mutableStateOf(true) }
    var wifiOnly by remember { mutableStateOf(true) }
    var jitter by remember { mutableStateOf(true) }

    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(Modifier.padding(top = 4.dp)) {
                Text(
                    "设置",
                    color = Palette.Text,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                Text("壳的行为都在这里改", color = Palette.TextFaint, fontSize = 11.sp)
            }
        }

        item { SectionHeader("执行") }
        item {
            GlowCard(padding = 0.dp) {
                SettingSwitch("随机抖动", "点击间隔上下浮动，避免节奏一致", jitter) { jitter = it }
                RowDivider()
                SettingValue("操作间隔", "800 – 1600 ms")
                RowDivider()
                SettingValue("失败重试", "3 次 · 间隔 5s")
                RowDivider()
                SettingValue("单轮超时", "35 s")
            }
        }

        item { SectionHeader("控件抓取") }
        item {
            GlowCard(accent = Palette.Primary, padding = 0.dp) {
                SettingSwitch(
                    "悬浮抓取球",
                    if (grabReady) "任何界面都能点一下把控件树导出来" else "需要先开启无障碍服务",
                    grabOn,
                    onGrabChange
                )
                RowDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpenDump() }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("查看已抓取的控件树", color = Palette.Text, fontSize = 13.5.sp)
                        Spacer(Modifier.height(2.dp))
                        Text("抓完自动传云端，本地也留一份", color = Palette.TextFaint, fontSize = 10.5.sp)
                    }
                    Text("›", color = Palette.TextDim, fontSize = 16.sp)
                }
            }
        }

        item { SectionHeader("更新") }
        item {
            GlowCard(accent = Palette.Accent, padding = 0.dp) {
                SettingValue("分发通道", "gitee.com/yihele/fangshou · dist")
                RowDivider()
                SettingSwitch("启动时自动检查", "打开应用即比对版本清单", autoCheck) { autoCheck = it }
                RowDivider()
                SettingSwitch("仅 WiFi 下载", "移动网络下只提示不下载", wifiOnly) { wifiOnly = it }
            }
        }

        item { SectionHeader("安全") }
        item {
            GlowCard(accent = Palette.Primary, padding = 0.dp) {
                SettingValue("脚本验签", "ECDSA P-256 · 已启用")
                RowDivider()
                SettingValue("未签名包", "拒绝执行并告警")
                RowDivider()
                SettingValue("签名公钥", "9F:3C:A1:74…45:93")
            }
        }

        item { SectionHeader("关于") }
        item {
            GlowCard(padding = 0.dp) {
                SettingValue("应用版本", appVersion)
                RowDivider()
                SettingValue("架构", "Kotlin 壳 + 脚本热更")
                RowDivider()
                SettingValue("运行环境", "Android 7.0+")
            }
        }

        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Palette.Surface.copy(alpha = 0.6f))
                    .border(1.dp, Palette.BorderSoft, RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Text(
                    "当前界面为架构样张：页面结构、状态流、配色与交互已定稿，引擎、下载器、验签为待接入的接口，接上即可跑真脚本。",
                    color = Palette.TextFaint,
                    fontSize = 11.sp,
                    lineHeight = 17.sp
                )
            }
        }
    }
}

@Composable
private fun RowDivider() {
    Box(Modifier.padding(horizontal = 14.dp)) { HairLine() }
}

@Composable
private fun SettingValue(title: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Palette.Text, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
        Text(
            value,
            color = Palette.TextDim,
            fontSize = 11.5.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    sub: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.Text, fontSize = 13.5.sp)
            Spacer(Modifier.height(2.dp))
            Text(sub, color = Palette.TextFaint, fontSize = 10.5.sp)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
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
}