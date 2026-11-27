package com.milan.b01.domain

import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.StatusMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 座椅与精确空调进入同一套因果裁决：档位必须精确相等，缺失信号只能“无法确认”。 */
class ControlAdjudicationCabinTest {

    private fun status(vararg pairs: Pair<String, String>) =
        StatusMapper.map("VIN", 1_000L, mapOf(*pairs))

    @Test
    fun `座椅档位精确匹配才算生效`() {
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("主驾座椅加热 2 档", status("driverSeatHeating" to "2")),
        )
        assertEquals(
            ControlVerdict.MISMATCH,
            ControlAdjudication.verdict("主驾座椅加热 2 档", status("driverSeatHeating" to "1")),
        )
        assertEquals(
            ControlVerdict.UNOBSERVABLE,
            ControlAdjudication.verdict("主驾座椅加热 2 档", status()),
        )
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict("关闭主驾座椅通风", status("driverSeatVentilation" to "0")),
        )
    }

    @Test
    fun `精确空调按 acSwitch 裁决温度与风量不参与执行判定`() {
        assertEquals(
            ControlVerdict.MATCH,
            ControlAdjudication.verdict(
                "设定空调 22°C 3 档 制冷",
                status("acSwitch" to "1", "acSetting" to "22"),
            ),
        )
        assertEquals(
            ControlVerdict.MISMATCH,
            ControlAdjudication.verdict(
                "设定空调 22°C 3 档 制冷",
                status("acSwitch" to "0"),
            ),
        )
        assertEquals(
            ControlVerdict.UNOBSERVABLE,
            ControlAdjudication.verdict("设定空调 22°C 3 档 制冷", status()),
        )
    }

    @Test
    fun `座椅先 MISMATCH 后 MATCH 才可归因为本指令`() {
        val before = status("driverSeatHeating" to "0")
        assertEquals(
            ControlPreState.MISMATCH,
            ControlAdjudication.preStateOf("主驾座椅加热 2 档", before),
        )
        val after = StatusMapper.map("VIN", 2_000L, mapOf("driverSeatHeating" to "2"))
        assertEquals(
            ControlQueueStatus.EXECUTED,
            ControlAdjudication.resolve(
                commandLabel = "主驾座椅加热 2 档",
                issuedAtMs = 1_000L,
                status = after,
                nowMs = 2_000L,
                preState = ControlPreState.MISMATCH,
            ),
        )
        // 下发前已经是 2 档：之后的 2 档不能证明是本指令造成的。
        val already = StatusMapper.map("VIN", 2_000L, mapOf("driverSeatHeating" to "2"))
        assertEquals(
            ControlQueueStatus.UNVERIFIED,
            ControlAdjudication.resolve(
                commandLabel = "主驾座椅加热 2 档",
                issuedAtMs = 1_000L,
                status = already,
                nowMs = 1_000L + ADJUDICATION_WINDOW_MS,
                preState = ControlPreState.MATCH,
            ),
        )
    }

    @Test
    fun `窗口内不急着下结论`() {
        val before = status("driverSeatVentilation" to "0")
        assertNull(
            ControlAdjudication.resolve(
                commandLabel = "主驾座椅通风 2 档",
                issuedAtMs = 1_000L,
                status = StatusMapper.map("VIN", 2_000L, mapOf("driverSeatVentilation" to "1")),
                nowMs = 2_000L,
                preState = ControlPreState.MISMATCH,
            ),
        )
        assertNull(
            ControlAdjudication.resolve(
                commandLabel = "主驾座椅通风 2 档",
                issuedAtMs = 1_000L,
                status = StatusMapper.map(
                    "VIN",
                    2_000L,
                    mapOf("driverSeatVentilation" to "0"),
                    capturedAtSource = com.milan.b01.data.CapturedAtSource.RECEIVE_TIME_FALLBACK,
                ),
                nowMs = 2_000L,
                preState = ControlAdjudication.preStateOf("主驾座椅通风 2 档", before),
            ),
        )
    }
}
