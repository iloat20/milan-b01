package com.milan.b01.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 指令身份的回归：枚举、label 与指令表三者必须一一对应。
 *
 * 任何一处多出、漏掉或改名，这里都会失败，而不是等到某个按钮悄悄变成不可用。
 */
class CommandKeyTest {

    @Test
    fun `every static key maps to exactly one command`() {
        val keys = ControlCommands.ALL.map { it.key }
        assertEquals(ControlCommands.ALL.size, keys.toSet().size)
        assertEquals(CommandKey.Static.entries.size, ControlCommands.ALL.size)
        CommandKey.Static.entries.forEach { key ->
            assertEquals(key, ControlCommands[key].key)
        }
    }

    @Test
    fun `static labels parse back to their key`() {
        assertEquals(CommandKey.Static.LOCK, CommandKey.parse("上锁"))
        assertEquals(CommandKey.Static.CHARGE_GUN_UNLOCK, CommandKey.parse("解锁充电枪"))
    }

    @Test
    fun `climate labels parse to their spec`() {
        val key = CommandKey.parse("设定空调 24°C 3 档 制冷")
        assertEquals(CommandKey.Climate(ClimateSpec(24, 3, ClimateMode.COOL)), key)
        // climate() 生成的指令直接带身份，不需要再解析一遍 label。
        assertEquals(key, ControlCommands.climate(24, 3, ClimateMode.COOL).key)
    }

    @Test
    fun `unknown labels are kept as legacy instead of being dropped`() {
        val key = CommandKey.parse("旧版本才有的指令")
        assertTrue(key is CommandKey.Legacy)
        assertEquals("旧版本才有的指令", (key as CommandKey.Legacy).label)
        assertEquals("旧版本才有的指令", key.wireLabel)
    }

    @Test
    fun `wire label round-trips for every static and climate key`() {
        // wireLabel 是落库/跨进程的唯一编码：它必须能解析回同一条身份，
        // 否则队列里的行会被当成 Legacy，裁决和 TTL 全部退化成保守分支。
        CommandKey.Static.entries.forEach { key ->
            assertEquals(key, CommandKey.parse(key.wireLabel))
        }
        val climate = CommandKey.Climate(ClimateSpec(22, 3, ClimateMode.HEAT))
        assertEquals(climate, CommandKey.parse(climate.wireLabel))
    }

    @Test
    fun `commands built without an explicit key derive it from the label`() {
        assertEquals(CommandKey.Static.LOCK, ControlCommand("110", """{"value":"lock"}""", "上锁").key)
    }
}
