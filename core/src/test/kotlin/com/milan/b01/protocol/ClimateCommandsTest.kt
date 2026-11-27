package com.milan.b01.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 参数化指令的 canonical label 必须与 state 同源。
 *
 * 队列只持久化 label，Worker 重启后靠 [ControlCommands.resolve] 还原 cmdid+state；
 * 一旦 label 格式漂移，补发就会变成“未知指令”或被拒绝。这里把往返固定下来。
 */
class ClimateCommandsTest {

    @Test
    fun `精确空调 label 与 state 可以往返`() {
        val command = ControlCommands.climate(ClimateSpec(22, 3, ClimateMode.COOL))

        assertEquals("170", command.id)
        assertEquals("设定空调 22°C 3 档 制冷", command.label)
        assertFalse(command.momentary)
        assertTrue(command.state.contains("\"operate\":\"manual\""))
        assertTrue(command.state.contains("\"temperature\":\"22\""))
        assertTrue(command.state.contains("\"windlevel\":\"3\""))
        assertTrue(command.state.contains("\"mode\":\"cold\""))

        val parsed = ControlCommands.climateSpec(command.label)
        assertEquals(ClimateSpec(22, 3, ClimateMode.COOL), parsed)
        assertEquals(command, ControlCommands.resolve(command.label))
    }

    @Test
    fun `自动与通风的 payload 语义不同`() {
        val auto = ControlCommands.climate(24, 2, ClimateMode.AUTO)
        assertTrue(auto.state.contains("\"operate\":\"auto\""))
        assertTrue(auto.state.contains("\"circle\":\"in\""))

        val vent = ControlCommands.climate(24, 5, ClimateMode.VENT)
        assertTrue(vent.state.contains("\"operate\":\"manual\""))
        assertTrue(vent.state.contains("\"mode\":\"nohotcold\""))
        assertTrue(vent.state.contains("\"circle\":\"out\""))
        assertTrue(vent.state.contains("\"wshld\":\"0\""))
    }

    @Test
    fun `空调参数越界不生成指令`() {
        assertNull(ControlCommands.climateSpec("设定空调 99°C 1 档 制冷"))
        assertNull(ControlCommands.climateSpec("设定空调 24°C 9 档 制冷"))
        assertNull(ControlCommands.climateSpec("空调 24°C 3 档 制冷"))
        assertNull(ControlCommands.climateSpec("设定空调 24°C 3 档 未知"))
        try {
            ControlCommands.climate(15, 3, ClimateMode.COOL)
            throw AssertionError("15°C 应当被拒绝")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `静态指令仍走原表且不会被参数化解析吞掉`() {
        assertEquals("上锁", ControlCommands.resolve("上锁")?.label)
        assertEquals("关空调", ControlCommands.resolve("关空调")?.label)
        assertNull(ControlCommands.resolve("设定空调"))
    }
}
