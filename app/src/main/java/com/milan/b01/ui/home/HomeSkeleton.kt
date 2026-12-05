package com.milan.b01.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.theme.MilanRadius
import com.milan.b01.ui.theme.MilanSurfaceHigh

/**
 * 首屏加载骨架：按真实布局排，读完状态时不再整页跳一次高度。
 *
 * 手机是 Hero → 四格快捷 → 四条折叠行；平板把 Hero 和快捷卡并排，
 * 与 [HomeScreen] 的 extraWide 分支保持一致。
 */
@Composable
internal fun SkeletonHome(extraWide: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (extraWide) {
            // 平板加载态也用和真实首页一样的 Hero + 快捷卡并排，避免读完状态再跳一次版。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.weight(1f)) { SkeletonHeroCard() }
                MilanCard(modifier = Modifier.weight(0.72f), padding = HomeDensity.card) {
                    SkeletonBlock(height = 14.dp, width = 70.dp)
                    Spacer(Modifier.height(10.dp))
                    repeat(2) { row ->
                        if (row > 0) Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SkeletonBlock(height = 48.dp, modifier = Modifier.weight(1f))
                            SkeletonBlock(height = 48.dp, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            SkeletonHeroCard()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(4) {
                    SkeletonBlock(height = 64.dp, modifier = Modifier.weight(1f))
                }
            }
        }
        repeat(4) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonBlock(height = 19.dp, width = 19.dp)
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    SkeletonBlock(height = 15.dp, width = 112.dp)
                    Spacer(Modifier.height(5.dp))
                    SkeletonBlock(height = 10.dp, width = 196.dp)
                }
            }
        }
    }
}

@Composable
private fun SkeletonHeroCard() {
    MilanCard(padding = HomeDensity.card) {
        Row(verticalAlignment = Alignment.Bottom) {
            SkeletonBlock(height = 40.dp, width = 92.dp)
            Spacer(Modifier.weight(1f))
            SkeletonBlock(height = 30.dp, width = 70.dp)
        }
        Spacer(Modifier.height(10.dp))
        SkeletonBlock(height = 5.dp)
        Spacer(Modifier.height(10.dp))
        repeat(2) { row ->
            if (row > 0) Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBlock(height = 14.dp, modifier = Modifier.weight(1f))
                SkeletonBlock(height = 14.dp, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SkeletonBlock(
    height: Dp,
    modifier: Modifier = Modifier,
    width: Dp? = null,
) {
    Box(
        modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .height(height)
            .clip(RoundedCornerShape(MilanRadius.tile))
            .background(MilanSurfaceHigh),
    )
}
