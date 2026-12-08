package com.milan.b01.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * P0-1 / P0-2 仲裁规则在真实镜像上的回归。
 *
 * 纯内核时序结论见 [com.milan.b01.control.ControlEffectArbitrationTest]；这里用
 * 真 SharedPreferences 镜像验证：绑定了队列行 id 的 effect 在 TTL 内不被任何遥测覆盖，
 * 直到终态收口或 TTL 到期；未绑定 id 的老数据仍走时间比较。
 */
@RunWith(RobolectricTestRunner::class)
class StatusArbitrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = System.currentTimeMillis()
    private val issuedAt = now - 10_000L

    @Before
    fun setUp() {
        StatusMirror.clear(context)
    }

    @Test
    fun `pre-command snapshot arriving after ack must not cover bound effect`() {
        writeFrame(locked = true, capturedAt = issuedAt - 5_000L, receivedAt = now)
        bindEffect()

        // 指令前采集、指令后才到的旧快照：不能盖掉刚翻面的目标态。
        assertEquals(false, StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `telemetry captured after issued but before execution must not cover bound effect`() {
        writeFrame(locked = true, capturedAt = issuedAt + 3_000L, receivedAt = now)
        bindEffect()

        // 车尚未执行（唤醒中、30s 才 ack）：这帧遥测没有看见控车结果，仍不能回跳。
        assertEquals(false, StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `fast car clock five minutes ahead must not expire bound effect`() {
        // 采集时间比本机晚 5 分钟；取 min(采集, 接收) 后锚定本机接收，锁定期内不参与比较。
        writeFrame(locked = true, capturedAt = now + 5 * 60_000L, receivedAt = now)
        bindEffect()

        assertEquals(false, StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `slow car clock five minutes behind must not expire bound effect`() {
        writeFrame(locked = true, capturedAt = now - 5 * 60_000L, receivedAt = now)
        bindEffect()

        assertEquals(false, StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `telemetry from another vehicle wins over the bound effect`() {
        writeFrame(locked = true, capturedAt = now - 1_000L, receivedAt = now, vin = "VIN-B")
        bindEffect()

        // 不属于同一台车的遥测永远赢，effect 不能跨车套。
        assertEquals(true, StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `telemetry wins after TTL expiry and hands back real status`() {
        writeFrame(locked = true, capturedAt = now - 1_000L, receivedAt = now)
        bindEffect()

        val prefs = context.getSharedPreferences(StatusMirror.PREFS, Context.MODE_PRIVATE)
        prefs.edit().putLong("control_effect_at", issuedAt - StatusMirrorKeys.EFFECT_TTL_MS - 1L).commit()
        StatusMirror.warm(context)

        // TTL 到期：交还真实遥测（已上锁），effect 不再兜底。
        assertEquals(true, StatusMirror.peek(context)?.locked)
        assertEquals(0L, StatusMirror.activeEffectAt(context, VIN))
    }

    @Test
    fun `failure terminal clears the optimistic effect immediately`() {
        writeFrame(locked = true, capturedAt = now - 1_000L, receivedAt = now)
        bindEffect()
        assertEquals(false, StatusMirror.peek(context)?.locked)

        StatusMirror.finishControl(context, "下发失败", failed = true, vin = VIN, pendingId = 42L)

        assertNull(StatusMirror.activeEffect(context, VIN))
        assertEquals(true, StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `no bounce target to original to target within effect lifetime`() {
        writeFrame(locked = true, capturedAt = now - 1_000L, receivedAt = now)
        bindEffect()

        // 模拟车端陆续回报的多帧遥测（指令前 / 唤醒中 / 时钟快 / 时钟慢混在一起）。
        val frames = listOf(
            now - 5_000L to now,
            issuedAt + 3_000L to now,
            now + 5 * 60_000L to now,
            now - 5 * 60_000L to now,
            issuedAt + 8_000L to now,
        )
        var bounceCount = 0
        var previous: Boolean? = null
        for ((captured, received) in frames) {
            writeFrame(locked = true, capturedAt = captured, receivedAt = received)
            val shown = StatusMirror.peek(context)?.locked
            if (previous != null && previous != shown) bounceCount++
            previous = shown
            assertFalse("锁定期内 effect 必须一直保留目标态", shown == true)
        }

        // 目标态 → 原态 → 目标态 的回跳次数必须为 0。
        assertEquals(0, bounceCount)
    }

    private fun bindEffect() {
        StatusMirror.noteSuccess(context, "解锁", VIN, pendingId = 42L, issuedAtMs = issuedAt)
    }

    private fun writeFrame(locked: Boolean?, capturedAt: Long, receivedAt: Long, vin: String = VIN) {
        StatusMirror.write(
            context,
            StatusSnapshot(vin = vin, locked = locked, updatedAtMs = capturedAt, receivedAtMs = receivedAt),
        )
    }

    private companion object {
        const val VIN = "TESTVIN0000000001"
    }
}
