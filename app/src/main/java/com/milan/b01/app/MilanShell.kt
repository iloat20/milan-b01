package com.milan.b01.app

import androidx.compose.runtime.Composable
import com.milan.b01.ui.home.HomeScreen

/**
 * 登录后的主框架：单页首页。
 *
 * 数据与「我的」已经在首页折叠卡里展开，不再需要底部 Tab；
 * 这里只保留一个内容出口，避免出现“首页卡片”和“Tab 页”两套同源内容。
 */
@Composable
fun MilanShell() {
    HomeScreen()
}
