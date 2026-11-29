package com.milan.b01.widget

import com.milan.b01.data.ChargeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 4×4 面板新增两键的文案：文字写车况、点下去翻到另一侧；未知一律不给按钮。 */
class ControlWidgetLargeCopyTest {

    @Test
    fun `window label describes the car and command flips it`() {
        assertEquals("车窗开", ControlWidgetLargeCopy.windowStateLabel(true))
        assertEquals("车窗关", ControlWidgetLargeCopy.windowStateLabel(false))
        assertEquals("车窗未知", ControlWidgetLargeCopy.windowStateLabel(null))

        assertEquals("车窗全关", ControlWidgetLargeCopy.windowCommandLabel(true))
        // 只做「关 ⇄ 通风」：没有“全开”，也不拿半开当往返的另一侧。
        assertEquals("车窗通风", ControlWidgetLargeCopy.windowCommandLabel(false))
        assertNull(ControlWidgetLargeCopy.windowCommandLabel(null))
    }

    @Test
    fun `charge label separates unknown from idle`() {
        assertEquals("充电未知", ControlWidgetLargeCopy.chargeStateLabel(false, null))
        assertEquals("充电中", ControlWidgetLargeCopy.chargeStateLabel(true, ChargeState.CHARGING))
        assertEquals("已充满", ControlWidgetLargeCopy.chargeStateLabel(false, ChargeState.COMPLETED))
        assertEquals("未充电", ControlWidgetLargeCopy.chargeStateLabel(false, ChargeState.IDLE))
    }

    @Test
    fun `charge command never guesses without a charge state`() {
        assertNull(ControlWidgetLargeCopy.chargeCommandLabel(false, null))
        assertEquals("停止充电", ControlWidgetLargeCopy.chargeCommandLabel(true, ChargeState.CHARGING))
        assertEquals("开始充电", ControlWidgetLargeCopy.chargeCommandLabel(false, ChargeState.IDLE))
    }
}
