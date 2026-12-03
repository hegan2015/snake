import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JLabel;

/**
 * 一次性探针：跑真实 SnakeGame 的读入路径，做边界回归。
 *
 * <p>与 HighScoreProbe 的区别：那个复刻了 loadHighScore 的逻辑，
 * 代码一改它就与真实实现脱节了，属于"测了个影子"。
 * 这个直接构造 SnakeGame、读它内部的 highScore 字段和界面标签，
 * 所以能验证修复本身。
 *
 * <p>重点是同时看两侧：负数要被夹到 0，正常值 260 必须原样保留。
 * 只测负数会漏掉"clamp 过头把正常值也干掉"这种情况。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class BoundaryRegressionProbe {

    public static void main(String[] args) throws Exception {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            System.out.println("[跳过] headless");
            return;
        }

        int failures = 0;

        failures += run("正常值 260", "260", 260);
        failures += run("负数 -100", "-100", 0);
        failures += run("空文件", "", 0);
        failures += run("非数字", "abc", 0);
        failures += run("超大数", "9999999999", 0);
        failures += run("带空格", "  260  ", 260);
        failures += run("零", "0", 0);

        System.out.println();
        System.out.println(failures == 0
                ? "全部通过：负数被夹回 0，正常值不受影响 ✓"
                : failures + " 项不符合预期 ✗");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** 返回 0 表示通过，1 表示不符合预期。 */
    private static int run(String name, String content, int expected) throws Exception {
        Path dir = Path.of("tools/out/_boundary");
        Files.createDirectories(dir);
        Path scoreFile = dir.resolve("highscore");
        Files.writeString(scoreFile, content);

        var game = new SnakeGame(new SoundPlayer(0f), scoreFile);
        call(game, "buildHeader");
        call(game, "buildToolbar");
        call(game, "syncUi");

        Object fieldVal = get(game, "highScore");
        String shown = ((JLabel) get(game, "bestValue")).getText();
        int internal = (Integer) fieldVal;

        boolean ok = internal == expected && shown.equals(String.valueOf(expected));
        System.out.printf("%-12s 内容=[%s] → 字段=%d 界面=[%s] 期望=%d %s%n",
                name, content, internal, shown, expected, ok ? "✓" : "✗");
        return ok ? 0 : 1;
    }

    private static Object call(Object target, String name) throws Exception {
        Method m = target.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static Object get(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }
}
