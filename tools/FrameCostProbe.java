import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/**
 * 一次性探针：测单帧绘制的实际耗时，判断 60fps 是否有压力。
 *
 * <p>为什么要测：RepaintProbe 证明了「每帧都标记脏区」，但标记脏区
 * 不等于浪费——食物有呼吸脉冲（BoardPanel.paintFood 里的 sin 缩放），
 * 画面本来就在动。真正该问的是：单帧画得动吗？
 * 若一帧只要 1ms，60fps 也只占 6% 时间片，那不构成问题，不该优化。
 *
 * <p>同时测两种规模：初始 3 节蛇，和 200 节的超长蛇。
 * 蛇越长绘制越贵，长蛇才是真正的压力点。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class FrameCostProbe {

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");

        for (int len : new int[]{3, 200}) {
            var model = growTo(len);
            var panel = new BoardPanel(model);
            panel.setSize(980, 880);
            panel.setPhase(SnakeGame.Phase.RUNNING);

            var img = new BufferedImage(980, 880, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();

            // 预热
            for (int i = 0; i < 50; i++) {
                panel.paint(g);
            }

            int rounds = 200;
            long[] nanos = new long[rounds];
            for (int i = 0; i < rounds; i++) {
                long t0 = System.nanoTime();
                panel.paint(g);
                nanos[i] = System.nanoTime() - t0;
            }
            g.dispose();
            java.util.Arrays.sort(nanos);

            double median = nanos[rounds / 2] / 1_000_000.0;
            double max = nanos[rounds - 1] / 1_000_000.0;
            System.out.printf("蛇长 %3d 节：单帧中位 %.2f ms，最大 %.2f ms，占 16.67ms 预算 %.1f%%%n",
                    len, median, max, median / 16.67 * 100);
        }

        System.out.println();
        System.out.println("判读：占比远低于 100% 说明 60fps 有充足余量；");
        System.out.println("      若某规模接近或超过 100%，该规模下砍帧率才有意义。");
    }

    /**
     * 构造一条指定长度的蛇，通过「把食物摆在下一格再 step」逐步吃到目标长度。
     *
     * <p>走位用贪心：优先保持当前方向，走不通就换一个不会撞墙、也不咬到自己
     * 的方向。蛇形扫描能填满整个棋盘，所以 20×20 里做到 200 节是可行的。
     */
    private static SnakeModel growTo(int len) {
        var m = new SnakeModel(20, 20);
        int guard = 0;
        while (m.body().size() < len && guard++ < len * 12) {
            var head = m.body().get(0);
            var d = m.dir();
            SnakeModel.Dir[] order = {d, SnakeModel.Dir.DOWN, SnakeModel.Dir.RIGHT,
                    SnakeModel.Dir.UP, SnakeModel.Dir.LEFT};
            SnakeModel.Dir chosen = null;
            int nx = 0, ny = 0;
            for (SnakeModel.Dir cand : order) {
                int tx = head.x() + cand.dx;
                int ty = head.y() + cand.dy;
                if (tx < 0 || tx >= 20 || ty < 0 || ty >= 20) {
                    continue;
                }
                var cell = new SnakeModel.Cell(tx, ty);
                if (m.body().contains(cell)) {
                    continue;
                }
                chosen = cand;
                nx = tx;
                ny = ty;
                break;
            }
            if (chosen == null) {
                System.out.println("  [注意] 构造 " + len + " 节时在 " + m.body().size()
                        + " 节处无路可走");
                break;
            }
            if (chosen != d) {
                m.turn(chosen);
            }
            m.setFood(new SnakeModel.Cell(nx, ny));
            m.step();
            if (m.isOver()) {
                System.out.println("  [注意] 构造 " + len + " 节时在第 "
                        + m.body().size() + " 节处结束");
                break;
            }
        }
        return m;
    }
}
