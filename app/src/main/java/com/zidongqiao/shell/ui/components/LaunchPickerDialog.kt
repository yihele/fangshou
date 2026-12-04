package com.zidongqiao.shell.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zidongqiao.shell.core.AppNames
import com.zidongqiao.shell.core.LaunchChoice
import com.zidongqiao.shell.ui.theme.Palette

/**
 * 点启动时先问一句：拉起哪个 App，还是用户已经自己摆好了。
 * 一个项目挂两个包（正版 + 极速版）时，壳分不清该开哪个，只能问。
 */
@Composable
fun LaunchPickerDialog(
    projectName: String,
    pkgs: List<String>,
    onDismiss: () -> Unit,
    onPick: (LaunchChoice) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF18222E), Color(0xFF0D131A))))
                .border(1.dp, Palette.Primary.copy(alpha = 0.30f), RoundedCornerShape(24.dp))
                .padding(22.dp)
        ) {
            Text(
                "启动 $projectName",
                color = Palette.Text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "选一个要打开的 App；已经手动摆到目标界面的，选最后一项。",
                color = Palette.TextDim,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(16.dp))
            HairLine()
            Spacer(Modifier.height(14.dp))

            pkgs.forEach { pkg ->
                PickRow(
                    title = "打开${AppNames.of(pkg)}",
                    sub = pkg
                ) { onPick(LaunchChoice.App(pkg)) }
                Spacer(Modifier.height(8.dp))
            }

            PickRow(
                title = "我已经开好了",
                sub = "壳退到后台，直接在这上面跑"
            ) { onPick(LaunchChoice.Manual) }

            Spacer(Modifier.height(18.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Palette.SurfaceHi)
                    .border(1.dp, Palette.Border, RoundedCornerShape(13.dp))
                    .clickable { onDismiss() },
                contentAlignment = Alignment.Center
            ) {
                Text("取消", color = Palette.TextDim, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun PickRow(title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.Border, RoundedCornerShape(13.dp))
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = Palette.Text,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            Text(sub, color = Palette.TextFaint, fontSize = 11.sp)
        }
    }
}
