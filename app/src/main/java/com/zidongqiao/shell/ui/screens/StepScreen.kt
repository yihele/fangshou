package com.zidongqiao.shell.ui.screens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.zidongqiao.shell.App
import com.zidongqiao.shell.accessibility.FloatGrab
import com.zidongqiao.shell.accessibility.FloatPick
import com.zidongqiao.shell.core.Recorder
import com.zidongqiao.shell.ui.components.EmptyHint
import com.zidongqiao.shell.ui.components.GlowCard
import com.zidongqiao.shell.ui.theme.Palette
import com.zidongqiao.shell.ui.theme.ZidongQiaoTheme

/**
 * 录制步骤的查看与生成。
 *
 * 从悬浮工具条上的「步N」打开，所以它是个独立页面——悬浮条上塞不下一个能删能改的列表。
 */
class StepScreen : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ZidongQiaoTheme {
                StepRoot(onBack = { finish() })
            }
        }
    }
}

@Composable
private fun StepRoot(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val repo = (ctx.applicationContext as App).repo
    val projects by repo.projects.collectAsState()

    var project by remember { mutableStateOf(FloatPick.targetProject(ctx)) }
    var steps by remember(project) { mutableStateOf(Recorder.list(ctx, project)) }
    var rounds by remember { mutableStateOf("1") }

    fun reload() {
        steps = Recorder.list(ctx, project)
        FloatGrab.refreshStepCount(ctx)
    }

    Column(Modifier.fillMaxSize().background(Palette.Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "‹  关闭",
                color = Palette.TextDim,
                fontSize = 13.sp,
                modifier = Modifier.clickable { onBack() }.padding(end = 12.dp)
            )
            Column(Modifier.weight(1f)) {
                Text("录制步骤", color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("录到哪个项目，点哪一步，都能改", color = Palette.TextFaint, fontSize = 11.sp)
            }
            Text(
                "清空",
                color = Palette.Warn,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        if (steps.isEmpty()) return@clickable
                        Recorder.clear(ctx, project)
                        reload()
                        Toast.makeText(ctx, "已清空", Toast.LENGTH_SHORT).show()
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        // ---- 选项目 ----
        Text(
            "录给哪个项目",
            color = Palette.TextFaint,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            projects.forEach { p ->
                val on = p.id == project
                Text(
                    p.name,
                    color = if (on) Palette.Bg else Palette.TextDim,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (on) Palette.Primary else Palette.Surface.copy(alpha = 0.6f))
                        .border(1.dp, if (on) Palette.Primary else Palette.BorderSoft, RoundedCornerShape(10.dp))
                        .clickable {
                            project = p.id
                            FloatPick.setTargetProject(ctx, p.id)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        if (project.isBlank()) {
            EmptyHint("先在上面选一个项目。\n选好之后回到要自动化的界面，用悬浮条上的准星取点。")
            return@Column
        }

        if (steps.isEmpty()) {
            EmptyHint("还没有步骤。\n回到目标界面，把准星拖到要点的控件上按一下，就会记下第一步。")
        } else {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(steps) { i, s ->
                    GlowCard(padding = 0.dp) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                "${i + 1}",
                                color = Palette.Primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(22.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    s.note.ifBlank { s.kind },
                                    color = Palette.Text,
                                    fontSize = 12.5.sp
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    s.code,
                                    color = Palette.TextFaint,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Text(
                                "删",
                                color = Palette.TextFaint,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        Recorder.removeAt(ctx, project, i)
                                        reload()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        // ---- 底部：轮数 + 生成 ----
        Column(
            Modifier
                .fillMaxWidth()
                .background(Palette.Surface.copy(alpha = 0.5f))
                .navigationBarsPadding()
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("循环轮数", color = Palette.TextDim, fontSize = 12.sp)
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .width(64.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Palette.Bg)
                        .border(1.dp, Palette.BorderSoft, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    BasicTextField(
                        value = rounds,
                        onValueChange = { v -> rounds = v.filter { it.isDigit() }.take(4) },
                        singleLine = true,
                        textStyle = TextStyle(color = Palette.Text, fontSize = 12.sp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text("填 1 就是只跑一遍", color = Palette.TextFaint, fontSize = 10.5.sp)
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (steps.isEmpty()) Palette.Surface else Palette.Primary)
                    .clickable {
                        if (steps.isEmpty()) {
                            Toast.makeText(ctx, "没有步骤可生成", Toast.LENGTH_SHORT).show()
                            return@clickable
                        }
                        val n = rounds.toIntOrNull() ?: 1
                        val path = Recorder.build(ctx, project, n)
                        Toast.makeText(ctx, "已生成：$path", Toast.LENGTH_LONG).show()
                        onBack()
                    }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "生成脚本（覆盖 main.js）",
                    color = if (steps.isEmpty()) Palette.TextFaint else Palette.Bg,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}