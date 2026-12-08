package com.milan.b01.domain

import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 窗口去重只测三件事：窗口内复用、强制穿透、并发只跑一次。
 * 不测网络与镜像——那是 `RefreshVehicleStatusUseCase` 的职责。
 */
class RefreshDedupeTest {

    private var nowMs = 0L

    private fun dedupe(window: Long = 1_500L) = RefreshDedupe(window) { nowMs }

    private fun failed(message: String) = VehicleStatusResult.Failed(message)

    private fun loaded(vin: String = "V1"): VehicleStatusResult.Loaded {
        val status = VehicleStatus(
            vin = vin,
            capturedAtMs = nowMs,
            soc = 55.0,
            rangeKm = 300.0,
            odometerKm = null,
            insideTempC = null,
            gear = null,
            locked = true,
            chargeState = 0,
            chargeRemainMinutes = null,
            speedKmh = null,
            tyrePressures = emptyList(),
            latitude = null,
            longitude = null,
            signals = emptyMap(),
        )
        val vehicle = Vehicle(vin = vin, carType = "B01", nickname = "我的 B01")
        return VehicleStatusResult.Loaded(VehicleStatusSnapshot(vehicle, status, status))
    }

    @Test
    fun `同车窗口内复用上一次结果`() = runTest {
        val gate = dedupe()
        var calls = 0
        val first = gate.run(vin = "V1", force = false) {
            calls++
            failed("a")
        }
        nowMs = 1_000
        val second = gate.run(vin = "V1", force = false) {
            calls++
            failed("b")
        }
        assertEquals(1, calls)
        assertSame(first, second)
    }

    @Test
    fun `换车不命中缓存`() = runTest {
        val gate = dedupe()
        var calls = 0
        gate.run(vin = "V1", force = false) {
            calls++
            failed("a")
        }
        gate.run(vin = "V2", force = false) {
            calls++
            failed("b")
        }
        assertEquals(2, calls)
    }

    @Test
    fun `窗口耗尽后重新取数`() = runTest {
        val gate = dedupe(1_500L)
        var calls = 0
        gate.run(vin = "V1", force = false) {
            calls++
            failed("a")
        }
        nowMs = 1_501
        gate.run(vin = "V1", force = false) {
            calls++
            failed("b")
        }
        assertEquals(2, calls)
    }

    @Test
    fun `下拉刷新强制穿透并把窗口起点推到本次`() = runTest {
        val gate = dedupe(1_500L)
        var calls = 0
        gate.run(vin = "V1", force = false) {
            calls++
            failed("a")
        }
        nowMs = 500
        gate.run(vin = "V1", force = true) {
            calls++
            failed("b")
        }
        // 强制这次刷新了窗口起点：再过 800ms 的轮询仍被去重。
        nowMs = 1_300
        gate.run(vin = "V1", force = false) {
            calls++
            failed("c")
        }
        assertEquals(2, calls)
    }

    @Test
    fun `并发调用只打一次底`() = runTest {
        val gate = dedupe(1_500L)
        var calls = 0
        val results = List(4) {
            async {
                gate.run(vin = "V1", force = false) {
                    calls++
                    failed("a")
                }
            }
        }.awaitAll()
        assertEquals(1, calls)
        results.forEach { assertSame(results.first(), it) }
    }

    @Test
    fun `强制刷新等待在途成功后复用该次结果`() = runTest {
        val gate = dedupe(1_500L)
        var calls = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            gate.run(vin = "V1", force = false) {
                calls++
                started.complete(Unit)
                release.await()
                loaded()
            }
        }
        started.await()
        // 在途期间到达的下拉刷新：不能排到锁后面再打一次，应该等这次成功并复用。
        val forced = async(start = CoroutineStart.UNDISPATCHED) {
            gate.run(vin = "V1", force = true) {
                calls++
                loaded()
            }
        }
        release.complete(Unit)

        val a = first.await()
        val b = forced.await()
        assertEquals("在途成功被复用时不应再取一次", 1, calls)
        assertSame(a, b)
    }

    @Test
    fun `强制刷新等待在途失败后会重新取数`() = runTest {
        val gate = dedupe(1_500L)
        var calls = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            gate.run(vin = "V1", force = false) {
                calls++
                started.complete(Unit)
                release.await()
                failed("在途失败")
            }
        }
        started.await()
        val forced = async(start = CoroutineStart.UNDISPATCHED) {
            gate.run(vin = "V1", force = true) {
                calls++
                loaded()
            }
        }
        release.complete(Unit)

        first.await()
        val result = forced.await()
        assertEquals("失败结果不能糊弄强制刷新，必须真的重试", 2, calls)
        assertEquals(VehicleStatusResult.Loaded::class.java, result::class.java)
    }
}
