package com.milan.b01.ui.data

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanDangerContainer
import com.milan.b01.ui.theme.MilanDangerText
import com.milan.b01.ui.theme.MilanDangerTextSoft

/**
 * 数据页的加载 / 失败 / 空态块。
 *
 * 三者被概览段与充电段共用，抽出来避免同一个空态在两处各写一份。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LoadingBlock() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp),
        contentAlignment = Alignment.Center,
    ) {
        LoadingIndicator(color = Accent, modifier = Modifier.size(32.dp))
    }
}

@Composable
internal fun ErrorBlock(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.card))
            .background(MilanDangerContainer)
            .padding(18.dp),
    ) {
        Text(
            "加载失败",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MilanDangerText,
        )
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = MilanDangerTextSoft)
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onRetry) { Text("重试", color = Accent) }
    }
}

@Composable
internal fun EmptyBlock() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MilanRadius.card))
            .background(MilanSurface)
            .padding(20.dp),
    ) {
        Text("暂无能耗数据", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text(
            "车辆上报能耗后这里会出现平均能耗、趋势与构成。可以先下拉刷新试试。",
            style = MaterialTheme.typography.bodySmall,
            color = Faint,
        )
    }
}
