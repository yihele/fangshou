package com.zidongqiao.shell.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zidongqiao.shell.core.LogLevel
import com.zidongqiao.shell.core.LogLine
import com.zidongqiao.shell.ui.components.EmptyHint
import com.zidongqiao.shell.ui.components.GlowCard
import com.zidongqiao.shell.ui.components.HairLine
import com.zidongqiao.shell.ui.components.TagPill
import com.zidongqiao.shell.ui.theme.Palette

@Composable
fun LogsScreen(
    logs: List<LogLine>,
    onClear: () -> Unit
) {
    val errors = logs.count { it.level == LogLevel.ERR }
    val okCount = logs.count { it.level == LogLevel.OK }
    val ctx = LocalContext.current

    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "运行日志",
                        color = Palette.Text,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp
                    )
                    Text("最近 ${logs.size} 条 · 实时", color = Palette.TextFaint, fontSize = 11.sp)
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Palette.SurfaceHi)
                        .border(1.dp, Palette.Border, RoundedCornerShape(10.dp))
                        .clickable {
                            // 屏幕上是倒序的，复制出去按时间正序排，读起来顺
                            val text = logs.reversed().joinToString("\n") { l ->
                                "${l.time}  ${l.level.tag}  ${l.source}  ${l.message}"
                            }
                            try {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("fangshou-log", text))
                                Toast.makeText(ctx, "已复制 ${logs.size} 条日志", Toast.LENGTH_SHORT).show()
                            } catch (t: Throwable) {
                                Toast.makeText(ctx, "复制失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text("复制", color = Palette.Primary, fontSize = 12.sp)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Palette.SurfaceHi)
                        .border(1.dp, Palette.Border, RoundedCornerShape(10.dp))
                        .clickable { onClear() }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text("清空", color = Palette.TextDim, fontSize = 12.sp)
                }
            }
        }

        item {
            GlowCard(accent = Palette.Accent, padding = 14.dp) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TagPill("成功 $okCount", Palette.Primary)
                    TagPill("错误 $errors", if (errors > 0) Palette.Danger else Palette.TextFaint)
                    Spacer(Modifier.weight(1f))
                    Text("按时间倒序", color = Palette.TextFaint, fontSize = 10.sp)
                }
            }
        }

        if (logs.isEmpty()) {
            item { EmptyHint("暂无日志") }
        }

        items(logs) { line ->
            LogRow(line)
        }
    }
}

@Composable
private fun LogRow(line: LogLine) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp)) {
        // 左侧时间 + 轴
        Column(
            Modifier.width(58.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                line.time,
                color = Palette.TextFaint,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(14.dp)) {
            Box(
                Modifier
                    .padding(top = 5.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(line.level.color)
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    line.source,
                    color = Palette.Text,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.width(6.dp))
                Text(line.level.tag, color = line.level.color, fontSize = 9.5.sp)
            }
            Spacer(Modifier.height(2.dp))
            Text(line.message, color = Palette.TextDim, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            HairLine()
        }
    }
}