import com.milan.b01.data.CapturedAtSource;
import com.milan.b01.data.StatusMapper;
import com.milan.b01.data.VehicleStatus;
import org.json.JSONObject;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 热路径 JVM 微基准：只测两条“30s 轮询 / 能耗刷新会反复跑”的纯计算路径。
 *
 * 1. energy.parse          —— EnergyParser.parse(最近里程 + 周能耗 + 上周构成)
 * 2. status.frame          —— StatusMapper.map 之后，首页一帧内读 3 次 windowOpen / windows / sentryOn
 *
 * 指标：每次调用纳秒（wall clock）与当前线程分配字节（com.sun.management.ThreadMXBean）。
 * 只证明这两条函数的 CPU/分配变化，不冒充整 App 冷启动、帧率或真实设备读数。
 *
 * 运行：pwsh tools/bench-hotpath.ps1（会先编译 :app:compileDebugKotlin 与 :core:compileKotlin）。
 */
public final class HotPathBench {
    private static long sink;
    private static long allocSink;

    public static void main(String[] args) throws Exception {
        int keys = args.length > 0 ? Integer.parseInt(args[0]) : 300;
        int energyIterations = args.length > 1 ? Integer.parseInt(args[1]) : 20_000;
        int frameIterations = args.length > 2 ? Integer.parseInt(args[2]) : 50_000;

        System.out.printf("keys=%d energyIterations=%d frameIterations=%d%n", keys, energyIterations, frameIterations);
        benchEnergy(energyIterations);
        benchStatusFrame(keys, frameIterations);
        System.out.println("sink=" + sink + " allocSink=" + allocSink);
    }

    private static void benchEnergy(int iterations) throws Exception {
        Class<?> parser = Class.forName("com.milan.b01.data.EnergyParser");
        Object instance = parser.getField("INSTANCE").get(null);
        JSONObject mileage = new JSONObject("{\"code\":0,\"msg\":\"ok\",\"data\":{"
            + "\"totalmileage\":\"6105 km\",\"totalEnergy\":\"771.4 kWh\",\"deliveryDays\":\"183\","
            + "\"todayMileage\":\"34.5\",\"todayEnergy\":\"4.2\","
            + "\"detail\":[{\"day\":\"2026-11-10\",\"accumulatedMileage\":12.5},"
            + "{\"day\":\"2026-11-11\",\"accumulatedMileage\":0.0},{\"day\":\"2026-11-12\",\"accumulatedMileage\":23.4},"
            + "{\"day\":\"2026-11-13\",\"accumulatedMileage\":18.7},{\"day\":\"2026-11-14\",\"accumulatedMileage\":31.1},"
            + "{\"day\":\"2026-11-15\",\"accumulatedMileage\":44.2},{\"day\":\"2026-11-16\",\"accumulatedMileage\":34.5},"
            + "{\"day\":\"2026-11-17\",\"accumulatedMileage\":52.1}]}}");
        JSONObject weekly = new JSONObject("{\"code\":0,\"data\":{\"rankResult\":{\"hundredKmEC\":\"12.4\",\"rank\":\"31%\"},"
            + "\"weeklyEC\":[{\"weekStart\":\"2026-10-05\",\"weekEnd\":\"2026-10-11\",\"hundredKmEC\":13.1},"
            + "{\"weekStart\":\"2026-10-12\",\"weekEnd\":\"2026-10-18\",\"hundredKmEC\":12.8},"
            + "{\"weekStart\":\"2026-10-19\",\"weekEnd\":\"2026-10-25\",\"hundredKmEC\":14.0},"
            + "{\"weekStart\":\"2026-10-26\",\"weekEnd\":\"2026-11-01\",\"hundredKmEC\":12.2},"
            + "{\"weekStart\":\"2026-11-02\",\"weekEnd\":\"2026-11-08\",\"hundredKmEC\":11.9},"
            + "{\"weekStart\":\"2026-11-09\",\"weekEnd\":\"2026-11-15\",\"hundredKmEC\":12.4}]}}");
        JSONObject composition = new JSONObject("{\"code\":0,\"data\":{\"driverEC\":\"52.6\",\"acEC\":\"8.1\",\"otherEC\":\"3.3\"}}");

        Method parse = resolveParse(parser);
        int arity = parse.getParameterCount();
        System.out.println("energy.parse arity=" + arity + " -> " + parse);

        for (int warm = 0; warm < 3; warm++) {
            runEnergy(parse, instance, mileage, weekly, composition, Math.max(1, iterations / 10), arity);
        }

        long allocBefore = allocatedBytes();
        long start = System.nanoTime();
        runEnergy(parse, instance, mileage, weekly, composition, iterations, arity);
        long elapsed = System.nanoTime() - start;
        long alloc = allocatedBytes() - allocBefore;

        System.out.printf("energy.parse   %.1f ns/op   %.0f B/op   (total %.2f ms)%n",
            elapsed / (double) iterations, alloc / (double) iterations, elapsed / 1_000_000.0);
    }

