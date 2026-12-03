import java.io.File;

/**
 * 一次性探针：量化「每次切皮肤都重新解码 5 张 PNG」的开销。
 *
 * <p>要回答的问题不是「有没有解码」（看代码就知道 applyStyle 每次都调
 * SpriteSheet.load），而是「这开销值不值得优化」。若单次只要零点几毫秒，
 * 那是人类感知不到的，加缓存属于无收益的复杂度，不该做。
 * 若单次接近或超过一帧（16ms），才值得缓存。
 *
 * <p>测量方式：同一目录重复 load 若干次，取中位数，避开冷启动的 JIT 与
 * 磁盘缓存首读影响。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class DecodeProbe {

    public static void main(String[] args) throws Exception {
        var dir = new File("assets/hand");
        if (!dir.isDirectory()) {
            System.out.println("[跳过] assets/hand 不存在");
            return;
        }

        // 预热：让 JIT 与类加载完成，第一次读盘也会填充 OS 缓存
        for (int i = 0; i < 20; i++) {
            SpriteSheet.load(dir);
        }

        int rounds = 100;
        long[] nanos = new long[rounds];
        for (int i = 0; i < rounds; i++) {
            long t0 = System.nanoTime();
            SpriteSheet.load(dir);
            nanos[i] = System.nanoTime() - t0;
        }
        java.util.Arrays.sort(nanos);
        double median = nanos[rounds / 2] / 1_000_000.0;
        double p95 = nanos[(int) (rounds * 0.95)] / 1_000_000.0;
        double max = nanos[rounds - 1] / 1_000_000.0;

        System.out.printf("每次 load 5 张 PNG：中位 %.2f ms，p95 %.2f ms，最大 %.2f ms%n",
                median, p95, max);
        System.out.printf("一帧预算 16.67 ms，单次解码占比 %.1f%%%n", median / 16.67 * 100);
        System.out.println();

        // 切皮肤是人工操作，一次点击只触发一次 load
        if (median < 4) {
            System.out.println("结论：单次解码远低于一帧，人点下拉框感知不到。");
            System.out.println("      加缓存属于无收益优化，不建议做。");
        } else {
            System.out.println("结论：单次解码接近或超过一帧，切换时可能可见卡顿，值得缓存。");
        }
    }
}
