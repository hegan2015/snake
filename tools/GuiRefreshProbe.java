import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import javax.swing.JLabel;

/**
 * 一次性探针：验证「吃到食物后顶部统计卡会刷新」这条修复。
 *
 * <p>为什么要单独写：这条行为在 SnakeSelfTest 里测不了——
 * syncUi() 操作的是真实 JLabel，自检跑在 headless 下，而 headless 模式
 * 连 JLabel 都构造不出来。但本机 GUI 可用（isHeadless=false），于是可以
 * 不创建窗口、只调用 buildHeader/buildToolbar 把标签装好，再用反射驱动
 * 一次 tick()，直接读标签文字。
 *
 * <p>判据不写死具体分数：一次 tick 最多推进 3 步，可能在吃掉第一个食物后
 * 又随机吃到第二个。所以断言的是「标签文字 == 模型当前得分」，这才是
 * 真正的不变量——刷新了才对得上，没刷新就会停在旧值。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class GuiRefreshProbe {

    public static void main(String[] args) throws Exception {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            System.out.println("[跳过] 当前为 headless，无法构造 JLabel");
            return;
        }

        var sound = new SoundPlayer(0f);   // 音量 0：探针不该发出声音
        var game = new SnakeGame(sound, Path.of("tools/out/_probe.highscore"));

        // 只装配标签，不调 show()：不创建窗口，避免干扰正在运行的游戏
        call(game, "buildHeader");
        call(game, "buildToolbar");

        var scoreValue = (JLabel) get(game, "scoreValue");
        var lengthValue = (JLabel) get(game, "lengthValue");
        var model = (SnakeModel) get(game, "model");

        System.out.println("tick 前: 得分=" + scoreValue.getText()
                + " 长度=" + lengthValue.getText());

        // 把食物摆到头正前方，下一次 step 必吃
        var head = model.body().get(0);
        var dir = model.dir();
        model.setFood(new SnakeModel.Cell(head.x() + dir.dx, head.y() + dir.dy));

        set(game, "phase", SnakeGame.Phase.RUNNING);
        set(game, "lastNanos", System.nanoTime());
        set(game, "accMs", 1000.0);        // 足够大，保证 while 循环至少走一步

        call(game, "tick");

        String scoreText = scoreValue.getText();
        String lengthText = lengthValue.getText();
        System.out.println("tick 后: 得分=" + scoreText + " 长度=" + lengthText
                + "（模型实际: 得分=" + model.score() + " 长度=" + model.body().size() + "）");

        boolean ate = model.score() >= SnakeModel.FOOD_SCORE;
        boolean synchronizedScore = scoreText.equals(String.valueOf(model.score()));
        boolean synchronizedLength = lengthText.equals(String.valueOf(model.body().size()));

        System.out.println("吃到食物: " + (ate ? "是" : "否"));
        System.out.println("得分标签与模型一致: " + (synchronizedScore ? "是 ✓" : "否 ✗"));
        System.out.println("长度标签与模型一致: " + (synchronizedLength ? "是 ✓" : "否 ✗"));

        System.exit(ate && synchronizedScore && synchronizedLength ? 0 : 1);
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

    private static void set(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
}
