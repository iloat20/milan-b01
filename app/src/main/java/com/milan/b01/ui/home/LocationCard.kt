package com.milan.b01.ui.home

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.milan.b01.data.VehicleStatus
import com.milan.b01.map.AmapClient
import com.milan.b01.map.AmapUrls
import com.milan.b01.map.VehicleNavigation
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanTertiary
import java.util.Locale
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanBackground
import com.milan.b01.ui.theme.MilanMapSurface
import com.milan.b01.ui.theme.MilanSurface

/** 地图用降饱和 + 半透明黑罩压暗，避免一张高亮底图把纯黑页面打成"网页截图"。 */
private val MapTone: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix().apply { setToSaturation(0.12f) },
)

internal sealed interface LocationMapState {
    data object Loading : LocationMapState
    data object Disabled : LocationMapState
    data object Failed : LocationMapState
    data class Ready(val image: ImageBitmap) : LocationMapState
}

internal sealed interface LocationAddressState {
    data object Loading : LocationAddressState
    data object Disabled : LocationAddressState
    data object Failed : LocationAddressState
    data class Ready(val text: String) : LocationAddressState
}

/**
 * 车辆位置卡：静态地图 + 逆地理地址 + "导航到车辆"。
 *
 * 三级降级都只影响这一张卡：
 * - 没配 Key → 显示坐标与导航按钮，不显示地图；
 * - 地图/地址接口失败 → 保留坐标与导航，地图区域点按重试；
 * - 车辆没上报位置 → 整卡换成"尚未上报"说明。
 * 永远不会因为地图失败影响车况、控车和下拉刷新。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LocationCard(status: VehicleStatus) {
    // 驻车照片不依赖定位：车没上报位置时也要能看照片（照片由车端在上次驻车时上传）。
    var photoOpen by remember { mutableStateOf(false) }
    val latitude = status.latitude
    val longitude = status.longitude
    if (!AmapUrls.validCoordinate(latitude, longitude)) {
        UnlocatedCard()
        ParkingPhotoEntry { photoOpen = true }
        if (photoOpen) ParkingPhotoDialog(vin = status.vin) { photoOpen = false }
        return
    }
    val lat = latitude!!
    val lon = longitude!!
    // 地图/逆地理按约 11 米取整：AmapClient 的缓存键本来就是 4 位小数，这里不取整会让
    // 每次 GPS 抖动都生成新 key，缓存形同虚设。导航仍用原始坐标。
    val latKey = remember(lat) { String.format(Locale.US, "%.4f", lat).toDouble() }
    val lonKey = remember(lon) { String.format(Locale.US, "%.4f", lon).toDouble() }

    val context = LocalContext.current
    var retry by remember(latKey, lonKey) { mutableIntStateOf(0) }

    val map by produceState<LocationMapState>(
        initialValue = if (AmapClient.enabled) LocationMapState.Loading else LocationMapState.Disabled,
        latKey,
        lonKey,
        retry,
    ) {
        if (!AmapClient.enabled) {
            value = LocationMapState.Disabled
            return@produceState
        }
        value = LocationMapState.Loading
        val bitmap = AmapClient.staticMap(latKey, lonKey)
        value = bitmap?.let { LocationMapState.Ready(it.asImageBitmap()) } ?: LocationMapState.Failed
    }

    val address by produceState<LocationAddressState>(
        initialValue = if (AmapClient.enabled) LocationAddressState.Loading else LocationAddressState.Disabled,
        latKey,
        lonKey,
    ) {
        if (!AmapClient.enabled) {
            value = LocationAddressState.Disabled
            return@produceState
        }
        value = AmapClient.reverseGeocode(latKey, lonKey)
            ?.let { LocationAddressState.Ready(it) }
            ?: LocationAddressState.Failed
    }

    val onNavigate = {
        if (!VehicleNavigation.start(context, lat, lon)) {
            Toast.makeText(context, "未找到可用的地图应用，请安装高德或百度地图", Toast.LENGTH_SHORT).show()
        }
    }

    LocationCardContent(
        latitude = lat,
        longitude = lon,
        map = map,
        address = address,
        onNavigate = onNavigate,
        onRetryMap = { retry++ },
    )
    ParkingPhotoEntry { photoOpen = true }
    if (photoOpen) ParkingPhotoDialog(vin = status.vin) { photoOpen = false }
}

/**
 * 驻车环视照片入口：一行文字按钮，和地图/导航同属"车在哪、周围什么样"这一段。
 *
 * 单独一行而不是塞进坐标行：坐标行已经放不下第二个按钮，且照片是点击后才联网的可选项。
 */
