package com.milan.b01.data

import com.milan.b01.protocol.ClimateMode
import com.milan.b01.protocol.ClimateSpec
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 队列行的“持久化格式 ↔ 指令身份”契约。
 *
 * 这批用例存在的原因是：数据库里存的是指令文案（`commandType`），而所有规则（裁决、
 * TTL、乐观字段）都按身份走。中间只要有一环对不上——文案改名、旧版本残留、精确空调
 * 的参数化 label——那行就会被判成 `Legacy`，裁决退化成“不可观测”，到期只能标未确认。
 */
class PendingControlCommandKeyTest {

    @Test
    fun `row key derives from the persisted command type`() {
        ControlCommands.ALL.forEach { command ->
            assertEquals(command.key, row(command.label).key)
        }
    }

    @Test
    fun `climate row keeps its setpoint through the wire format`() {
        val command = ControlCommands.climate(24, 3, ClimateMode.COOL)
        val key = row(command.label).key
        assertEquals(CommandKey.Climate(ClimateSpec(24, 3, ClimateMode.COOL)), key)
    }

    @Test
    fun `expiry computed from the row equals expiry computed from the command`() {
        ControlCommands.ALL.forEach { command ->
            assertEquals(
                ControlCommandTtl.expiresAt(command.label, ENQUEUED_AT),
                ControlCommandTtl.expiresAt(row(command.label).key, ENQUEUED_AT),
            )
        }
    }

    @Test
    fun `legacy row keeps its text and degrades conservatively`() {
        val legacy = row("旧版本才有的指令")
        assertTrue(legacy.key is CommandKey.Legacy)
        // 认不出身份时：保守默认窗口、不翻任何字段，但不能崩——库里可能真有这种行。
        assertEquals(ControlCommandTtl.DEFAULT_TTL_MS, ControlCommandTtl.ttlMs(legacy.key))
        assertNull(ControlEffects.of(legacy.key.wireLabel))
    }

    private fun row(commandType: String) = PendingControlCommand(
        commandType = commandType,
        vehicleId = "VIN-TEST",
        createdAt = ENQUEUED_AT,
        expiresAtMs = ControlCommandTtl.expiresAt(commandType, ENQUEUED_AT),
    )

    private companion object {
        const val ENQUEUED_AT = 1_700_000_000_000L
    }
}
