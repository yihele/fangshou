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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zidongqiao.shell.core.ScriptProject
import com.zidongqiao.shell.core.ShellState
import com.zidongqiao.shell.ui.components.GlowCard
import com.zidongqiao.shell.ui.components.HairLine
import com.zidongqiao.shell.ui.components.SectionHeader
import com.zidongqiao.shell.ui.components.TagPill
import com.zidongqiao.shell.ui.theme.Palette

@Composable
fun ScriptsScreen(
    shell: ShellState,
    projects: List<ScriptProject>,
    refreshing: Boolean,
    onCheck: () -> Unit
) {
    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(Modifier.padding(top = 4.dp)) {
                Text(
                    "脚本与更新",
                    color = Palette.Text,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                Text("逻辑在云端，装一次壳就行", color = Palette.TextFaint, fontSize = 11.sp)
            }
        }

        item {
            GlowCard(accent = Palette.Accent) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Rounded.CloudSync, Palette.Accent)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("更新通道", color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(3.dp))
                        Text("坚果云 WebDAV · version.json", color = Palette.TextFaint, fontSize = 11.sp)
                    }
                    TagPill(if (shell.channelOnline) "在线" else "离线", if (shell.channelOnline) Palette.Primary else Palette.Danger)
                }
                Spacer(Modifier.height(14.dp))
                HairLine()
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("上次检查", color = Palette.TextFaint, fontSize = 11.sp)
                        Text("刚刚", color = Palette.Text, fontSize = 13.sp)
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (refreshing) Modifier.background(Palette.SurfaceHi)
                                else Modifier.background(
                                    Brush.horizontalGradient(listOf(Palette.Accent, Palette.Primary))
                                )
                            )
                            .clickable(enabled = !refreshing) { onCheck() }
                            .padding(horizontal = 18.dp, vertical = 9.dp)
                    ) {
                        Text(
                            if (refreshing) "检查中…" else "立即检查",
                            color = if (refreshing) Palette.TextDim else Color(0xFF07130E),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        item { SectionHeader("项目版本") }

        items(projects.size) { i ->
            val p = projects[i]
            GlowCard(accent = p.accent, padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(3.dp))
                        Text(p.pkg, color = Palette.TextFaint, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                    }
                    TagPill(
                        if (p.pendingUpdate) "可更新" else "已最新",
                        if (p.pendingUpdate) Palette.Warn else Palette.PrimaryDim
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    VersionChip("当前", p.scriptVersion, Palette.TextDim)
                    Spacer(Modifier.width(8.dp))
                    VersionChip("通道", if (p.pendingUpdate) "v${nextVersion(p.scriptVersion)}" else p.scriptVersion, p.accent)
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(Palette.SurfaceHi)
                            .clickable { }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.History, null, tint = Palette.TextFaint, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("回滚", color = Palette.TextDim, fontSize = 11.sp)
                    }
                }
            }
        }

        item { SectionHeader("安全") }

        item {
            GlowCard(accent = Palette.Primary, padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Rounded.VerifiedUser, Palette.Primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("脚本包验签", color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(3.dp))
                        Text("ECDSA P-256 · 未签名包一律不执行", color = Palette.TextFaint, fontSize = 11.sp)
                    }
                    TagPill("已启用", Palette.Primary)
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.28f))
                        .padding(10.dp)
                ) {
                    Text(
                        "公钥指纹  9F:3C:A1:74:B2:0E:5D:88:C4:6A:1B:2F:70:DE:45:93",
                        color = Palette.TextFaint,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
private fun IconBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.13f))
            .border(1.dp, color.copy(alpha = 0.28f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun VersionChip(label: String, value: String, color: Color) {
    Row(
        Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(Palette.SurfaceHi)
            .border(1.dp, Palette.BorderSoft, RoundedCornerShape(9.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Palette.TextFaint, fontSize = 10.sp)
        Spacer(Modifier.width(5.dp))
        Text(value, color = color, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
    }
}

private fun nextVersion(v: String): String {
    val parts = v.removePrefix("v").split(".")
    if (parts.size < 3) return v
    val patch = (parts[2].toIntOrNull() ?: 0) + 1
    return "${parts[0]}.${parts[1]}.$patch"
}