package com.milan.b01.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.milan.b01.app.di.StatusMirrorControlMirror
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlStateStore
import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.MilanDatabase
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.StatusMirror
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleRepository
import com.milan.b01.protocol.AuthApi
import com.milan.b01.protocol.GatewayAuth
import com.milan.b01.protocol.HttpTransport
import com.milan.b01.protocol.OldAuth
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 一次车况刷新对桌面总线的事件计数契约。
 *
 * 生产装配（`AppUseCases`）里 `ControlStateStore.commits` 是唯一的重绘信号源：
 * 快照写盘/写错误都以 commit 收尾，收集器把 commit 翻译成一条 `Refresh` 事件进总线。
 * 这个测试在测试侧复刻同一条 commit → 桥接 → 总线链路，统计一次刷新落到总线上的事件数。
 */
@RunWith(RobolectricTestRunner::class)
class RefreshVehicleStatusUseCaseBusTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: MilanDatabase
    private lateinit var queue: ControlQueue
    private lateinit var session: SessionRepository
    private lateinit var server: MockWebServer

    private val bus = SurfaceEventBus()
    private val collected = mutableListOf<SurfaceEvent>()

    /**
     * 常驻 collector 必须挂在独立作用域上：若挂进 setUp 的 runBlocking 子作用域，
     * runBlocking 会等这些永不结束的 collect 协程，用例永远不返回。
     */
    private lateinit var collectorScope: CoroutineScope

    /** 测试侧端口：与生产 `SurfaceEventNotifier` 一样把事件转发进同一根总线。 */
    private val notifier = object : SurfaceNotifier {
        override suspend fun refresh() {
            bus.publish(SurfaceEvent.Refresh("legacy-refresh"))
        }

        override suspend fun publish(event: SurfaceEvent) {
            bus.publish(event)
        }
    }

    private object PlainCipher : StringCipher {
        override fun encrypt(plain: String): String = plain
        override fun decrypt(stored: String): String = stored
    }

    @Before
    fun setUp() = runBlocking<Unit> {
        collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        database = Room.inMemoryDatabaseBuilder(context, MilanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        queue = ControlQueue(context, database)
        queue.clear()
        session = SessionRepository(context, PlainCipher)
        session.clear()
        StatusMirror.clear(context)
        ControlStateStore.resetForTest()

        server = MockWebServer()
        server.start()

        // 复刻 AppUseCases：commit 流 → 总线一条 Refresh 事件。
        collectorScope.launch {
            ControlStateStore.commits.collect { commit ->
                bus.publish(SurfaceEvent.Refresh("commit:${commit.cause}"))
            }
        }
        collectorScope.launch {
            bus.events.collect { collected += it }
        }
        // commitsFlow replay=1：订阅瞬间会补发上一次旧 commit，排空后再统计本次刷新。
        delay(50)
        collected.clear()
    }

    @After
    fun tearDown() = runBlocking<Unit> {
        collectorScope.cancel()
        database.close()
        session.clear()
        server.shutdown()
    }

    @Test
    fun `loaded refresh publishes exactly one surface event`() = runBlocking {
        givenLoggedInSession()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody("""{"result":0,"data":{"signalMap":{"1":"55"},"collectTime":1700000000}}"""),
        )

        val useCase = buildUseCase()
        val result = useCase.execute(vehicle = Vehicle(VIN, CAR_TYPE, NICKNAME))

        delay(50)
        assertEquals(VehicleStatusResult.Loaded::class.java, result::class.java)
        assertEquals("一次 Loaded 刷新只应落一条总线事件；事件=$collected", 1, collected.size)
    }

    @Test
    fun `failed refresh publishes exactly one surface event`() = runBlocking {
        givenLoggedInSession()
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"result":1}"""))

        val useCase = buildUseCase()
        val result = useCase.execute(vehicle = Vehicle(VIN, CAR_TYPE, NICKNAME))

        delay(50)
        assertEquals(VehicleStatusResult.Failed::class.java, result::class.java)
        assertEquals("一次 Failed 刷新只应落一条总线事件；事件=$collected", 1, collected.size)
    }

    @Test
    fun `两个刷新实例共用去重时窗口内只打一次网关`() = runBlocking {
        givenLoggedInSession()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody("""{"result":0,"data":{"signalMap":{"1":"55"},"collectTime":1700000000}}"""),
        )

        // 复刻 AppUseCases：首页与后台各一个 UseCase，但共用一个进程级去重器。
        val shared = RefreshVehicleStatusUseCase.sharedDedupe()
        val vehicle = Vehicle(VIN, CAR_TYPE, NICKNAME)
        val first = buildUseCase(shared).execute(vehicle = vehicle)
        val second = buildUseCase(shared).execute(vehicle = vehicle)

        assertEquals("跨实例窗口内应命中同一份结果", 1, server.requestCount)
        assertSame(first, second)
    }

    @Test
    fun `one refresh round reads session snapshot at most three times`() = runBlocking {
        givenLoggedInSession()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody("""{"result":0,"data":{"signalMap":{"1":"55"},"collectTime":1700000000}}"""),
        )

        var snapshotCalls = 0
        val useCase = buildCountingUseCase { snapshotCalls++ }
        val result = useCase.execute(vehicle = Vehicle(VIN, CAR_TYPE, NICKNAME))

        assertEquals(VehicleStatusResult.Loaded::class.java, result::class.java)
        assertTrue("一轮 execute 内快照读取应 ≤3 次（取数前 1 + 取数后 1 + 写快照前栅栏 1）；实际=$snapshotCalls", snapshotCalls <= 3)
    }

    private suspend fun givenLoggedInSession() {
        session.save(PHONE, oldAuth(), gatewayAuth())
        session.selectVehicle(VIN, CAR_TYPE, NICKNAME)
        session.updateAppRegion(VIN, "https://appregion.leapmotor.com")
    }

    private fun buildUseCase(
        dedupe: RefreshDedupe = RefreshDedupe(RefreshVehicleStatusUseCase.DEDUPE_WINDOW_MS),
    ): RefreshVehicleStatusUseCase {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                chain.proceed(
                    original.newBuilder().url(server.url(original.url.encodedPath)).build(),
                )
            }
            .build()
        val api = AuthApi(transport = HttpTransport(client), appVersion = "4.6.1")
        val vehicles = VehicleRepository(session, api)
        val adjudicate = AdjudicateUncertainCommandsUseCase(StatusMirrorControlMirror(context), queue)
        return RefreshVehicleStatusUseCase(
            mirror = StatusMirrorControlMirror(context),
            session = session,
            vehicles = vehicles,
            cache = StatusCache(context),
            history = HistoryRepository(context),
            adjudicate = adjudicate,
            surfaceNotifier = notifier,
            throttle = SurfacePushThrottle(0L),
            dedupe = dedupe,
        )
    }

    /** 注入计数会话端口：统计一轮 execute 内 use case 自己的 snapshot 读取次数。 */
    private fun buildCountingUseCase(onSnapshot: () -> Unit): RefreshVehicleStatusUseCase {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                chain.proceed(original.newBuilder().url(server.url(original.url.encodedPath)).build())
            }
            .build()
        val api = AuthApi(transport = HttpTransport(client), appVersion = "4.6.1")
        val vehicles = VehicleRepository(session, api)
        val adjudicate = AdjudicateUncertainCommandsUseCase(StatusMirrorControlMirror(context), queue)
        return RefreshVehicleStatusUseCase(
            mirror = StatusMirrorControlMirror(context),
            sessionSnapshot = {
                onSnapshot()
                session.snapshot()
            },
            sessionSelectVehicle = { vin, carType, nickname ->
                session.selectVehicle(vin, carType, nickname)
            },
            vehicles = vehicles,
            cache = StatusCache(context),
            history = HistoryRepository(context),
            adjudicate = adjudicate,
            surfaceNotifier = notifier,
            throttle = SurfacePushThrottle(0L),
            dedupe = RefreshDedupe(RefreshVehicleStatusUseCase.DEDUPE_WINDOW_MS),
        )
    }

    private fun oldAuth() = OldAuth(
        accountId = ACCOUNT_ID,
        token = "T".repeat(64),
        refreshToken = "old-refresh",
        tokenExpired = "",
        tokenObtainedAtMs = 0,
    )

    private fun gatewayAuth() = GatewayAuth(
        accountId = ACCOUNT_ID,
        accessToken = "header.eyJleHAiOjB9.OLDOLDOLD",
        refreshToken = "refresh-old",
        signKey = ByteArray(32),
        expiresAtMs = 0,
    )

    private companion object {
        const val PHONE = "13800000000"
        const val ACCOUNT_ID = "1001"
        const val VIN = "LPAB1234567890626"
        const val CAR_TYPE = "B01"
        const val NICKNAME = "我的 B01"
    }
}
