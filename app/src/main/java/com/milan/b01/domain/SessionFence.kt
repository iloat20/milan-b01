package com.milan.b01.domain

import com.milan.b01.data.StoredSession

/**
 * 一次异步操作发起时的会话身份。
 *
 * 只比较 accountId + selectedVin 不够：同一账号登出再登录后，accountId 与 VIN 都没变，
 * 但旧请求的业务语义已经属于上一段会话。sessionEpoch 由登录/登出递增，专门封这个口子。
 */
internal data class SessionFence(
    val accountId: String,
    val vin: String,
    val epoch: Long,
) {
    fun matches(live: StoredSession?): Boolean = live != null &&
        live.accountId == accountId &&
        live.selectedVin == vin &&
        live.sessionEpoch == epoch
}

/** 以当前会话为一条车辆操作建立栅栏；未登录时返回 null，调用方按原有测试路径处理。 */
internal fun StoredSession.fenceFor(vin: String): SessionFence =
    SessionFence(accountId = accountId, vin = vin, epoch = sessionEpoch)
