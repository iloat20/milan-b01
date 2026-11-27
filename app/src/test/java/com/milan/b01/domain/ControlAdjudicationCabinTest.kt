package com.milan.b01.domain

import com.milan.b01.data.CapturedAtSource
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.StatusMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 精确空调进入因果裁决：只看 acSwitch，温度/风量不作为“是否执行”的证据。 */
class ControlAdjudicationCabinTest {

    private fun status(vararg pairs: Pair<String, String>) =
        StatusMapper.map("VIN", 1_000L, mapOf(*pairs))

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
    fun `空调先 MISMATCH 后 MATCH 才可归因为本指令`() {
        val before = status("acSwitch" to "0")
        assertEquals(
            ControlPreState.MISMATCH,
            ControlAdjudication.preStateOf("设定空调 22°C 3 档 制冷", before),
        )
        val after = StatusMapper.map("VIN", 2_000L, mapOf("acSwitch" to "1"))
        assertEquals(
            ControlQueueStatus.EXECUTED,
            ControlAdjudication.resolve(
                commandLabel = "设定空调 22°C 3 档 制冷",
                issuedAtMs = 1_000L,
                status = after,
                nowMs = 2_000L,
                preState = ControlPreState.MISMATCH,
            ),
        )
    }

    @Test
    fun `窗口内与无采集时间时都不急着下结论`() {
        assertNull(
            ControlAdjudication.resolve(
                commandLabel = "设定空调 22°C 3 档 制冷",
                issuedAtMs = 1_000L,
                status = StatusMapper.map("VIN", 2_000L, mapOf("acSwitch" to "0")),
                nowMs = 2_000L,
                preState = ControlPreState.MISMATCH,
            ),
        )
        assertNull(
            ControlAdjudication.resolve(
                commandLabel = "设定空调 22°C 3 档 制冷",
                issuedAtMs = 1_000L,
                status = StatusMapper.map(
                    "VIN",
                    2_000L,
                    mapOf("acSwitch" to "1"),
                    capturedAtSource = CapturedAtSource.RECEIVE_TIME_FALLBACK,
                ),
                nowMs = 2_000L,
                preState = ControlPreState.MISMATCH,
            ),
        )
    }
}
