package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.components.MilanIconButton
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText

/**
 * 首页顶栏：车名、VIN 后六位、数据来源、新鲜度与一个统一刷新入口。
 *
 * 单独成文件是为了让页面骨架只关心"卡片怎么排"，也避免 HomeScreen 继续贴近长文件基线。
 */
@Composable
internal fun TopBar(
    title: String,
    vin: String?,
    updatedAtMs: Long,
    source: HomeStatusSource?,
    pollSeconds: Int,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MilanText,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (vin != null) {
                    Text(
                        "VIN …${vin.takeLast(6)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MilanTertiary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("·", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
                    Spacer(Modifier.width(6.dp))
                }
                // 来源只给一个词，不解释通道：缓存比云端更旧，用略亮的次级色提示，不制造焦虑。
                source?.let {
                    Text(
                        it.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (it == HomeStatusSource.CACHE) MilanSecondary else MilanTertiary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("·", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
                    Spacer(Modifier.width(6.dp))
                }
                FreshnessIndicator(capturedAtMs = updatedAtMs, pollSeconds = pollSeconds)
            }
        }
        MilanIconButton(
            kind = MilanIconKind.Refresh, contentDescription = "刷新车况与用车数据",
            onClick = onRefresh,
            enabled = !refreshing,
        )
    }
}
