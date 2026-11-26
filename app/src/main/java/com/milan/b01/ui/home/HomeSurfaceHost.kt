package com.milan.b01.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.milan.b01.ui.theme.MilanBackground

/**
 * 首页根表面：纯黑，不采样背景、不做模糊。
 * 特斯拉式页面靠车图与内容层级建立深度，不再需要玻璃宿主。
 */
@Composable
internal fun HomeSurfaceHost(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MilanBackground),
    ) {
        content()
    }
}
