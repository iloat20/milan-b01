package com.milan.b01.data

/**
 * 驻车实景环视照片（`GET /carownerservice/v3/api/chassis/query` 的 `data` 段）。
 *
 * 只有两个字段是契约里确认的：图片直链与拍摄时间。图片本体是 OSS 上的普通图片，
 * 直接下载解码即可；不在这里做任何解密/拼接——官方客户端也是直接 BitmapFactory 解码。
 */
data class ParkingPhoto(
    val fileUrl: String,
    val uploadTimeMs: Long,
) {
    /** 只接受 https 的零跑/OSS 直链；其它域名的 URL 一律当作脏数据丢弃，避免把图片请求发到任意主机。 */
    val trusted: Boolean
        get() = fileUrl.startsWith("https://") &&
            TRUSTED_HOST_SUFFIXES.any { fileUrl.startsWith("https://$it", ignoreCase = true) }

    private companion object {
        val TRUSTED_HOST_SUFFIXES = listOf(
            "lp-iov-user-picture.oss-cn-hangzhou.aliyuncs.com",
            "oss-cn-hangzhou.aliyuncs.com",
            "leapmotor.cn",
            "leapmotor.com",
        )
    }
}
