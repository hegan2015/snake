import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JLabel;

/**
 * 一次性探针：确认「负数最高分」会不会真的显示到界面上。
 *
 * <p>上一支探针只证明了 load 会返回 -100，但返回值和用户看到的东西
 * 之间还隔着一层。要判断是否值得修，必须确认它真的会画到 UI 上，
 * 而不是在中间某处被 clamp 掉。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class NegativeScoreProbe {

    public static void main(String[] args) throws Exception {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            System.out.println("[跳过] headless");
            return;
        }

        Path scoreFile = Path.of("tools/out/_neg/highscore");
        Files.createDirectories(scoreFile.getParent());
        Files.writeString(scoreFile, "-100");

        var game = new SnakeGame(new SoundPlayer(0f), scoreFile);
        call(game, "buildHeader");
        call(game, "buildToolbar");
        call(game, "syncUi");   // 必须调：否则读到的是 JLabel 初始文本，不是真正显示值

        var bestValue = (JLabel) get(game, "bestValue");
        int internal = (Integer) get(game, "highScore");

        System.out.println("文件内容: " + Files.readString(scoreFile).trim());
        System.out.println("内部 highScore 字段: " + internal);
        System.out.println("界面「最高分」卡片显示: [" + bestValue.getText() + "]");

        boolean visible = bestValue.getText().startsWith("-");
        System.out.println();
        System.out.println(visible
                ? "结论：负分确实显示到了界面上 → 值得修"
                : "结论：中间被 clamp 掉了，不影响界面");

        Files.deleteIfExists(scoreFile);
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
