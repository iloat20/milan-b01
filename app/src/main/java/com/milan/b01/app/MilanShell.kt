package com.milan.b01.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milan.b01.ui.data.DataScreen
import com.milan.b01.ui.home.HomeScreen
import com.milan.b01.ui.profile.ProfileScreen
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanPrimary

private enum class Tab(val label: String) {
    Home("首页"),
    Data("数据"),
    Profile("我的"),
}

/** 登录后的主框架：首页即控车页，另有数据与我的。 */
@Composable
fun MilanShell() {
    var tab by remember { mutableStateOf(Tab.Home) }

    Column(Modifier.fillMaxSize().background(MilanBackground)) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                Tab.Home -> HomeScreen()
                Tab.Data -> DataScreen()
                Tab.Profile -> ProfileScreen()
            }
        }
        BottomBar(current = tab, onSelect = { tab = it })
    }
}

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color(0xFF101215))) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF1E2126)))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.forEach { tab ->
                val selected = tab == current
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelect(tab) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        tab.label,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MilanPrimary else Color(0xFF7A808A),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Box(
                        Modifier
                            .padding(top = 4.dp)
                            .height(2.dp)
                            .height(if (selected) 2.dp else 0.dp)
                            .fillMaxWidth(0.2f)
                            .background(if (selected) MilanPrimary else Color.Transparent),
                    )
                }
            }
        }
    }
}