@Composable
private fun ParkingPhotoEntry(onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            "查看驻车环视照片",
            style = MaterialTheme.typography.labelMedium,
            color = MilanSecondary,
        )
    }
}

/** 无网络依赖的纯展示层：截图测试与降级态复用同一份排版。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LocationCardContent(
    latitude: Double,
    longitude: Double,
    map: LocationMapState,
    address: LocationAddressState,
    onNavigate: () -> Unit,
    onRetryMap: () -> Unit,
) {
    MilanCard(padding = 0.dp) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
        ) {
            when (map) {
                is LocationMapState.Ready -> {
                    Image(
                        bitmap = map.image,
                        contentDescription = "车辆位置地图",
                        contentScale = ContentScale.Crop,
                        colorFilter = MapTone,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // 压暗但不遮死：地图仍能读出道路走向，只是不再是纯白底。
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(MilanBackground.copy(alpha = 0.32f)),
                    )
                    // 定位徽标画在蒙层之上，保证任何时候都清晰；底图已不再叠高德图钉。
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MilanText)
                            .border(2.dp, MilanSurface, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        MilanCardIcon(
                            MilanIconKind.Car,
                            size = 13.dp,
                            tint = MilanSurface,
                        )
                    }
                }

                LocationMapState.Loading -> MapPlaceholder {
                    LoadingIndicator(color = MilanText, modifier = Modifier.size(22.dp))
                }

                LocationMapState.Disabled -> MapPlaceholder {
                    MilanCardIcon(MilanIconKind.Location, size = 22.dp, tint = MilanTertiary)
                    Spacer(Modifier.height(8.dp))
                    Text("地图未配置", style = MaterialTheme.typography.bodySmall, color = MilanText)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "在 local.properties 添加 map.amapKey",
                        style = MaterialTheme.typography.labelSmall,
                        color = MilanTertiary,
                    )
                }

                LocationMapState.Failed -> MapPlaceholder(onClick = onRetryMap) {
                    Text("地图加载失败", style = MaterialTheme.typography.bodySmall, color = MilanText)
                    Spacer(Modifier.height(3.dp))
                    Text("点按重试", style = MaterialTheme.typography.labelSmall, color = MilanTertiary)
                }
            }
        }

        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MilanCardIcon(MilanIconKind.Location, size = 14.dp, tint = MilanSecondary)
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                val addressText = when (address) {
                    is LocationAddressState.Ready -> address.text
                    LocationAddressState.Loading -> "正在解析地址…"
                    LocationAddressState.Failed -> "地址暂不可用"
                    LocationAddressState.Disabled -> "配置高德 Key 后可显示地址"
                }
                Text(
                    addressText,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = if (address is LocationAddressState.Ready) MilanText else MilanSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    String.format(Locale.US, "%.5f, %.5f", latitude, longitude),
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            NavigateButton(onClick = onNavigate)
        }
    }
}

@Composable
private fun NavigateButton(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(MilanText)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = "导航到车辆"
            }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MilanCardIcon(MilanIconKind.Location, size = 13.dp, tint = MilanBackground)
        Spacer(Modifier.width(6.dp))
        Text(
            "导航",
            style = MaterialTheme.typography.labelLarge,
            color = MilanBackground,
            maxLines = 1,
        )
    }
}

@Composable
private fun BoxScope.MapPlaceholder(
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MilanMapSurface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
    }
}

@Composable
private fun UnlocatedCard() {
    MilanCard(padding = HomeDensity.card) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MilanCardIcon(MilanIconKind.Location, size = 16.dp, tint = MilanTertiary)
            Spacer(Modifier.width(8.dp))
            Text(
                "车辆尚未上报位置",
                style = MaterialTheme.typography.bodyMedium,
                color = MilanText,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "车机没有定位信号时无法显示地图；收到新的车况后会自动出现。",
            style = MaterialTheme.typography.labelSmall,
            color = MilanTertiary,
        )
    }
}
