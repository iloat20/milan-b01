package com.milan.b01.data

import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.HttpTransport
import com.milan.b01.protocol.MilanHttp
import kotlinx.coroutines.flow.first

/**
 * 驻车环视照片取数。
 *
 * 单独一个薄仓储、而不是塞进 [VehicleRepository]：这张照片是可选展示项，
 * 只有首页位置区点开时才会请求一次，和车况/能耗/控车那些主路径没有共享状态；
 * `VehicleRepository` 已经顶到文件长度基线，任何新增都会让门禁变红。
 *
 * 任何失败（未登录、路由失败、业务码拒绝、直链不合规）都折叠成 null：
 * 照片加载不出来只该显示"暂无驻车照片"，不该冒出一条错误横幅。
 */
class ParkingPhotoRepository(
    private val session: SessionRepository,
    private val api: AuthApi = AuthApi(
        controlTransport = HttpTransport(MilanHttp.controlClient),
    ),
) {

    suspend fun load(vin: String): ParkingPhoto? {
        if (vin.isBlank()) return null
        val stored = session.session.first() ?: return null
        // 车型跟 VIN 一起参与签名头；用会话里存的那一份，没存就留空（接口可接受）。
        val carType = stored.selectedCarType
        return try {
            val route = api.getCarRoute(
                stored.toOldAuth(), stored.toGatewayAuth(), stored.deviceId, vin, carType,
            )
            val data = api.parkingPhoto(
                old = stored.toOldAuth(),
                gateway = stored.toGatewayAuth(),
                deviceId = stored.deviceId,
                vin = vin,
                carType = carType,
                appRegion = route.appRegion,
            ) ?: return null
            val url = data.optString("fileUrl").trim()
            if (url.isEmpty()) return null
            ParkingPhoto(fileUrl = url, uploadTimeMs = data.optLong("uploadTime", 0L))
                .takeIf { it.trusted }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
