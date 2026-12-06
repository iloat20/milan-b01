package com.milan.b01.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 小组件镜像：锁止三态不能被"未知"写成已上锁；执行中要能自动过期。 */
@RunWith(RobolectricTestRunner::class)
class StatusMirrorTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `unknown lock state stays unknown`() {
        StatusMirror.write(context, StatusSnapshot(locked = null, updatedAtMs = 1_000L))
        assertNull(StatusMirror.peek(context)?.locked)

        StatusMirror.write(context, StatusSnapshot(locked = true, updatedAtMs = 2_000L))
        assertEquals(true, StatusMirror.peek(context)?.locked)

        StatusMirror.write(context, StatusSnapshot(locked = false, updatedAtMs = 3_000L))
        assertEquals(false, StatusMirror.peek(context)?.locked)

        StatusMirror.write(context, StatusSnapshot(locked = null, updatedAtMs = 4_000L))
        assertNull(StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `unknown ac state stays unknown`() {
        // 空调三态：未上报时不能落成 false，否则小组件会把"不知道"画成"空调已关闭"。
        StatusMirror.write(context, StatusSnapshot(acOn = null, updatedAtMs = 1_000L))
        assertNull(StatusMirror.peek(context)?.acOn)

        StatusMirror.write(context, StatusSnapshot(acOn = true, updatedAtMs = 2_000L))
        assertEquals(true, StatusMirror.peek(context)?.acOn)

        StatusMirror.write(context, StatusSnapshot(acOn = false, updatedAtMs = 3_000L))
        assertEquals(false, StatusMirror.peek(context)?.acOn)

        StatusMirror.write(context, StatusSnapshot(acOn = null, updatedAtMs = 4_000L))
        assertNull(StatusMirror.peek(context)?.acOn)
    }

    @Test
    fun `queued marker uses the queue ttl instead of a fixed two minutes`() {
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-A", soc = 50, updatedAtMs = 1_000L))
        StatusMirror.queueControl(context, "上锁", "VIN-A", ttlMs = 30L * 60_000)
        val prefs = context.getSharedPreferences(StatusMirror.PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        // 已排队 3 分钟：固定 2 分钟 TTL 会让文案消失，但队列行（30 分钟）还在。
        prefs.edit()
            .putLong("control_queued_at@VIN-A", now - 3 * 60_000)
            .putLong("control_queued_until@VIN-A", now + 20 * 60_000)
            .commit()
        StatusMirror.warm(context)
        assertEquals("上锁", StatusMirror.peek(context)?.queuedLabel)

        prefs.edit()
            .putLong("control_queued_until@VIN-A", now - 1_000)
            .commit()
        StatusMirror.warm(context)
        assertNull(StatusMirror.peek(context)?.queuedLabel)
    }

    @Test
    fun `error for the same vin keeps the last status`() {
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-A", soc = 50, updatedAtMs = 1_000L))
        StatusMirror.writeError(context, "读取车况失败", 2_000L, expectedVin = "VIN-A")

        val snapshot = StatusMirror.peek(context)
        assertEquals("VIN-A", snapshot?.vin)
        assertEquals(50, snapshot?.soc)
        assertEquals("读取车况失败", snapshot?.error)
    }

    @Test
    fun `error never attaches to a different or unknown vin`() {
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-A", soc = 50, updatedAtMs = 1_000L))

        // 目标解析到 B 车时，A 车的最后状态不能继续展示在 B 的错误下面。
        StatusMirror.writeError(context, "读取车况失败", 2_000L, expectedVin = "VIN-B")
        assertNull(StatusMirror.peek(context))

        // 目标都没解析出来（expectedVin=null）同样不能保留上一台车的状态。
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-A", soc = 50, updatedAtMs = 3_000L))
        StatusMirror.writeError(context, "账号下没有可用的车辆", 4_000L)
        assertNull(StatusMirror.peek(context))
    }

    @Test
    fun `confirmed unlock is display only and never rewrites observed telemetry`() {
        StatusMirror.write(
            context,
            StatusSnapshot(locked = true, soc = 50, rangeKm = 300, updatedAtMs = 1_000L),
        )

        StatusMirror.noteSuccess(context, "解锁")

        // effect 有效期内展示层显示乐观值，但原始遥测仍是上锁。
        assertEquals(false, StatusMirror.peek(context)?.locked)
        assertEquals(true, StatusMirror.peekObserved(context)?.locked)
        assertEquals(50, StatusMirror.peek(context)?.soc)
        assertTrue((StatusMirror.peek(context)?.lastControlAtMs ?: 0L) > 0L)
        assertTrue(StatusMirror.activeEffectAt(context, "VIN-A") > 0L)

        // 模拟 effect 过期：展示层必须回落到原始遥测（已上锁），不能把上一次
        // 指令的乐观推断永久写进基础快照；SOC/续航/控车时间保持不变。
        context.getSharedPreferences(StatusMirror.PREFS, Context.MODE_PRIVATE).edit()
            .putLong("control_effect_at", 0L)
            .commit()
        StatusMirror.warm(context)
        assertEquals(true, StatusMirror.peek(context)?.locked)
        assertEquals(true, StatusMirror.peekObserved(context)?.locked)
        assertEquals(50, StatusMirror.peek(context)?.soc)
        assertEquals(300, StatusMirror.peek(context)?.rangeKm)
        assertTrue((StatusMirror.peek(context)?.lastControlAtMs ?: 0L) > 0L)
        assertEquals(0L, StatusMirror.activeEffectAt(context, "VIN-A"))
    }

    @Test
    fun `newer telemetry wins over an older optimistic effect`() {
        StatusMirror.write(
            context,
            StatusSnapshot(vin = "VIN-A", locked = true, updatedAtMs = 1_000L),
        )
        StatusMirror.noteSuccess(context, "解锁", "VIN-A")
        assertEquals(false, StatusMirror.peek(context)?.locked)

        // 车端在 effect 之后回报了一帧新的遥测（仍然上锁）：effect 还在有效期内，
        // 但它比这帧数据旧，不能再把界面盖成“未上锁”。反向同理：解锁后车端回报
        // locked=false 时，旧的“上锁成功”effect 不能把桌面按回“已上锁”。
        StatusMirror.write(
            context,
            StatusSnapshot(
                vin = "VIN-A",
                locked = true,
                updatedAtMs = System.currentTimeMillis() + 60_000L,
                receivedAtMs = System.currentTimeMillis() + 60_000L,
            ),
        )

        assertEquals(true, StatusMirror.peek(context)?.locked)
        assertEquals(true, StatusMirror.peekObserved(context)?.locked)
        // effect 本身没有被删，只是被更新的数据遮住了；下一轮若数据仍旧则继续以遥测为准。
        assertEquals("解锁", StatusMirror.activeEffect(context, "VIN-A"))
    }

    @Test
    fun `server clock ahead does not make a fresh effect stale`() {
        val now = System.currentTimeMillis()
        // 车机时钟快 5 分钟：服务端 capturedAt 看起来比本机 effect 还新，
        // 但本机接收时间早于 effect，这帧仍可能是控车之前采集的。
        StatusMirror.write(
            context,
            StatusSnapshot(
                vin = "VIN-A",
                locked = true,
                updatedAtMs = now + 300_000L,
                receivedAtMs = now - 1_000L,
            ),
        )
        StatusMirror.noteSuccess(context, "解锁", "VIN-A")

        assertEquals(false, StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `beginning a command flips the displayed state before any receipt arrives`() {
        StatusMirror.write(
            context,
            StatusSnapshot(vin = "VIN-A", locked = true, trunkOpen = false, soc = 50, updatedAtMs = 1_000L),
        )

        // 点"解锁"那一刻（还没拿到任何回执）桌面就该显示"未上锁"。
        StatusMirror.beginControl(context, "解锁", "VIN-A")
        assertEquals(false, StatusMirror.peek(context)?.locked)
        // 首页合并要用这两个元数据判断 effect 是否比当前车况新。
        assertEquals("解锁", StatusMirror.peek(context)?.controlEffect)
        assertTrue((StatusMirror.peek(context)?.controlEffectAtMs ?: 0L) > 0L)
        // 但原始遥测没被改写，因果证据 / 裁决仍读真值。
        assertEquals(true, StatusMirror.peekObserved(context)?.locked)
        assertEquals(50, StatusMirror.peek(context)?.soc)
        // 也不能把"开始下发"伪装成"控车完成时间"。
        assertEquals(0L, StatusMirror.peek(context)?.lastControlAtMs ?: 0L)

        StatusMirror.beginControl(context, "开后备箱", "VIN-A")
        assertEquals(true, StatusMirror.peek(context)?.trunkOpen)
        assertEquals(false, StatusMirror.peekObserved(context)?.trunkOpen)
    }

    @Test
    fun `tap preview flips the state without any phase change`() {
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-A", locked = true, updatedAtMs = 1_000L))

        StatusMirror.previewControl(context, "解锁", "VIN-A")

        assertEquals(false, StatusMirror.peek(context)?.locked)
        assertEquals("解锁", StatusMirror.activeEffect(context, "VIN-A"))
        assertEquals(0L, StatusMirror.peek(context)?.lastControlAtMs ?: 0L)
    }

    @Test
    fun `failed command takes the optimistic flip back`() {
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-A", locked = true, updatedAtMs = 1_000L))
        StatusMirror.beginControl(context, "解锁", "VIN-A")
        assertEquals(false, StatusMirror.peek(context)?.locked)

        StatusMirror.finishControl(context, "操作密码不正确，请重新输入后再试。", failed = true, vin = "VIN-A")

        // 失败后不能继续显示"未上锁"：车其实还锁着。
        assertEquals(true, StatusMirror.peek(context)?.locked)
        assertNull(StatusMirror.activeEffect(context, "VIN-A"))
        assertEquals("操作密码不正确，请重新输入后再试。", StatusMirror.peek(context)?.controlMessage)
    }

    @Test
    fun `new command clears the previous optimistic effect`() {
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-A", locked = true, updatedAtMs = 1_000L))
        StatusMirror.noteSuccess(context, "解锁", "VIN-A")
        assertEquals("解锁", StatusMirror.activeEffect(context, "VIN-A"))

        // 下一条“上锁”没有拿到执行证据：不能再让上一条的 effect 冒充这次的结果。
        StatusMirror.markSentUnconfirmed(context, "上锁", UnconfirmedReason.NO_CONFIRMATION)
        assertNull(StatusMirror.activeEffect(context, "VIN-A"))

        StatusMirror.noteSuccess(context, "解锁", "VIN-A")
        StatusMirror.markUncertain(context, "上锁")
        assertNull(StatusMirror.activeEffect(context, "VIN-A"))
    }

    @Test
    fun `unconfirmed keeps the optimistic flip for the same command`() {
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-A", locked = true, updatedAtMs = 1_000L))

        StatusMirror.beginControl(context, "解锁", "VIN-A")
        StatusMirror.markSentUnconfirmed(context, "解锁", UnconfirmedReason.NO_CONFIRMATION, "VIN-A")

        // 点击时翻到未上锁，回执只说"已发出待确认"；不能在这里把图标又跳回已上锁。
        assertEquals(false, StatusMirror.peek(context)?.locked)
        assertEquals("解锁", StatusMirror.activeEffect(context, "VIN-A"))
        assertEquals(VerificationPhase.WAITING, StatusMirror.peek(context)?.verification?.phase)
        // 原始遥测仍是真值，裁决没有被 effect 污染。
        assertEquals(true, StatusMirror.peekObserved(context)?.locked)

        // effect 到期后必须回落，不能因为"待确认"把假状态永久留在桌面。
        context.getSharedPreferences(StatusMirror.PREFS, Context.MODE_PRIVATE).edit()
            .putLong("control_effect_at", 0L)
            .commit()
        StatusMirror.warm(context)
        assertEquals(true, StatusMirror.peek(context)?.locked)
        assertNull(StatusMirror.activeEffect(context, "VIN-A"))
    }

    @Test
    fun `unconfirmed of another command never borrows the previous effect`() {
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-A", locked = true, updatedAtMs = 1_000L))
        StatusMirror.noteSuccess(context, "解锁", "VIN-A")

        // 上一条"解锁"的 effect 还在，这一条"上锁"待确认不能拿它冒充本次结果。
        StatusMirror.markSentUnconfirmed(context, "上锁", UnconfirmedReason.NO_CONFIRMATION, "VIN-A")

        assertEquals(true, StatusMirror.peek(context)?.locked)
        assertNull(StatusMirror.activeEffect(context, "VIN-A"))
    }

    @Test
    fun `failure on another vin keeps this vehicle's optimistic effect`() {
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-B", locked = true, updatedAtMs = 1_000L))
        StatusMirror.noteSuccess(context, "上锁", "VIN-B")

        // A 车那条旧指令迟到失败：不能把 B 车刚翻过去的"已上锁"一起撤掉。
        StatusMirror.finishControl(context, "车辆已切换，这条指令未下发", failed = true, vin = "VIN-A")

        assertEquals("上锁", StatusMirror.activeEffect(context, "VIN-B"))
        assertEquals(true, StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `successful command on one vin does not contaminate another vehicle`() {
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-A", locked = true, updatedAtMs = 1_000L))
        StatusMirror.noteSuccess(context, "解锁", "VIN-A")
        assertEquals(false, StatusMirror.peek(context)?.locked)

        // 20 秒 effect 内切到 B 车：B 的真实锁止状态不能被 A 的 effect 翻掉。
        StatusMirror.write(context, StatusSnapshot(vin = "VIN-B", locked = true, updatedAtMs = 2_000L))
        assertEquals(true, StatusMirror.peek(context)?.locked)
        assertEquals(null, StatusMirror.activeEffect(context, "VIN-B"))
        assertEquals("解锁", StatusMirror.activeEffect(context, "VIN-A"))

        // 迟到的 A 车成功回执也不能把控制字段写进 B 车快照。
        StatusMirror.noteSuccess(context, "解锁", "VIN-A")
        assertEquals(true, StatusMirror.peek(context)?.locked)
    }

    @Test
    fun `failure text survives a restart as a failed banner`() {
        StatusMirror.write(context, StatusSnapshot(updatedAtMs = 1_000L))

        StatusMirror.finishControl(context, "操作密码不正确，请重新输入后再试。", failed = true)

        val snapshot = StatusMirror.peek(context)
        assertEquals("操作密码不正确，请重新输入后再试。", snapshot?.controlMessage)
        assertTrue(snapshot?.controlFailed == true)

        StatusMirror.clearControlMessage(context)
        assertNull(StatusMirror.peek(context)?.controlMessage)
        assertTrue(StatusMirror.peek(context)?.controlFailed == false)
    }

    @Test
    fun `stale pending expires after two minutes`() {
        StatusMirror.write(context, StatusSnapshot(locked = true, updatedAtMs = System.currentTimeMillis()))
        StatusMirror.beginControl(context, "解锁")
        assertEquals("解锁", StatusMirror.peek(context)?.pendingLabel)

        context.getSharedPreferences("milan_tile_prefs", Context.MODE_PRIVATE).edit()
            .putLong("control_pending_at", System.currentTimeMillis() - 3 * 60_000L)
            .commit()
        StatusMirror.warm(context)

        assertNull(StatusMirror.peek(context)?.pendingLabel)
    }

    @Test
    fun `queued becomes running then clears`() {
        StatusMirror.write(context, StatusSnapshot(locked = true, updatedAtMs = System.currentTimeMillis()))

        // 入队之后：只能叫"已排队"，不能叫"执行中"——Worker 可能还没被系统调度起来。
        StatusMirror.queueControl(context, "解锁")
        assertEquals("解锁", StatusMirror.peek(context)?.queuedLabel)
        assertNull(StatusMirror.peek(context)?.pendingLabel)

        // Worker 真正开始：两个相位互斥，排队标记必须被清掉。
        StatusMirror.beginControl(context, "解锁")
        assertEquals("解锁", StatusMirror.peek(context)?.pendingLabel)
        assertNull(StatusMirror.peek(context)?.queuedLabel)

        // 结束：两个都清掉，否则小组件会一直停在"执行中/已排队"。
        StatusMirror.finishControl(context, null)
        assertNull(StatusMirror.peek(context)?.pendingLabel)
        assertNull(StatusMirror.peek(context)?.queuedLabel)
    }

    @Test
    fun `stale queued marker expires too`() {
        StatusMirror.write(context, StatusSnapshot(locked = true, updatedAtMs = System.currentTimeMillis()))
        StatusMirror.queueControl(context, "上锁")
        val staleAt = System.currentTimeMillis() - 3 * 60_000L
        context.getSharedPreferences("milan_tile_prefs", Context.MODE_PRIVATE).edit()
            .putLong("control_queued_at", staleAt)
            .putLong(StatusMirrorKeys.controlKey(StatusMirrorKeys.KEY_QUEUED_UNTIL, ""), staleAt)
            .commit()
        StatusMirror.warm(context)

        assertNull(StatusMirror.peek(context)?.queuedLabel)
    }

    @Test
    fun `sent unconfirmed is recorded as waiting and expires`() {
        StatusMirror.write(context, StatusSnapshot(locked = true, updatedAtMs = System.currentTimeMillis()))
        StatusMirror.markSentUnconfirmed(context, "上锁", UnconfirmedReason.NO_CONFIRMATION)

        val verification = StatusMirror.peek(context)?.verification
        assertEquals("上锁", verification?.label)
        assertEquals(VerificationPhase.WAITING, verification?.phase)
        assertEquals(UnconfirmedReason.NO_CONFIRMATION, verification?.reason)

        // WAITING 超过 30 分钟自动失效：裁决链路挂了也不能把按钮永久置灰。
        context.getSharedPreferences("milan_tile_prefs", Context.MODE_PRIVATE).edit()
            .putLong("control_verify_since", System.currentTimeMillis() - 31 * 60_000L)
            .commit()
        StatusMirror.warm(context)

        assertNull(StatusMirror.peek(context)?.verification)
    }

    @Test
    fun `expired primary verification releases hidden extras instead of locking controls forever`() {
        StatusMirror.write(context, StatusSnapshot(locked = true, updatedAtMs = System.currentTimeMillis()))
        StatusMirror.markSentUnconfirmed(context, "上锁", UnconfirmedReason.NO_CONFIRMATION)
        StatusMirror.markSentUnconfirmed(context, "开空调", UnconfirmedReason.NO_CONFIRMATION)
        assertEquals(1, StatusMirror.peek(context)?.verificationExtraCount)

        // 主记录超过 30 分钟；附加集合没有独立时间戳，不能继续返回 1 条把按钮永久置灰。
        context.getSharedPreferences("milan_tile_prefs", Context.MODE_PRIVATE).edit()
            .putLong("control_verify_since", System.currentTimeMillis() - 31 * 60_000L)
            .commit()
        StatusMirror.warm(context)

        val released = StatusMirror.peek(context)
        assertNull(released?.verification)
        assertEquals(0, released?.verificationExtraCount)
    }

    @Test
    fun `finish control keeps the verification until it is cleared`() {
        StatusMirror.write(context, StatusSnapshot(locked = true, updatedAtMs = System.currentTimeMillis()))
        StatusMirror.markSentUnconfirmed(context, "上锁", UnconfirmedReason.NO_RECEIPT_ID)

        // 收尾只撤"执行中/已排队"，待确认是另一件事，不能被顺手清掉。
        StatusMirror.finishControl(context, null)
        assertEquals(VerificationPhase.WAITING, StatusMirror.peek(context)?.verification?.phase)

        StatusMirror.clearVerification(context)
        assertNull(StatusMirror.peek(context)?.verification)
    }

    @Test
    fun `two waiting commands are both kept and the second is promoted after the first clears`() {
        StatusMirror.write(context, StatusSnapshot(locked = true, updatedAtMs = System.currentTimeMillis()))
        StatusMirror.markSentUnconfirmed(context, "上锁", UnconfirmedReason.NO_CONFIRMATION)
        StatusMirror.markSentUnconfirmed(context, "开空调", UnconfirmedReason.NO_RECEIPT_ID)

        val both = StatusMirror.peek(context)
        // 主卡仍是第一条，但第二条不能丢：数量必须能让按钮继续置灰。
        assertEquals("上锁", both?.verification?.label)
        assertEquals(1, both?.verificationExtraCount)
        // 第二条自己的“执行中”不能挂在另一条 WAITING 上直到 TTL。
        assertNull(both?.pendingLabel)

        StatusMirror.clearVerification(context, "上锁")
        val promoted = StatusMirror.peek(context)
        assertEquals("开空调", promoted?.verification?.label)
        assertEquals(0, promoted?.verificationExtraCount)
        assertEquals(VerificationPhase.WAITING, promoted?.verification?.phase)

        StatusMirror.clearVerification(context, "开空调")
        assertNull(StatusMirror.peek(context)?.verification)
    }

    @Test
    fun `resolution of a hidden waiting command does not clear the visible one`() {
        StatusMirror.write(context, StatusSnapshot(locked = true, updatedAtMs = System.currentTimeMillis()))
        StatusMirror.markSentUnconfirmed(context, "上锁", UnconfirmedReason.NO_CONFIRMATION)
        StatusMirror.markSentUnconfirmed(context, "开空调", UnconfirmedReason.NO_CONFIRMATION)

        StatusMirror.markVerificationResult(context, "开空调", VerificationPhase.UNVERIFIED)
        // 第二条结案只是从附加集合移除；当前“上锁”仍应保持 WAITING。
        assertEquals("上锁", StatusMirror.peek(context)?.verification?.label)
        assertEquals(VerificationPhase.WAITING, StatusMirror.peek(context)?.verification?.phase)
        assertEquals(0, StatusMirror.peek(context)?.verificationExtraCount)
    }

    @Test
    fun `control copy is isolated between two vins`() {
        StatusMirror.clear(context)
        val vinA = "LPAB1234567890626"
        val vinB = "LPAB1234567890627"

        StatusMirror.write(
            context,
            StatusSnapshot(vin = vinA, locked = false, updatedAtMs = 1_000L),
        )
        StatusMirror.queueControl(context, "上锁", vinA)
        assertEquals("上锁", StatusMirror.peek(context)?.queuedLabel)

        StatusMirror.write(
            context,
            StatusSnapshot(vin = vinB, locked = false, updatedAtMs = 2_000L),
        )
        StatusMirror.beginControl(context, "开空调", vinB)
        val b = StatusMirror.peek(context)
        assertEquals(vinB, b?.vin)
        assertEquals("开空调", b?.pendingLabel)
        assertNull(b?.queuedLabel)

        // 切回 A：B 的执行中文案不能串到 A；A 自己未完成的排队仍要保留。
        StatusMirror.write(
            context,
            StatusSnapshot(vin = vinA, locked = false, updatedAtMs = 3_000L),
        )
        val a = StatusMirror.peek(context)
        assertEquals("上锁", a?.queuedLabel)
        assertNull(a?.pendingLabel)
    }

    @Test
    fun `starting a new command clears the previous verification card`() {
        StatusMirror.write(context, StatusSnapshot(locked = true, updatedAtMs = System.currentTimeMillis()))
        StatusMirror.markSentUnconfirmed(context, "上锁", UnconfirmedReason.NO_CONFIRMATION)
        StatusMirror.markVerificationResult(context, "上锁", VerificationPhase.FAILED)

        StatusMirror.beginControl(context, "开空调")

        assertNull(StatusMirror.peek(context)?.verification)
        assertEquals("开空调", StatusMirror.peek(context)?.pendingLabel)
    }

    @Test
    fun `cold observed snapshot keeps all detail fields from one preferences read`() {
        StatusMirror.clear(context)
        StatusMirror.write(
            context,
            StatusSnapshot(
                vin = "LPAB1234567890626",
                name = "我的 B01",
                soc = 55,
                rangeKm = 310,
                charging = true,
                trunkOpen = true,
                locked = false,
                acOn = true,
                windowOpen = true,
                sentryOn = false,
                updatedAtMs = 12_345L,
                odometerKm = 1_234.5,
                insideTempC = 23.5,
                gear = "D",
                tyrePressures = listOf(2.45, 2.40, 2.35, 2.30),
                chargeRemainMinutes = 30.0,
                speedKmh = 42.0,
                latitude = 25.1,
                longitude = 115.2,
            ),
        )

        // 第一次读取走冷缓存：现在只取一次 prefs.all，字段必须与逐键读取完全一致。
        val snapshot = StatusMirror.peekObserved(context)!!
        assertEquals("LPAB1234567890626", snapshot.vin)
        assertEquals("我的 B01", snapshot.name)
        assertEquals(55, snapshot.soc)
        assertEquals(310, snapshot.rangeKm)
        assertEquals(true, snapshot.charging)
        assertEquals(true, snapshot.trunkOpen)
        assertEquals(false, snapshot.locked)
        assertEquals(true, snapshot.acOn)
        assertEquals(true, snapshot.windowOpen)
        assertEquals(false, snapshot.sentryOn)
        assertEquals(12_345L, snapshot.updatedAtMs)
        assertEquals(1_234.5, snapshot.odometerKm!!, 0.001)
        assertEquals(23.5, snapshot.insideTempC!!, 0.001)
        assertEquals("D", snapshot.gear)
        assertEquals(listOf(2.45, 2.40, 2.35, 2.30), snapshot.tyrePressures)
        assertEquals(30.0, snapshot.chargeRemainMinutes!!, 0.001)
        assertEquals(42.0, snapshot.speedKmh!!, 0.001)
        assertEquals(25.1, snapshot.latitude!!, 0.001)
        assertEquals(115.2, snapshot.longitude!!, 0.001)
    }
}
