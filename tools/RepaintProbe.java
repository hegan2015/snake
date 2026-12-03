import java.awt.Component;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import javax.swing.JComponent;
import javax.swing.RepaintManager;

/**
 * 一次性探针：验证「静止态仍在每帧请求重绘」。
 *
 * <p>做法：装一个自定义 RepaintManager 拦截重绘请求计数，然后用反射连续
 * 调 SnakeGame.tick() 若干次，看 READY（未开局，画面完全静止）状态下
 * 每次 tick 是否仍然请求重绘。
 *
 * <p>为什么用 RepaintManager 而不是看源码：源码上 board.repaint() 确实
 * 无条件被调用（SnakeGame.java:497），但「请求了重绘」和「真的重绘」是
 * 两回事——Swing 会合并、裁减无效区域。要判断是否浪费 CPU，得看请求是否
 * 真的产生，以及 pause 态下是否白跑。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class RepaintProbe {

    private static int requests;
    private static int dirtyCalls;

    public static void main(String[] args) throws Exception {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            System.out.println("[跳过] headless");
            return;
        }

        RepaintManager.setCurrentManager(new CountingManager());

        var game = new SnakeGame(new SoundPlayer(0f),
                Path.of("tools/out/_repaint-probe.highscore"));
        call(game, "buildHeader");
        call(game, "buildToolbar");

        // 强制 READY 态：不开局，画面应当静止
        set(game, "phase", SnakeGame.Phase.READY);
        set(game, "lastNanos", System.nanoTime());

        requests = 0;
        dirtyCalls = 0;
        int n = 60;
        for (int i = 0; i < n; i++) {
            set(game, "lastNanos", System.nanoTime() - 1_000_000L);   // 假装过了 1ms
            call(game, "tick");
        }
        System.out.println("READY 态连续 tick " + n + " 次（约 1 秒的帧数）:");
        System.out.println("  脏区标记 " + dirtyCalls + " 次");
        System.out.println("  → 平均每次 tick " + String.format("%.2f", dirtyCalls / (double) n) + " 次");
        System.out.println();

        if (dirtyCalls >= n * 0.9) {
            System.out.println("结论：静止态仍几乎每帧标记脏区，属无条件重绘 ✓（与原判断一致）");
        } else if (dirtyCalls == 0) {
            System.out.println("结论：静止态没有标记脏区，原判断不成立");
        } else {
            System.out.println("结论：部分被合并，需看具体数值判断");
        }
    }

    /** 只统计，不改变行为：脏区仍交给父类处理。 */
    static class CountingManager extends RepaintManager {
        @Override
        public void addDirtyRegion(JComponent c, int x, int y, int w, int h) {
            dirtyCalls++;
            super.addDirtyRegion(c, x, y, w, h);
        }
    }

    private static Object call(Object target, String name) throws Exception {
        Method m = target.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
}
