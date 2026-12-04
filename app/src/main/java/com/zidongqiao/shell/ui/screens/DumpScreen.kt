package com.zidongqiao.shell.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zidongqiao.shell.core.DumpUploader
import com.zidongqiao.shell.ui.components.EmptyHint
import com.zidongqiao.shell.ui.components.GlowCard
import com.zidongqiao.shell.ui.theme.Palette
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 已抓取的控件树列表与查看。文件存在 files/external/dump/，抓一次多一个。
 */
@Composable
fun DumpScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var viewing by remember { mutableStateOf<File?>(null) }
    var list by remember { mutableStateOf(loadFiles(ctx)) }

    val current = viewing
    if (current != null) {
        DumpDetail(file = current, onBack = { viewing = null })
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "‹  返回",
                color = Palette.TextDim,
                fontSize = 13.sp,
                modifier = Modifier.clickable { onBack() }.padding(end = 12.dp)
            )
            Column(Modifier.weight(1f)) {
                Text("控件树", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("抓取记录，点开看全文", color = Palette.TextFaint, fontSize = 11.sp)
            }
            Text(
                "刷新",
                color = Palette.Accent,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { list = loadFiles(ctx) }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        if (list.isEmpty()) {
            EmptyHint("还没有抓取记录。\n打开设置里的悬浮抓取球，在任意界面点「抓」。")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(list) { f ->
                    GlowCard(padding = 0.dp) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { viewing = f }
                                .padding(14.dp)
                        ) {
                            Text(
                                f.name,
                                color = Palette.Text,
                                fontSize = 12.5.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${fmtSize(f.length())} · ${fmtTime(f.lastModified())}",
                                color = Palette.TextFaint,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DumpDetail(file: File, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val text = remember(file) {
        try {
            file.readText()
        } catch (e: Exception) {
            "读取失败：${e.message}"
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "‹  列表",
                color = Palette.TextDim,
                fontSize = 13.sp,
                modifier = Modifier.clickable { onBack() }.padding(end = 12.dp)
            )
            Column(Modifier.weight(1f)) {
                Text(
                    file.name,
                    color = Palette.Text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text("${text.length} 字", color = Palette.TextFaint, fontSize = 10.5.sp)
            }
            Text(
                "复制",
                color = Palette.Primary,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        try {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("dump", text))
                            Toast.makeText(ctx, "已复制 ${text.length} 字", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            Toast.makeText(ctx, "复制失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface.copy(alpha = 0.55f))
                .border(1.dp, Palette.BorderSoft, RoundedCornerShape(14.dp))
        ) {
            // 横向滚动，防止长行被折断看不出结构
            Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text,
                    color = Palette.TextDim,
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

private fun loadFiles(ctx: Context): List<File> {
    val d = DumpUploader.localDir(ctx)
    return d.listFiles()
        ?.filter { it.isFile && it.name.endsWith(".txt") }
        ?.sortedByDescending { it.lastModified() }
        ?: emptyList()
}

private fun fmtSize(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "${b / 1024} KB"
    else -> String.format("%.1f MB", b / 1024f / 1024f)
}

private fun fmtTime(t: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(t))