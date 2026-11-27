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
    fun `座椅四个位置与两种功能都能往返`() {
        SeatPosition.entries.forEach { position ->
            SeatKind.entries.forEach { kind ->
                val command = ControlCommands.seat(position, kind, 2)
                assertEquals(kind.commandId, command.id)
                assertEquals("${position.label}座椅${kind.label} 2 档", command.label)
                assertTrue(command.state.contains("\"position\":\"${position.wire}\""))
                assertTrue(command.state.contains("\"level\":\"2\""))
                assertFalse(command.momentary)

                val parsed = ControlCommands.seatSpec(command.label)
                assertEquals(SeatSpec(position, kind, 2), parsed)
                assertEquals(command, ControlCommands.resolve(command.label))
            }
        }
    }

    @Test
    fun `零档显示为关闭且 state level 为 0`() {
        val command = ControlCommands.seat(SeatPosition.DRIVER, SeatKind.HEAT, 0)

        assertEquals("关闭主驾座椅加热", command.label)
        assertTrue(command.state.contains("\"level\":\"0\""))
        assertEquals(SeatSpec(SeatPosition.DRIVER, SeatKind.HEAT, 0), ControlCommands.seatSpec(command.label))
    }

    @Test
    fun `座椅参数越界或格式不符不生成指令`() {
        assertNull(ControlCommands.seatSpec("主驾座椅加热 4 档"))
        assertNull(ControlCommands.seatSpec("主驾座椅加热"))
        assertNull(ControlCommands.seatSpec("关闭主驾座椅按摩"))
        try {
            ControlCommands.seat(SeatPosition.DRIVER, SeatKind.HEAT, 5)
            throw AssertionError("5 档应当被拒绝")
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
