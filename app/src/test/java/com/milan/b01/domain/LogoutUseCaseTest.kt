package com.milan.b01.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.MilanDatabase
import com.milan.b01.data.OpPasswordStore
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleCapabilities
import com.milan.b01.data.VehicleCapabilityStore
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.OldAuth
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 登出的顺序回归：会话必须先失效，且本机密码/队列/历史不能留在下一段会话里。 */
@RunWith(RobolectricTestRunner::class)
class LogoutUseCaseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: MilanDatabase
    private lateinit var queue: ControlQueue
    private lateinit var session: SessionRepository
    private lateinit var opPassword: OpPasswordStore

    private object MemoryCipher : StringCipher {
        override fun encrypt(plain: String): String = "memory:$plain"
        override fun decrypt(stored: String): String = stored.removePrefix("memory:")
    }

    private class FakeBackgroundTasks : BackgroundTasks {
        var cancelledControl = false
        var cancelledRefresh = false

        override fun enqueueControl(pendingId: Long, label: String) = Unit
        override fun cancelAllControl() {
            cancelledControl = true
        }

        override fun cancelStatusRefresh() {
            cancelledRefresh = true
        }

        override fun refreshStatusNow() = Unit
        override fun refreshStatusSoon(delayMs: Long) = Unit
        override fun applyStatusSchedule() = Unit
    }

    @Before
    fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(context, MilanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        queue = ControlQueue(context, database)
        queue.clear()
        session = SessionRepository(context, MemoryCipher)
        session.clear()
        opPassword = OpPasswordStore(context, MemoryCipher)
        opPassword.clear()
    }

    @After
    fun tearDown() = runBlocking {
        database.close()
        opPassword.clear()
        session.clear()
    }

    @Test
    fun `logout invalidates session first and clears local control state`() = runBlocking {
        session.save("13800000000", oldAuth(), gatewayAuth())
        opPassword.save("123456")
        queue.enqueue(
            com.milan.b01.protocol.ControlCommands.byLabel("上锁")!!,
            vehicleId = "LPAB1234567890626",
            nowMs = 1L,
        )

        val background = FakeBackgroundTasks()
        var surfaceRefreshed = false
        var alertsCleared = 0
        val capabilities = VehicleCapabilityStore(context)
        capabilities.save(
            "account-A",
            listOf(
                Vehicle(
                    vin = "LPAB1234567890626",
                    carType = "B01",
                    nickname = "我的 B01",
                    capabilities = VehicleCapabilities(funcConfig = setOf("sunshade")),
                ),
            ),
        )
        val useCase = LogoutUseCase(
            session = session,
            opPassword = opPassword,
            history = HistoryRepository(context),
            queue = queue,
            statusCache = StatusCache(context),
            backgroundTasks = background,
            surfaceNotifier = object : SurfaceNotifier {
                override suspend fun refresh() {
                    surfaceRefreshed = true
                }
            },
            alerts = object : VehicleAlertSink {
                override suspend fun onStatus(status: com.milan.b01.data.VehicleStatus) = Unit
                override fun clear() {
                    alertsCleared++
                }
            },
            capabilities = capabilities,
        )

        val result = useCase.execute()

        assertTrue(result.signedOut)
        assertNull("会话必须先失效", session.session.first())
        assertNull("操作密码不能留给下一次登录", opPassword.get())
        assertEquals("待下发指令必须清空", 0, queue.all().size)
        assertTrue("车辆能力缓存不能留给下一账号", capabilities.load("account-A", "LPAB1234567890626").known.not())
        assertTrue(background.cancelledControl)
        assertTrue(background.cancelledRefresh)
        assertTrue(surfaceRefreshed)
        assertEquals("通知去重状态必须随账号清掉", 1, alertsCleared)
    }

    private fun oldAuth() = OldAuth(
        accountId = "account-A",
        token = "T".repeat(64),
        refreshToken = "refresh-old",
        tokenExpired = "3600",
        tokenObtainedAtMs = 1_700_000_000_000L,
    )

    private fun gatewayAuth() = GatewayAuth(
        accountId = "account-A",
        accessToken = "access-token",
        refreshToken = "gateway-refresh",
        signKey = ByteArray(32) { it.toByte() },
        expiresAtMs = 1_700_003_600_000L,
    )
}
