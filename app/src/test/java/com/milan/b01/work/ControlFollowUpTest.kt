package com.milan.b01.work

import com.milan.b01.data.ControlFailure
import com.milan.b01.data.ControlFailureKind
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.domain.ControlCompletionResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 控车终态是否补拉车况。
 *
 * [ControlCompletionResult.Confirmed] 必须是 true：0.4.9 之前这条是 false，
 * 小组件点完只翻被控字段、续航/SOC/时间全是旧的，正是用户报的“不刷新”。
 */
class ControlFollowUpTest {

    private fun failure() = ControlFailure(ControlFailureKind.VEHICLE_ASLEEP, "车辆休眠中")

    @Test
    fun `confirmed control pulls a fresh status`() {
        assertTrue(ControlCompletionResult.Confirmed.deliveredToCar())
    }

    @Test
    fun `sent without proof still pulls a fresh status`() {
        assertTrue(ControlCompletionResult.Sent("已发送").deliveredToCar())
    }

    @Test
    fun `unconfirmed control pulls a fresh status for adjudication`() {
        assertTrue(
            ControlCompletionResult.Unconfirmed(UnconfirmedReason.NO_CONFIRMATION).deliveredToCar(),
        )
    }

    @Test
    fun `queued control does not pull before it reaches the car`() {
        assertFalse(ControlCompletionResult.Queued("已排队").deliveredToCar())
    }

    @Test
    fun `failed control does not pull`() {
        assertFalse(ControlCompletionResult.Failed(failure()).deliveredToCar())
    }

    @Test
    fun `ignored duplicate does not pull`() {
        assertFalse(ControlCompletionResult.Ignored("这条指令已由另一个 Worker 处理").deliveredToCar())
        assertFalse(
            ControlCompletionResult.Ignored(
                "排队已过期，未下发",
                ControlCompletionResult.WorkAction.SUCCESS,
            ).deliveredToCar(),
        )
    }
}
