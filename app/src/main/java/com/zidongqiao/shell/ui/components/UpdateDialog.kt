package com.zidongqiao.shell.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zidongqiao.shell.core.ShellRelease
import com.zidongqiao.shell.core.SelfUpdater
import com.zidongqiao.shell.ui.theme.Palette

/**
 * 壳更新弹窗。下载进度、失败提示、强制更新都在这一个卡片里。
 */
@Composable
fun UpdateDialog(
    release: ShellRelease,
    progress: Float?,
    ready: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val busy = progress != null
    Dialog(
        onDismissRequest = { if (!release.force && !busy) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !release.force && !busy,
            dismissOnClickOutside = false
        )
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF18222E), Color(0xFF0D131A))))
                .border(1.dp, Palette.Primary.copy(alpha = 0.30f), RoundedCornerShape(24.dp))
                .padding(22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Palette.Primary.copy(alpha = 0.14f))
                        .border(1.dp, Palette.Primary.copy(alpha = 0.30f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.SystemUpdate,
                        null,
                        tint = Palette.Primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "发现新版本",
                        color = Palette.Text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "v${release.versionName}",
                        color = Palette.Primary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                if (release.force) {
                    TagPill("必须更新", Palette.Danger)
                }
            }

            Spacer(Modifier.height(16.dp))
            HairLine()
            Spacer(Modifier.height(16.dp))

            Text("更新内容", color = Palette.TextDim, fontSize = 11.sp, letterSpacing = 0.5.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                release.notes.ifBlank { "本次更新优化了运行稳定性。" },
                color = Palette.Text,
                fontSize = 13.sp,
                lineHeight = 20.sp
            )

            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("安装包", color = Palette.TextFaint, fontSize = 11.sp)
                Spacer(Modifier.width(6.dp))
                Text(
                    SelfUpdater.humanSize(release.size),
                    color = Palette.TextDim,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            if (busy) {
                val p = (progress ?: 0f).coerceIn(0f, 1f)
                val pct = (p * 100).toInt()
                Spacer(Modifier.height(12.dp))
                ThinBar(p, Palette.Primary, height = 8.dp, minVisible = true)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (release.size > 0)
                        "下载中 $pct%（${SelfUpdater.humanSize((p * release.size).toLong())} / ${SelfUpdater.humanSize(release.size)}）"
                    else
                        "下载中 $pct%",
                    color = Palette.TextDim,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            if (ready && !busy && error == null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "已下载并校验通过，点下面按钮安装",
                    color = Palette.Primary,
                    fontSize = 11.5.sp
                )
            }

            if (error != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    error,
                    color = Palette.Danger,
                    fontSize = 11.5.sp,
                    textAlign = TextAlign.Start
                )
            }

            Spacer(Modifier.height(20.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!release.force) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Palette.SurfaceHi)
                            .border(1.dp, Palette.Border, RoundedCornerShape(13.dp))
                            .clickable(enabled = !busy) { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("稍后", color = Palette.TextDim, fontSize = 14.sp)
                    }
                }
                Box(
                    Modifier
                        .weight(1.4f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(
                            if (busy) Brush.horizontalGradient(
                                listOf(Palette.SurfaceHi, Palette.SurfaceHi)
                            ) else Brush.horizontalGradient(listOf(Palette.Primary, Color(0xFF2FBF83)))
                        )
                        .clickable(enabled = !busy) { onConfirm() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        when {
                            busy -> "下载中…"
                            ready -> "安装"
                            error != null -> "重试"
                            else -> "立即更新"
                        },
                        color = if (busy) Palette.TextDim else Color(0xFF04140D),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}