    /**
     * 兼容两种签名：去掉 composition 之前是 (JSONObject, JSONObject, JSONObject, long)，
     * 之后是 (JSONObject, JSONObject, long)。基准本身不因签名变化而失效。
     */
    private static Method resolveParse(Class<?> parser) throws Exception {
        Method threeArg = null;
        for (Method m : parser.getMethods()) {
            if (!m.getName().equals("parse")) continue;
            if (m.getParameterCount() == 4) return m;
            if (m.getParameterCount() == 3) threeArg = m;
        }
        if (threeArg != null) return threeArg;
        throw new IllegalStateException("EnergyParser.parse not found");
    }

    private static void runEnergy(
        Method parse,
        Object instance,
        JSONObject mileage,
        JSONObject weekly,
        JSONObject composition,
        int iterations,
        int arity
    ) throws Exception {
        for (int i = 0; i < iterations; i++) {
            Object report = arity == 4
                ? parse.invoke(instance, mileage, weekly, composition, 1_700_000_000_000L)
                : parse.invoke(instance, mileage, weekly, 1_700_000_000_000L);
            sink += System.identityHashCode(report);
        }
    }

    private static void benchStatusFrame(int keys, int iterations) {
        LinkedHashMap<String, String> base = new LinkedHashMap<>();
        for (int i = 0; i < keys; i++) {
            base.put("raw_signal_" + i, "value_" + i);
        }
        base.put("driverWindowStatus", "0");
        base.put("rightFrontWindowStatus", "0");
        base.put("leftRearWindowStatus", "closing");
        base.put("rightRearWindowStatus", "1");
        base.put("leftFrontWindowPercent", "0");
        base.put("rightFrontWindowPercent", "0");
        base.put("leftRearWindowPercent", "0");
        base.put("rightRearWindowPercent", "35");
        base.put("sentryMode", "1");
        base.put("soc", "68.5");
        base.put("expectedMileage", "412");
        base.put("driverDoorLockStatus", "0");
        Map<String, String> signals = java.util.Collections.unmodifiableMap(base);

        for (int warm = 0; warm < 3; warm++) {
            runStatusFrame(signals, Math.max(1, iterations / 10));
        }

        long allocBefore = allocatedBytes();
        long start = System.nanoTime();
        runStatusFrame(signals, iterations);
        long elapsed = System.nanoTime() - start;
        long alloc = allocatedBytes() - allocBefore;

        System.out.printf("status.frame   %.1f ns/op   %.0f B/op   (total %.2f ms)%n",
            elapsed / (double) iterations, alloc / (double) iterations, elapsed / 1_000_000.0);
    }

    /** 一帧：map 出一份车况，再按首页的读法取 3 次车窗/哨兵聚合（HomeScreen 摘要 + BodyCards + 段落副标题）。 */
    private static void runStatusFrame(Map<String, String> signals, int iterations) {
        for (int i = 0; i < iterations; i++) {
            VehicleStatus status = StatusMapper.INSTANCE.map("VIN", 1_700_000_000_000L, signals, CapturedAtSource.SERVER);
            for (int read = 0; read < 3; read++) {
                Boolean open = status.getWindowOpen();
                int windows = status.getWindows().size();
                Boolean sentry = status.getSentryOn();
                sink += (open == null ? 0 : 1) + windows + (sentry == null ? 0 : 1);
            }
        }
    }

    private static long allocatedBytes() {
        com.sun.management.ThreadMXBean bean =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        return bean.getThreadAllocatedBytes(Thread.currentThread().getId());
    }
}