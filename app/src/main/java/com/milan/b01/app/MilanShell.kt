package com.milan.b01.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milan.b01.ui.data.DataScreen
import com.milan.b01.ui.home.HomeScreen
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.profile.ProfileScreen
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.components.rememberWideLayout

internal enum class Tab(val label: String, val icon: MilanIconKind) {
    Home("车辆", MilanIconKind.Car),
    Data("数据", MilanIconKind.Chart),
    Profile("我的", MilanIconKind.Person),
}

/** 登录后的主框架：车辆（控车）、数据、我的。 */
@Composable
fun MilanShell() {
    // rememberSaveable：进程被回收后重建仍停在原来那一页，而不是回到首页。
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    MilanShellScaffold(
        wide = rememberWideLayout(),
        currentTab = tab,
        onSelect = { tab = it },
    ) {
        ShellContent(tab)
    }
}

/** 布局骨架与页面内容分离，宽/窄两档可以用假内容做版式测试。 */
@Composable
internal fun MilanShellScaffold(
    wide: Boolean,
    currentTab: Tab,
    onSelect: (Tab) -> Unit,
    content: @Composable () -> Unit,
) {
    if (wide) {
        Row(
            Modifier
                .fillMaxSize()
                .background(MilanBackground),
        ) {
            TabRail(current = currentTab, onSelect = onSelect)
            Box(
                Modifier
                    .weight(1f)
                    .navigationBarsPadding(),
            ) { content() }
        }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .background(MilanBackground),
        ) {
            Box(Modifier.weight(1f)) { content() }
            TabBar(current = currentTab, onSelect = onSelect)
        }
    }
}

@Composable
private fun ShellContent(tab: Tab) {
    when (tab) {
        Tab.Home -> HomeScreen()
        Tab.Data -> DataScreen()
        Tab.Profile -> ProfileScreen()
    }
}

/** 宽屏左侧导航栏：与底部 TabBar 同一组语义，只是把纵向空间让给内容。 */
@Composable
private fun TabRail(current: Tab, onSelect: (Tab) -> Unit) {
    NavigationRail(
        modifier = Modifier
            .fillMaxHeight()
            .testTag("milan-shell-rail"),
        containerColor = MilanSurface,
        contentColor = Color.White,
    ) {
        Tab.entries.forEach { entry ->
            val selected = entry == current
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(entry) },
                icon = {
                    // 与首页折叠行/快捷动作同用实心 Tesla glyph，三个 Tab 的重量和轮廓才一致。
                    MilanCardIcon(
                        entry.icon,
                        size = 22.dp,
                        tint = LocalContentColor.current,
                    )
                },
                label = {
                    Text(
                        entry.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = Color.White,
                    selectedTextColor = Color.White,
                    indicatorColor = Color.White.copy(alpha = 0.10f),
                    unselectedIconColor = Color(0xFF6A6A6F),
                    unselectedTextColor = Color(0xFF6A6A6F),
                ),
            )
        }
    }
}

/** 底部标签栏：三个图标 + 文案，选中态用纯白，未选中降到 40% 灰。 */
@Composable
private fun TabBar(current: Tab, onSelect: (Tab) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MilanBackground)
            .testTag("milan-shell-tabbar"),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MilanBorder.copy(alpha = 0.7f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 10.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.forEach { entry ->
                val selected = entry == current
                val tint by animateColorAsState(
                    targetValue = if (selected) Color.White else Color(0xFF6A6A6F),
                    label = "tab-tint",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(entry) }
                        .semantics {
                            role = Role.Tab
                            contentDescription = entry.label
                            if (selected) this.selected = true
                        }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MilanCardIcon(entry.icon, size = 22.dp, tint = tint)
                    Spacer(Modifier.height(5.dp))
                    Text(
                        entry.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = tint,
                    )
                }
            }
        }
    }
}
