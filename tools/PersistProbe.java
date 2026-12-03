import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import javax.swing.JComboBox;
import javax.swing.JSlider;

/**
 * 一次性探针：验证「风格与音量不持久化」这个说法是否属实。
 *
 * <p>做法：造两个独立的 SnakeGame 实例，模拟两次启动。
 * 在第一个实例里把风格改成第 3 项、音量调到 20%，然后丢弃它；
 * 第二个实例（相当于重启）读出来的值若回到默认，即证明没有持久化。
 *
 * <p>为什么值得实测而不是只看代码：静态搜索「没有 Files.write 偏好」
 * 只能证明没写盘，但理论上也可能存在静态变量之类进程内残留。
 * 实测能排除这种可能。
 *
 * 不属于游戏代码，不进 src，不参与编译。
 */
public class PersistProbe {

    public static void main(String[] args) throws Exception {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            System.out.println("[跳过] headless");
            return;
        }

        Path scoreFile = Path.of("tools/out/_persist-probe.highscore");

        // ---- 第一次「启动」
        var g1 = new SnakeGame(new SoundPlayer(0f), scoreFile);
        call(g1, "buildHeader");
        call(g1, "buildToolbar");
        var style1 = (JComboBox<?>) get(g1, "styleBox");
        var vol1 = (JSlider) get(g1, "volumeSlider");
        int defaultStyle = style1.getSelectedIndex();
        int defaultVol = vol1.getValue();
        System.out.println("首次启动默认值: 风格索引=" + defaultStyle + " 音量=" + defaultVol);

        // 用户改动：切到第 3 项（水彩），音量拖到 20
        style1.setSelectedIndex(2);
        vol1.setValue(20);
        System.out.println("用户改成:     风格索引=" + style1.getSelectedIndex()
                + " 音量=" + vol1.getValue());

        // ---- 第二次「启动」，全新实例
        var g2 = new SnakeGame(new SoundPlayer(0f), scoreFile);
        call(g2, "buildHeader");
        call(g2, "buildToolbar");
        var style2 = (JComboBox<?>) get(g2, "styleBox");
        var vol2 = (JSlider) get(g2, "volumeSlider");

        int nowStyle = style2.getSelectedIndex();
        int nowVol = vol2.getValue();
        System.out.println("重启后:       风格索引=" + nowStyle + " 音量=" + nowVol);

        boolean stylePersisted = nowStyle == 2;
        boolean volPersisted = nowVol == 20;
        System.out.println();
        System.out.println("风格持久化: " + (stylePersisted ? "是" : "否 ← 回到默认 " + defaultStyle));
        System.out.println("音量持久化: " + (volPersisted ? "是" : "否 ← 回到默认 " + defaultVol));
        System.out.println();
        if (stylePersisted && volPersisted) {
            System.out.println("结论：风格与音量都被保留 ✓（Settings 持久化生效）");
        } else if (!stylePersisted && !volPersisted) {
            System.out.println("结论：都不保留，未持久化");
        } else {
            System.out.println("结论：只保留了一部分，需排查");
        }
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
