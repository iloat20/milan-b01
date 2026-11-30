package com.milan.b01.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.data.ParkingPhoto
import com.milan.b01.ui.data.timeText
import com.milan.b01.util.RemoteImage

/**
 * 驻车环视照片弹窗：点开时才请求一次 `chassis/query`，拿到直链再下载解码。
 *
 * 三个状态都要有明确出口：加载中、已拿到（图 + 拍摄时间）、没有（含失败原因）。
 * 没有照片是常态（车端不一定上传），所以空态用"暂无驻车照片"而不是红色错误。
 */
@Composable
internal fun ParkingPhotoDialog(
    vin: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val loader = remember { AppUseCases.of(context).parkingPhoto }
    var retry by remember { mutableIntStateOf(0) }

    val state by produceState<ParkingPhotoState>(ParkingPhotoState.Loading, vin, retry) {
        value = ParkingPhotoState.Loading
        val photo = loader.load(vin)
        if (photo == null) {
            value = ParkingPhotoState.Empty
            return@produceState
        }
        val bitmap = RemoteImage.decode(photo.fileUrl)
        value = if (bitmap == null) {
            ParkingPhotoState.Failed
        } else {
            ParkingPhotoState.Ready(photo, bitmap.asImageBitmap())
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = true),
        containerColor = MilanSurface,
        title = { Text("驻车环视", color = MilanText) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (val current = state) {
                    ParkingPhotoState.Loading -> Text(
                        "正在拉取车端照片…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MilanSecondary,
                    )

                    ParkingPhotoState.Empty -> Text(
                        "暂无驻车照片。车端未上传，或当前账号看不到这张图。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MilanSecondary,
                    )

                    ParkingPhotoState.Failed -> Text(
                        "照片下载失败，请稍后重试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MilanSecondary,
                    )

                    is ParkingPhotoState.Ready -> {
                        Image(
                            bitmap = current.image,
                            contentDescription = "驻车环视照片",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 420.dp),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "拍摄于 ${photoTimeText(current.photo)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MilanSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { retry++ }) { Text("刷新", color = MilanSecondary) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

internal sealed interface ParkingPhotoState {
    data object Loading : ParkingPhotoState
    data object Empty : ParkingPhotoState
    data object Failed : ParkingPhotoState
    data class Ready(val photo: ParkingPhoto, val image: androidx.compose.ui.graphics.ImageBitmap) :
        ParkingPhotoState
}

/** 拍摄时间：服务端给的是毫秒；没有时间就不显示"1970 年"。 */
private fun photoTimeText(photo: ParkingPhoto): String =
    if (photo.uploadTimeMs > 0L) {
        "${timeText(photo.uploadTimeMs)}（${android.text.format.DateFormat.format("MM-dd", photo.uploadTimeMs)}）"
    } else {
        "时间未上报"
    }
