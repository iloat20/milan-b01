import com.milan.b01.data.SignalOverlay;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 控车乐观信号合并的 JVM 微基准。
 *
 * 只测“把 N 个原始信号与 1 个 patch 合并”这一条路径，不冒充整 App 冷启动或渲染性能。
 * 运行前先 :app:compileDebugKotlin，再用 tools/bench-overlay.ps1 执行。
 */
public final class SignalOverlayBench {
    private static long sink;

    public static void main(String[] args) {
        int keys = args.length > 0 ? Integer.parseInt(args[0]) : 300;
        int iterations = args.length > 1 ? Integer.parseInt(args[1]) : 200_000;

        LinkedHashMap<String, String> base = new LinkedHashMap<>();
        for (int i = 0; i < keys; i++) {
            base.put("raw_signal_" + i, "value_" + i);
        }
        Map<String, String> patch = Map.of("driverDoorLockStatus", "0");

        for (int warmup = 0; warmup < 3; warmup++) {
            runCopy(base, patch, Math.max(1, iterations / 10));
            runOverlay(base, patch, Math.max(1, iterations / 10));
        }

        long copyStart = System.nanoTime();
        runCopy(base, patch, iterations);
        long copyEnd = System.nanoTime();

        long overlayStart = System.nanoTime();
        runOverlay(base, patch, iterations);
        long overlayEnd = System.nanoTime();

        double copyMs = (copyEnd - copyStart) / 1_000_000.0;
        double overlayMs = (overlayEnd - overlayStart) / 1_000_000.0;
        System.out.printf("keys=%d iterations=%d%n", keys, iterations);
        System.out.printf("copy    %.2f ms (%.1f ns/op)%n", copyMs, (copyEnd - copyStart) / (double) iterations);
        System.out.printf("overlay %.2f ms (%.1f ns/op)%n", overlayMs, (overlayEnd - overlayStart) / (double) iterations);
        System.out.printf("speedup %.1fx%n", copyMs / overlayMs);
        System.out.println("sink=" + sink);
    }

    private static void runCopy(Map<String, String> base, Map<String, String> patch, int iterations) {
        for (int i = 0; i < iterations; i++) {
            LinkedHashMap<String, String> merged = new LinkedHashMap<>(base);
            merged.putAll(patch);
            sink += merged.size();
        }
    }

    private static void runOverlay(Map<String, String> base, Map<String, String> patch, int iterations) {
        for (int i = 0; i < iterations; i++) {
            SignalOverlay merged = new SignalOverlay(base, patch);
            sink += merged.getSize();
        }
    }
}
